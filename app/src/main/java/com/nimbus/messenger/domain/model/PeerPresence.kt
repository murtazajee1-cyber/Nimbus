package com.nimbus.messenger.domain.model

data class PeerPresence(
    val isOnline: Boolean = false,
    val lastSeen: Long = 0L
)
