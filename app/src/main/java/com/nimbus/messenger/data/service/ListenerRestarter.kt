package com.nimbus.messenger.data.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import com.nimbus.messenger.core.util.NimbusCloudLog
import com.nimbus.messenger.data.preferences.UserPreferencesDataSource
import com.nimbus.messenger.data.worker.SyncWorker
import com.nimbus.messenger.data.worker.WorkKeys
import com.nimbus.messenger.domain.repository.PushRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Restarts the Realtime listener after the app is swiped from Recents
 * (especially important on Android 12 and below, where OEMs kill the process).
 */
object ListenerRestarter {

    private const val REQUEST_CODE = 7101

    fun schedule(context: Context, delayMs: Long = 1_000L) {
        val app = context.applicationContext
        val intent = Intent(app, ListenerRestartReceiver::class.java).apply {
            action = ListenerRestartReceiver.ACTION_RESTART
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pending = PendingIntent.getBroadcast(app, REQUEST_CODE, intent, flags)
        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val trigger = SystemClock.elapsedRealtime() + delayMs
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pending)
            } else {
                @Suppress("DEPRECATION")
                am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pending)
            }
            NimbusCloudLog.step("ListenerRestarter scheduled in ${delayMs}ms")
        } catch (t: Throwable) {
            NimbusCloudLog.fail("ListenerRestarter schedule failed — starting now", t)
            RealtimeListenerService.start(app)
        }
        // Also queue a one-shot sync so a message can still notify if FGS restart is delayed.
        runCatching {
            val work = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(app).enqueueUniqueWork(
                "${WorkKeys.SYNC_WORK}_task_removed",
                ExistingWorkPolicy.REPLACE,
                work
            )
        }
    }
}

class ListenerRestartReceiver : BroadcastReceiver(), KoinComponent {

    private val pushRepository: PushRepository by inject()
    private val prefs: UserPreferencesDataSource by inject()

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_RESTART &&
            intent?.action != Intent.ACTION_BOOT_COMPLETED &&
            intent?.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val snap = prefs.preferences.first()
                if (snap.isLoggedIn &&
                    (snap.messageNotificationsEnabled || snap.keepConnected)
                ) {
                    NimbusCloudLog.ok("ListenerRestartReceiver → start RealtimeListenerService")
                    RealtimeListenerService.start(context.applicationContext)
                    pushRepository.syncBackgroundListener()
                }
            } catch (t: Throwable) {
                NimbusCloudLog.fail("ListenerRestartReceiver failed", t)
                // Best-effort start even if prefs read fails mid-restart.
                ContextCompat.startForegroundService(
                    context.applicationContext,
                    Intent(context.applicationContext, RealtimeListenerService::class.java)
                )
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_RESTART = "com.nimbus.messenger.RESTART_LISTENER"
    }
}
