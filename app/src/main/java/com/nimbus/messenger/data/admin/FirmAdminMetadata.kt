package com.nimbus.messenger.data.admin

import com.nimbus.messenger.core.util.NimbusCloudLog
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Firm admin helpers: metadata-only (who messaged whom / when). Cannot decrypt content.
 */
class FirmAdminMetadata(private val client: SupabaseClient) {

    @Serializable
    data class AuditRow(
        val id: Long? = null,
        @SerialName("chat_id") val chatId: String? = null,
        @SerialName("sender_id") val senderId: String? = null,
        @SerialName("message_id") val messageId: String? = null,
        val event: String,
        @SerialName("created_at") val createdAt: String? = null
    )

    suspend fun fetchRecentAudit(limit: Int = 50): Result<List<AuditRow>> = runCatching {
        NimbusCloudLog.step("Admin metadata audit fetch (no plaintext)")
        client.from("message_audit")
            .select()
            .decodeList<AuditRow>()
            .take(limit)
    }

    suspend fun listActiveDevices(): Result<List<DeviceMeta>> = runCatching {
        client.from("devices").select().decodeList<DeviceMeta>()
    }
}

@Serializable
data class DeviceMeta(
    @SerialName("user_id") val userId: String,
    @SerialName("device_id") val deviceId: Int,
    @SerialName("device_name") val deviceName: String? = null,
    val revoked: Boolean = false
)
