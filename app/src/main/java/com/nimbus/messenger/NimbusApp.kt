package com.nimbus.messenger

import android.app.Application
import android.util.Log
import androidx.work.Configuration
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.nimbus.messenger.core.notification.NimbusNotifications
import com.nimbus.messenger.data.worker.SyncWorker
import com.nimbus.messenger.data.worker.WorkKeys
import com.nimbus.messenger.di.appModules
import com.nimbus.messenger.domain.repository.PushRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.androidx.workmanager.factory.KoinWorkerFactory
import org.koin.core.context.startKoin
import org.koin.core.logger.Level
import java.util.concurrent.TimeUnit

class NimbusApp : Application(), Configuration.Provider {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()

        startKoin {
            androidLogger(Level.ERROR)
            androidContext(this@NimbusApp)
            modules(appModules)
        }

        NimbusNotifications.registerChannels(this)
        schedulePeriodicSync()
        // Process may restart after Recents swipe — resume listener if user opted in.
        appScope.launch {
            runCatching { get<PushRepository>().syncBackgroundListener() }
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(KoinWorkerFactory())
            .setMinimumLoggingLevel(Log.INFO)
            .build()

    private fun schedulePeriodicSync() {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            WorkKeys.SYNC_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }
}
