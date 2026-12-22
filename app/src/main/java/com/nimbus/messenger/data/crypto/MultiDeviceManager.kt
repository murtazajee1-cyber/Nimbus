package com.nimbus.messenger.data.crypto

import com.nimbus.messenger.core.util.NimbusCryptoLog
import com.nimbus.messenger.data.remote.supabase.SupabaseMessengerDataSource

/**
 * Multi-device linking scaffold (Phase 3). Primary device publishes device_id=1;
 * secondary devices register additional device rows with their own identity keys.
 */
class MultiDeviceManager(
    private val keyManager: KeyManager,
    private val cloud: SupabaseMessengerDataSource
) {
    suspend fun registerPrimaryDevice(userId: String) {
        val identity = keyManager.getOrCreateIdentity()
        val otpk = keyManager.loadOneTimePrekeys().ifEmpty { keyManager.generateOneTimePrekeys(20) }
        cloud.publishKeys(userId, identity, otpk)
        NimbusCryptoLog.ok("Primary device registered deviceId=${identity.deviceId}")
    }

    fun describeLinkingFlow(): String =
        "Secondary device: generate new device identity → QR from primary → " +
            "primary encrypts session seed to secondary → both publish to devices table."
}
