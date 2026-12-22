package com.nimbus.messenger.di

import com.nimbus.messenger.data.worker.NotificationReplyWorker
import com.nimbus.messenger.data.worker.SendMessageWorker
import com.nimbus.messenger.data.worker.SyncWorker
import org.koin.androidx.workmanager.dsl.workerOf
import org.koin.dsl.module

val workerModule = module {
    workerOf(::SendMessageWorker)
    workerOf(::SyncWorker)
    workerOf(::NotificationReplyWorker)
}
