package com.nimbus.messenger.data.crypto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class GroupFanoutEnvelope(
    val kind: String = KIND,
    val copies: Map<String, MessageEnvelope> = emptyMap()
) {
    companion object {
        const val KIND = "GROUP_FANOUT"
        const val MESSAGE_TYPE = "GROUP_FANOUT"
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun encode(copies: Map<String, MessageEnvelope>): String =
            json.encodeToString(serializer(), GroupFanoutEnvelope(copies = copies))

        fun isFanout(ciphertext: String?, cloudMessageType: String?): Boolean {
            if (cloudMessageType == MESSAGE_TYPE) return true
            val trimmed = ciphertext?.trim().orEmpty()
            if (!trimmed.startsWith("{")) return false
            return runCatching {
                json.parseToJsonElement(trimmed).jsonObject["kind"]?.jsonPrimitive?.content == KIND
            }.getOrDefault(false)
        }

        fun copyFor(ciphertext: String, userId: String): MessageEnvelope? {
            val envelope = runCatching {
                json.decodeFromString(serializer(), ciphertext)
            }.getOrNull() ?: return null
            return envelope.copies[userId]
        }
    }
}
