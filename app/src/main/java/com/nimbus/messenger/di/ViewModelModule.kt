package com.nimbus.messenger.di

import com.nimbus.messenger.presentation.RootViewModel
import com.nimbus.messenger.presentation.admin.FirmAdminViewModel
import com.nimbus.messenger.presentation.chatinfo.ChatInfoViewModel
import com.nimbus.messenger.presentation.chats.ChatsViewModel
import com.nimbus.messenger.presentation.conversation.ConversationViewModel
import com.nimbus.messenger.presentation.newchat.CreateGroupViewModel
import com.nimbus.messenger.presentation.newchat.NewChatViewModel
import com.nimbus.messenger.presentation.crypto.CryptoUnlockViewModel
import com.nimbus.messenger.presentation.onboarding.OnboardingViewModel
import com.nimbus.messenger.presentation.settings.SettingsViewModel
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.androidx.viewmodel.dsl.viewModelOf
import org.koin.dsl.module

val viewModelModule = module {
    viewModelOf(::RootViewModel)
    viewModelOf(::OnboardingViewModel)
    viewModelOf(::CryptoUnlockViewModel)
    viewModelOf(::ChatsViewModel)
    viewModelOf(::NewChatViewModel)
    viewModelOf(::CreateGroupViewModel)


    viewModelOf(::SettingsViewModel)
    viewModelOf(::FirmAdminViewModel)

    viewModel { params ->
        ChatInfoViewModel(
            chatId = params.get(),
            observeChat = get(),
            chatRepository = get(),
            observeCurrentUser = get()
        )
    }

    // Requires a runtime chatId parameter (passed from the nav argument).
    viewModel { params ->
        ConversationViewModel(
            initialChatId = params.get(),
            observeChat = get(),
            observeMessages = get(),
            sendMessage = get(),
            sendEncryptedMedia = get(),
            markChatRead = get(),
            retryMessage = get(),
            deleteMessage = get(),
            chatRepository = get(),
            presenceRepository = get(),
            networkMonitor = get(),
            settingsRepository = get(),
            signalCipher = get(),
            dispatchers = get()
        )
    }
}
