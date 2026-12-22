package com.nimbus.messenger.core.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.content.getSystemService

object NimbusNotifications {
    const val CHANNEL_MESSAGES = "nimbus_messages_v3"
    const val CHANNEL_CONNECTION = "nimbus_connection_v2"

    const val CONNECTION_NOTIFICATION_ID = 42
    const val EXTRA_CHAT_ID = "extra_chat_id"
    const val EXTRA_SENDER_NAME = "extra_sender_name"

    const val ACTION_REPLY = "com.nimbus.messenger.NOTIFY_REPLY"
    const val ACTION_MARK_READ = "com.nimbus.messenger.NOTIFY_MARK_READ"
    const val ACTION_DISMISSED = "com.nimbus.messenger.NOTIFY_DISMISSED"
    const val KEY_REPLY_TEXT = "key_reply_text"

    fun messageNotificationId(chatId: String): Int =
        10_000 + (chatId.hashCode() and 0x7FFF_FFFF) % 50_000

    fun registerChannels(context: Context) {
        val manager = context.getSystemService<NotificationManager>() ?: return

        // Recreate channels so importance / lock-screen settings apply on Android 8–12.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { manager.deleteNotificationChannel("nimbus_messages") }
            runCatching { manager.deleteNotificationChannel("nimbus_messages_v2") }
            runCatching { manager.deleteNotificationChannel("nimbus_connection") }
        }

        val messages = NotificationChannel(
            CHANNEL_MESSAGES,
            "Messages",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "New message notifications"
            setShowBadge(true)
            enableVibration(true)
            enableLights(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setBypassDnd(false)
        }

        val connection = NotificationChannel(
            CHANNEL_CONNECTION,
            "Connection",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Realtime connection status"
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_SECRET
        }

        manager.createNotificationChannel(messages)
        manager.createNotificationChannel(connection)
    }
}
