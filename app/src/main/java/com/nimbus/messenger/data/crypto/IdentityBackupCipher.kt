package com.nimbus.messenger.data.crypto

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Backs up identity + OTPK private keys to Supabase, encrypted with a key derived from
 * the account password so a new device can decrypt old messages after sign-in.
 */
object IdentityBackupCipher {

    @Serializable
    data class Payload(
        val identity: LocalIdentityBundle,
        val oneTimePrekeys: List<OneTimePrekeyLocal> = emptyList()
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encrypt(payload: Payload, password: String, userId: String): Pair<String, String> {
        val salt = CryptoPrimitives.randomBytes(16)
        val key = deriveKey(password, userId, salt)
        val plain = json.encodeToString(Payload.serializer(), payload).toByteArray(Charsets.UTF_8)
        val blob = CryptoPrimitives.b64(CryptoPrimitives.aesGcmEncrypt(key, plain))
        return CryptoPrimitives.b64(salt) to blob
    }

    fun decrypt(saltB64: String, ciphertextB64: String, password: String, userId: String): Payload? =
        runCatching {
            val salt = CryptoPrimitives.fromB64(saltB64)
            val key = deriveKey(password, userId, salt)
            val plain = CryptoPrimitives.aesGcmDecrypt(key, CryptoPrimitives.fromB64(ciphertextB64))
            json.decodeFromString(Payload.serializer(), plain.toString(Charsets.UTF_8))
        }.getOrNull()

    private fun deriveKey(password: String, userId: String, salt: ByteArray): ByteArray =
        CryptoPrimitives.hkdf(
            ikm = password.toByteArray(Charsets.UTF_8),
            salt = salt + userId.toByteArray(Charsets.UTF_8),
            info = "NimbusIdentityBackup-v1".toByteArray(),
            length = 32
        )
}
