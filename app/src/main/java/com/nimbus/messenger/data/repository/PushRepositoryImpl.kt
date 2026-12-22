package com.nimbus.messenger.data.repository

import android.content.Context
import android.os.Build
import com.nimbus.messenger.core.util.NimbusCloudLog
import com.nimbus.messenger.data.preferences.UserPreferencesDataSource
import com.nimbus.messenger.data.service.RealtimeListenerService
import com.nimbus.messenger.domain.model.LinkedDevice
import com.nimbus.messenger.domain.repository.PushRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class PushRepositoryImpl(
    private val appContext: Context,
    private val prefs: UserPreferencesDataSource
) : PushRepository {

    override suspend fun syncBackgroundListener() {
        val snap = prefs.preferences.first()
        val wantListener = snap.isLoggedIn &&
            (snap.messageNotificationsEnabled || snap.keepConnected)
        if (wantListener) {
            NimbusCloudLog.step("Background listener ON (Realtime foreground service)")
            RealtimeListenerService.start(appContext)
        } else {
            NimbusCloudLog.info("Background listener OFF")
            RealtimeListenerService.stop(appContext)
        }
    }

    override suspend fun onSignedOut() {
        RealtimeListenerService.stop(appContext)
    }

    override fun observeLinkedDevices(): Flow<List<LinkedDevice>> =
        prefs.preferences.map { snap ->
            if (!snap.isLoggedIn) emptyList()
            else {
                val label = listOf(
                    Build.MANUFACTURER.replaceFirstChar { it.uppercase() },
                    Build.MODEL
                ).joinToString(" ").ifBlank { "This phone" }
                val mode = when {
                    snap.messageNotificationsEnabled || snap.keepConnected ->
                        "Background listener (Realtime)"
                    else -> "Foreground only"
                }
                listOf(
                    LinkedDevice(
                        id = "local",
                        platform = "android",
                        deviceLabel = "$label · $mode",
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
}
