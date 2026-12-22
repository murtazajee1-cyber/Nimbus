package com.nimbus.messenger.data.push

import com.nimbus.messenger.core.lifecycle.AppVisibility
import com.nimbus.messenger.core.navigation.ActiveConversationTracker
import com.nimbus.messenger.core.notification.MessageNotificationHelper
import com.nimbus.messenger.core.util.NimbusCloudLog
import com.nimbus.messenger.data.local.dao.ChatDao
import com.nimbus.messenger.data.local.dao.UserDao
import com.nimbus.messenger.data.preferences.UserPreferencesDataSource
import com.nimbus.messenger.domain.model.MessageType
import kotlinx.coroutines.flow.first

class InboundMessageNotifier(
    private val appVisibility: AppVisibility,
    private val prefs: UserPreferencesDataSource,
    private val userDao: UserDao,
    private val chatDao: ChatDao,
    private val notificationHelper: MessageNotificationHelper
) {
    suspend fun onInboundMessage(
        messageId: String,
        chatId: String,
        senderId: String,
        messageType: String,
        decryptFailed: Boolean,
        previewText: String
    ) {
        val settings = prefs.preferences.first()
        if (!settings.isLoggedIn) return
        // Listener / stay-connected implies the user wants alerts (no Firebase path).
        if (!settings.messageNotificationsEnabled && !settings.keepConnected) {
            NimbusCloudLog.info("Skip notify — alerts disabled in settings")
            return
        }

        val chat = chatDao.getById(chatId)
        if (chat != null && chat.mutedUntil > System.currentTimeMillis()) {
            NimbusCloudLog.info("Skip notify — chat $chatId muted")
            return
        }

        val foreground = appVisibility.isForeground.value
        val viewingChat = ActiveConversationTracker.activeChatId.value == chatId
        // Only suppress when the user is actively looking at that thread.
        if (foreground && viewingChat) {
            NimbusCloudLog.info("Skip notify — chat $chatId open in foreground")
            return
        }

        val senderName = userDao.getById(senderId)?.displayName
            ?: userDao.getById(senderId)?.phoneNumber
            ?: "New message"
        val title = if (chat?.isGroup == true) "$senderName · ${chat.title}" else senderName
        val preview = when {
            decryptFailed -> "Encrypted message"
            messageType == MessageType.IMAGE.name -> "Photo"
            messageType == MessageType.DOCUMENT.name -> "Document"
            messageType == MessageType.AUDIO.name -> "Voice message"
            messageType == MessageType.VIDEO.name -> "Video"
            messageType == MessageType.SYSTEM.name -> previewText.take(120)
            previewText.isBlank() -> "New message"
            else -> previewText.take(120)
        }

        val shown = notificationHelper.showNewMessage(
            messageId = messageId,
            chatId = chatId,
            senderName = title,
            preview = preview
        )
        if (shown) {
            NimbusCloudLog.ok("Notification shown chat=$chatId id=$messageId")
        } else {
            NimbusCloudLog.warn("Notification NOT shown chat=$chatId id=$messageId (permission/channel?)")
        }
    }
}
