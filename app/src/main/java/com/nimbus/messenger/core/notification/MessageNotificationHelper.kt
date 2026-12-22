package com.nimbus.messenger.core.notification

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.nimbus.messenger.MainActivity
import com.nimbus.messenger.R
import com.nimbus.messenger.core.navigation.PendingNotificationNavigation
import com.nimbus.messenger.core.util.NimbusCloudLog
import java.util.concurrent.ConcurrentHashMap

class MessageNotificationHelper(private val context: Context) {

    private val recentIds = ConcurrentHashMap.newKeySet<String>()
    /** Lightweight MessagingStyle history so Reply looks like a chat thread. */
    private val historyByChat = ConcurrentHashMap<String, MutableList<NotifLine>>()

    /** @return true if a notification was posted */
    fun showNewMessage(
        messageId: String,
        chatId: String,
        senderName: String,
        preview: String
    ): Boolean {
        if (!recentIds.add(messageId)) return false
        if (!canPost()) {
            recentIds.remove(messageId)
            return false
        }

        appendHistory(chatId, senderName, preview, outgoing = false)
        return postConversation(chatId, senderName, alert = true)
    }

    /**
     * After an inline reply: keep the notification (WhatsApp-style) with peer + your reply
     * until the user swipes it away or taps Mark as read.
     */
    fun showReplySent(chatId: String, peerName: String, replyText: String) {
        if (!canPost()) return
        val trimmed = replyText.take(200)
        val list = historyByChat[chatId]
        val alreadyShown = list != null && synchronized(list) {
            list.lastOrNull()?.let { it.outgoing && it.text == trimmed } == true
        }
        if (!alreadyShown) {
            appendHistory(chatId, "You", replyText, outgoing = true)
        }
        postConversation(chatId, peerName.ifBlank { "Chat" }, alert = false)
    }

    fun clearChatHistory(chatId: String) {
        historyByChat.remove(chatId)
    }

    fun cancelChat(chatId: String) {
        NotificationManagerCompat.from(context)
            .cancel(NimbusNotifications.messageNotificationId(chatId))
        clearChatHistory(chatId)
    }

    fun cancelAll() {
        NotificationManagerCompat.from(context).cancelAll()
        recentIds.clear()
        historyByChat.clear()
    }

    private fun postConversation(
        chatId: String,
        peerName: String,
        alert: Boolean
    ): Boolean {
        val manager = NotificationManagerCompat.from(context)
        val launch = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(NimbusNotifications.EXTRA_CHAT_ID, chatId)
        }
        PendingNotificationNavigation.openChat(chatId)

        val contentPending = PendingIntent.getActivity(
            context,
            chatId.hashCode(),
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Clear local history when user swipes the notification away.
        val deletePending = PendingIntent.getBroadcast(
            context,
            chatId.hashCode() + 3,
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = NimbusNotifications.ACTION_DISMISSED
                putExtra(NimbusNotifications.EXTRA_CHAT_ID, chatId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val markReadPending = PendingIntent.getBroadcast(
            context,
            chatId.hashCode() + 1,
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = NimbusNotifications.ACTION_MARK_READ
                putExtra(NimbusNotifications.EXTRA_CHAT_ID, chatId)
                putExtra(NimbusNotifications.EXTRA_SENDER_NAME, peerName)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Reply needs MUTABLE so RemoteInput can write the typed text into the Intent.
        val replyPending = PendingIntent.getBroadcast(
            context,
            chatId.hashCode() + 2,
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = NimbusNotifications.ACTION_REPLY
                putExtra(NimbusNotifications.EXTRA_CHAT_ID, chatId)
                putExtra(NimbusNotifications.EXTRA_SENDER_NAME, peerName)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )

        val remoteInput = RemoteInput.Builder(NimbusNotifications.KEY_REPLY_TEXT)
            .setLabel("Reply")
            .build()

        val replyAction = NotificationCompat.Action.Builder(
            R.drawable.ic_stat_notify,
            "Reply",
            replyPending
        )
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(true)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .extend(
                NotificationCompat.Action.WearableExtender()
                    .setHintDisplayActionInline(true)
            )
            .build()

        val markReadAction = NotificationCompat.Action.Builder(
            R.drawable.ic_stat_notify,
            "Mark as read",
            markReadPending
        )
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
            .setShowsUserInterface(false)
            .build()

        val you = Person.Builder().setName("You").setKey("self").build()
        val peer = Person.Builder().setName(peerName.ifBlank { "Contact" }).setKey(chatId).build()
        val style = NotificationCompat.MessagingStyle(you)
            .setConversationTitle(peerName)
            .setGroupConversation(false)

        val lines = historyByChat[chatId].orEmpty().takeLast(MAX_HISTORY)
        if (lines.isEmpty()) {
            style.addMessage("New message", System.currentTimeMillis(), peer)
        } else {
            lines.forEach { line ->
                style.addMessage(
                    line.text,
                    line.timestamp,
                    if (line.outgoing) you else peer
                )
            }
        }

        val lastText = lines.lastOrNull()?.text ?: "New message"
        val builder = NotificationCompat.Builder(context, NimbusNotifications.CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(peerName)
            .setContentText(lastText)
            .setStyle(style)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setDeleteIntent(deletePending)
            .setContentIntent(contentPending)
            .addAction(replyAction)
            .addAction(markReadAction)
            .setShortcutId(chatId)
            // Helps heads-up / shade visibility on Android 8–12.
            .setTicker("$peerName: $lastText")

        if (alert) {
            builder.setDefaults(NotificationCompat.DEFAULT_ALL)
            builder.setVibrate(longArrayOf(0, 250, 150, 250))
        } else {
            builder.setSilent(true)
        }

        return try {
            manager.notify(NimbusNotifications.messageNotificationId(chatId), builder.build())
            true
        } catch (t: SecurityException) {
            NimbusCloudLog.fail("notify() blocked", t)
            false
        }
    }

    private fun appendHistory(chatId: String, name: String, text: String, outgoing: Boolean) {
        val list = historyByChat.getOrPut(chatId) { mutableListOf() }
        synchronized(list) {
            list.add(
                NotifLine(
                    name = name,
                    text = text.take(200),
                    timestamp = System.currentTimeMillis(),
                    outgoing = outgoing
                )
            )
            while (list.size > MAX_HISTORY) list.removeAt(0)
        }
    }

    private fun canPost(): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) {
            NimbusCloudLog.warn("Notifications disabled in system settings")
            return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                NimbusCloudLog.warn("POST_NOTIFICATIONS not granted")
                return false
            }
        }
        return true
    }

    private data class NotifLine(
        val name: String,
        val text: String,
        val timestamp: Long,
        val outgoing: Boolean
    )

    companion object {
        private const val MAX_HISTORY = 6
    }
}
