package com.nimbus.messenger.data.crypto

import com.nimbus.messenger.core.util.NimbusCryptoLog
import com.nimbus.messenger.core.util.Ids

/**
 * Encrypts media blobs with a random AES key; wraps that key for the peer via SignalCipher session.
 * Uploaded bytes go to Supabase Storage; chat message carries storage path + media_key_ciphertext.
 */
class MediaCipher(private val signalCipher: SignalCipher) {

    data class EncryptedMedia(
        val encryptedBytes: ByteArray,
        val mediaKeyPlainB64: String,
        val storageObjectName: String
    )

    fun encryptBytes(raw: ByteArray, chatId: String): EncryptedMedia {
        val key = CryptoPrimitives.randomBytes(32)
        val encrypted = CryptoPrimitives.aesGcmEncrypt(key, raw)
        val name = "$chatId/${Ids.random()}.bin"
        NimbusCryptoLog.ok("Media encrypted size=${raw.size} → ${encrypted.size} object=$name")
        return EncryptedMedia(
            encryptedBytes = encrypted,
            mediaKeyPlainB64 = CryptoPrimitives.b64(key),
            storageObjectName = name
        )
    }

    fun decryptBytes(encrypted: ByteArray, mediaKeyB64: String): ByteArray {
        val key = CryptoPrimitives.fromB64(mediaKeyB64)
        return CryptoPrimitives.aesGcmDecrypt(key, encrypted)
    }

    suspend fun wrapMediaKeyForPeer(peerUserId: String, mediaKeyB64: String, bundle: RemotePrekeyBundle?): String {
        val envelope = signalCipher.encryptForPeer(peerUserId, mediaKeyB64, bundle)
        return kotlinx.serialization.json.Json.encodeToString(MessageEnvelope.serializer(), envelope)
    }

    suspend fun unwrapMediaKeyFromPeer(
        peerUserId: String,
        wrappedJson: String,
        localUserId: String
    ): String {
        val envelope = kotlinx.serialization.json.Json.decodeFromString(MessageEnvelope.serializer(), wrappedJson)
        return signalCipher.decryptFromPeer(peerUserId, envelope, localUserId)
    }
}
