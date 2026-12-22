package com.nimbus.messenger.domain.model

data class GroupMember(
    val userId: String,
    val displayName: String,
    val avatarUrl: String?,
    val role: String,
    val about: String = ""
) {
    val isAdmin: Boolean get() = role.equals("admin", ignoreCase = true)
}
