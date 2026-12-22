package com.nimbus.messenger.data.crypto

import com.nimbus.messenger.core.util.NimbusCryptoLog
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class MessageEnvelope(
    val messageType: String,
    val ciphertextB64: String,
    val ratchetHeaderB64: String,
    val senderIdentityPubB64: String,
    val senderSignedPrekeyPubB64: String? = null,
    val ephemeralPubB64: String? = null,
    val usedOtpkId: Int? = null,
    val signedPrekeyId: Int? = null
)

@Serializable
data class RatchetHeader(
    val sendCounter: Int,
    val prevCounter: Int = 0
)

@Serializable
data class RemotePrekeyBundle(
    val userId: String,
    val identityKeyPub: String,
    val signedPrekeyPub: String,
    val signedPrekeySig: String,
    val signedPrekeyId: Int,
    val registrationId: Int,
    val oneTimePrekeyId: Int? = null,
    val oneTimePrekeyPub: String? = null
)

class SignalCipher(
    private val keyManager: KeyManager,
    private val sessionDao: CryptoSessionDao
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun hasSession(peerUserId: String): Boolean = sessionDao.get(peerUserId) != null

    suspend fun encryptForPeer(
        peerUserId: String,
        plaintext: String,
        bundle: RemotePrekeyBundle?
    ): MessageEnvelope {
        var session = sessionDao.get(peerUserId)

        if (session != null && bundle != null &&
            session.remoteIdentityPubB64 != bundle.identityKeyPub
        ) {
            NimbusCryptoLog.step(
                "Peer identity changed — reset session and re-handshake peer=$peerUserId"
            )
            sessionDao.delete(peerUserId)
            session = null
        }

        if (session == null) {
            require(bundle != null) { "No session and no prekey bundle for peer=$peerUserId" }
            NimbusCryptoLog.step("X3DH session setup → peer=$peerUserId")
            session = establishOutboundSession(peerUserId, bundle)
        }

        val firstMessage = session.sendCounter == 0
        val chainKey = CryptoPrimitives.fromB64(session.sendChainKeyB64)
        val messageKey = CryptoPrimitives.hkdf(chainKey, ByteArray(0), "NimbusMessageKey".toByteArray(), 32)
        val nextChain = CryptoPrimitives.hkdf(chainKey, ByteArray(0), "NimbusChainKey".toByteArray(), 32)
        val header = RatchetHeader(sendCounter = session.sendCounter)
        val headerBytes = json.encodeToString(header).toByteArray()
        val ct = CryptoPrimitives.aesGcmEncrypt(
            messageKey,
            plaintext.toByteArray(Charsets.UTF_8),
            headerBytes
        )
        sessionDao.upsert(
            session.copy(
                sendChainKeyB64 = CryptoPrimitives.b64(nextChain),
                sendCounter = session.sendCounter + 1
            )
        )

        val type = if (firstMessage) "PREKEY" else "WHISPER"
        NimbusCryptoLog.ok("Encrypted for peer=$peerUserId counter=${header.sendCounter} type=$type")
        val identity = keyManager.getOrCreateIdentity()
        return MessageEnvelope(
            messageType = type,
            ciphertextB64 = CryptoPrimitives.b64(ct),
            ratchetHeaderB64 = CryptoPrimitives.b64(headerBytes),
            senderIdentityPubB64 = identity.identityPublicB64,
            senderSignedPrekeyPubB64 = if (firstMessage) identity.signedPrekeyPublicB64 else null,
            usedOtpkId = if (firstMessage) bundle?.oneTimePrekeyId else null,
            signedPrekeyId = if (firstMessage) bundle?.signedPrekeyId else null
        )
    }

    /**
     * Decrypt inbound. For simultaneous PREKEY (both send first), the user with the
     * lexicographically smaller id is the session initiator — the other side yields.
     */
    suspend fun decryptFromPeer(
        peerUserId: String,
        envelope: MessageEnvelope,
        localUserId: String
    ): String {
        resetSessionIfStale(peerUserId, envelope)
        if (envelope.messageType == "PREKEY") {
            return decryptPrekey(peerUserId, envelope, localUserId)
        }
        val session = sessionDao.get(peerUserId)
        if (session == null) {
            val header = parseHeader(envelope)
            if (header.sendCounter == 0 || !envelope.senderSignedPrekeyPubB64.isNullOrBlank()) {
                NimbusCryptoLog.step(
                    "WHISPER without session counter=${header.sendCounter} → try PREKEY peer=$peerUserId"
                )
                return decryptPrekey(
                    peerUserId,
                    envelope.copy(messageType = "PREKEY"),
                    localUserId
                )
            }
            error("No crypto session for peer=$peerUserId — open chat to sync older messages first")
        }
        if (session.remoteIdentityPubB64 != envelope.senderIdentityPubB64) {
            NimbusCryptoLog.step("WHISPER after sender identity change → PREKEY peer=$peerUserId")
            sessionDao.delete(peerUserId)
            return decryptPrekey(
                peerUserId,
                envelope.copy(messageType = "PREKEY"),
                localUserId
            )
        }
        return decryptWithSession(peerUserId, session, envelope)
    }

    /**
     * Peer switched devices / re-signed-in: new PREKEY with counter 0 must not reuse an old session.
     */
    private suspend fun resetSessionIfStale(peerUserId: String, envelope: MessageEnvelope) {
        val existing = sessionDao.get(peerUserId) ?: return
        val header = parseHeader(envelope)
        val identityChanged = existing.remoteIdentityPubB64 != envelope.senderIdentityPubB64
        val peerFreshHandshake =
            envelope.messageType == "PREKEY" && header.sendCounter == 0 &&
                (existing.recvCounter > 0 || existing.sendCounter > 0)
        if (identityChanged || peerFreshHandshake) {
            NimbusCryptoLog.step(
                "Reset stale session peer=$peerUserId identityChanged=$identityChanged " +
                    "peerFreshHandshake=$peerFreshHandshake"
            )
            sessionDao.delete(peerUserId)
        }
    }

    private fun parseHeader(envelope: MessageEnvelope): RatchetHeader {
        val headerBytes = CryptoPrimitives.fromB64(envelope.ratchetHeaderB64)
        return json.decodeFromString(String(headerBytes))
    }

    private suspend fun decryptPrekey(
        peerUserId: String,
        envelope: MessageEnvelope,
        @Suppress("UNUSED_PARAMETER") localUserId: String
    ): String {
        resetSessionIfStale(peerUserId, envelope)
        val existing = sessionDao.get(peerUserId)

        if (existing != null) {
            if (existing.sendCounter == 0 && existing.recvCounter == 0) {
                sessionDao.delete(peerUserId)
            } else if (existing.sendCounter > 0 && existing.recvCounter == 0) {
                // Outbound-only session — PREKEY from peer needs crossed-handshake, not WHISPER decrypt.
                NimbusCryptoLog.step(
                    "Crossed PREKEY (outbound only) sendCounter=${existing.sendCounter} peer=$peerUserId"
                )
                val session = establishInboundSession(peerUserId, envelope, preserveSend = existing)
                return try {
                    val plain = decryptWithSession(peerUserId, session, envelope)
                    envelope.usedOtpkId?.let { keyManager.consumeOneTimePrekey(it) }
                    plain
                } catch (t: Throwable) {
                    sessionDao.delete(peerUserId)
                    throw t
                }
            } else {
                runCatching {
                    return decryptWithSession(peerUserId, existing, envelope)
                }
                NimbusCryptoLog.step(
                    "Crossed PREKEY → merge inbound recv (sendCounter=${existing.sendCounter}) peer=$peerUserId"
                )
                val session = establishInboundSession(peerUserId, envelope, preserveSend = existing)
                return try {
                    val plain = decryptWithSession(peerUserId, session, envelope)
                    envelope.usedOtpkId?.let { keyManager.consumeOneTimePrekey(it) }
                    plain
                } catch (t: Throwable) {
                    sessionDao.delete(peerUserId)
                    throw t
                }
            }
        }

        NimbusCryptoLog.step("Inbound PREKEY → establish session peer=$peerUserId")
        val session = establishInboundSession(peerUserId, envelope, preserveSend = null)
        return try {
            val plain = decryptWithSession(peerUserId, session, envelope)
            envelope.usedOtpkId?.let { keyManager.consumeOneTimePrekey(it) }
            plain
        } catch (t: Throwable) {
            sessionDao.delete(peerUserId)
            throw t
        }
    }

    suspend fun clearSession(peerUserId: String) {
        sessionDao.delete(peerUserId)
    }

    suspend fun retryKeepingSession(peerUserId: String, retry: suspend () -> Boolean): Boolean =
        sessionDao.retryKeepingSession(peerUserId, retry)

    suspend fun clearAllSessions() {
        sessionDao.clearAll()
    }

    private suspend fun decryptWithSession(
        peerUserId: String,
        session: CryptoSessionEntity,
        envelope: MessageEnvelope
    ): String {
        val headerBytes = CryptoPrimitives.fromB64(envelope.ratchetHeaderB64)
        val header = json.decodeFromString<RatchetHeader>(String(headerBytes))
        var chainKey = CryptoPrimitives.fromB64(session.recvChainKeyB64)
        var counter = session.recvCounter
        while (counter < header.sendCounter) {
            chainKey = CryptoPrimitives.hkdf(chainKey, ByteArray(0), "NimbusChainKey".toByteArray(), 32)
            counter++
        }
        val messageKey = CryptoPrimitives.hkdf(chainKey, ByteArray(0), "NimbusMessageKey".toByteArray(), 32)
        val nextChain = CryptoPrimitives.hkdf(chainKey, ByteArray(0), "NimbusChainKey".toByteArray(), 32)
        val plain = CryptoPrimitives.aesGcmDecrypt(
            messageKey,
            CryptoPrimitives.fromB64(envelope.ciphertextB64),
            headerBytes
        )
        sessionDao.upsert(
            session.copy(
                recvChainKeyB64 = CryptoPrimitives.b64(nextChain),
                recvCounter = header.sendCounter + 1,
                remoteIdentityPubB64 = envelope.senderIdentityPubB64
            )
        )
        NimbusCryptoLog.ok("Decrypted from peer=$peerUserId counter=${header.sendCounter}")
        return plain.toString(Charsets.UTF_8)
    }

    suspend fun safetyNumber(peerUserId: String): String? {
        val session = sessionDao.get(peerUserId) ?: return null
        val local = keyManager.getOrCreateIdentity().identityPublicB64
        return CryptoPrimitives.safetyNumber(local, session.remoteIdentityPubB64)
    }

    suspend fun setPeerVerified(peerUserId: String, verified: Boolean) {
        sessionDao.setVerified(peerUserId, verified)
    }

    private suspend fun establishOutboundSession(
        peerUserId: String,
        bundle: RemotePrekeyBundle
    ): CryptoSessionEntity {
        val localIdPriv = keyManager.identityPrivate()
        val localSpkPriv = keyManager.signedPrekeyPrivate()
        val remoteId = CryptoPrimitives.publicKeyFromBase64(bundle.identityKeyPub)
        val remoteSpk = CryptoPrimitives.publicKeyFromBase64(bundle.signedPrekeyPub)
        val dh1 = CryptoPrimitives.ecdh(localIdPriv, remoteSpk)
        val dh2 = CryptoPrimitives.ecdh(localSpkPriv, remoteId)
        val dh3 = if (bundle.oneTimePrekeyPub != null) {
            CryptoPrimitives.ecdh(localIdPriv, CryptoPrimitives.publicKeyFromBase64(bundle.oneTimePrekeyPub))
        } else ByteArray(0)
        val master = CryptoPrimitives.hkdf(dh1 + dh2 + dh3, ByteArray(0), "NimbusX3DH".toByteArray(), 64)
        val root = master.copyOfRange(0, 32)
        val sendChain = master.copyOfRange(32, 64)
        val recvChain = CryptoPrimitives.hkdf(root, ByteArray(0), "NimbusRecvInit".toByteArray(), 32)
        val entity = CryptoSessionEntity(
            peerUserId = peerUserId,
            rootKeyB64 = CryptoPrimitives.b64(root),
            sendChainKeyB64 = CryptoPrimitives.b64(sendChain),
            recvChainKeyB64 = CryptoPrimitives.b64(recvChain),
            sendCounter = 0,
            recvCounter = 0,
            remoteIdentityPubB64 = bundle.identityKeyPub
        )
        sessionDao.upsert(entity)
        NimbusCryptoLog.ok("Outbound session established peer=$peerUserId")
        return entity
    }

    private suspend fun establishInboundSession(
        peerUserId: String,
        envelope: MessageEnvelope,
        preserveSend: CryptoSessionEntity? = null
    ): CryptoSessionEntity {
        val localIdPriv = keyManager.identityPrivate()
        val localSpkPriv = keyManager.signedPrekeyPrivate()
        val remoteId = CryptoPrimitives.publicKeyFromBase64(envelope.senderIdentityPubB64)
        val remoteSpkB64 = envelope.senderSignedPrekeyPubB64
        require(!remoteSpkB64.isNullOrBlank()) {
            "PREKEY message missing sender signed prekey — update sender app and resend"
        }
        val remoteSpk = CryptoPrimitives.publicKeyFromBase64(remoteSpkB64)
        val dh1 = CryptoPrimitives.ecdh(localSpkPriv, remoteId)
        val dh2 = CryptoPrimitives.ecdh(localIdPriv, remoteSpk)
        val otpk = envelope.usedOtpkId?.let { keyManager.peekOneTimePrekey(it) }
        if (envelope.usedOtpkId != null && otpk == null) {
            NimbusCryptoLog.warn(
                "Missing local OTPK id=${envelope.usedOtpkId} — falling back to signed-prekey only"
            )
        }
        val dh3 = if (otpk != null) {
            CryptoPrimitives.ecdh(CryptoPrimitives.privateKeyFromBase64(otpk.privateB64), remoteId)
        } else ByteArray(0)
        val master = CryptoPrimitives.hkdf(dh1 + dh2 + dh3, ByteArray(0), "NimbusX3DH".toByteArray(), 64)
        val root = master.copyOfRange(0, 32)
        val peerSendChain = master.copyOfRange(32, 64)
        val ourSendChain = CryptoPrimitives.hkdf(root, ByteArray(0), "NimbusRecvInit".toByteArray(), 32)
        val entity = if (preserveSend != null && preserveSend.sendCounter > 0) {
            CryptoSessionEntity(
                peerUserId = peerUserId,
                rootKeyB64 = CryptoPrimitives.b64(root),
                sendChainKeyB64 = preserveSend.sendChainKeyB64,
                recvChainKeyB64 = CryptoPrimitives.b64(peerSendChain),
                sendCounter = preserveSend.sendCounter,
                recvCounter = 0,
                remoteIdentityPubB64 = envelope.senderIdentityPubB64,
                verified = preserveSend.verified
            )
        } else {
            CryptoSessionEntity(
                peerUserId = peerUserId,
                rootKeyB64 = CryptoPrimitives.b64(root),
                sendChainKeyB64 = CryptoPrimitives.b64(ourSendChain),
                recvChainKeyB64 = CryptoPrimitives.b64(peerSendChain),
                sendCounter = 0,
                recvCounter = 0,
                remoteIdentityPubB64 = envelope.senderIdentityPubB64
            )
        }
        sessionDao.upsert(entity)
        return entity
    }
}
