package com.nimbus.messenger.data.push

import com.nimbus.messenger.core.util.NimbusCloudLog
import com.nimbus.messenger.data.local.dao.MessageDao
import com.nimbus.messenger.data.preferences.UserPreferencesDataSource
import com.nimbus.messenger.domain.repository.ChatRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex

/**
 * Pulls messages from Supabase while the foreground listener runs.
 * Covers the common case where the Realtime WebSocket stalls with the screen off
 * (no Firebase) — same path that works when the user opens the app.
 */
class MessageInboxPoller(
    private val chatRepository: ChatRepository,
    private val messageDao: MessageDao,
    private val prefs: UserPreferencesDataSource,
    private val inboundNotifier: InboundMessageNotifier
) {
    private val pollMutex = Mutex()

    /** Does nothing if a poll is already running; the next one picks up anything it missed. */
    suspend fun pollOnce() {
        if (!pollMutex.tryLock()) return
        try {
            poll()
        } finally {
            pollMutex.unlock()
        }
    }

    private suspend fun poll() {
        val session = prefs.preferences.first()
        val uid = session.currentUserId ?: return
        val beforeIds = messageDao.getAllIds().toHashSet()

        runCatching { chatRepository.syncFromCloud() }
            .onFailure { NimbusCloudLog.fail("Inbox poll sync failed", it) }

        val newIds = messageDao.getAllIds().filter { it !in beforeIds }
        if (newIds.isEmpty()) return

        val rows = messageDao.getByIds(newIds)
        var notified = 0
        for (msg in rows) {
            if (msg.senderId == uid) continue
            if (!shouldNotifyPolledMessage(msg.createdAt, session.signedInAt)) continue
            inboundNotifier.onInboundMessage(
                messageId = msg.id,
                chatId = msg.chatId,
                senderId = msg.senderId,
                messageType = msg.type,
                decryptFailed = msg.decryptFailed,
                previewText = msg.text.ifBlank { "New message" }
            )
            notified++
        }
        if (notified > 0) {
            NimbusCloudLog.ok("Inbox poll notified $notified new message(s)")
        }
    }
}

/** Allows for clock differences between the sender's phone and this one. */
private const val CLOCK_SKEW_MS = 2 * 60 * 1000L

/** Messages from before this device signed in are history being downloaded, not new messages. */
internal fun shouldNotifyPolledMessage(createdAt: Long, signedInAt: Long): Boolean =
    createdAt >= signedInAt - CLOCK_SKEW_MS
