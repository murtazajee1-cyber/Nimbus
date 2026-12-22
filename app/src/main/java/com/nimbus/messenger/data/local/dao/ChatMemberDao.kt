package com.nimbus.messenger.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.nimbus.messenger.data.local.entity.ChatMemberEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatMemberDao {

    @Upsert
    suspend fun upsertAll(members: List<ChatMemberEntity>)

    @Query("SELECT * FROM chat_members WHERE chatId = :chatId")
    fun observeForChat(chatId: String): Flow<List<ChatMemberEntity>>

    @Query("SELECT * FROM chat_members WHERE chatId = :chatId")
    suspend fun getForChat(chatId: String): List<ChatMemberEntity>

    @Query("SELECT COUNT(*) FROM chat_members WHERE chatId = :chatId")
    fun observeCount(chatId: String): Flow<Int>

    @Query("SELECT userId FROM chat_members WHERE chatId = :chatId")
    suspend fun userIdsForChat(chatId: String): List<String>

    @Query("SELECT role FROM chat_members WHERE chatId = :chatId AND userId = :userId LIMIT 1")
    suspend fun roleFor(chatId: String, userId: String): String?

    @Query("DELETE FROM chat_members WHERE chatId = :chatId")
    suspend fun deleteForChat(chatId: String)

    @Query("DELETE FROM chat_members WHERE chatId = :chatId AND userId = :userId")
    suspend fun deleteMember(chatId: String, userId: String)

    @Query("DELETE FROM chat_members")
    suspend fun deleteAll()
}
