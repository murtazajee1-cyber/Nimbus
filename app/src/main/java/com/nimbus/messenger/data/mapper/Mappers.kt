package com.nimbus.messenger.data.mapper

import com.nimbus.messenger.core.network.PresenceRules
import com.nimbus.messenger.data.local.entity.ChatEntity
import com.nimbus.messenger.data.local.entity.MessageEntity
import com.nimbus.messenger.data.local.entity.UserEntity
import com.nimbus.messenger.domain.model.Chat
import com.nimbus.messenger.domain.model.Message
import com.nimbus.messenger.domain.model.MessageDirection
import com.nimbus.messenger.domain.model.MessageStatus
import com.nimbus.messenger.domain.model.MessageType
import com.nimbus.messenger.domain.model.User

fun UserEntity.toDomain(): User = User(
    id = id,
    displayName = displayName,
    phoneNumber = phoneNumber,
    avatarUrl = avatarUrl,
    about = about,
    lastSeen = lastSeen,
    isOnline = isOnline
)

fun MessageEntity.toDomain(currentUserId: String?): Message {
    val direction =
        if (senderId == currentUserId) MessageDirection.OUTGOING else MessageDirection.INCOMING
    return Message(
        id = id,
        chatId = chatId,
        senderId = senderId,
        text = when {
            deletedForEveryone -> "This message was deleted"
            decryptFailed -> "Message unavailable on this device"
            else -> text
        },
        type = if (deletedForEveryone) MessageType.SYSTEM else type.toMessageType(),
        status = status.toMessageStatus(),
        direction = direction,
        mediaUrl = mediaUrl,
        createdAt = createdAt,
        decryptFailed = decryptFailed,
        replyToId = replyToId,
        replyPreview = replyPreview,
        deletedForEveryone = deletedForEveryone,
        starred = starred
    )
}

fun ChatEntity.toDomain(
    currentUserId: String?,
    peer: UserEntity? = null,
    networkOnline: Boolean = true
): Chat {
    val outgoing = lastMessageSenderId != null && lastMessageSenderId == currentUserId
    val lastSeen = peer?.lastSeen ?: 0L
    val online = when {
        peer != null -> PresenceRules.isPeerOnline(peer.isOnline, lastSeen, networkOnline)
        else -> PresenceRules.isPeerOnline(isPeerOnline, lastSeen, networkOnline)
    }
    return Chat(
        id = id,
        title = title,
        avatarUrl = avatarUrl,
        isGroup = isGroup,
        peerId = peerId,
        lastMessagePreview = lastMessageText,
        lastMessageAt = lastMessageAt,
        lastMessageStatus = if (outgoing) lastMessageStatus?.toMessageStatus() else null,
        lastMessageOutgoing = outgoing,
        unreadCount = unreadCount,
        isOnline = online,
        peerLastSeen = lastSeen,
        peerAbout = peer?.about.orEmpty(),
        mutedUntil = mutedUntil,
        archived = archived,
        pinned = pinned
    )
}

private fun String.toMessageType(): MessageType =
    runCatching { MessageType.valueOf(this) }.getOrDefault(MessageType.TEXT)

private fun String.toMessageStatus(): MessageStatus =
    runCatching { MessageStatus.valueOf(this) }.getOrDefault(MessageStatus.SENT)
