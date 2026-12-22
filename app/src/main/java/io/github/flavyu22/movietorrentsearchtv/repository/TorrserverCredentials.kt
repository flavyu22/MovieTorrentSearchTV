package io.github.flavyu22.movietorrentsearchtv.repository

import android.content.Context
import androidx.core.content.edit
import okhttp3.Credentials

/**
 * User names and passwords of password-protected TorrServers.
 *
 * Each login is stored under the server address it was entered for, so it is never sent to
 * another server. The file is private to the app and excluded from backups. Only the header is
 * ever sent: the stream URL handed to external players does not contain the login.
 */
object TorrserverCredentials {
    data class Login(val username: String = "", val password: String = "") {
        val isBlank: Boolean get() = username.isBlank() && password.isEmpty()

        /** Value of the `Authorization` header, or null when no login is set. */
        fun authorization(): String? =
            if (isBlank) null else Credentials.basic(username.trim(), password, Charsets.UTF_8)
    }

    fun load(context: Context, address: String): Login {
        val key = TorrserverEndpoint.normalize(address) ?: return Login()
        val stored = preferences(context)
        return Login(
            username = stored.getString("$key|user", "").orEmpty(),
            password = stored.getString("$key|password", "").orEmpty(),
        )
    }

    /** A blank [login] forgets the stored one. */
    fun save(context: Context, address: String, login: Login) {
        val key = TorrserverEndpoint.normalize(address) ?: return
        preferences(context).edit {
            if (login.isBlank) {
                remove("$key|user")
                remove("$key|password")
            } else {
                putString("$key|user", login.username.trim())
                putString("$key|password", login.password)
            }
        }
    }

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences("torrserver_auth", Context.MODE_PRIVATE)
}
