package com.nimbus.messenger.core.network

/** When a peer is considered visibly online in the UI. */
object PresenceRules {
    /** Heartbeat is 45s — allow 2× + buffer before treating as offline. */
    const val ONLINE_FRESH_MS = 120_000L

    fun isPeerOnline(isOnlineFlag: Boolean, lastSeenMs: Long, networkOnline: Boolean): Boolean {
        if (!networkOnline || !isOnlineFlag) return false
        if (lastSeenMs <= 0L) return false
        return System.currentTimeMillis() - lastSeenMs <= ONLINE_FRESH_MS
    }
}
