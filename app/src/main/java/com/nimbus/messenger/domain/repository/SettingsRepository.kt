package com.nimbus.messenger.domain.repository

import com.nimbus.messenger.domain.model.AppSettings
import com.nimbus.messenger.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setEnterToSend(enabled: Boolean)
    suspend fun setKeepConnected(enabled: Boolean)
    suspend fun setMessageNotificationsEnabled(enabled: Boolean)
}
