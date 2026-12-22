package com.nimbus.messenger.data.crypto

/**
 * WhatsApp-style Sender Keys scaffolding for group chats (Phase 3).
 * Distribution: each member receives an encrypted sender-key message over their 1:1 session.
 */
object SenderKeyProtocol {

    data class SenderKeyState(
        val groupId: String,
        val senderId: String,
        val chainKeyB64: String,
        val iteration: Int
    )

    fun createSenderKey(groupId: String, senderId: String): SenderKeyState {
        val chain = CryptoPrimitives.randomBytes(32)
        return SenderKeyState(
            groupId = groupId,
            senderId = senderId,
            chainKeyB64 = CryptoPrimitives.b64(chain),
            iteration = 0
        )
    }

    fun encryptGroupMessage(state: SenderKeyState, plaintext: String): Pair<SenderKeyState, String> {
        val chain = CryptoPrimitives.fromB64(state.chainKeyB64)
        val mk = CryptoPrimitives.hkdf(chain, ByteArray(0), "NimbusSenderMsg".toByteArray(), 32)
        val next = CryptoPrimitives.hkdf(chain, ByteArray(0), "NimbusSenderChain".toByteArray(), 32)
        val ct = CryptoPrimitives.aesGcmEncrypt(mk, plaintext.toByteArray(Charsets.UTF_8))
        val updated = state.copy(
            chainKeyB64 = CryptoPrimitives.b64(next),
            iteration = state.iteration + 1
        )
        return updated to CryptoPrimitives.b64(ct)
    }

    fun decryptGroupMessage(state: SenderKeyState, ciphertextB64: String, iteration: Int): Pair<SenderKeyState, String> {
        var chain = CryptoPrimitives.fromB64(state.chainKeyB64)
        var it = state.iteration
        while (it < iteration) {
            chain = CryptoPrimitives.hkdf(chain, ByteArray(0), "NimbusSenderChain".toByteArray(), 32)
            it++
        }
        val mk = CryptoPrimitives.hkdf(chain, ByteArray(0), "NimbusSenderMsg".toByteArray(), 32)
        val next = CryptoPrimitives.hkdf(chain, ByteArray(0), "NimbusSenderChain".toByteArray(), 32)
        val plain = CryptoPrimitives.aesGcmDecrypt(mk, CryptoPrimitives.fromB64(ciphertextB64))
        val updated = state.copy(chainKeyB64 = CryptoPrimitives.b64(next), iteration = iteration + 1)
        return updated to plain.toString(Charsets.UTF_8)
    }
}
