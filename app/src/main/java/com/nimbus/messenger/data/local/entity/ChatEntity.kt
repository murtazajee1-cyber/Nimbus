package com.nimbus.messenger.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "chats",
    indices = [Index(value = ["lastMessageAt"]), Index(value = ["peerId"])]
)
data class ChatEntity(
    @PrimaryKey val id: String,
    val title: String,
    val avatarUrl: String?,
    val isGroup: Boolean,
    val peerId: String?,
    val lastMessageText: String,
    val lastMessageAt: Long,
    val lastMessageStatus: String?,
    val lastMessageSenderId: String?,
    val unreadCount: Int,
    val isPeerOnline: Boolean,
    val createdAt: Long,
    /** Epoch millis; 0 = not muted. [Long.MAX_VALUE] = muted until unmuted. */
    val mutedUntil: Long = 0L,
    val archived: Boolean = false,
    val pinned: Boolean = false,
    val pinnedAt: Long = 0L
)
