package com.nimbus.messenger.domain.model

enum class MessageStatus { SENDING, SENT, DELIVERED, READ, FAILED }

enum class MessageType { TEXT, IMAGE, SYSTEM, DOCUMENT, AUDIO, VIDEO }

enum class MessageDirection { INCOMING, OUTGOING }

data class Message(
    val id: String,
    val chatId: String,
    val senderId: String,
    val text: String,
    val type: MessageType,
    val status: MessageStatus,
    val direction: MessageDirection,
    val mediaUrl: String?,
    val createdAt: Long,
    val decryptFailed: Boolean = false,
    val replyToId: String? = null,
    val replyPreview: String? = null,
    val deletedForEveryone: Boolean = false,
    val starred: Boolean = false
) {
    val isOutgoing: Boolean get() = direction == MessageDirection.OUTGOING
}
