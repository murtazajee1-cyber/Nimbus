package com.nimbus.messenger.domain.usecase

import com.nimbus.messenger.domain.model.User
import com.nimbus.messenger.domain.repository.AuthRepository
import kotlinx.coroutines.flow.Flow

class ObserveAuthStateUseCase(private val repository: AuthRepository) {
    operator fun invoke(): Flow<Boolean> = repository.isLoggedIn
}

class ObserveCurrentUserUseCase(private val repository: AuthRepository) {
    operator fun invoke(): Flow<User?> = repository.currentUser
}

class SignInUseCase(private val repository: AuthRepository) {
    suspend operator fun invoke(email: String, password: String, displayName: String) {
        require(email.isNotBlank()) { "Email cannot be empty" }
        require(password.length >= 6) { "Password must be at least 6 characters" }
        repository.signIn(email.trim(), password, displayName.trim())
    }
}

class SignUpUseCase(private val repository: AuthRepository) {
    suspend operator fun invoke(email: String, password: String, displayName: String) {
        require(email.isNotBlank()) { "Email cannot be empty" }
        require(password.length >= 6) { "Password must be at least 6 characters" }
        require(displayName.isNotBlank()) { "Name cannot be empty" }
        repository.signUp(email.trim(), password, displayName.trim())
    }
}

class SignOutUseCase(private val repository: AuthRepository) {
    suspend operator fun invoke() = repository.signOut()
}

class UpdateProfileUseCase(private val repository: AuthRepository) {
    suspend operator fun invoke(displayName: String, about: String) =
        repository.updateProfile(displayName.trim(), about.trim())
}

class UpdateAvatarUseCase(private val repository: AuthRepository) {
    suspend operator fun invoke(jpegBytes: ByteArray) = repository.updateAvatar(jpegBytes)
}

class FinishCryptoSetupUseCase(private val repository: AuthRepository) {
    suspend operator fun invoke(password: String) = repository.finishCryptoSetup(password)
}

class ChangePasswordUseCase(private val repository: AuthRepository) {
    suspend operator fun invoke(currentPassword: String, newPassword: String) =
        repository.changePassword(currentPassword, newPassword)
}

class ObserveNeedsCryptoUnlockUseCase(private val repository: AuthRepository) {
    operator fun invoke(): Flow<Boolean> = repository.needsCryptoUnlock
}

class ReconcilePendingSessionUseCase(private val repository: AuthRepository) {
    suspend operator fun invoke() = repository.reconcilePendingSession()
}
