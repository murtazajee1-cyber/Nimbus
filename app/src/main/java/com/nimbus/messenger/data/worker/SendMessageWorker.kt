package com.nimbus.messenger.data.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.nimbus.messenger.BuildConfig
import com.nimbus.messenger.core.util.Ids
import com.nimbus.messenger.core.util.NimbusCloudLog
import com.nimbus.messenger.data.crypto.KeyManager
import com.nimbus.messenger.data.crypto.SenderMessageCopy
import com.nimbus.messenger.data.local.dao.ChatDao
import com.nimbus.messenger.data.local.dao.MessageDao
import com.nimbus.messenger.data.local.entity.MessageEntity
import com.nimbus.messenger.data.remote.supabase.SupabaseMessengerDataSource
import com.nimbus.messenger.data.util.AutoResponder
import com.nimbus.messenger.domain.model.MessageStatus
import com.nimbus.messenger.domain.model.MessageType
import kotlinx.coroutines.delay

/**
 * Delivery status ticks. AutoResponder only when [BuildConfig.DEMO_AUTO_REPLY] is true.
 */
class SendMessageWorker(
    context: Context,
    params: WorkerParameters,
    private val messageDao: MessageDao,
    private val chatDao: ChatDao,
    private val cloud: SupabaseMessengerDataSource,
    private val keyManager: KeyManager
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val messageId = inputData.getString(WorkKeys.KEY_MESSAGE_ID) ?: return Result.failure()
        val message = messageDao.getById(messageId) ?: return Result.success()

        NimbusCloudLog.step("SendMessageWorker start messageId=$messageId status=${message.status}")

        if (message.status == MessageStatus.SENDING.name || message.status == MessageStatus.FAILED.name) {
            if (cloud.isReady && message.ciphertext != null) {
                val upload = cloud.insertEncryptedMessage(
                    message,
                    message.ciphertext,
                    message.messageType ?: "WHISPER",
                    message.ratchetHeader.orEmpty(),
                    message.mediaKeyCiphertext,
                    SenderMessageCopy.seal(SenderMessageCopy.plainForSeal(message), keyManager)
                )
                val alreadyOnServer = upload.isFailure &&
                    isDuplicateKey(upload.exceptionOrNull())
                if (upload.isFailure && !alreadyOnServer) {
                    setStatus(message, MessageStatus.FAILED)
                    return Result.retry()
                }
                setStatus(message, MessageStatus.SENT)
            } else if (cloud.isReady) {
                delay(200)
                setStatus(message, MessageStatus.SENT)
            } else {
                delay(400)
                setStatus(message, MessageStatus.SENT)
            }
        }

        // Delivery/read ticks come from realtime (DELIVERED on receive, READ when peer opens chat).

        if (BuildConfig.DEMO_AUTO_REPLY) {
            val chat = chatDao.getById(message.chatId)
            val peerId = chat?.peerId
            if (peerId != null) {
                delay(AutoResponder.replyDelayMillis())
                messageDao.updateStatus(messageId, MessageStatus.READ.name)
                val replyText = AutoResponder.replyTo(message.text)
                val now = System.currentTimeMillis()
                val reply = MessageEntity(
                    id = Ids.random(),
                    chatId = message.chatId,
                    senderId = peerId,
                    text = replyText,
                    type = MessageType.TEXT.name,
                    status = MessageStatus.DELIVERED.name,
                    mediaUrl = null,
                    createdAt = now
                )
                messageDao.insert(reply)
                chatDao.updateLastMessage(
                    message.chatId, replyText, now, MessageStatus.DELIVERED.name, peerId
                )
                chatDao.bumpUnread(message.chatId, 1)
                NimbusCloudLog.info("DEMO AutoResponder reply (not used in firm mode)")
            }
        }
        return Result.success()
    }

    private suspend fun setStatus(message: MessageEntity, status: MessageStatus) {
        messageDao.updateStatusIfAdvanced(message.id, status.name)
        val chat = chatDao.getById(message.chatId) ?: return
        if (chat.lastMessageSenderId == message.senderId &&
            chat.lastMessageText == message.text.take(80)
        ) {
            chatDao.updateLastMessageStatus(message.chatId, status.name)
        } else {
            chatDao.updateLastMessage(
                message.chatId, message.text, message.createdAt, status.name, message.senderId
            )
        }
    }

    private fun isDuplicateKey(err: Throwable?): Boolean {
        var t = err
        while (t != null) {
            if (t.message?.contains("duplicate key", ignoreCase = true) == true) return true
            if (t.message?.contains("23505") == true) return true
            t = t.cause
        }
        return false
    }
}
