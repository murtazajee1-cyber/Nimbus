package com.nimbus.messenger.data.crypto

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.nimbus.messenger.core.util.NimbusCryptoLog
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.random.Random

@Serializable
data class LocalIdentityBundle(
    val registrationId: Int,
    val deviceId: Int = 1,
    val identityPublicB64: String,
    val identityPrivateB64: String,
    val signedPrekeyId: Int,
    val signedPrekeyPublicB64: String,
    val signedPrekeyPrivateB64: String,
    val signedPrekeySigB64: String
)

@Serializable
data class OneTimePrekeyLocal(
    val keyId: Int,
    val publicB64: String,
    val privateB64: String
)

class KeyManager(context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private val prefs = EncryptedSharedPreferences.create(
        context,
        "nimbus_e2e_keys",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun hasIdentity(): Boolean = prefs.contains(KEY_IDENTITY)

    fun getOrCreateIdentity(): LocalIdentityBundle {
        prefs.getString(KEY_IDENTITY, null)?.let {
            return json.decodeFromString(it)
        }
        NimbusCryptoLog.step("Generating X25519 identity + signed prekey")
        val identity = CryptoPrimitives.generateX25519KeyPair()
        val signed = CryptoPrimitives.generateX25519KeyPair()
        val registrationId = Random.nextInt(1, 16380)
        val sig = CryptoPrimitives.hmacSha256(identity.privateKey, signed.publicKey)
        val bundle = LocalIdentityBundle(
            registrationId = registrationId,
            identityPublicB64 = CryptoPrimitives.publicKeyToBase64(identity.publicKey),
            identityPrivateB64 = CryptoPrimitives.privateKeyToBase64(identity.privateKey),
            signedPrekeyId = 1,
            signedPrekeyPublicB64 = CryptoPrimitives.publicKeyToBase64(signed.publicKey),
            signedPrekeyPrivateB64 = CryptoPrimitives.privateKeyToBase64(signed.privateKey),
            signedPrekeySigB64 = CryptoPrimitives.b64(sig)
        )
        prefs.edit().putString(KEY_IDENTITY, json.encodeToString(bundle)).apply()
        NimbusCryptoLog.ok("Identity created registrationId=$registrationId")
        return bundle
    }

    fun identityPrivate(): ByteArray =
        CryptoPrimitives.privateKeyFromBase64(getOrCreateIdentity().identityPrivateB64)

    fun identityPublic(): ByteArray =
        CryptoPrimitives.publicKeyFromBase64(getOrCreateIdentity().identityPublicB64)

    fun signedPrekeyPrivate(): ByteArray =
        CryptoPrimitives.privateKeyFromBase64(getOrCreateIdentity().signedPrekeyPrivateB64)

    fun signedPrekeyPublic(): ByteArray =
        CryptoPrimitives.publicKeyFromBase64(getOrCreateIdentity().signedPrekeyPublicB64)

    fun generateOneTimePrekeys(count: Int = 20): List<OneTimePrekeyLocal> {
        val existing = loadOneTimePrekeys().toMutableList()
        var nextId = (existing.maxOfOrNull { it.keyId } ?: 0) + 1
        val fresh = mutableListOf<OneTimePrekeyLocal>()
        repeat(count) {
            val kp = CryptoPrimitives.generateX25519KeyPair()
            fresh += OneTimePrekeyLocal(
                keyId = nextId++,
                publicB64 = CryptoPrimitives.publicKeyToBase64(kp.publicKey),
                privateB64 = CryptoPrimitives.privateKeyToBase64(kp.privateKey)
            )
        }
        existing += fresh
        prefs.edit().putString(KEY_OTPK, json.encodeToString(existing)).apply()
        NimbusCryptoLog.ok("Generated ${fresh.size} one-time prekeys")
        return fresh
    }

    /** Top up only when the local unused pool is low (avoids spam on every send). */
    fun ensureOneTimePrekeyPool(minUnused: Int = 10, batchSize: Int = 20): List<OneTimePrekeyLocal> {
        val unused = loadOneTimePrekeys().size
        if (unused >= minUnused) return emptyList()
        return generateOneTimePrekeys(batchSize)
    }

    fun loadOneTimePrekeys(): List<OneTimePrekeyLocal> {
        val raw = prefs.getString(KEY_OTPK, null) ?: return emptyList()
        return json.decodeFromString(raw)
    }

    fun peekOneTimePrekey(keyId: Int): OneTimePrekeyLocal? =
        loadOneTimePrekeys().firstOrNull { it.keyId == keyId }

    fun consumeOneTimePrekey(keyId: Int): OneTimePrekeyLocal? {
        val list = loadOneTimePrekeys().toMutableList()
        val idx = list.indexOfFirst { it.keyId == keyId }
        if (idx < 0) return null
        val key = list.removeAt(idx)
        prefs.edit().putString(KEY_OTPK, json.encodeToString(list)).apply()
        return key
    }

    fun clear() {
        prefs.edit().clear().apply()
        NimbusCryptoLog.info("Local crypto keys cleared")
    }

    /** Restore keys from a cloud backup (new device / reinstall). */
    fun importKeys(identity: LocalIdentityBundle, oneTimePrekeys: List<OneTimePrekeyLocal>) {
        prefs.edit()
            .putString(KEY_IDENTITY, json.encodeToString(identity))
            .putString(KEY_OTPK, json.encodeToString(oneTimePrekeys))
            .apply()
        NimbusCryptoLog.ok("Identity + ${oneTimePrekeys.size} OTPK(s) imported from backup")
    }

    private companion object {
        const val KEY_IDENTITY = "identity_bundle"
        const val KEY_OTPK = "one_time_prekeys"
    }
}
