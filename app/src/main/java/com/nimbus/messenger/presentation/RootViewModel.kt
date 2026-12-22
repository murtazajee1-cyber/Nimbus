package com.nimbus.messenger.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nimbus.messenger.domain.model.ThemeMode
import com.nimbus.messenger.domain.repository.SettingsRepository
import com.nimbus.messenger.domain.usecase.ObserveAuthStateUseCase
import com.nimbus.messenger.domain.usecase.ObserveNeedsCryptoUnlockUseCase
import com.nimbus.messenger.domain.usecase.ReconcilePendingSessionUseCase
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class RootUiState(
    val isLoggedIn: Boolean? = null, // null while loading
    val needsCryptoUnlock: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM
)

class RootViewModel(
    observeAuthState: ObserveAuthStateUseCase,
    observeNeedsCryptoUnlock: ObserveNeedsCryptoUnlockUseCase,
    reconcilePendingSession: ReconcilePendingSessionUseCase,
    settingsRepository: SettingsRepository
) : ViewModel() {

    init {
        viewModelScope.launch { reconcilePendingSession() }
    }

    val uiState: StateFlow<RootUiState> =
        combine(
            observeAuthState(),
            observeNeedsCryptoUnlock(),
            settingsRepository.settings
        ) { loggedIn, needsUnlock, settings ->
            RootUiState(
                isLoggedIn = loggedIn,
                needsCryptoUnlock = needsUnlock,
                themeMode = settings.themeMode
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = RootUiState()
        )
}
