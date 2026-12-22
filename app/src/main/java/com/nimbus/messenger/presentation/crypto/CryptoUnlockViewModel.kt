package com.nimbus.messenger.presentation.crypto

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nimbus.messenger.domain.usecase.FinishCryptoSetupUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CryptoUnlockUiState(
    val password: String = "",
    val isSubmitting: Boolean = false,
    val error: String? = null,
    val done: Boolean = false
) {
    val canSubmit: Boolean get() = password.length >= 6 && !isSubmitting
}

class CryptoUnlockViewModel(
    private val finishCryptoSetup: FinishCryptoSetupUseCase
) : ViewModel() {

    private val _state = MutableStateFlow(CryptoUnlockUiState())
    val state: StateFlow<CryptoUnlockUiState> = _state.asStateFlow()

    fun onPasswordChange(value: String) = _state.update { it.copy(password = value, error = null) }

    fun submit() {
        val current = _state.value
        if (!current.canSubmit) return
        _state.update { it.copy(isSubmitting = true, error = null) }
        viewModelScope.launch {
            try {
                finishCryptoSetup(current.password)
                _state.update { it.copy(isSubmitting = false, done = true) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(isSubmitting = false, error = e.message ?: "Could not restore encryption")
                }
            }
        }
    }
}
