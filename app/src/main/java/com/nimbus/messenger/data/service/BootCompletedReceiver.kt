package com.nimbus.messenger.data.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.nimbus.messenger.core.util.NimbusCloudLog
import com.nimbus.messenger.domain.repository.PushRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** Restarts the Realtime listener after reboot when background alerts are enabled. */
class BootCompletedReceiver : BroadcastReceiver(), KoinComponent {

    private val pushRepository: PushRepository by inject()

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED &&
            intent?.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                pushRepository.syncBackgroundListener()
                NimbusCloudLog.ok("BootCompletedReceiver → listener synced")
            } catch (t: Throwable) {
                NimbusCloudLog.fail("BootCompletedReceiver failed", t)
            } finally {
                pending.finish()
            }
        }
    }
}
