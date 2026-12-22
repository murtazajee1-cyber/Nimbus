package com.nimbus.messenger.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nimbus.messenger.domain.model.AppSettings
import com.nimbus.messenger.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "nimbus_prefs")

/**
 * Snapshot of everything persisted in DataStore. Kept as a plain data class so the
 * rest of the app never touches [Preferences] keys directly.
 */
data class UserPreferences(
    val currentUserId: String?,
    val displayName: String,
    val email: String,
    val phoneNumber: String,
    val avatarUrl: String?,
    val themeMode: ThemeMode,
    val enterToSend: Boolean,
    val keepConnected: Boolean,
    val messageNotificationsEnabled: Boolean = true,
    val awaitingCryptoPassword: Boolean = false,
    /** When this device signed in, or 0 for sessions that started before this was recorded. */
    val signedInAt: Long = 0L
) {
    val isLoggedIn: Boolean get() = !currentUserId.isNullOrBlank()
}

class UserPreferencesDataSource(private val context: Context) {

    private object Keys {
        val USER_ID = stringPreferencesKey("user_id")
        val DISPLAY_NAME = stringPreferencesKey("display_name")
        val EMAIL = stringPreferencesKey("email")
        val PHONE = stringPreferencesKey("phone")
        val AVATAR = stringPreferencesKey("avatar")
        val THEME = stringPreferencesKey("theme_mode")
        val ENTER_TO_SEND = booleanPreferencesKey("enter_to_send")
        val KEEP_CONNECTED = booleanPreferencesKey("keep_connected")
        val MESSAGE_NOTIFICATIONS = booleanPreferencesKey("message_notifications")
        val AWAITING_CRYPTO_PASSWORD = booleanPreferencesKey("awaiting_crypto_password")
        val SIGNED_IN_AT = longPreferencesKey("signed_in_at")
    }

    val preferences: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        UserPreferences(
            currentUserId = prefs[Keys.USER_ID],
            displayName = prefs[Keys.DISPLAY_NAME].orEmpty(),
            email = prefs[Keys.EMAIL].orEmpty().ifBlank { prefs[Keys.PHONE].orEmpty() },
            phoneNumber = prefs[Keys.PHONE].orEmpty(),
            avatarUrl = prefs[Keys.AVATAR],
            themeMode = prefs[Keys.THEME]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM,
            enterToSend = prefs[Keys.ENTER_TO_SEND] ?: true,
            keepConnected = prefs[Keys.KEEP_CONNECTED] ?: false,
            messageNotificationsEnabled = prefs[Keys.MESSAGE_NOTIFICATIONS] ?: true,
            awaitingCryptoPassword = prefs[Keys.AWAITING_CRYPTO_PASSWORD] ?: false,
            signedInAt = prefs[Keys.SIGNED_IN_AT] ?: 0L
        )
    }

    val appSettings: Flow<AppSettings> = preferences.map {
        AppSettings(
            themeMode = it.themeMode,
            enterToSend = it.enterToSend,
            keepConnected = it.keepConnected,
            messageNotificationsEnabled = it.messageNotificationsEnabled
        )
    }

    suspend fun setCurrentUser(id: String, name: String, email: String, avatar: String?) {
        context.dataStore.edit { prefs ->
            // Profile updates also call this, so only a different user counts as a sign-in.
            if (prefs[Keys.USER_ID] != id) prefs[Keys.SIGNED_IN_AT] = System.currentTimeMillis()
            prefs[Keys.USER_ID] = id
            prefs[Keys.DISPLAY_NAME] = name
            prefs[Keys.EMAIL] = email
            prefs[Keys.PHONE] = email
            if (avatar != null) prefs[Keys.AVATAR] = avatar else prefs.remove(Keys.AVATAR)
        }
    }

    suspend fun updateProfile(name: String) {
        context.dataStore.edit { prefs -> prefs[Keys.DISPLAY_NAME] = name }
    }

    suspend fun clearUser() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.USER_ID)
            prefs.remove(Keys.DISPLAY_NAME)
            prefs.remove(Keys.EMAIL)
            prefs.remove(Keys.PHONE)
            prefs.remove(Keys.AVATAR)
            prefs.remove(Keys.SIGNED_IN_AT)
            prefs.remove(Keys.AWAITING_CRYPTO_PASSWORD)
        }
    }

    suspend fun setAwaitingCryptoPassword(awaiting: Boolean) {
        context.dataStore.edit { prefs ->
            if (awaiting) prefs[Keys.AWAITING_CRYPTO_PASSWORD] = true
            else prefs.remove(Keys.AWAITING_CRYPTO_PASSWORD)
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME] = mode.name }
    }

    suspend fun setEnterToSend(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ENTER_TO_SEND] = enabled }
    }

    suspend fun setKeepConnected(enabled: Boolean) {
        context.dataStore.edit { it[Keys.KEEP_CONNECTED] = enabled }
    }

    suspend fun setMessageNotificationsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.MESSAGE_NOTIFICATIONS] = enabled }
    }
}
