package com.nimbus.messenger.core.util

import java.time.Instant
import java.time.OffsetDateTime

object CloudTime {
    fun epochMillis(value: String?): Long {
        if (value.isNullOrBlank()) return System.currentTimeMillis()
        val trimmed = value.trim()
        parseIso(trimmed)?.let { return it }
        val withT = if (trimmed.contains(' ') && !trimmed.contains('T')) {
            trimmed.replaceFirst(" ", "T")
        } else {
            trimmed
        }
        if (withT != trimmed) parseIso(withT)?.let { return it }
        return System.currentTimeMillis()
    }

    private fun parseIso(value: String): Long? {
        runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()?.let { return it }
        return runCatching { OffsetDateTime.parse(value).toInstant().toEpochMilli() }.getOrNull()
    }
}
