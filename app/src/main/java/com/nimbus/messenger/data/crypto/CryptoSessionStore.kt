package com.nimbus.messenger.data.crypto

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

@Entity(tableName = "crypto_sessions")
data class CryptoSessionEntity(
    @PrimaryKey val peerUserId: String,
    val rootKeyB64: String,
    val sendChainKeyB64: String,
    val recvChainKeyB64: String,
    val sendCounter: Int,
    val recvCounter: Int,
    val remoteIdentityPubB64: String,
    val verified: Boolean = false
)

@Dao
interface CryptoSessionDao {
    @Query("SELECT * FROM crypto_sessions WHERE peerUserId = :peerId LIMIT 1")
    suspend fun get(peerId: String): CryptoSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(session: CryptoSessionEntity)

    @Query("UPDATE crypto_sessions SET verified = :verified WHERE peerUserId = :peerId")
    suspend fun setVerified(peerId: String, verified: Boolean)

    @Query("SELECT * FROM crypto_sessions WHERE peerUserId = :peerId LIMIT 1")
    suspend fun getSession(peerId: String): CryptoSessionEntity?

    @Query("DELETE FROM crypto_sessions WHERE peerUserId = :peerId")
    suspend fun delete(peerId: String)

    @Query("DELETE FROM crypto_sessions")
    suspend fun clearAll()
}
