package com.nimbus.messenger.data.repository

import com.nimbus.messenger.data.preferences.UserPreferencesDataSource
import com.nimbus.messenger.domain.model.AppSettings
import com.nimbus.messenger.domain.model.ThemeMode
import com.nimbus.messenger.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow

class SettingsRepositoryImpl(
    private val prefs: UserPreferencesDataSource
) : SettingsRepository {

    override val settings: Flow<AppSettings> = prefs.appSettings

    override suspend fun setThemeMode(mode: ThemeMode) = prefs.setThemeMode(mode)

    override suspend fun setEnterToSend(enabled: Boolean) = prefs.setEnterToSend(enabled)

    override suspend fun setKeepConnected(enabled: Boolean) = prefs.setKeepConnected(enabled)

    override suspend fun setMessageNotificationsEnabled(enabled: Boolean) =
        prefs.setMessageNotificationsEnabled(enabled)
}
