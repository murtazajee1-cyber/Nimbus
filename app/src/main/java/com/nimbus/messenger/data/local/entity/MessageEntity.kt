package com.nimbus.messenger.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "messages",
    indices = [Index(value = ["chatId", "createdAt"])],
    foreignKeys = [
        ForeignKey(
            entity = ChatEntity::class,
            parentColumns = ["id"],
            childColumns = ["chatId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val chatId: String,
    val senderId: String,
    /** Decrypted plaintext for local UI only. */
    val text: String,
    val type: String,
    val status: String,
    val mediaUrl: String?,
    val createdAt: Long,
    val ciphertext: String? = null,
    val messageType: String? = null,
    val ratchetHeader: String? = null,
    val mediaKeyCiphertext: String? = null,
    val decryptFailed: Boolean = false,
    /** Local-only plaintext sealed into cloud `sender_copy` (text or media JSON). */
    val senderCopyPlain: String? = null,
    val replyToId: String? = null,
    val replyPreview: String? = null,
    val deletedForEveryone: Boolean = false,
    val starred: Boolean = false
)
