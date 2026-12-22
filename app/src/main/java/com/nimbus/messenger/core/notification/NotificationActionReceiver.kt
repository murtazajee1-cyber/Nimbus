package com.nimbus.messenger.core.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.nimbus.messenger.core.util.NimbusCloudLog
import com.nimbus.messenger.data.worker.NotificationReplyWorker
import com.nimbus.messenger.data.worker.WorkKeys
import com.nimbus.messenger.domain.repository.ChatRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Handles inline **Reply**, **Mark as read**, and swipe-dismiss from message notifications.
 * Reply is handed to [NotificationReplyWorker] so encrypt+upload is not killed by
 * BroadcastReceiver time limits.
 */
class NotificationActionReceiver : BroadcastReceiver(), KoinComponent {

    private val chatRepository: ChatRepository by inject()
    private val notificationHelper: MessageNotificationHelper by inject()

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent == null) return
        val chatId = intent.getStringExtra(NimbusNotifications.EXTRA_CHAT_ID) ?: return
        val senderName = intent.getStringExtra(NimbusNotifications.EXTRA_SENDER_NAME).orEmpty()

        when (intent.action) {
            NimbusNotifications.ACTION_DISMISSED -> {
                notificationHelper.clearChatHistory(chatId)
                return
            }

            NimbusNotifications.ACTION_REPLY -> {
                val reply = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(NimbusNotifications.KEY_REPLY_TEXT)
                    ?.toString()
                    ?.trim()
                    .orEmpty()
                if (reply.isBlank()) return

                // Keep shade updated immediately; WorkManager completes Room + cloud send.
                notificationHelper.showReplySent(chatId, senderName, reply)

                val request = OneTimeWorkRequestBuilder<NotificationReplyWorker>()
                    .setInputData(
                        workDataOf(
                            WorkKeys.KEY_CHAT_ID to chatId,
                            WorkKeys.KEY_REPLY_TEXT to reply,
                            WorkKeys.KEY_SENDER_NAME to senderName
                        )
                    )
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .build()
                    )
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .build()

                WorkManager.getInstance(context).enqueueUniqueWork(
                    "${WorkKeys.NOTIFICATION_REPLY_WORK}_${chatId}_${reply.hashCode()}",
                    ExistingWorkPolicy.KEEP,
                    request
                )
                NimbusCloudLog.step("Notification reply enqueued chat=$chatId")
            }

            NimbusNotifications.ACTION_MARK_READ -> {
                val pending = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        chatRepository.markChatRead(chatId)
                        notificationHelper.cancelChat(chatId)
                        NimbusCloudLog.ok("Notification mark-read chat=$chatId")
                    } catch (t: Throwable) {
                        NimbusCloudLog.fail("Notification mark-read failed", t)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }
}
