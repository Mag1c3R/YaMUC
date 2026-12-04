package io.github.mag1c3r.ymuc.client.data

import android.content.Context
import android.webkit.CookieManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The Yandex ID session of the client. The user signs in on Yandex's own page (oauth.yandex.ru)
 * inside the app; the app only keeps the access token Yandex hands back, never the password.
 */
class Auth(context: Context) {
    private val prefs = context.getSharedPreferences("auth", Context.MODE_PRIVATE)
    private val _account = MutableStateFlow(load())
    val account: StateFlow<Account?> = _account

    val token: String? get() = prefs.getString("token", null)

    private fun load(): Account? {
        val uid = prefs.getString("uid", null) ?: return null
        return Account(uid, prefs.getString("login", "") ?: "", prefs.getString("name", "") ?: "", prefs.getBoolean("plus", false))
    }

    fun saveToken(token: String) { prefs.edit().putString("token", token).apply() }

    fun saveAccount(a: Account) {
        prefs.edit().putString("uid", a.uid).putString("login", a.login).putString("name", a.name).putBoolean("plus", a.hasPlus).apply()
        _account.value = a
    }

    fun signOut() {
        prefs.edit().clear().apply()
        _account.value = null
        // The next sign-in starts clean on Yandex's page too.
        CookieManager.getInstance().removeAllCookies(null)
    }

    companion object {
        /** Yandex ID implicit flow for Yandex Music; Yandex redirects back with #access_token=… */
        const val LOGIN_URL = "https://oauth.yandex.ru/authorize?response_type=token&client_id=23cabbbdc6cd418abb4b39c32c41195d"

        fun tokenFrom(url: String): String? =
            Regex("[#&?]access_token=([^&]+)").find(url)?.groupValues?.get(1)?.takeIf { it.length in 10..400 }
    }
}
