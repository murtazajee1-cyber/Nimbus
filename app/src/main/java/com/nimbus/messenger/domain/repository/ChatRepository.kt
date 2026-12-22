package com.nimbus.messenger.domain.repository

import androidx.paging.PagingData
import com.nimbus.messenger.domain.model.Chat
import com.nimbus.messenger.domain.model.FirmDirectory
import com.nimbus.messenger.domain.model.Message
import kotlinx.coroutines.flow.Flow

interface ChatRepository {
    fun observeChats(): Flow<List<Chat>>
    fun observeChat(chatId: String): Flow<Chat?>
    fun observeMessages(chatId: String): Flow<PagingData<Message>>

    suspend fun getOrCreateDirectChat(peerId: String): String
    suspend fun createGroup(title: String, memberIds: List<String>): String
    suspend fun addGroupMembers(chatId: String, memberIds: List<String>)
    suspend fun removeGroupMember(chatId: String, userId: String)
    suspend fun leaveGroup(chatId: String)
    fun observeGroupMembers(chatId: String): Flow<List<com.nimbus.messenger.domain.model.GroupMember>>
    fun observeGroupMemberCount(chatId: String): Flow<Int>
    suspend fun sendText(chatId: String, text: String, replyToId: String? = null)
    /** Encrypt file bytes, upload to Storage, send a media message with wrapped media key. */
    suspend fun sendEncryptedMedia(
        chatId: String,
        bytes: ByteArray,
        mimeHint: String = "image/jpeg",
        type: com.nimbus.messenger.domain.model.MessageType = com.nimbus.messenger.domain.model.MessageType.IMAGE,
        filename: String? = null,
        durationMs: Long = 0L
    )
    suspend fun retryMessage(messageId: String)
    suspend fun deleteMessage(messageId: String, forEveryone: Boolean = false)
    suspend fun markChatRead(chatId: String)
    suspend fun markChatUnread(chatId: String)
    suspend fun setChatMuted(chatId: String, muted: Boolean)
    suspend fun setChatArchived(chatId: String, archived: Boolean)
    suspend fun setChatPinned(chatId: String, pinned: Boolean)
    suspend fun searchMessages(chatId: String, query: String): List<Message>
    suspend fun loadChatImages(chatId: String): List<Message>
    suspend fun setMessageStarred(messageId: String, starred: Boolean)
    suspend fun forwardMessage(messageId: String, toChatId: String)

    /** Remove demo seed data and load firm contacts from Supabase profiles. */
    suspend fun seedIfEmpty()

    /** Reload firm colleagues (ready + pending invites) from Supabase. */
    suspend fun refreshFirmDirectory(): FirmDirectory

    /** Pull chats the signed-in user belongs to (via chat_members) into Room. */
    suspend fun syncChatsFromCloud(repairDuplicates: Boolean = false)

    /** Wipe chats/messages/contacts on sign-out or before loading another account. */
    suspend fun clearLocalMessagingData()

    /** Import a single chat row from cloud if missing locally (realtime catch-up). */
    suspend fun ensureChatFromCloud(chatId: String)

    /** Pull messages from Supabase into Room (learning / catch-up). */
    suspend fun syncFromCloud()

    /** Pull messages for one chat from Supabase. */
    suspend fun syncMessagesForChat(chatId: String)

    /** Resolve chat id locally (Room) — no network wait. */
    suspend fun resolveConversationLocal(chatId: String): String

    /** Pull cloud messages / receipts for an already-open chat (background). */
    suspend fun syncConversationInBackground(chatId: String)

    /** Dedupe, sync cloud messages, and return the single chat id to open. */
    suspend fun prepareConversation(chatId: String): String

    /** Follow merged chats after dedupe (messages may live under a sibling id). */
    suspend fun resolveCanonicalChatId(chatId: String): String

    /** Retry decrypt for stored ciphertext rows (e.g. after crypto fix). */
    suspend fun redDecryptChatMessages(chatId: String)

    /** Re-decrypt every chat after restoring identity keys on a new device. */
    suspend fun redDecryptAllChats()

    /** Publish identity-sealed plaintext so another phone of this account can show history. */
    suspend fun ensureOwnerCopyUploaded(messageId: String, plaintext: String)

    suspend fun decryptInbound(
        senderId: String,
        ciphertext: String,
        cloudMessageType: String? = null
    ): Pair<String, Boolean>

    /** Download + decrypt attachment bytes (image, document, audio, video). */
    suspend fun loadMediaBytes(messageId: String): ByteArray?
}
