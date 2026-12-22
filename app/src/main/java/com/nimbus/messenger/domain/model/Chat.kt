package com.nimbus.messenger.domain.model

data class Chat(
    val id: String,
    val title: String,
    val avatarUrl: String?,
    val isGroup: Boolean,
    val peerId: String?,
    val lastMessagePreview: String,
    val lastMessageAt: Long,
    val lastMessageStatus: MessageStatus?,
    val lastMessageOutgoing: Boolean,
    val unreadCount: Int,
    val isOnline: Boolean,
    val peerLastSeen: Long = 0L,
    val peerAbout: String = "",
    val mutedUntil: Long = 0L,
    val archived: Boolean = false,
    val pinned: Boolean = false
) {
    val isMuted: Boolean get() = mutedUntil > System.currentTimeMillis()
}
