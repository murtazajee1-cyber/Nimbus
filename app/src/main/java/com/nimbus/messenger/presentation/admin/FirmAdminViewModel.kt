package com.nimbus.messenger.presentation.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nimbus.messenger.data.preferences.UserPreferencesDataSource
import com.nimbus.messenger.domain.model.FirmMember
import com.nimbus.messenger.domain.usecase.InviteFirmMemberUseCase
import com.nimbus.messenger.domain.usecase.IsFirmAdminUseCase
import com.nimbus.messenger.domain.usecase.ListFirmMembersUseCase
import com.nimbus.messenger.domain.usecase.SetFirmMemberActiveUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FirmAdminUiState(
    val isLoading: Boolean = true,
    val isAdmin: Boolean = false,
    val members: List<FirmMember> = emptyList(),
    val inviteEmail: String = "",
    val inviteName: String = "",
    val inviteAsAdmin: Boolean = false,
    val isSubmitting: Boolean = false,
    val error: String? = null,
    val success: String? = null
) {
    val canInvite: Boolean
        get() = inviteEmail.contains("@") &&
            inviteName.isNotBlank() &&
            !isSubmitting
}

class FirmAdminViewModel(
    private val prefs: UserPreferencesDataSource,
    private val isFirmAdmin: IsFirmAdminUseCase,
    private val listMembers: ListFirmMembersUseCase,
    private val inviteMember: InviteFirmMemberUseCase,
    private val setMemberActive: SetFirmMemberActiveUseCase
) : ViewModel() {

    private val _state = MutableStateFlow(FirmAdminUiState())
    val state: StateFlow<FirmAdminUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null, success = null) }
            val email = prefs.preferences.first().email
            if (email.isBlank()) {
                _state.update { it.copy(isLoading = false, isAdmin = false, error = "Not signed in") }
                return@launch
            }
            val admin = isFirmAdmin(email)
            if (!admin) {
                _state.update {
                    it.copy(isLoading = false, isAdmin = false, error = "Admin access only")
                }
                return@launch
            }
            listMembers().fold(
                onSuccess = { members ->
                    _state.update {
                        it.copy(isLoading = false, isAdmin = true, members = members, error = null)
                    }
                },
                onFailure = { e ->
                    _state.update {
                        it.copy(
                            isLoading = false,
                            isAdmin = true,
                            error = e.message ?: "Could not load firm members"
                        )
                    }
                }
            )
        }
    }

    fun onInviteEmailChange(value: String) =
        _state.update { it.copy(inviteEmail = value.trim(), error = null, success = null) }

    fun onInviteNameChange(value: String) =
        _state.update { it.copy(inviteName = value, error = null, success = null) }

    fun onInviteAsAdminChange(value: Boolean) =
        _state.update { it.copy(inviteAsAdmin = value) }

    fun invite() {
        val current = _state.value
        if (!current.canInvite) return
        _state.update { it.copy(isSubmitting = true, error = null, success = null) }
        viewModelScope.launch {
            val role = if (current.inviteAsAdmin) "admin" else "member"
            inviteMember(current.inviteEmail, current.inviteName, role).fold(
                onSuccess = {
                    _state.update {
                        it.copy(
                            isSubmitting = false,
                            inviteEmail = "",
                            inviteName = "",
                            inviteAsAdmin = false,
                            success = "Invited ${current.inviteEmail}. They can Sign in now."
                        )
                    }
                    refresh()
                },
                onFailure = { e ->
                    _state.update {
                        it.copy(
                            isSubmitting = false,
                            error = e.message ?: "Invite failed — check Supabase admin policies"
                        )
                    }
                }
            )
        }
    }

    fun toggleActive(member: FirmMember) {
        viewModelScope.launch {
            setMemberActive(member.email, !member.isActive).fold(
                onSuccess = { refresh() },
                onFailure = { e ->
                    _state.update { it.copy(error = e.message ?: "Update failed") }
                }
            )
        }
    }
}
