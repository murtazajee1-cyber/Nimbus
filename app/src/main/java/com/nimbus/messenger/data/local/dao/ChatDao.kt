package com.nimbus.messenger.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.nimbus.messenger.data.local.entity.ChatEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatDao {

    @Upsert
    suspend fun upsert(chat: ChatEntity)

    @Upsert
    suspend fun upsertAll(chats: List<ChatEntity>)

    @Query(
        """
        SELECT * FROM chats
        ORDER BY pinned DESC, pinnedAt DESC, lastMessageAt DESC
        """
    )
    fun observeChats(): Flow<List<ChatEntity>>

    @Query(
        """
        SELECT * FROM chats
        ORDER BY pinned DESC, pinnedAt DESC, lastMessageAt DESC
        """
    )
    suspend fun getAllChats(): List<ChatEntity>

    @Query("SELECT * FROM chats WHERE id = :chatId LIMIT 1")
    fun observeChat(chatId: String): Flow<ChatEntity?>

    @Query("SELECT * FROM chats WHERE id = :chatId LIMIT 1")
    suspend fun getById(chatId: String): ChatEntity?

    @Query("SELECT * FROM chats WHERE peerId = :peerId AND isGroup = 0 LIMIT 1")
    suspend fun getDirectChatWith(peerId: String): ChatEntity?

    @Query("SELECT * FROM chats WHERE peerId = :peerId AND isGroup = 0 ORDER BY lastMessageAt DESC")
    suspend fun getAllDirectWithPeer(peerId: String): List<ChatEntity>

    @Query("SELECT id FROM chats WHERE peerId = :peerId AND isGroup = 0 ORDER BY id")
    fun observeDirectChatIdsForPeer(peerId: String): Flow<List<String>>

    @Query("SELECT * FROM chats WHERE isGroup = 0")
    suspend fun getAllDirect(): List<ChatEntity>

    @Query(
        """
        UPDATE chats
        SET lastMessageText = :text,
            lastMessageAt = :at,
            lastMessageStatus = :status,
            lastMessageSenderId = :senderId
        WHERE id = :chatId
        """
    )
    suspend fun updateLastMessage(
        chatId: String,
        text: String,
        at: Long,
        status: String?,
        senderId: String?
    )

    /** Tick-only update — does not re-sort the chat list (WhatsApp-style). */
    @Query("UPDATE chats SET lastMessageStatus = :status WHERE id = :chatId")
    suspend fun updateLastMessageStatus(chatId: String, status: String?)

    @Query("UPDATE chats SET unreadCount = unreadCount + :delta WHERE id = :chatId")
    suspend fun bumpUnread(chatId: String, delta: Int)

    /** Preview + unread in one write — one chat-list refresh per inbound message. */
    @Query(
        """
        UPDATE chats
        SET lastMessageText = :text,
            lastMessageAt = :at,
            lastMessageStatus = :status,
            lastMessageSenderId = :senderId,
            unreadCount = unreadCount + :unreadDelta
        WHERE id = :chatId
        """
    )
    suspend fun applyInboundPreview(
        chatId: String,
        text: String,
        at: Long,
        status: String?,
        senderId: String?,
        unreadDelta: Int
    )

    /**
     * Same preview on every local direct row for [peerId].
     * Unread increments only on [unreadChatId] so collapse does not double-count.
     */
    @Query(
        """
        UPDATE chats
        SET lastMessageText = :text,
            lastMessageAt = :at,
            lastMessageStatus = :status,
            lastMessageSenderId = :senderId,
            unreadCount = unreadCount + CASE WHEN id = :unreadChatId THEN :unreadDelta ELSE 0 END
        WHERE peerId = :peerId AND isGroup = 0
        """
    )
    suspend fun applyInboundPreviewForPeer(
        peerId: String,
        unreadChatId: String,
        text: String,
        at: Long,
        status: String?,
        senderId: String?,
        unreadDelta: Int
    )

    /** Send: preview + clear unread in one write (no double list emission). */
    @Query(
        """
        UPDATE chats
        SET lastMessageText = :text,
            lastMessageAt = :at,
            lastMessageStatus = :status,
            lastMessageSenderId = :senderId,
            unreadCount = 0
        WHERE id = :chatId
        """
    )
    suspend fun applyOutgoingPreview(
        chatId: String,
        text: String,
        at: Long,
        status: String?,
        senderId: String?
    )

    /** Send: preview + clear unread for every local row with this direct peer (legacy duplicate threads). */
    @Query(
        """
        UPDATE chats
        SET lastMessageText = :text,
            lastMessageAt = :at,
            lastMessageStatus = :status,
            lastMessageSenderId = :senderId,
            unreadCount = 0
        WHERE peerId = :peerId AND isGroup = 0
        """
    )
    suspend fun applyOutgoingPreviewForPeer(
        peerId: String,
        text: String,
        at: Long,
        status: String?,
        senderId: String?
    )

    /** Tick-only for all rows with this peer — no list re-sort. */
    @Query("UPDATE chats SET lastMessageStatus = :status WHERE peerId = :peerId AND isGroup = 0")
    suspend fun updateLastMessageStatusForPeer(peerId: String, status: String?)

    @Query("UPDATE chats SET unreadCount = 0 WHERE id = :chatId")
    suspend fun clearUnread(chatId: String)

    @Query("UPDATE chats SET isPeerOnline = :online WHERE peerId = :peerId")
    suspend fun setPeerOnline(peerId: String, online: Boolean)

    @Query("SELECT COUNT(*) FROM chats")
    suspend fun count(): Int

    @Query("DELETE FROM chats WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM chats")
    suspend fun deleteAll()

    @Query("SELECT * FROM chats")
    suspend fun getAll(): List<ChatEntity>

    @Query("UPDATE chats SET mutedUntil = :mutedUntil WHERE id = :chatId")
    suspend fun setMutedUntil(chatId: String, mutedUntil: Long)

    @Query("UPDATE chats SET mutedUntil = :mutedUntil WHERE peerId = :peerId AND isGroup = 0")
    suspend fun setMutedUntilForPeer(peerId: String, mutedUntil: Long)

    @Query("UPDATE chats SET archived = :archived WHERE id = :chatId")
    suspend fun setArchived(chatId: String, archived: Boolean)

    @Query("UPDATE chats SET archived = :archived WHERE peerId = :peerId AND isGroup = 0")
    suspend fun setArchivedForPeer(peerId: String, archived: Boolean)

    @Query("UPDATE chats SET pinned = :pinned, pinnedAt = :pinnedAt WHERE id = :chatId")
    suspend fun setPinned(chatId: String, pinned: Boolean, pinnedAt: Long)

    @Query("UPDATE chats SET pinned = :pinned, pinnedAt = :pinnedAt WHERE peerId = :peerId AND isGroup = 0")
    suspend fun setPinnedForPeer(peerId: String, pinned: Boolean, pinnedAt: Long)

    @Query(
        """
        UPDATE chats SET unreadCount = CASE
            WHEN unreadCount < 1 THEN 1
            ELSE unreadCount
        END
        WHERE id = :chatId
        """
    )
    suspend fun markUnread(chatId: String)

    @Query(
        """
        UPDATE chats SET unreadCount = CASE
            WHEN unreadCount < 1 THEN 1
            ELSE unreadCount
        END
        WHERE peerId = :peerId AND isGroup = 0
        """
    )
    suspend fun markUnreadForPeer(peerId: String)
}
