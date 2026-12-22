package com.nimbus.messenger.data.crypto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Optional JSON wrapped inside the E2E plaintext so quoted-reply metadata
 * travels with the ciphertext (not as a separate cleartext field).
 * Legacy messages remain raw UTF-8 strings.
 */
@Serializable
data class TextBodyEnvelope(
    val nimbus: String = KIND,
    val body: String,
    val replyTo: String? = null,
    val mentions: List<String> = emptyList()
) {
    companion object {
        const val KIND = "reply"
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun encode(body: String, replyToId: String?, mentionIds: List<String> = emptyList()): String {
            if (replyToId.isNullOrBlank() && mentionIds.isEmpty()) return body
            return json.encodeToString(
                serializer(),
                TextBodyEnvelope(body = body, replyTo = replyToId, mentions = mentionIds)
            )
        }

        fun parse(plain: String): Parsed {
            val trimmed = plain.trim()
            if (!trimmed.startsWith("{")) {
                return Parsed(body = plain, replyToId = null, mentionIds = emptyList())
            }
            if (MediaMessagePayload.isMediaPayload(plain)) {
                return Parsed(body = plain, replyToId = null, mentionIds = emptyList())
            }
            val envelope = runCatching {
                json.decodeFromString(serializer(), plain)
            }.getOrNull()
            return if (envelope != null && envelope.nimbus == KIND) {
                Parsed(body = envelope.body, replyToId = envelope.replyTo, mentionIds = envelope.mentions)
            } else {
                Parsed(body = plain, replyToId = null, mentionIds = emptyList())
            }
        }
    }

    data class Parsed(val body: String, val replyToId: String?, val mentionIds: List<String> = emptyList())
}
