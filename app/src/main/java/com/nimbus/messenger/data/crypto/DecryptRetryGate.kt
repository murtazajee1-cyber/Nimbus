package com.nimbus.messenger.data.crypto

import java.util.concurrent.ConcurrentHashMap

/**
 * Limits how often a message that failed to decrypt is tried again.
 *
 * Without the right keys a retry can never succeed, so repeating it on every inbox poll only
 * drains the battery and resets the peer session. Failures can also be temporary (for example the
 * sender's prekey could not be fetched), so retries back off instead of stopping. A different
 * local identity, such as one restored from a backup, makes every message eligible again.
 *
 * State is in memory only: each app start gets one fresh attempt per message.
 */
class DecryptRetryGate(private val now: () -> Long = System::currentTimeMillis) {

    private data class Failure(val identityKey: String, val count: Int, val nextTryAt: Long)

    private val failures = ConcurrentHashMap<String, Failure>()

    fun canTry(messageId: String, identityKey: String): Boolean {
        val failure = failures[messageId] ?: return true
        return failure.identityKey != identityKey || now() >= failure.nextTryAt
    }

    /** True only for a message that failed before and may now be tried again. */
    fun isRetryDue(messageId: String, identityKey: String): Boolean =
        failures.containsKey(messageId) && canTry(messageId, identityKey)

    fun recordFailure(messageId: String, identityKey: String) {
        failures.compute(messageId) { _, previous ->
            val count = if (previous?.identityKey == identityKey) previous.count + 1 else 1
            Failure(identityKey, count, now() + delayAfter(count))
        }
    }

    fun recordSuccess(messageId: String) {
        failures.remove(messageId)
    }

    fun reset() = failures.clear()

    private fun delayAfter(failureCount: Int): Long =
        (BASE_DELAY_MS shl (failureCount - 1).coerceIn(0, 20)).coerceAtMost(MAX_DELAY_MS)

    companion object {
        const val BASE_DELAY_MS = 60_000L
        const val MAX_DELAY_MS = 6 * 60 * 60_000L
    }
}
