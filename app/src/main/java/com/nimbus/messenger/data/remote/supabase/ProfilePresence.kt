package com.nimbus.messenger.data.remote.supabase

import com.nimbus.messenger.data.local.entity.UserEntity
import java.time.Instant

fun SupabaseProfileRow.toUserEntity(
    isSelf: Boolean = false,
    isContact: Boolean = true
): UserEntity = UserEntity(
    id = id,
    displayName = displayName,
    phoneNumber = phoneNumber.orEmpty(),
    avatarUrl = avatarUrl,
    about = about ?: "Available",
    lastSeen = parseCloudTimestamp(lastSeenAt),
    isOnline = isOnline == true,
    isSelf = isSelf,
    isContact = isContact
)

fun parseCloudTimestamp(value: String?): Long {
    if (value.isNullOrBlank()) return 0L
    return runCatching { Instant.parse(value).toEpochMilli() }
        .getOrElse { System.currentTimeMillis() }
}
