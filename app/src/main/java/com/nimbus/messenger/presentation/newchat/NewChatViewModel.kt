package com.nimbus.messenger.presentation.newchat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nimbus.messenger.domain.model.FirmDirectory
import com.nimbus.messenger.domain.model.FirmMember
import com.nimbus.messenger.domain.model.User
import com.nimbus.messenger.domain.repository.ChatRepository
import com.nimbus.messenger.domain.usecase.GetOrCreateChatUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class NewChatUiState(
    val contacts: List<User> = emptyList(),
    val pendingInvites: List<FirmMember> = emptyList(),
    val isRefreshing: Boolean = true,
    val hint: String? = null
)

class NewChatViewModel(
    private val chatRepository: ChatRepository,
    private val getOrCreateChat: GetOrCreateChatUseCase
) : ViewModel() {

    private val _state = MutableStateFlow(NewChatUiState())
    val state: StateFlow<NewChatUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(isRefreshing = true) }
            val directory = chatRepository.refreshFirmDirectory()
            _state.update {
                it.copy(
                    contacts = directory.contacts,
                    pendingInvites = directory.pendingInvites,
                    isRefreshing = false,
                    hint = buildHint(directory)
                )
            }
        }
    }

    fun startChat(peerId: String, onReady: (String) -> Unit) {
        viewModelScope.launch {
            val chatId = getOrCreateChat(peerId)
            val resolved = chatRepository.resolveCanonicalChatId(chatId)
            onReady(resolved)
        }
    }

    private fun buildHint(directory: FirmDirectory): String? {
        if (directory.contacts.isNotEmpty()) return null
        if (directory.pendingInvites.isNotEmpty()) {
            val names = directory.pendingInvites.joinToString(", ") { it.displayName }
            return "$names ${if (directory.pendingInvites.size == 1) "is" else "are"} invited " +
                "but hasn't signed in yet. Ask them to open Nimbus and Sign in, then tap Refresh."
        }
        return "No firm colleagues found. If you're the admin, go to Settings → Manage firm invites " +
            "and add employee emails. Everyone must Sign in once before they appear here."
    }
}
