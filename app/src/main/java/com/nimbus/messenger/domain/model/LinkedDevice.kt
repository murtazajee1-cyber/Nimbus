package com.nimbus.messenger.domain.model

data class LinkedDevice(
    val id: String,
    val platform: String,
    val deviceLabel: String?,
    val updatedAt: Long
)
