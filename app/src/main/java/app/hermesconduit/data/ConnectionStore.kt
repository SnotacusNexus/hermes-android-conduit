package app.hermesconduit.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** One Android Auto "Talk" shortcut (title + prompt), stored device-wide in ConnectionStore. */
data class AaShortcut(val title: String, val prompt: String)

/**
 * Connection settings for dashboards the user has entered.
 *
 * Non-sensitive settings live in plain SharedPreferences ("conduit"). Credentials (password and
 * bearer token) live in EncryptedSharedPreferences ("conduit_secure", AES256_GCM/SIV master key in
 * the Android Keystore). On first run after upgrade, legacy plaintext values are migrated into the
 * encrypted file and removed from the plain one. If the keystore is unavailable (corrupted key,
 * weird device), secrets fall back to an in-process map + legacy plain prefs so the app still
 * starts and login keeps working.
 */
class ConnectionStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences("conduit", Context.MODE_PRIVATE)

    // Declared before the init block: Kotlin initializes properties/init in textual order.
    private val securePrefs: SharedPreferences? by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        openSecure(appContext)
    }

    init {
        migrateLegacySecrets()
    }

    var baseUrl: String
        get() = prefs.getString(KEY_URL, "") ?: ""
        set(v) = prefs.edit().putString(KEY_URL, v).apply()

    var username: String
        get() = prefs.getString(KEY_USER, "") ?: ""
        set(v) = prefs.edit().putString(KEY_USER, v).apply()

    var password: String
        get() = getSecret(KEY_PASS)
        set(v) = putSecret(KEY_PASS, v)

    var token: String
        get() = getSecret(KEY_TOKEN)
        set(v) = putSecret(KEY_TOKEN, v)

    /** Require biometric / device-credential authentication when the app returns to foreground. */
    var appLockEnabled: Boolean
        get() = prefs.getBoolean(KEY_APP_LOCK, false)
        set(v) = prefs.edit().putBoolean(KEY_APP_LOCK, v).apply()

    /** "system" | "light" | "dark" */
    var theme: String
        get() = prefs.getString(KEY_THEME, "system") ?: "system"
        set(v) = prefs.edit().putString(KEY_THEME, v).apply()

    /** Material You (dynamic) colour on Android 12+; off by default to preserve the brand look. */
    var dynamicColor: Boolean
        get() = prefs.getBoolean(KEY_DYNAMIC_COLOR, false)
        set(v) = prefs.edit().putBoolean(KEY_DYNAMIC_COLOR, v).apply()

    /** Conduit accent preset key (amber default) from the iOS accent picker (#697). */
    var accentChoice: String
        get() = prefs.getString(KEY_ACCENT, "amber") ?: "amber"
        set(v) = prefs.edit().putString(KEY_ACCENT, v).apply()

    /** Start the background connection service after reboot (and keep the watchdog checking). */
    var reconnectOnBoot: Boolean
        get() = prefs.getBoolean(KEY_RECONNECT_BOOT, true)
        set(v) = prefs.edit().putBoolean(KEY_RECONNECT_BOOT, v).apply()

    /** True when a dashboard URL and either a password or bearer token have been saved. */
    fun hasCredentials(): Boolean =
        baseUrl.isNotBlank() && (password.isNotEmpty() || token.isNotBlank())

    /** Locally pinned chat ids (session.list doesn't echo the pinned flag back). */
    var pinnedSessions: Set<String>
        get() = (prefs.getString(KEY_PINNED, "") ?: "").split(",").filter { it.isNotBlank() }.toSet()
        set(v) = prefs.edit().putString(KEY_PINNED, v.joinToString(",")).apply()

    /** Last chat opened, so the app comes back to it on reconnect. */
    var lastSession: String
        get() = prefs.getString(KEY_LAST_SESSION, "") ?: ""
        set(v) = prefs.edit().putString(KEY_LAST_SESSION, v).apply()

    /** Title of the last chat opened — shown on the home-screen widget. */
    var lastTitle: String
        get() = prefs.getString(KEY_LAST_TITLE, "") ?: ""
        set(v) = prefs.edit().putString(KEY_LAST_TITLE, v).apply()

    /** Per-chat read watermark (Unix seconds) from when the user last viewed the chat. */
    var seenAt: Map<String, Double>
        get() = (prefs.getString(KEY_SEEN_AT, "") ?: "")
            .lineSequence()
            .mapNotNull { line ->
                val sep = line.lastIndexOf('|')
                if (sep <= 0) return@mapNotNull null
                val t = line.substring(sep + 1).toDoubleOrNull() ?: return@mapNotNull null
                line.substring(0, sep) to t
            }
            .toMap()
        set(v) = prefs.edit()
            .putString(KEY_SEEN_AT, v.entries.joinToString("\n") { (id, t) -> "$id|$t" })
            .apply()

    /** Predictive quick replies (off by default; each request costs a host model call). */
    var predictReplies: Boolean
        get() = prefs.getBoolean(KEY_PREDICT, false)
        set(v) = prefs.edit().putBoolean(KEY_PREDICT, v).apply()

    /**
     * Extra HTTP headers sent on every dashboard request and socket handshake — one `Name: value`
     * per line (e.g. Cloudflare Access service tokens `CF-Access-Client-Id` /
     * `CF-Access-Client-Secret`). A secret, so it lives in the encrypted prefs.
     */
    var extraHeaders: String
        get() = getSecret(KEY_EXTRA_HEADERS)
        set(v) = putSecret(KEY_EXTRA_HEADERS, v)

    /** Unix millis of the last successful in-app update check (daily auto-check throttle). */
    var updateLastCheck: Long
        get() = prefs.getLong(KEY_UPDATE_CHECK, 0L)
        set(v) = prefs.edit().putLong(KEY_UPDATE_CHECK, v).apply()

    /** "Device control from Hermes" toggle: lets Hermes drive this phone over the device channel. Off by default. */
    var deviceControlEnabled: Boolean
        get() = prefs.getBoolean(KEY_DEVICE_CONTROL, false)
        set(v) = prefs.edit().putBoolean(KEY_DEVICE_CONTROL, v).apply()

    /**
     * "Root stealth manager (Magisk)" toggle: adds the device-stealth cap to the device channel
     * (Magisk DenyList, module toggles, keybox/props reads, app reset). Off by default and
     * independent of [deviceControlEnabled].
     */
    var stealthControlEnabled: Boolean
        get() = prefs.getBoolean(KEY_STEALTH_CONTROL, false)
        set(v) = prefs.edit().putBoolean(KEY_STEALTH_CONTROL, v).apply()

    /** Stable id for the phone device channel (ANDROID_ID or a persisted random id). */
    var deviceId: String
        get() = prefs.getString(KEY_DEVICE_ID, "") ?: ""
        set(v) = prefs.edit().putString(KEY_DEVICE_ID, v).apply()

    // ---- Phone sync (sealed /phone/* routes; status, calendar, contacts, alarms) ----

    /** Master switch "Share phone data with Hermes". Default off. */
    var phoneSyncEnabled: Boolean
        get() = prefs.getBoolean(KEY_PHONE_SYNC_ENABLED, false)
        set(v) = prefs.edit().putBoolean(KEY_PHONE_SYNC_ENABLED, v).apply()

    /** The agreed /phone/key session (private key + derived keys), encrypted at rest. */
    var phoneSyncKeyring: String
        get() = getSecret(KEY_PHONE_SYNC_KEYRING)
        set(v) = putSecret(KEY_PHONE_SYNC_KEYRING, v)

    /** Sync bookkeeping (hashes, unreported outcomes, counts) as JSON; no secrets. */
    var phoneSyncState: String
        get() = prefs.getString(KEY_PHONE_SYNC_STATE, "") ?: ""
        set(v) = prefs.edit().putString(KEY_PHONE_SYNC_STATE, v).apply()

    // ---- Android Auto (Settings → Android Auto; CarPlay parity) ----

    /** Land on Chats on Android Auto and require a chat before talking (CarPlay "Choose a chat first"). */
    var aaChooseChatFirst: Boolean
        get() = prefs.getBoolean(KEY_AA_CHOOSE_FIRST, false)
        set(v) = prefs.edit().putBoolean(KEY_AA_CHOOSE_FIRST, v).apply()

    /** Play soft earcons on voice state changes in the car (default on, like CarPlay "Status sounds"). */
    var aaStatusSounds: Boolean
        get() = prefs.getBoolean(KEY_AA_STATUS_SOUNDS, true)
        set(v) = prefs.edit().putBoolean(KEY_AA_STATUS_SOUNDS, v).apply()

    /**
     * Android Auto analogue of CarPlay's "Listen on CarPlay" wake phrase: start a Local Live voice
     * chat when Android Auto connects (ConduitCarSession.onCreateScreen → VM startLocalLiveForCar).
     */
    var aaListenOnAuto: Boolean
        get() = prefs.getBoolean(KEY_AA_LISTEN_ON_AUTO, false)
        set(v) = prefs.edit().putBoolean(KEY_AA_LISTEN_ON_AUTO, v).apply()

    /** Car voice mode: "local_live" (default — the only mode that hears the phone mic) or "classic". */
    var aaVoiceMode: String
        get() = prefs.getString(KEY_AA_VOICE_MODE, "local_live") ?: "local_live"
        set(v) = prefs.edit().putString(KEY_AA_VOICE_MODE, v).apply()

    /** Android Auto Talk shortcuts (max 8), stored as a JSON array of {title, prompt}. */
    var aaShortcuts: List<AaShortcut>
        get() = parseAaShortcuts(prefs.getString(KEY_AA_SHORTCUTS, "") ?: "")
        set(v) = prefs.edit().putString(KEY_AA_SHORTCUTS, encodeAaShortcuts(v)).apply()

    // ------------------------------------------------------------------ encrypted secrets

    private fun getSecret(key: String): String {
        val secure = securePrefs
        if (secure != null) {
            val fromSecure = runCatching { secure.getString(key, null) }.getOrNull()
            if (fromSecure != null) return fromSecure
        }
        memorySecrets[key]?.let { return it }
        // Legacy plaintext (pre-migration or keystore-failure fallback).
        return runCatching { prefs.getString(key, "") }.getOrNull() ?: ""
    }

    private fun putSecret(key: String, value: String) {
        val secure = securePrefs
        if (secure != null) {
            val ok = runCatching {
                secure.edit().putString(key, value).apply()
                true
            }.getOrDefault(false)
            if (ok) {
                memorySecrets.remove(key)
                if (prefs.contains(key)) prefs.edit().remove(key).apply()
                return
            }
        }
        // Keystore unavailable/failed: keep in memory and persist to legacy prefs so a restart
        // (hopefully with a working keystore) can migrate it later and the app still functions.
        memorySecrets[key] = value
        prefs.edit().putString(key, value).apply()
    }

    companion object {
        private const val KEY_UPDATE_CHECK = "update_last_check"
        private const val KEY_URL = "base_url"
        private const val KEY_USER = "username"
        private const val KEY_PASS = "password"
        private const val KEY_TOKEN = "token"
        private const val KEY_APP_LOCK = "app_lock_enabled"
        private const val KEY_THEME = "theme"
        private const val KEY_DYNAMIC_COLOR = "dynamic_color"
        private const val KEY_ACCENT = "accent_choice"
        private const val KEY_RECONNECT_BOOT = "reconnect_on_boot"
        private const val KEY_LAST_SESSION = "last_session"
        private const val KEY_PINNED = "pinned_sessions"
        private const val KEY_LAST_TITLE = "last_title"
        private const val KEY_SEEN_AT = "seen_at"
        private const val KEY_PREDICT = "predict_replies"
        private const val KEY_EXTRA_HEADERS = "extra_headers"
        private const val KEY_DEVICE_CONTROL = "device_control_enabled"
        private const val KEY_STEALTH_CONTROL = "stealth_control_enabled"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_PHONE_SYNC_ENABLED = "phone_sync_enabled"
        private const val KEY_PHONE_SYNC_KEYRING = "phone_sync_keyring"
        private const val KEY_PHONE_SYNC_STATE = "phone_sync_state"
        private const val KEY_AA_CHOOSE_FIRST = "aa_choose_chat_first"
        private const val KEY_AA_STATUS_SOUNDS = "aa_status_sounds"
        private const val KEY_AA_LISTEN_ON_AUTO = "aa_listen_on_auto"
        private const val KEY_AA_VOICE_MODE = "aa_voice_mode"
        private const val KEY_AA_SHORTCUTS = "aa_shortcuts"

        /** Maximum number of Android Auto Talk shortcuts (matches iOS CarPlayPreferences.maximumShortcuts). */
        const val MAX_AA_SHORTCUTS = 8

        /** Tolerant parse of the stored shortcuts JSON: blank/malformed rows dropped, capped at 8. */
        fun parseAaShortcuts(json: String): List<AaShortcut> {
            if (json.isBlank()) return emptyList()
            return try {
                val arr = JSONArray(json)
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val title = o.optString("title", "").trim()
                    val prompt = o.optString("prompt", "").trim()
                    if (title.isEmpty() || prompt.isEmpty()) null else AaShortcut(title, prompt)
                }.take(MAX_AA_SHORTCUTS)
            } catch (_: Throwable) {
                emptyList()
            }
        }

        /** Encode shortcuts for storage: trim, drop blanks, cap at 8. */
        fun encodeAaShortcuts(list: List<AaShortcut>): String {
            val arr = JSONArray()
            list.map { AaShortcut(it.title.trim(), it.prompt.trim()) }
                .filter { it.title.isNotEmpty() && it.prompt.isNotEmpty() }
                .take(MAX_AA_SHORTCUTS)
                .forEach { sc ->
                    arr.put(JSONObject().put("title", sc.title).put("prompt", sc.prompt))
                }
            return arr.toString()
        }

        private const val SECURE_PREFS = "conduit_secure"
        private val SECRET_KEYS = listOf(KEY_PASS, KEY_TOKEN, KEY_EXTRA_HEADERS, KEY_PHONE_SYNC_KEYRING)
        private val HEADER_NAME = Regex("^[A-Za-z0-9!#$%&'*+.^_`|~-]+$")

        /**
         * Parse `Name: value` header lines (see [extraHeaders]). Blank lines, `#` comments, lines
         * without `:`, empty values and invalid header names are skipped so a typo can't crash
         * OkHttp's request builder.
         */
        fun parseExtraHeaders(text: String): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            for (raw in text.lineSequence()) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val idx = line.indexOf(':')
                if (idx <= 0) continue
                val name = line.substring(0, idx).trim()
                val value = line.substring(idx + 1).trim()
                if (value.isEmpty() || !HEADER_NAME.matches(name)) continue
                out[name] = value
            }
            return out
        }

        @Volatile private var cachedSecure: SharedPreferences? = null
        @Volatile private var secureInitTried = false
        @Volatile private var migrated = false
        private val migrationLock = Any()
        private val memorySecrets = ConcurrentHashMap<String, String>()

        /** Lazily create (once per process) the keystore-backed prefs; null if encryption fails. */
        @Synchronized
        private fun openSecure(context: Context): SharedPreferences? {
            if (secureInitTried) return cachedSecure
            cachedSecure = try {
                val masterKey = MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    context,
                    SECURE_PREFS,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
                )
            } catch (t: Throwable) {
                null
            }
            secureInitTried = true
            return cachedSecure
        }

        
    }

    /**
     * Move legacy plaintext password/token into EncryptedSharedPreferences, then drop them from
     * the plain prefs file. Only clears plaintext after the encrypted commit succeeds.
     */
    private fun migrateLegacySecrets() {
        if (migrated) return
        synchronized(migrationLock) {
            if (migrated) return
            val secure = securePrefs ?: return // keystore unavailable; keep legacy + memory fallback
            val legacyPass = runCatching { prefs.getString(KEY_PASS, null) }.getOrNull()
            val legacyToken = runCatching { prefs.getString(KEY_TOKEN, null) }.getOrNull()
            if (legacyPass == null && legacyToken == null) {
                migrated = true
                return
            }
            try {
                val editor = secure.edit()
                if (legacyPass != null && secure.getString(KEY_PASS, null) == null) {
                    editor.putString(KEY_PASS, legacyPass)
                }
                if (legacyToken != null && secure.getString(KEY_TOKEN, null) == null) {
                    editor.putString(KEY_TOKEN, legacyToken)
                }
                if (!editor.commit()) return // keep plaintext for next attempt
                val plain = prefs.edit()
                if (legacyPass != null) plain.remove(KEY_PASS)
                if (legacyToken != null) plain.remove(KEY_TOKEN)
                plain.apply()
                migrated = true
            } catch (t: Throwable) {
                // Leave plaintext intact; getSecret still reads it if needed.
            }
        }
    }
}
