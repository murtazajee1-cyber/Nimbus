package com.nimbus.messenger.domain.model

data class FirmMember(
    val email: String,
    val displayName: String,
    val role: String,
    val isActive: Boolean
) {
    val isAdmin: Boolean get() = role == "admin"
}
