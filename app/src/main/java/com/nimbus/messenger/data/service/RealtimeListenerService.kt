package com.nimbus.messenger.data.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.nimbus.messenger.MainActivity
import com.nimbus.messenger.R
import com.nimbus.messenger.core.notification.NimbusNotifications
import com.nimbus.messenger.core.util.NimbusCloudLog
import com.nimbus.messenger.data.preferences.UserPreferencesDataSource
import com.nimbus.messenger.data.push.MessageInboxPoller
import com.nimbus.messenger.data.remote.realtime.RealtimeMessageObserver
import com.nimbus.messenger.domain.repository.PresenceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * Locked-screen delivery without Firebase:
 * 1) Supabase Realtime subscription (fast path)
 * 2) Periodic inbox poll (reliable when WebSocket stalls with screen off)
 *
 * Survives swipe-from-Recents via [onTaskRemoved] + [ListenerRestarter]
 * (critical on Android 12 and below).
 */
class RealtimeListenerService : Service() {

    private val prefs: UserPreferencesDataSource by inject()
    private val realtime: RealtimeMessageObserver by inject()
    private val presenceRepository: PresenceRepository by inject()
    private val inboxPoller: MessageInboxPoller by inject()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        // Must call startForeground quickly (Android 8+ / 12 background limits).
        startForegroundListening("Connecting…")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        scope.launch {
            val userId = prefs.preferences.first().currentUserId
            if (userId.isNullOrBlank()) {
                NimbusCloudLog.warn("RealtimeListenerService — no user, stopping")
                stopSelf()
                return@launch
            }
            startForegroundListening("Listening for messages")
            runCatching {
                realtime.start(scope, userId)
                presenceRepository.start(scope, userId)
                NimbusCloudLog.ok("RealtimeListenerService listening as $userId")
            }.onFailure {
                NimbusCloudLog.fail("RealtimeListenerService start failed", it)
                startForegroundListening("Waiting for network…")
            }
            startInboxPolling()
            runCatching { inboxPoller.pollOnce() }
        }
        return START_STICKY
    }

    /**
     * User swiped the app from Recents. On many Android ≤12 OEMs the process is killed
     * unless we explicitly reschedule the listener.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        NimbusCloudLog.warn("RealtimeListenerService onTaskRemoved — scheduling restart")
        ListenerRestarter.schedule(applicationContext)
        super.onTaskRemoved(rootIntent)
    }

    private fun startInboxPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive) {
                delay(POLL_INTERVAL_MS)
                runCatching { inboxPoller.pollOnce() }
                    .onFailure { NimbusCloudLog.fail("Inbox poll loop error", it) }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        NimbusCloudLog.info("RealtimeListenerService stopped")
        pollJob?.cancel()
        runCatching { presenceRepository.stop() }
        runCatching { realtime.stop() }
        scope.cancel()
        if (allowAutoRestart) {
            ListenerRestarter.schedule(applicationContext, delayMs = 1_500L)
        }
        super.onDestroy()
    }

    private fun startForegroundListening(statusText: String) {
        ServiceCompat.startForeground(
            this,
            NimbusNotifications.CONNECTION_NOTIFICATION_ID,
            buildNotification(statusText),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
        )
    }

    private fun buildNotification(statusText: String): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, NimbusNotifications.CHANNEL_CONNECTION)
            .setContentTitle("Nimbus")
            .setContentText(statusText)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setOngoing(true)
            .setContentIntent(open)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val POLL_INTERVAL_MS = 5_000L

        @Volatile
        private var allowAutoRestart: Boolean = true

        fun start(context: Context) {
            allowAutoRestart = true
            ContextCompat.startForegroundService(
                context,
                Intent(context, RealtimeListenerService::class.java)
            )
        }

        fun stop(context: Context) {
            allowAutoRestart = false
            context.stopService(Intent(context, RealtimeListenerService::class.java))
        }
    }
}
