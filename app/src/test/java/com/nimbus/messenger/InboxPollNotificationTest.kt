package com.nimbus.messenger

import com.nimbus.messenger.data.push.shouldNotifyPolledMessage
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InboxPollNotificationTest {

    private val signedInAt = 1_800_000_000_000L
    private val dayMs = 24 * 60 * 60 * 1000L

    @Test
    fun `history from before sign-in does not notify`() {
        assertFalse(shouldNotifyPolledMessage(createdAt = signedInAt - dayMs, signedInAt = signedInAt))
    }

    @Test
    fun `messages sent after sign-in notify`() {
        assertTrue(shouldNotifyPolledMessage(createdAt = signedInAt + 5_000, signedInAt = signedInAt))
    }

    @Test
    fun `a slightly slow sender clock still notifies`() {
        assertTrue(shouldNotifyPolledMessage(createdAt = signedInAt - 30_000, signedInAt = signedInAt))
    }

    @Test
    fun `sessions without a recorded sign-in time keep notifying`() {
        assertTrue(shouldNotifyPolledMessage(createdAt = signedInAt - dayMs, signedInAt = 0L))
    }
}
