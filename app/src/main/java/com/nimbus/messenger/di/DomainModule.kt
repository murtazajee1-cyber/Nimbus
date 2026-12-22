package com.nimbus.messenger.di

import com.nimbus.messenger.domain.usecase.ChangePasswordUseCase
import com.nimbus.messenger.domain.usecase.DeleteMessageUseCase
import com.nimbus.messenger.domain.usecase.FinishCryptoSetupUseCase
import com.nimbus.messenger.domain.usecase.CreateGroupUseCase
import com.nimbus.messenger.domain.usecase.GetOrCreateChatUseCase
import com.nimbus.messenger.domain.usecase.MarkChatReadUseCase
import com.nimbus.messenger.domain.usecase.MarkChatUnreadUseCase
import com.nimbus.messenger.domain.usecase.ObserveAuthStateUseCase
import com.nimbus.messenger.domain.usecase.ObserveChatUseCase
import com.nimbus.messenger.domain.usecase.ObserveChatsUseCase
import com.nimbus.messenger.domain.usecase.ObserveCurrentUserUseCase
import com.nimbus.messenger.domain.usecase.ObserveMessagesUseCase
import com.nimbus.messenger.domain.usecase.ObserveNeedsCryptoUnlockUseCase
import com.nimbus.messenger.domain.usecase.ReconcilePendingSessionUseCase
import com.nimbus.messenger.domain.usecase.RetryMessageUseCase
import com.nimbus.messenger.domain.usecase.SendEncryptedMediaUseCase
import com.nimbus.messenger.domain.usecase.SendMessageUseCase
import com.nimbus.messenger.domain.usecase.SetChatArchivedUseCase
import com.nimbus.messenger.domain.usecase.SetChatMutedUseCase
import com.nimbus.messenger.domain.usecase.SetChatPinnedUseCase
import com.nimbus.messenger.domain.usecase.InviteFirmMemberUseCase
import com.nimbus.messenger.domain.usecase.IsFirmAdminUseCase
import com.nimbus.messenger.domain.usecase.ListFirmMembersUseCase
import com.nimbus.messenger.domain.usecase.SetFirmMemberActiveUseCase
import com.nimbus.messenger.domain.usecase.SignInUseCase
import com.nimbus.messenger.domain.usecase.SignOutUseCase
import com.nimbus.messenger.domain.usecase.SignUpUseCase
import com.nimbus.messenger.domain.usecase.UpdateAvatarUseCase
import com.nimbus.messenger.domain.usecase.UpdateProfileUseCase
import org.koin.core.module.dsl.factoryOf
import org.koin.dsl.module

val domainModule = module {
    factoryOf(::ObserveAuthStateUseCase)
    factoryOf(::ObserveCurrentUserUseCase)
    factoryOf(::SignInUseCase)
    factoryOf(::SignUpUseCase)
    factoryOf(::SignOutUseCase)
    factoryOf(::UpdateProfileUseCase)
    factoryOf(::UpdateAvatarUseCase)
    factoryOf(::FinishCryptoSetupUseCase)
    factoryOf(::ChangePasswordUseCase)
    factoryOf(::ObserveNeedsCryptoUnlockUseCase)
    factoryOf(::ReconcilePendingSessionUseCase)

    factoryOf(::ObserveChatsUseCase)
    factoryOf(::ObserveChatUseCase)
    factoryOf(::ObserveMessagesUseCase)
    factoryOf(::SendMessageUseCase)
    factoryOf(::SendEncryptedMediaUseCase)
    factoryOf(::RetryMessageUseCase)
    factoryOf(::DeleteMessageUseCase)
    factoryOf(::MarkChatReadUseCase)
    factoryOf(::MarkChatUnreadUseCase)
    factoryOf(::SetChatMutedUseCase)
    factoryOf(::SetChatArchivedUseCase)
    factoryOf(::SetChatPinnedUseCase)
    factoryOf(::GetOrCreateChatUseCase)
    factoryOf(::CreateGroupUseCase)

    factoryOf(::IsFirmAdminUseCase)
    factoryOf(::ListFirmMembersUseCase)
    factoryOf(::InviteFirmMemberUseCase)
    factoryOf(::SetFirmMemberActiveUseCase)
}
