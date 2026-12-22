package com.nimbus.messenger.data.remote.api

import com.nimbus.messenger.data.remote.dto.MessageDto
import com.nimbus.messenger.data.remote.dto.SendMessageRequest
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * REST surface for the messaging backend. In this learning build the app runs
 * offline-first against Room, but the interface + Retrofit wiring are complete so
 * a real endpoint (or Supabase PostgREST) can be dropped in via [NetworkConfig].
 */
interface NimbusApi {

    @GET("chats/{chatId}/messages")
    suspend fun getMessages(
        @Path("chatId") chatId: String,
        @Query("after") afterTimestamp: Long = 0L
    ): List<MessageDto>

    @POST("messages")
    suspend fun sendMessage(@Body body: SendMessageRequest): MessageDto
}
