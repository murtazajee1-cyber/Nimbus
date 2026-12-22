package com.nimbus.messenger.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Wire models for the (optional) REST backend. They are intentionally decoupled
 * from the domain and Room models so the network schema can evolve independently.
 */
@Serializable
data class MessageDto(
    @SerialName("id") val id: String,
    @SerialName("chat_id") val chatId: String,
    @SerialName("sender_id") val senderId: String,
    @SerialName("text") val text: String,
    @SerialName("type") val type: String = "TEXT",
    @SerialName("media_url") val mediaUrl: String? = null,
    @SerialName("created_at") val createdAt: Long
)

@Serializable
data class SendMessageRequest(
    @SerialName("chat_id") val chatId: String,
    @SerialName("sender_id") val senderId: String,
    @SerialName("text") val text: String
)

/** Envelope exchanged over the realtime WebSocket channel. */
@Serializable
data class SocketEnvelope(
    @SerialName("event") val event: String,
    @SerialName("chat_id") val chatId: String? = null,
    @SerialName("sender_id") val senderId: String? = null,
    @SerialName("text") val text: String? = null,
    @SerialName("ts") val ts: Long = 0L
)
