package com.nimbus.messenger.data.local.dao

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.nimbus.messenger.data.local.entity.MessageEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: MessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(messages: List<MessageEntity>)

    /** Paging source, newest first (the chat list is rendered reversed). */
    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY createdAt DESC, id DESC")
    fun pagingSource(chatId: String): PagingSource<Int, MessageEntity>

    /** Same peer may have legacy duplicate chat rows — load all of them in one thread. */
    @Query("SELECT * FROM messages WHERE chatId IN (:chatIds) ORDER BY createdAt DESC, id DESC")
    fun pagingSourceForChats(chatIds: List<String>): PagingSource<Int, MessageEntity>

    @Query("SELECT * FROM messages WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MessageEntity?

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY createdAt DESC LIMIT 1")
    fun observeLatest(chatId: String): Flow<MessageEntity?>

    @Query("UPDATE messages SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: String, status: String)

    @Query(
        """
        UPDATE messages SET status = :status
        WHERE id = :id
          AND status != :status
          AND CASE status
            WHEN 'SENDING' THEN 0
            WHEN 'FAILED' THEN 0
            WHEN 'SENT' THEN 1
            WHEN 'DELIVERED' THEN 2
            WHEN 'READ' THEN 3
            ELSE 0
          END
          <=
          CASE :status
            WHEN 'SENDING' THEN 0
            WHEN 'FAILED' THEN 0
            WHEN 'SENT' THEN 1
            WHEN 'DELIVERED' THEN 2
            WHEN 'READ' THEN 3
            ELSE 0
          END
        """
    )
    suspend fun updateStatusIfAdvanced(id: String, status: String): Int

    @Query("UPDATE messages SET status = :status WHERE chatId = :chatId AND senderId = :senderId AND status != :status")
    suspend fun updateStatusForSender(chatId: String, senderId: String, status: String)

    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun deleteById(id: String)

    /** Messages whose send has not been confirmed on this device. */
    @Query("SELECT id FROM messages WHERE status IN ('SENDING', 'FAILED')")
    suspend fun getUnconfirmedIds(): List<String>

    @Query("SELECT id FROM messages")
    suspend fun getAllIds(): List<String>

    @Query("SELECT * FROM messages WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY createdAt DESC LIMIT 1")
    suspend fun getLatestForChat(chatId: String): MessageEntity?

    @Query("SELECT MAX(createdAt) FROM messages WHERE chatId IN (:chatIds)")
    suspend fun maxCreatedAt(chatIds: List<String>): Long?

    @Query("DELETE FROM messages WHERE chatId IN (:chatIds)")
    suspend fun deleteByChatIds(chatIds: List<String>)

    @Query("DELETE FROM messages")
    suspend fun deleteAll()

    @Query("UPDATE messages SET chatId = :newChatId WHERE chatId = :oldChatId")
    suspend fun reassignChatId(oldChatId: String, newChatId: String)

    @Query(
        """
        SELECT * FROM messages
        WHERE chatId = :chatId
          AND senderId != :currentUserId
          AND ciphertext IS NOT NULL
          AND decryptFailed = 1
        ORDER BY createdAt ASC
        """
    )
    suspend fun getPendingDecrypt(chatId: String, currentUserId: String): List<MessageEntity>

    @Query("SELECT COUNT(*) FROM messages WHERE chatId = :chatId")
    suspend fun countForChat(chatId: String): Int

    @Query(
        """
        SELECT * FROM messages
        WHERE chatId IN (:chatIds)
          AND decryptFailed = 0
          AND deletedForEveryone = 0
          AND text LIKE '%' || :query || '%'
        ORDER BY createdAt DESC
        LIMIT 80
        """
    )
    suspend fun searchInChats(chatIds: List<String>, query: String): List<MessageEntity>

    @Query(
        """
        SELECT * FROM messages
        WHERE chatId IN (:chatIds)
          AND type IN ('IMAGE', 'VIDEO', 'DOCUMENT')
          AND decryptFailed = 0
          AND deletedForEveryone = 0
        ORDER BY createdAt DESC
        LIMIT 60
        """
    )
    suspend fun imagesForChats(chatIds: List<String>): List<MessageEntity>

    @Query(
        """
        UPDATE messages
        SET deletedForEveryone = 1,
            text = 'This message was deleted',
            type = 'SYSTEM',
            ciphertext = NULL,
            senderCopyPlain = NULL
        WHERE id = :id
        """
    )
    suspend fun markDeletedForEveryone(id: String)

    @Query("UPDATE messages SET starred = :starred WHERE id = :id")
    suspend fun setStarred(id: String, starred: Boolean)
}
