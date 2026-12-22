package com.nimbus.messenger.data.repository

import com.nimbus.messenger.core.network.NetworkMonitor
import com.nimbus.messenger.domain.model.ConnectionState
import com.nimbus.messenger.domain.repository.ConnectionRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class ConnectionRepositoryImpl(
    networkMonitor: NetworkMonitor
) : ConnectionRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val connectionState: StateFlow<ConnectionState> =
        networkMonitor.isOnline
            .map { online ->
                if (online) ConnectionState.CONNECTED else ConnectionState.DISCONNECTED
            }
            .stateIn(
                scope,
                SharingStarted.Eagerly,
                if (networkMonitor.isOnline.value) ConnectionState.CONNECTED
                else ConnectionState.DISCONNECTED
            )

    override fun connect() {
        // NetworkMonitor starts with the first collector (Eagerly above).
    }

    override fun disconnect() = Unit
}
