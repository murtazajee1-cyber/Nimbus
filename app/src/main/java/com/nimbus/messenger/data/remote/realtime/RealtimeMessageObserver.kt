package com.nimbus.messenger.data.remote.realtime

import androidx.room.withTransaction
import com.nimbus.messenger.core.util.CloudTime
import com.nimbus.messenger.core.util.NimbusCloudLog
import com.nimbus.messenger.data.crypto.MediaMessagePayload
import com.nimbus.messenger.data.mapper.InboundMessageCompose
import com.nimbus.messenger.data.local.NimbusDatabase
import com.nimbus.messenger.data.local.dao.ChatDao
import com.nimbus.messenger.data.local.dao.MessageDao
import com.nimbus.messenger.data.local.entity.MessageEntity
import com.nimbus.messenger.data.remote.supabase.SupabaseMessageRow
import com.nimbus.messenger.data.remote.supabase.SupabaseMessengerDataSource
import com.nimbus.messenger.domain.model.MessageStatus
import com.nimbus.messenger.domain.model.MessageType
import com.nimbus.messenger.domain.repository.ChatRepository
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.decodeRecord
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

class RealtimeMessageObserver(
    private val supabase: SupabaseClient,
    private val messageDao: MessageDao,
    private val chatDao: ChatDao,
    private val cloud: SupabaseMessengerDataSource,
    private val chatRepository: ChatRepository,
    private val database: NimbusDatabase,
    private val inboundNotifier: com.nimbus.messenger.data.push.InboundMessageNotifier
) {
    private var job: Job? = null
    private var scope: CoroutineScope? = null

    fun start(scope: CoroutineScope, currentUserId: String) {
        stop()
        this.scope = scope
        NimbusCloudLog.step("Realtime subscribe → public.messages")
        job = scope.launch {
            // Retry loop — WebSockets often drop when the screen turns off.
            while (isActive) {
                try {
                    val channel = supabase.channel("messages-realtime-${currentUserId.take(8)}")
                    val flowJob = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
                        table = "messages"
                    }.onEach { action ->
                        when (action) {
                            is PostgresAction.Insert ->
                                handleRow(action.decodeRecord<SupabaseMessageRow>(), currentUserId)
                            is PostgresAction.Update ->
                                handleRow(action.decodeRecord<SupabaseMessageRow>(), currentUserId)
                            is PostgresAction.Delete -> {
                                val id = realtimeRecordId(action.oldRecord)
                                if (!id.isNullOrBlank()) {
                                    NimbusCloudLog.info("Realtime DELETE id=$id")
                                    applyRemoteTombstone(id, messageDao.getById(id)?.chatId)
                                }
                            }
                            else -> Unit
                        }
                    }.launchIn(this)

                    supabase.realtime.connect()
                    channel.subscribe(blockUntilSubscribed = true)
                    NimbusCloudLog.ok("Realtime subscribed to messages")
                    // Stay until cancelled; on failure outer loop reconnects.
                    flowJob.join()
                } catch (t: Throwable) {
                    if (!isActive) break
                    NimbusCloudLog.fail("Realtime subscribe failed — retry in 5s", t)
                    delay(5_000)
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        scope = null
    }

    private suspend fun handleRow(row: SupabaseMessageRow, currentUserId: String) {
        val id = row.id ?: return
        if (chatDao.getById(row.chatId) == null) {
            chatRepository.ensureChatFromCloud(row.chatId)
        }
        val targetChatId = chatRepository.resolveCanonicalChatId(row.chatId)
        if (chatDao.getById(targetChatId) == null) {
            NimbusCloudLog.info("Realtime skip id=$id — chat $targetChatId not local")
            return
        }

        if (row.isCloudTombstone()) {
            applyRemoteTombstone(id, targetChatId, row)
            return
        }

        // Own outgoing: apply delivery/read ticks only — no full list refresh.
        if (row.senderId == currentUserId) {
            applyOutgoingTick(id, targetChatId, row.status ?: MessageStatus.SENT.name)
            return
        }

        val existing = messageDao.getById(id)
        if (existing != null) {
            if (row.isCloudTombstone()) {
                applyRemoteTombstone(id, targetChatId, row)
                return
            }
            handleExistingInbound(existing, row, targetChatId, currentUserId)
            return
        }

        NimbusCloudLog.step("Realtime inbound id=$id from=${row.senderId} → chat=$targetChatId")
        val (rawPlain, failed) = decryptRow(row)
        val typeName = row.type.ifBlank { MessageType.TEXT.name }
        val (plain, replyTo) = InboundMessageCompose.displayAndReply(
            rawPlain, typeName, failed, row.replyToId
        )
        val replyPreview = replyTo?.let { InboundMessageCompose.quotePreview(messageDao.getById(it)) }
        val preview = if (failed) "Encrypted message" else plain.take(80)
        val entity = MessageEntity(
            id = id,
            chatId = targetChatId,
            senderId = row.senderId,
            text = plain,
            type = typeName,
            status = MessageStatus.DELIVERED.name,
            mediaUrl = row.mediaUrl,
            createdAt = parseTs(row.createdAt),
            ciphertext = row.ciphertext,
            messageType = row.messageType,
            ratchetHeader = row.ratchetHeader,
            mediaKeyCiphertext = row.mediaKeyCiphertext,
            decryptFailed = failed,
            replyToId = replyTo,
            replyPreview = replyPreview
        )
        database.withTransaction {
            messageDao.insert(entity)
            applyInboundListPreview(
                chatId = targetChatId,
                text = preview,
                at = entity.createdAt,
                status = MessageStatus.DELIVERED.name,
                senderId = row.senderId,
                unreadDelta = 1
            )
        }

        // Ack delivery so sender sees double ticks (async — no extra local list writes).
        scope?.launch {
            cloud.updateMessageStatus(id, MessageStatus.DELIVERED.name)
                .onSuccess { NimbusCloudLog.ok("Delivery ack → DELIVERED id=$id") }
                .onFailure { NimbusCloudLog.warn("Delivery ack failed id=$id: ${it.message}") }
            if (!failed) {
                runCatching {
                    chatRepository.ensureOwnerCopyUploaded(id, rawPlain.ifBlank { plain })
                }
            }
        }

        NimbusCloudLog.ok("Realtime stored inbound id=$id decryptFailed=$failed")
        inboundNotifier.onInboundMessage(
            messageId = id,
            chatId = targetChatId,
            senderId = row.senderId,
            messageType = entity.type,
            decryptFailed = failed,
            previewText = preview
        )
    }

    private suspend fun handleExistingInbound(
        existing: MessageEntity,
        row: SupabaseMessageRow,
        targetChatId: String,
        currentUserId: String
    ) {
        var chatTouched = false
        if (existing.decryptFailed && !row.ciphertext.isNullOrBlank()) {
            val (plain, failed) = decryptRow(row)
            if (!failed) {
                val text = MediaMessagePayload.displayText(
                    row.type.ifBlank { MessageType.TEXT.name },
                    plain,
                    failed = false
                )
                database.withTransaction {
                    messageDao.insert(
                        existing.copy(
                            text = text,
                            decryptFailed = false,
                            ciphertext = row.ciphertext,
                            messageType = row.messageType,
                            ratchetHeader = row.ratchetHeader
                        )
                    )
                    chatDao.updateLastMessage(
                        targetChatId,
                        text.take(80),
                        existing.createdAt,
                        MessageStatus.DELIVERED.name,
                        row.senderId
                    )
                }
                chatTouched = true
                scope?.launch {
                    runCatching { chatRepository.ensureOwnerCopyUploaded(existing.id, plain) }
                }
            }
        }
        val status = row.status ?: existing.status
        if (status != existing.status && messageDao.updateStatusIfAdvanced(existing.id, status) > 0) {
            if (row.senderId == currentUserId) {
                val chat = chatDao.getById(targetChatId) ?: return
                if (chat.lastMessageSenderId == row.senderId) {
                    chatDao.updateLastMessageStatus(targetChatId, status)
                }
            }
        } else if (!chatTouched) {
            // Ignore duplicate UPDATE echoes (delivery ack, status sync) — prevents list blink.
        }
    }

    private suspend fun applyOutgoingTick(messageId: String, chatId: String, status: String) {
        if (messageDao.updateStatusIfAdvanced(messageId, status) <= 0) return
        val msg = messageDao.getById(messageId) ?: return
        val chat = chatDao.getById(chatId) ?: return
        if (chat.lastMessageSenderId == msg.senderId &&
            chat.lastMessageText == msg.text.take(80)
        ) {
            chatDao.updateLastMessageStatus(chatId, status)
        }
        NimbusCloudLog.info("Outgoing tick id=$messageId → $status")
    }

    private suspend fun applyRemoteTombstone(
        id: String,
        chatId: String?,
        row: SupabaseMessageRow? = null
    ) {
        val existing = messageDao.getById(id)
        val targetChatId = chatId ?: existing?.chatId ?: row?.chatId
        if (existing != null) {
            messageDao.markDeletedForEveryone(id)
        } else if (row != null && targetChatId != null) {
            messageDao.insert(
                MessageEntity(
                    id = id,
                    chatId = targetChatId,
                    senderId = row.senderId,
                    text = "This message was deleted",
                    type = MessageType.SYSTEM.name,
                    status = MessageStatus.READ.name,
                    mediaUrl = null,
                    createdAt = parseTs(row.createdAt),
                    deletedForEveryone = true
                )
            )
        }
        if (!targetChatId.isNullOrBlank()) {
            val latest = messageDao.getLatestForChat(targetChatId)
            if (latest == null) {
                chatDao.updateLastMessage(targetChatId, "", 0L, null, null)
            } else {
                val preview = if (latest.deletedForEveryone) "This message was deleted" else latest.text.take(80)
                chatDao.updateLastMessage(
                    targetChatId, preview, latest.createdAt, latest.status, latest.senderId
                )
            }
        }
        NimbusCloudLog.ok("Applied delete-for-everyone tombstone id=$id")
    }

    private fun realtimeRecordId(record: kotlinx.serialization.json.JsonElement): String? {
        val obj = record as? JsonObject ?: return null
        val id = obj["id"] as? JsonPrimitive ?: return null
        return id.contentOrNull?.takeIf { it.isNotBlank() }
    }

    private suspend fun decryptRow(row: SupabaseMessageRow): Pair<String, Boolean> {
        val ct = row.ciphertext
        if (ct.isNullOrBlank()) return (row.text ?: "") to false
        return chatRepository.decryptInbound(row.senderId, ct, row.messageType)
    }

    private suspend fun applyInboundListPreview(
        chatId: String,
        text: String,
        at: Long,
        status: String?,
        senderId: String?,
        unreadDelta: Int
    ) {
        val peerId = chatDao.getById(chatId)?.peerId
        if (peerId != null) {
            chatDao.applyInboundPreviewForPeer(
                peerId = peerId,
                unreadChatId = chatId,
                text = text,
                at = at,
                status = status,
                senderId = senderId,
                unreadDelta = unreadDelta
            )
        } else {
            chatDao.applyInboundPreview(
                chatId = chatId,
                text = text,
                at = at,
                status = status,
                senderId = senderId,
                unreadDelta = unreadDelta
            )
        }
    }

    private fun parseTs(value: String?): Long = CloudTime.epochMillis(value)
}
