package com.nimbus.messenger.presentation.newchat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nimbus.messenger.domain.model.User
import com.nimbus.messenger.domain.repository.ChatRepository
import com.nimbus.messenger.domain.usecase.CreateGroupUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CreateGroupUiState(
    val title: String = "",
    val contacts: List<User> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
    val isSaving: Boolean = false,
    val error: String? = null
)

class CreateGroupViewModel(
    private val chatRepository: ChatRepository,
    private val createGroup: CreateGroupUseCase
) : ViewModel() {

    private val _state = MutableStateFlow(CreateGroupUiState())
    val state: StateFlow<CreateGroupUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val directory = chatRepository.refreshFirmDirectory()
            _state.update { it.copy(contacts = directory.contacts) }
        }
    }

    fun onTitle(value: String) {
        _state.update { it.copy(title = value, error = null) }
    }

    fun toggle(userId: String) {
        _state.update { st ->
            val next = st.selectedIds.toMutableSet()
            if (!next.add(userId)) next.remove(userId)
            st.copy(selectedIds = next, error = null)
        }
    }

    fun create(onReady: (String) -> Unit) {
        val st = _state.value
        if (st.selectedIds.isEmpty()) {
            _state.update { it.copy(error = "Pick at least one colleague") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isSaving = true, error = null) }
            runCatching { createGroup(st.title, st.selectedIds.toList()) }
                .onSuccess { onReady(it) }
                .onFailure { err ->
                    _state.update {
                        it.copy(isSaving = false, error = err.message ?: "Could not create group")
                    }
                }
        }
    }
}
