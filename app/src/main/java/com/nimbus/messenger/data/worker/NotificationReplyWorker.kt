package com.nimbus.messenger.data.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.nimbus.messenger.core.notification.MessageNotificationHelper
import com.nimbus.messenger.core.util.NimbusCloudLog
import com.nimbus.messenger.domain.repository.ChatRepository

/**
 * Sends a reply started from a notification action.
 * Must not run inside [BroadcastReceiver.goAsync] — that is time-limited and often
 * kills encrypt+upload before the peer ever sees the message.
 */
class NotificationReplyWorker(
    context: Context,
    params: WorkerParameters,
    private val chatRepository: ChatRepository,
    private val notificationHelper: MessageNotificationHelper
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val chatId = inputData.getString(WorkKeys.KEY_CHAT_ID) ?: return Result.failure()
        val text = inputData.getString(WorkKeys.KEY_REPLY_TEXT)?.trim().orEmpty()
        val peerName = inputData.getString(WorkKeys.KEY_SENDER_NAME).orEmpty()
        if (text.isBlank()) return Result.failure()

        return try {
            NimbusCloudLog.step("NotificationReplyWorker → sendText chat=$chatId")
            chatRepository.sendText(chatId, text)
            runCatching { chatRepository.markChatRead(chatId) }
            notificationHelper.showReplySent(chatId, peerName, text)
            NimbusCloudLog.ok("NotificationReplyWorker sent chat=$chatId")
            Result.success()
        } catch (t: Throwable) {
            NimbusCloudLog.fail("NotificationReplyWorker failed", t)
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}
