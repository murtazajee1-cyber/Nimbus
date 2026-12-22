package com.nimbus.messenger.data.remote.realtime

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class TypingBroadcast(
    @SerialName("chat_id") val chatId: String,
    @SerialName("user_id") val userId: String,
    val typing: Boolean = true,
    /** "typing" or "recording" */
    val activity: String = "typing"
)
