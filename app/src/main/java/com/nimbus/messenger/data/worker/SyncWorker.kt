package com.nimbus.messenger.data.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.nimbus.messenger.core.util.NimbusCloudLog
import com.nimbus.messenger.data.local.dao.ChatDao
import com.nimbus.messenger.data.preferences.UserPreferencesDataSource
import com.nimbus.messenger.data.push.InboundMessageNotifier
import com.nimbus.messenger.data.remote.NetworkConfig
import com.nimbus.messenger.domain.repository.ChatRepository
import kotlinx.coroutines.flow.first

/**
 * Catch-up when the Realtime foreground service was killed (OEM battery savers).
 * Pulls cloud messages; notifies for chats that gained unread while we were offline.
 */
class SyncWorker(
    context: Context,
    params: WorkerParameters,
    private val chatRepository: ChatRepository,
    private val chatDao: ChatDao,
    private val prefs: UserPreferencesDataSource,
    private val inboundNotifier: InboundMessageNotifier
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        return try {
            if (!NetworkConfig.isConfigured) return Result.success()
            val snap = prefs.preferences.first()
            if (!snap.isLoggedIn || !snap.messageNotificationsEnabled) {
                return Result.success()
            }

            val before = chatDao.getAllChats().associate { it.id to it.unreadCount }

            NimbusCloudLog.step("SyncWorker → syncChats + syncFromCloud")
            runCatching { chatRepository.syncChatsFromCloud(repairDuplicates = false) }
            runCatching { chatRepository.syncFromCloud() }

            val after = chatDao.getAllChats()
            for (chat in after) {
                val prev = before[chat.id] ?: 0
                if (chat.unreadCount > prev) {
                    inboundNotifier.onInboundMessage(
                        messageId = "sync-${chat.id}-${chat.lastMessageAt}",
                        chatId = chat.id,
                        senderId = chat.peerId ?: chat.lastMessageSenderId.orEmpty(),
                        messageType = "TEXT",
                        decryptFailed = false,
                        previewText = chat.lastMessageText.ifBlank { "New message" }
                    )
                }
            }
            Result.success()
        } catch (t: Throwable) {
            NimbusCloudLog.fail("SyncWorker error", t)
            Result.retry()
        }
    }
}
