package com.nimbus.messenger.domain.model

data class User(
    val id: String,
    val displayName: String,
    val phoneNumber: String,
    val avatarUrl: String?,
    val about: String,
    val lastSeen: Long,
    val isOnline: Boolean
)
