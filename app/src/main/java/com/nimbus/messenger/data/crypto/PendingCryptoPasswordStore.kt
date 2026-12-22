package com.nimbus.messenger.data.crypto

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Stashes the account password briefly so email-confirm deep links can restore E2E keys.
 * Cleared after successful crypto setup or sign-out.
 */
class PendingCryptoPasswordStore(context: Context) {

    private val prefs = EncryptedSharedPreferences.create(
        context,
        "nimbus_pending_crypto",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun store(email: String, password: String) {
        prefs.edit()
            .putString(keyFor(email), password)
            .apply()
    }

    fun consume(email: String): String? {
        val key = keyFor(email)
        val password = prefs.getString(key, null)?.takeIf { it.isNotBlank() } ?: return null
        prefs.edit().remove(key).apply()
        return password
    }

    fun clear(email: String? = null) {
        val editor = prefs.edit()
        if (email.isNullOrBlank()) {
            prefs.all.keys.forEach { editor.remove(it) }
        } else {
            editor.remove(keyFor(email))
        }
        editor.apply()
    }

    private fun keyFor(email: String): String = "pwd_${email.trim().lowercase()}"
}
