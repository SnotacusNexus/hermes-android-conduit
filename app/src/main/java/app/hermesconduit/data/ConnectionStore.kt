package app.hermesconduit.data

import android.content.Context
import android.content.SharedPreferences

/**
 * Connection settings for dashboards the user has entered. Stored in plain SharedPreferences
 * for now; the token belongs in EncryptedSharedPreferences/Keystore before we ship.
 */
class ConnectionStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("conduit", Context.MODE_PRIVATE)

    var baseUrl: String
        get() = prefs.getString(KEY_URL, "") ?: ""
        set(v) = prefs.edit().putString(KEY_URL, v).apply()

    var token: String
        get() = prefs.getString(KEY_TOKEN, "") ?: ""
        set(v) = prefs.edit().putString(KEY_TOKEN, v).apply()

    companion object {
        private const val KEY_URL = "base_url"
        private const val KEY_TOKEN = "token"
    }
}
