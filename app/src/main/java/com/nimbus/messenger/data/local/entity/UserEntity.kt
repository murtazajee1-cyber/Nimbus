package com.nimbus.messenger.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "users")
data class UserEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val phoneNumber: String,
    val avatarUrl: String?,
    val about: String,
    val lastSeen: Long,
    val isOnline: Boolean,
    /** true for the locally signed-in user; there is at most one. */
    val isSelf: Boolean = false,
    /** true for entries that should appear in the contact picker. */
    val isContact: Boolean = false
)
