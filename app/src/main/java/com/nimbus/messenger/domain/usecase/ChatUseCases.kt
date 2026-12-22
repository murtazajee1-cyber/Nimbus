package com.nimbus.messenger.domain.usecase

import androidx.paging.PagingData
import com.nimbus.messenger.domain.model.Chat
import com.nimbus.messenger.domain.model.Message
import com.nimbus.messenger.domain.model.MessageType
import com.nimbus.messenger.domain.repository.ChatRepository
import kotlinx.coroutines.flow.Flow

class ObserveChatsUseCase(private val repository: ChatRepository) {
    operator fun invoke(): Flow<List<Chat>> = repository.observeChats()
}

class ObserveChatUseCase(private val repository: ChatRepository) {
    operator fun invoke(chatId: String): Flow<Chat?> = repository.observeChat(chatId)
}

class ObserveMessagesUseCase(private val repository: ChatRepository) {
    operator fun invoke(chatId: String): Flow<PagingData<Message>> =
        repository.observeMessages(chatId)
}

class SendMessageUseCase(private val repository: ChatRepository) {
    suspend operator fun invoke(chatId: String, text: String, replyToId: String? = null) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        repository.sendText(chatId, trimmed, replyToId)
    }
}

class SendEncryptedMediaUseCase(private val repository: ChatRepository) {
    suspend operator fun invoke(
        chatId: String,
        bytes: ByteArray,
        mimeHint: String = "image/jpeg",
        type: MessageType = MessageType.IMAGE,
        filename: String? = null,
        durationMs: Long = 0L
    ) {
        if (bytes.isEmpty()) return
        repository.sendEncryptedMedia(chatId, bytes, mimeHint, type, filename, durationMs)
    }
}

class RetryMessageUseCase(private val repository: ChatRepository) {
    suspend operator fun invoke(messageId: String) = repository.retryMessage(messageId)
}

class DeleteMessageUseCase(private val repository: ChatRepository) {
    suspend operator fun invoke(messageId: String, forEveryone: Boolean = false) =
        repository.deleteMessage(messageId, forEveryone)
}

class MarkChatReadUseCase(private val repository: ChatRepository) {
    suspend operator fun invoke(chatId: String) = repository.markChatRead(chatId)
}

class GetOrCreateChatUseCase(private val repository: ChatRepository) {
    suspend operator fun invoke(peerId: String): String =
        repository.getOrCreateDirectChat(peerId)
}

class CreateGroupUseCase(private val repository: ChatRepository) {
    suspend operator fun invoke(title: String, memberIds: List<String>): String =
        repository.createGroup(title, memberIds)
}

class MarkChatUnreadUseCase(private val repository: ChatRepository) {
    suspend operator fun invoke(chatId: String) = repository.markChatUnread(chatId)
}

class SetChatMutedUseCase(private val repository: ChatRepository) {
    suspend operator fun invoke(chatId: String, muted: Boolean) =
        repository.setChatMuted(chatId, muted)
}

class SetChatArchivedUseCase(private val repository: ChatRepository) {
    suspend operator fun invoke(chatId: String, archived: Boolean) =
        repository.setChatArchived(chatId, archived)
}

class SetChatPinnedUseCase(private val repository: ChatRepository) {
    suspend operator fun invoke(chatId: String, pinned: Boolean) =
        repository.setChatPinned(chatId, pinned)
}
