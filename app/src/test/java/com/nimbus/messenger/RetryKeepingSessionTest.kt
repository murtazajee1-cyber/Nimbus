package com.nimbus.messenger

import com.nimbus.messenger.data.crypto.CryptoSessionDao
import com.nimbus.messenger.data.crypto.CryptoSessionEntity
import com.nimbus.messenger.data.crypto.retryKeepingSession
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RetryKeepingSessionTest {

    private class FakeSessions : CryptoSessionDao {
        val rows = mutableMapOf<String, CryptoSessionEntity>()
        override suspend fun get(peerId: String) = rows[peerId]
        override suspend fun getSession(peerId: String) = rows[peerId]
        override suspend fun upsert(session: CryptoSessionEntity) { rows[session.peerUserId] = session }
        override suspend fun setVerified(peerId: String, verified: Boolean) = Unit
        override suspend fun delete(peerId: String) { rows.remove(peerId) }
        override suspend fun clearAll() = rows.clear()
    }

    private val sessions = FakeSessions()

    private fun session(sendCounter: Int) = CryptoSessionEntity(
        peerUserId = "peer",
        rootKeyB64 = "root",
        sendChainKeyB64 = "send",
        recvChainKeyB64 = "recv",
        sendCounter = sendCounter,
        recvCounter = 0,
        remoteIdentityPubB64 = "id"
    )

    @Test
    fun `a failed retry puts the working session back`() = runTest {
        sessions.upsert(session(7))
        sessions.retryKeepingSession("peer") { sessions.delete("peer"); false }
        assertEquals(session(7), sessions.get("peer"))
    }

    @Test
    fun `a session created meanwhile is not overwritten`() = runTest {
        sessions.upsert(session(7))
        sessions.retryKeepingSession("peer") { sessions.upsert(session(1)); false }
        assertEquals(session(1), sessions.get("peer"))
    }

    @Test
    fun `a successful retry keeps its own result`() = runTest {
        sessions.upsert(session(7))
        sessions.retryKeepingSession("peer") { sessions.delete("peer"); true }
        assertNull(sessions.get("peer"))
    }
}
