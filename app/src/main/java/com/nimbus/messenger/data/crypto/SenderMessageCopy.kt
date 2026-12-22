package com.nimbus.messenger.data.crypto

import com.nimbus.messenger.data.local.entity.MessageEntity

/**
 * Seals plaintext with a key derived from the account identity private key.
 * Any device that restores the same identity backup can open these copies —
 * used for `sender_copy` (own outbound) and `owner_copy` (history after decrypt).
 */
object IdentitySealedCopy {

    fun plainForSeal(message: MessageEntity): String =
        message.senderCopyPlain?.takeIf { it.isNotBlank() } ?: message.text

    fun seal(plaintext: String, keyManager: KeyManager): String {
        val key = copyKey(keyManager)
        return CryptoPrimitives.b64(
            CryptoPrimitives.aesGcmEncrypt(key, plaintext.toByteArray(Charsets.UTF_8))
        )
    }

    fun open(sealedB64: String?, keyManager: KeyManager): String? {
        if (sealedB64.isNullOrBlank()) return null
        return runCatching {
            val key = copyKey(keyManager)
            val plain = CryptoPrimitives.aesGcmDecrypt(key, CryptoPrimitives.fromB64(sealedB64))
            plain.toString(Charsets.UTF_8)
        }.getOrNull()
    }

    private fun copyKey(keyManager: KeyManager): ByteArray =
        CryptoPrimitives.hkdf(
            ikm = keyManager.identityPrivate(),
            salt = ByteArray(0),
            info = "NimbusSenderCopy-v1".toByteArray(),
            length = 32
        )
}

/** @deprecated Use [IdentitySealedCopy] — kept as alias for existing call sites. */
typealias SenderMessageCopy = IdentitySealedCopy
