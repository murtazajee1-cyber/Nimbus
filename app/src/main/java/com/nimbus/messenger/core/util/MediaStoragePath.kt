package com.nimbus.messenger.core.util

object MediaStoragePath {

    /** Normalize legacy public URLs and bucket-relative paths to a storage object key. */
    fun fromMediaUrl(mediaUrl: String?): String? {
        if (mediaUrl.isNullOrBlank()) return null
        if (!mediaUrl.contains("://")) {
            return mediaUrl.removePrefix("chat-media/").trimStart('/')
        }
        val markers = listOf("/object/public/chat-media/", "/object/authenticated/chat-media/")
        for (marker in markers) {
            val idx = mediaUrl.indexOf(marker)
            if (idx >= 0) return mediaUrl.substring(idx + marker.length)
        }
        return null
    }
}
