package com.nimbus.messenger.data.crypto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Encrypted inside a single Signal message envelope (one ratchet step for media).
 * Extra fields are optional so older IMAGE payloads still decode.
 */
@Serializable
data class MediaMessagePayload(
    val caption: String = "Photo",
    val mime: String = "image/jpeg",
    val mediaKeyB64: String,
    val filename: String? = null,
    val sizeBytes: Long = 0L,
    val durationMs: Long = 0L
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun encode(payload: MediaMessagePayload): String =
            json.encodeToString(serializer(), payload)

        fun decodeOrNull(plain: String): MediaMessagePayload? = runCatching {
            json.decodeFromString(serializer(), plain)
        }.getOrNull()

        fun isMediaPayload(plain: String): Boolean =
            plain.trimStart().startsWith("{") && decodeOrNull(plain) != null

        fun displayText(type: String, plain: String, failed: Boolean): String {
            if (failed) return plain
            val payload = decodeOrNull(plain)
            if (payload != null) {
                return payload.caption.ifBlank { fallbackCaption(type, payload.filename) }
            }
            if (type == "IMAGE") return "📷 Photo"
            if (type == "DOCUMENT") return "📄 Document"
            if (type == "AUDIO") return "🎤 Voice message"
            if (type == "VIDEO") return "🎬 Video"
            return plain
        }

        fun fallbackCaption(type: String, filename: String?): String = when (type) {
            "IMAGE" -> "📷 Photo"
            "DOCUMENT" -> "📄 ${filename ?: "Document"}"
            "AUDIO" -> "🎤 Voice message"
            "VIDEO" -> "🎬 Video"
            else -> filename ?: "Attachment"
        }
    }
}
