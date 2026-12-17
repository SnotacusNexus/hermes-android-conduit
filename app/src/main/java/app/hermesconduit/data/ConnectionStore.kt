package app.hermesconduit.data

import android.content.Context
import android.content.SharedPreferences

/**
 * Connection settings for dashboards the user has entered. Stored in plain SharedPreferences
 * for now; the password/token belong in EncryptedSharedPreferences/Keystore before we ship.
 */
class ConnectionStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("conduit", Context.MODE_PRIVATE)

    var baseUrl: String
        get() = prefs.getString(KEY_URL, "") ?: ""
        set(v) = prefs.edit().putString(KEY_URL, v).apply()

    var username: String
        get() = prefs.getString(KEY_USER, "") ?: ""
        set(v) = prefs.edit().putString(KEY_USER, v).apply()

    var password: String
        get() = prefs.getString(KEY_PASS, "") ?: ""
        set(v) = prefs.edit().putString(KEY_PASS, v).apply()

    var token: String
        get() = prefs.getString(KEY_TOKEN, "") ?: ""
        set(v) = prefs.edit().putString(KEY_TOKEN, v).apply()

    /** "system" | "light" | "dark" */
    var theme: String
        get() = prefs.getString(KEY_THEME, "system") ?: "system"
        set(v) = prefs.edit().putString(KEY_THEME, v).apply()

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

    companion object {
        private const val KEY_URL = "base_url"
        private const val KEY_USER = "username"
        private const val KEY_PASS = "password"
        private const val KEY_TOKEN = "token"
        private const val KEY_THEME = "theme"
        private const val KEY_LAST_SESSION = "last_session"
        private const val KEY_PINNED = "pinned_sessions"
        private const val KEY_LAST_TITLE = "last_title"
    }
}
