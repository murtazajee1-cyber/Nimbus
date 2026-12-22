package com.nimbus.messenger.domain.repository

import com.nimbus.messenger.domain.model.LinkedDevice
import kotlinx.coroutines.flow.Flow

/**
 * Background message delivery without Firebase:
 * starts/stops [com.nimbus.messenger.data.service.RealtimeListenerService].
 */
interface PushRepository {
    /** Start or stop the locked-screen Realtime listener from current prefs + login. */
    suspend fun syncBackgroundListener()

    suspend fun onSignedOut()

    fun observeLinkedDevices(): Flow<List<LinkedDevice>>
}
