package app.hermesconduit.ui

import android.webkit.JavascriptInterface
import android.webkit.WebView
import app.hermesconduit.model.PAGE_DATA_MAX_VALUE_BYTES
import app.hermesconduit.model.isPageDataKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * `window.hermes.storage` for a Live Page opened by its id, ported from iOS
 * `PageStorageBridge`: `get(key)`, `set(key, value)`, `remove(key)` and `keys()`,
 * each a Promise, backed by the page's data routes on the host
 * (`GET/PUT/DELETE /pages/{id}/data`).
 *
 * The page talks to Android through the `ConduitPageStorage` JavascriptInterface.
 * Because `@JavascriptInterface` calls are synchronous and our host calls are
 * asynchronous, JS sends a callback id and the Kotlin side calls
 * `window.__conduitStorageReply(id, error, jsonText)` on the WebView's main thread
 * once the request finishes. Data is read once and cached while the page is open;
 * a change goes to the host first and the cache updates only when it took.
 */
class PageStorageBridge(
    private val pageId: String,
    private val readOnly: Boolean,
    private val scope: CoroutineScope,
    private val webView: () -> WebView?,
    private val load: suspend (String) -> JsonObject?,
    private val save: suspend (String, String, JsonElement) -> Boolean,
    private val remove: suspend (String, String) -> Boolean,
) {
    private class Refusal(val code: String) : Exception(code)

    private val mutex = Mutex()
    private var data: JsonObject? = null

    @JavascriptInterface
    fun call(op: String?, key: String?, value: String?, id: String?) {
        val requestId = id ?: return
        scope.launch {
            val (reply, error) = answer(op, key, value)
            withContext(Dispatchers.Main.immediate) {
                val js = "window.__conduitStorageReply(" +
                    jsString(requestId) + ", " +
                    (error?.let(::jsString) ?: "null") + ", " +
                    (reply?.let(::jsString) ?: "null") + ")"
                webView()?.evaluateJavascript(js, null)
            }
        }
    }

    /** The JSON text the page's promise resolves with (nil for nothing), or the code it rejects with. */
    private suspend fun answer(op: String?, key: String?, value: String?): Pair<String?, String?> {
        return try {
            val reply = mutex.withLock { replyLocked(op, key, value) }
            reply to null
        } catch (refusal: Refusal) {
            null to refusal.code
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null to "unavailable"
        }
    }

    private suspend fun replyLocked(op: String?, key: String?, value: String?): String? {
        return when (op) {
            "keys" -> {
                val keys = loadedLocked().keys.sorted()
                JsonArray(keys.map { JsonPrimitive(it) }).toString()
            }
            "get" -> {
                val k = checked(key)
                loadedLocked()[k]?.toString()
            }
            "set" -> {
                val k = checked(key)
                if (readOnly) throw Refusal("read_only")
                val text = value ?: throw Refusal("bad_request")
                if (text.toByteArray(Charsets.UTF_8).size > PAGE_DATA_MAX_VALUE_BYTES) {
                    throw Refusal("too_large")
                }
                val parsed = try {
                    Json.parseToJsonElement(text)
                } catch (_: Exception) {
                    throw Refusal("bad_request")
                }
                loadedLocked()
                if (!save(pageId, k, parsed)) throw Refusal("unavailable")
                val current = data ?: JsonObject(emptyMap())
                data = JsonObject(current.toMutableMap().apply { put(k, parsed) })
                null
            }
            "remove" -> {
                val k = checked(key)
                if (readOnly) throw Refusal("read_only")
                loadedLocked()
                if (!remove(pageId, k)) throw Refusal("unavailable")
                val current = data ?: JsonObject(emptyMap())
                data = JsonObject(current.toMutableMap().apply { remove(k) })
                null
            }
            else -> throw Refusal("bad_request")
        }
    }

    private suspend fun loadedLocked(): JsonObject {
        data?.let { return it }
        val fetched = load(pageId) ?: throw Refusal("unavailable")
        data = fetched
        return fetched
    }

    private fun checked(key: String?): String {
        if (key == null || !isPageDataKey(key)) throw Refusal("bad_key")
        return key
    }

    private fun jsString(value: String): String = JsonPrimitive(value).toString()

    companion object {
        const val INTERFACE_NAME = "ConduitPageStorage"

        /** `window.hermes.send` for pages without storage (same answer as iOS/Desktop). */
        const val NO_STORAGE_SCRIPT =
            "<script>(function(){window.hermes={maxLength:500,send:function(){return Promise.resolve({ok:false,error:'undelivered'})}};})()</script>"

        /**
         * Handed to a Live Page before its own scripts run: same API names and
         * Promise semantics as iOS `PageStorageBridge.script` (`get`, `set`,
         * `remove`, `keys`; rejections carry `bad_key`, `too_large`, `read_only`,
         * `bad_request`, `unavailable`, and `set(undefined)` rejects `TypeError('not_json')`).
         */
        val STORAGE_SCRIPT: String = "<script>(function(){" +
            "var pending={},seq=0;" +
            "function reply(id,error,json){" +
            "var p=pending[id];if(!p)return;delete pending[id];" +
            "if(error){p.reject(new Error(error));return;}" +
            "try{p.resolve(json==null?null:JSON.parse(json));}catch(e){p.reject(e);}" +
            "}" +
            "window.__conduitStorageReply=reply;" +
            "function call(op,key,value){return new Promise(function(resolve,reject){" +
            "var n=window." + INTERFACE_NAME + ";" +
            "if(!n||typeof n.call!=='function'){reject(new Error('unavailable'));return;}" +
            "var id=String(++seq);pending[id]={resolve:resolve,reject:reject};" +
            "try{n.call(op,key===undefined||key===null?null:String(key),value===undefined||value===null?null:value,id);}" +
            "catch(e){delete pending[id];reject(new Error(String(e&&e.message||e)));}" +
            "});}" +
            "window.hermes={maxLength:500," +
            "send:function(){return Promise.resolve({ok:false,error:'undelivered'});}," +
            "storage:{" +
            "get:function(k){return call('get',k);}," +
            "set:function(k,v){var t;try{t=JSON.stringify(v);}catch(e){return Promise.reject(e);}" +
            "if(t===undefined)return Promise.reject(new TypeError('not_json'));" +
            "return call('set',k,t).then(function(){});}," +
            "remove:function(k){return call('remove',k).then(function(){});}," +
            "keys:function(){return call('keys').then(function(r){return Array.isArray(r)?r:[];});}" +
            "}};" +
            "})()</script>"
    }
}
