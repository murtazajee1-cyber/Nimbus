package com.nimbus.messenger.di

import androidx.room.Room
import androidx.work.WorkManager
import com.nimbus.messenger.core.network.NetworkMonitor
import com.nimbus.messenger.core.lifecycle.AppVisibility
import com.nimbus.messenger.core.notification.MessageNotificationHelper
import com.nimbus.messenger.data.push.InboundMessageNotifier
import com.nimbus.messenger.data.push.MessageInboxPoller
import com.nimbus.messenger.core.util.DefaultDispatcherProvider
import com.nimbus.messenger.core.util.DispatcherProvider
import com.nimbus.messenger.data.crypto.KeyManager
import com.nimbus.messenger.data.crypto.PendingCryptoPasswordStore
import com.nimbus.messenger.data.crypto.MediaCipher
import com.nimbus.messenger.data.crypto.MultiDeviceManager
import com.nimbus.messenger.data.crypto.SignalCipher
import com.nimbus.messenger.data.local.NimbusDatabase
import com.nimbus.messenger.data.preferences.UserPreferencesDataSource
import com.nimbus.messenger.data.remote.realtime.RealtimeMessageObserver
import com.nimbus.messenger.data.remote.realtime.RealtimePresenceObserver
import com.nimbus.messenger.data.remote.supabase.SupabaseMessengerDataSource
import com.nimbus.messenger.data.repository.AuthRepositoryImpl
import com.nimbus.messenger.data.repository.ChatRepositoryImpl
import com.nimbus.messenger.data.repository.ConnectionRepositoryImpl
import com.nimbus.messenger.data.repository.ContactRepositoryImpl
import com.nimbus.messenger.data.repository.FirmAdminRepositoryImpl
import com.nimbus.messenger.data.repository.PresenceRepositoryImpl
import com.nimbus.messenger.data.repository.PushRepositoryImpl
import com.nimbus.messenger.data.repository.SettingsRepositoryImpl
import com.nimbus.messenger.domain.repository.FirmAdminRepository
import com.nimbus.messenger.data.admin.FirmAdminMetadata
import com.nimbus.messenger.domain.repository.AuthRepository
import com.nimbus.messenger.domain.repository.ChatRepository
import com.nimbus.messenger.domain.repository.ConnectionRepository
import com.nimbus.messenger.domain.repository.ContactRepository
import com.nimbus.messenger.domain.repository.PresenceRepository
import com.nimbus.messenger.domain.repository.PushRepository
import com.nimbus.messenger.domain.repository.SettingsRepository
import io.github.jan.supabase.SupabaseClient
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val dataModule = module {

    single<DispatcherProvider> { DefaultDispatcherProvider() }
    single { NetworkMonitor(androidContext()) }
    single { AppVisibility() }
    single { MessageNotificationHelper(androidContext()) }
    single { InboundMessageNotifier(get(), get(), get(), get(), get()) }
    single { MessageInboxPoller(get(), get(), get(), get()) }
    single { WorkManager.getInstance(androidContext()) }
    single { UserPreferencesDataSource(androidContext()) }
    single { SupabaseMessengerDataSource(get<SupabaseClient>()) }

    single { KeyManager(androidContext()) }
    single { PendingCryptoPasswordStore(androidContext()) }
    single {
        Room.databaseBuilder(androidContext(), NimbusDatabase::class.java, NimbusDatabase.NAME)
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()
    }
    single { get<NimbusDatabase>().userDao() }
    single { get<NimbusDatabase>().chatDao() }
    single { get<NimbusDatabase>().chatMemberDao() }
    single { get<NimbusDatabase>().messageDao() }
    single { get<NimbusDatabase>().cryptoSessionDao() }
    single { SignalCipher(get(), get()) }
    single { MediaCipher(get()) }
    single { MultiDeviceManager(get(), get()) }
    single { RealtimeMessageObserver(get(), get(), get(), get(), get(), get(), get()) }
    single { RealtimePresenceObserver(get(), get(), get()) }
    single {
        PresenceRepositoryImpl(get(), get(), get(), get(), get<RealtimePresenceObserver>(), get()).also { repo ->
            get<RealtimePresenceObserver>().typingSink = repo
        }
    }
    single<PresenceRepository> { get<PresenceRepositoryImpl>() }
    single<PushRepository> { PushRepositoryImpl(androidContext(), get()) }
    single { FirmAdminMetadata(get()) }

    single<AuthRepository> {
        AuthRepositoryImpl(get(), get(), get(), get(), get(), get(), get(), get(), get(), get())
    }
    single<ChatRepository> {
        ChatRepositoryImpl(
            get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), androidContext(), get()
        )
    }
    single<ContactRepository> { ContactRepositoryImpl(get()) }
    single<SettingsRepository> { SettingsRepositoryImpl(get()) }
    single<FirmAdminRepository> { FirmAdminRepositoryImpl(get()) }
    single<ConnectionRepository> { ConnectionRepositoryImpl(get()) }
}
