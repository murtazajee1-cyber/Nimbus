package com.nimbus.messenger.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.nimbus.messenger.data.local.entity.UserEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface UserDao {

    @Upsert
    suspend fun upsert(user: UserEntity)

    @Upsert
    suspend fun upsertAll(users: List<UserEntity>)

    @Query("SELECT * FROM users WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): UserEntity?

    @Query("SELECT * FROM users WHERE isSelf = 1 LIMIT 1")
    fun observeSelf(): Flow<UserEntity?>

    @Query("SELECT * FROM users WHERE isContact = 1 AND isSelf = 0 ORDER BY displayName COLLATE NOCASE ASC")
    fun observeContacts(): Flow<List<UserEntity>>

    @Query("SELECT * FROM users WHERE isSelf = 0")
    fun observePeers(): Flow<List<UserEntity>>

    @Query("SELECT * FROM users WHERE id = :id LIMIT 1")
    fun observeUser(id: String): Flow<UserEntity?>

    @Query(
        """
        UPDATE users SET isOnline = :online, lastSeen = :lastSeen WHERE id = :id
        """
    )
    suspend fun updatePresence(id: String, online: Boolean, lastSeen: Long)

    @Query("UPDATE users SET isSelf = 0")
    suspend fun clearSelfFlags()

    @Query("DELETE FROM users WHERE isSelf = 1")
    suspend fun deleteSelf()

    @Query("DELETE FROM users WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM users WHERE isSelf = 0 AND isContact = 1")
    suspend fun clearContacts()

}
