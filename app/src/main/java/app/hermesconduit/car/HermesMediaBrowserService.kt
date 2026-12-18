package app.hermesconduit.car

import android.app.Application
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.media.MediaBrowserServiceCompat
import app.hermesconduit.ConduitViewModel
import java.util.Locale

/**
 * Android Auto media fallback (docs/CONTRACT_ANDROID_AUTO.md §3.7, Phase 3): a tiny
 * `MediaBrowserServiceCompat` browse tree over the live Conduit state —
 * root "Hermes chats" → chats (Conduit session rows) → playable replies
 * (assistant messages of the chat open on the phone, or the chat's latest preview when it isn't
 * loaded). Playing speaks the reply with TextToSpeech over the media channel; the session exposes
 * play/pause/stop/next/previous.
 *
 * Requires `<uses name="media" />` in `automotive_app_desc.xml` and the
 * `android.media.browse.MediaBrowserService` service declaration in the manifest.
 */
class HermesMediaBrowserService : MediaBrowserServiceCompat() {
    companion object {
        const val ROOT_ID = "hermes_chats"
        const val CHAT_PREFIX = "chat:"
        const val REPLY_PREFIX = "reply:"
    }

    private var session: MediaSessionCompat? = null
    private var vm: ConduitViewModel? = null

    /** Every playable id we exposed → its spoken text / description / owning chat. */
    private val texts = mutableMapOf<String, String>()
    private val descriptions = mutableMapOf<String, MediaDescriptionCompat>()
    private val itemChat = mutableMapOf<String, String>()
    private val chatQueues = mutableMapOf<String, List<String>>()

    private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false
    private var pendingUtterance: Pair<String, String>? = null

    private var queue: List<String> = emptyList()
    private var queueIndex: Int = -1
    private var currentId: String? = null

    override fun onCreate() {
        super.onCreate()
        val s = MediaSessionCompat(this, "HermesConduit").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = resumeOrStart()
                override fun onPause() = pausePlayback()
                override fun onStop() = stopPlayback()
                override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) {
                    val id = mediaId ?: return
                    if (!texts.containsKey(id)) return
                    val chatId = itemChat[id]
                    val list = chatId?.let { chatQueues[it] }.orEmpty()
                    queue = if (id in list) list else listOf(id)
                    queueIndex = queue.indexOf(id).coerceAtLeast(0)
                    playItem(id)
                }
                override fun onSkipToNext() = skip(1)
                override fun onSkipToPrevious() = skip(-1)
            })
            isActive = true
        }
        session = s
        sessionToken = s.sessionToken
        setState(PlaybackStateCompat.STATE_NONE, null)
        initTts()
    }

    override fun onGetRoot(
        clientPackageName: String,
        clientUid: Int,
        rootHints: Bundle?,
    ): BrowserRoot = BrowserRoot(ROOT_ID, null)

    override fun onLoadChildren(
        parentId: String,
        result: Result<List<MediaBrowserCompat.MediaItem>>,
    ) {
        val items = when {
            parentId == ROOT_ID -> chatItems()
            parentId.startsWith(CHAT_PREFIX) ->
                replyItems(parentId.removePrefix(CHAT_PREFIX))
            else -> emptyList()
        }
        result.sendResult(items)
    }

    override fun onDestroy() {
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        runCatching { session?.release() }
        session = null
        super.onDestroy()
    }

    private fun vm(): ConduitViewModel? {
        vm?.let { return it }
        val app = application as? Application ?: return null
        vm = runCatching { CarAutoBridge.acquire(app) }.getOrNull()
        return vm
    }

    private fun chatItems(): List<MediaBrowserCompat.MediaItem> {
        val st = runCatching { vm()?.state?.value }.getOrNull() ?: return emptyList()
        return st.sessions.take(50).map { row ->
            val desc = MediaDescriptionCompat.Builder()
                .setMediaId(CHAT_PREFIX + row.id)
                .setTitle(row.title.trim().ifBlank { "Untitled chat" })
                .apply { if (row.preview.isNotBlank()) setSubtitle(row.preview.trim().take(120)) }
                .build()
            MediaBrowserCompat.MediaItem(desc, MediaBrowserCompat.MediaItem.FLAG_BROWSABLE)
        }
    }

    private fun replyItems(chatId: String): List<MediaBrowserCompat.MediaItem> {
        val st = runCatching { vm()?.state?.value }.getOrNull()
        val replies = mutableListOf<Pair<String, String>>()
        if (st != null && st.current?.id == chatId) {
            val live = st.messages
                .filter { it.role == "assistant" && it.text.isNotBlank() && !it.streaming }
                .takeLast(20)
            live.forEach { m ->
                replies += (REPLY_PREFIX + chatId + ":" + m.key) to m.text.trim()
            }
        }
        if (replies.isEmpty()) {
            val row = st?.sessions?.firstOrNull { it.id == chatId }
            val preview = row?.preview?.trim().orEmpty()
            if (preview.isNotEmpty()) {
                replies += (REPLY_PREFIX + chatId + ":latest") to preview
            }
        }
        val ids = ArrayList<String>()
        val items = ArrayList<MediaBrowserCompat.MediaItem>()
        replies.forEach { (id, text) ->
            texts[id] = text
            itemChat[id] = chatId
            ids += id
            val subtitle = text.lineSequence().firstOrNull()?.trim().orEmpty().take(120)
            val desc = MediaDescriptionCompat.Builder()
                .setMediaId(id)
                .setTitle("Hermes")
                .setSubtitle(subtitle)
                .build()
            descriptions[id] = desc
            items += MediaBrowserCompat.MediaItem(
                desc,
                MediaBrowserCompat.MediaItem.FLAG_PLAYABLE,
            )
        }
        chatQueues[chatId] = ids
        return items
    }

    private fun initTts() {
        runCatching {
            tts = TextToSpeech(applicationContext) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                if (!ttsReady) return@TextToSpeech
                runCatching { tts?.language = Locale.getDefault() }
                runCatching {
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            setState(PlaybackStateCompat.STATE_PLAYING, utteranceId)
                        }

                        override fun onDone(utteranceId: String?) {
                            if (currentId == utteranceId) {
                                setState(PlaybackStateCompat.STATE_PAUSED, utteranceId)
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            if (currentId == utteranceId) {
                                setState(PlaybackStateCompat.STATE_ERROR, utteranceId)
                            }
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            if (currentId == utteranceId) {
                                setState(PlaybackStateCompat.STATE_ERROR, utteranceId)
                            }
                        }
                    })
                }
                pendingUtterance?.let { (id, text) ->
                    pendingUtterance = null
                    speakNow(id, text)
                }
            }
        }
    }

    private fun resumeOrStart() {
        val id = currentId
        if (id != null && texts.containsKey(id)) {
            playItem(id)
            return
        }
        val st = runCatching { vm()?.state?.value }.getOrNull() ?: return
        val chat = st.current ?: st.sessions.firstOrNull() ?: return
        val items = replyItems(chat.id)
        val lastId = items.lastOrNull()?.description?.mediaId ?: return
        queue = chatQueues[chat.id].orEmpty()
        queueIndex = queue.indexOf(lastId).coerceAtLeast(0)
        playItem(lastId)
    }

    private fun pausePlayback() {
        runCatching { tts?.stop() }
        pendingUtterance = null
        setState(PlaybackStateCompat.STATE_PAUSED, currentId)
    }

    private fun stopPlayback() {
        runCatching { tts?.stop() }
        pendingUtterance = null
        setState(PlaybackStateCompat.STATE_STOPPED, currentId)
    }

    private fun skip(delta: Int) {
        if (queue.isEmpty()) return
        val next = queueIndex + delta
        if (next !in queue.indices) return
        queueIndex = next
        playItem(queue[next])
    }

    private fun playItem(id: String) {
        val text = texts[id] ?: return
        currentId = id
        setState(PlaybackStateCompat.STATE_BUFFERING, id)
        runCatching { tts?.stop() }
        if (ttsReady) speakNow(id, text) else pendingUtterance = id to text
    }

    private fun speakNow(id: String, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) {
            setState(PlaybackStateCompat.STATE_STOPPED, id)
            return
        }
        val rc = runCatching {
            tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, id)
        }.getOrNull() ?: TextToSpeech.ERROR
        if (rc == TextToSpeech.ERROR) setState(PlaybackStateCompat.STATE_ERROR, id)
    }

    private fun setState(state: Int, id: String?) {
        val s = session ?: return
        val desc = id?.let { descriptions[it] }
        val meta = MediaMetadataCompat.Builder()
            .putString(
                MediaMetadataCompat.METADATA_KEY_TITLE,
                desc?.title?.toString() ?: "Hermes chats",
            )
            .putString(
                MediaMetadataCompat.METADATA_KEY_ARTIST,
                desc?.subtitle?.toString() ?: "Replies from Hermes",
            )
            .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, id ?: "")
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, -1L)
            .build()
        runCatching { s.setMetadata(meta) }
        val playback = PlaybackStateCompat.Builder()
            .setState(state, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1f)
            .setActions(
                PlaybackStateCompat.ACTION_PLAY or
                    PlaybackStateCompat.ACTION_PAUSE or
                    PlaybackStateCompat.ACTION_PLAY_PAUSE or
                    PlaybackStateCompat.ACTION_STOP or
                    PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                    PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS,
            )
            .build()
        runCatching { s.setPlaybackState(playback) }
    }
}
