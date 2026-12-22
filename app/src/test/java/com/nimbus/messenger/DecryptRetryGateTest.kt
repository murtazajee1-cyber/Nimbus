package com.nimbus.messenger

import com.nimbus.messenger.data.crypto.DecryptRetryGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DecryptRetryGateTest {

    private var now = 1_000_000L
    private val gate = DecryptRetryGate { now }

    @Test
    fun `an untried message can be tried`() {
        assertTrue(gate.canTry("m1", "key-a"))
    }

    @Test
    fun `a failed message is not retried on the next poll`() {
        gate.recordFailure("m1", "key-a")
        now += 5_000
        assertFalse(gate.canTry("m1", "key-a"))
        assertTrue(gate.canTry("m2", "key-a"))
    }

    @Test
    fun `retries back off up to the maximum delay`() {
        gate.recordFailure("m1", "key-a")
        now += DecryptRetryGate.BASE_DELAY_MS
        assertTrue(gate.canTry("m1", "key-a"))
        gate.recordFailure("m1", "key-a")
        now += DecryptRetryGate.BASE_DELAY_MS
        assertFalse(gate.canTry("m1", "key-a"))

        repeat(40) { gate.recordFailure("m1", "key-a") }
        now += DecryptRetryGate.MAX_DELAY_MS - 1
        assertFalse(gate.canTry("m1", "key-a"))
        now += 1
        assertTrue(gate.canTry("m1", "key-a"))
    }

    @Test
    fun `restored keys allow an immediate retry`() {
        gate.recordFailure("m1", "key-a")
        assertTrue(gate.canTry("m1", "key-b"))
    }

    @Test
    fun `reset and success clear the failure`() {
        gate.recordFailure("m1", "key-a")
        gate.recordSuccess("m1")
        gate.recordFailure("m2", "key-a")
        gate.reset()
        assertEquals(listOf(true, true), listOf("m1", "m2").map { gate.canTry(it, "key-a") })
    }
}
