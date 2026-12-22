package com.nimbus.messenger.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nimbus.messenger.domain.model.AppSettings
import com.nimbus.messenger.domain.model.ThemeMode
import com.nimbus.messenger.domain.model.User
import com.nimbus.messenger.domain.model.LinkedDevice
import com.nimbus.messenger.domain.repository.PushRepository
import com.nimbus.messenger.domain.repository.SettingsRepository
import com.nimbus.messenger.domain.usecase.ChangePasswordUseCase
import com.nimbus.messenger.domain.usecase.ObserveCurrentUserUseCase
import com.nimbus.messenger.domain.usecase.IsFirmAdminUseCase
import com.nimbus.messenger.domain.usecase.SignOutUseCase
import com.nimbus.messenger.domain.usecase.UpdateAvatarUseCase
import com.nimbus.messenger.domain.usecase.UpdateProfileUseCase
import com.nimbus.messenger.data.preferences.UserPreferencesDataSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChangePasswordUiState(
    val currentPassword: String = "",
    val newPassword: String = "",
    val isSubmitting: Boolean = false,
    val message: String? = null,
    val error: String? = null
) {
    val canSubmit: Boolean
        get() = currentPassword.length >= 6 &&
            newPassword.length >= 6 &&
            currentPassword != newPassword &&
            !isSubmitting
}

data class ProfileEditState(
    val name: String = "",
    val about: String = "",
    val isSaving: Boolean = false,
    val error: String? = null,
    val message: String? = null
)

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val pushRepository: PushRepository,
    observeCurrentUser: ObserveCurrentUserUseCase,
    private val signOutUseCase: SignOutUseCase,
    private val changePasswordUseCase: ChangePasswordUseCase,
    private val updateProfileUseCase: UpdateProfileUseCase,
    private val updateAvatarUseCase: UpdateAvatarUseCase,
    private val prefs: UserPreferencesDataSource,
    private val isFirmAdmin: IsFirmAdminUseCase
) : ViewModel() {

    private val _isAdmin = MutableStateFlow(false)
    val isAdmin: StateFlow<Boolean> = _isAdmin.asStateFlow()

    private val _profileEdit = MutableStateFlow(ProfileEditState())
    val profileEdit: StateFlow<ProfileEditState> = _profileEdit.asStateFlow()

    private val _changePassword = MutableStateFlow(ChangePasswordUiState())
    val changePassword: StateFlow<ChangePasswordUiState> = _changePassword.asStateFlow()

    val settings: StateFlow<AppSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    val currentUser: StateFlow<User?> = observeCurrentUser()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val linkedDevices: StateFlow<List<LinkedDevice>> = pushRepository.observeLinkedDevices()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch {
            val email = prefs.preferences.first().email
            _isAdmin.value = email.isNotBlank() && isFirmAdmin(email)
        }
        viewModelScope.launch {
            currentUser.collect { user ->
                if (user != null && !_profileEdit.value.isSaving) {
                    _profileEdit.update {
                        it.copy(name = user.displayName, about = user.about, error = null)
                    }
                }
            }
        }
    }

    fun onProfileNameChange(value: String) =
        _profileEdit.update { it.copy(name = value, error = null, message = null) }

    fun onProfileAboutChange(value: String) =
        _profileEdit.update { it.copy(about = value, error = null, message = null) }

    fun saveProfile() {
        val edit = _profileEdit.value
        if (edit.name.isBlank() || edit.isSaving) return
        _profileEdit.update { it.copy(isSaving = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                updateProfileUseCase(edit.name, edit.about)
                _profileEdit.update {
                    it.copy(isSaving = false, message = "Profile updated")
                }
            } catch (e: Exception) {
                _profileEdit.update {
                    it.copy(isSaving = false, error = e.message ?: "Could not update profile")
                }
            }
        }
    }

    fun updateAvatar(bytes: ByteArray) {
        viewModelScope.launch {
            _profileEdit.update { it.copy(isSaving = true, error = null, message = null) }
            try {
                updateAvatarUseCase(bytes)
                _profileEdit.update { it.copy(isSaving = false, message = "Photo updated") }
            } catch (e: Exception) {
                _profileEdit.update {
                    it.copy(isSaving = false, error = e.message ?: "Could not upload photo")
                }
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    }

    fun setEnterToSend(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setEnterToSend(enabled) }
    }

    fun setKeepConnected(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setKeepConnected(enabled)
            pushRepository.syncBackgroundListener()
        }
    }

    fun setMessageNotifications(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setMessageNotificationsEnabled(enabled)
            // Background alerts need the Realtime listener service (no Firebase).
            if (enabled) settingsRepository.setKeepConnected(true)
            pushRepository.syncBackgroundListener()
        }
    }

    fun refreshPushRegistration() {
        viewModelScope.launch { pushRepository.syncBackgroundListener() }
    }

    fun onCurrentPasswordChange(value: String) =
        _changePassword.update { it.copy(currentPassword = value, error = null, message = null) }

    fun onNewPasswordChange(value: String) =
        _changePassword.update { it.copy(newPassword = value, error = null, message = null) }

    fun changePassword() {
        val current = _changePassword.value
        if (!current.canSubmit) return
        _changePassword.update { it.copy(isSubmitting = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                changePasswordUseCase(current.currentPassword, current.newPassword)
                _changePassword.value = ChangePasswordUiState(
                    message = "Password updated and encryption backup refreshed"
                )
            } catch (e: Exception) {
                _changePassword.update {
                    it.copy(
                        isSubmitting = false,
                        error = e.message ?: "Could not change password"
                    )
                }
            }
        }
    }

    fun signOut(onDone: () -> Unit) {
        viewModelScope.launch {
            signOutUseCase()
            onDone()
        }
    }
}
