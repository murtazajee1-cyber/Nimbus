package com.nimbus.messenger.domain.repository

import com.nimbus.messenger.domain.model.ConnectionState
import kotlinx.coroutines.flow.StateFlow

interface ConnectionRepository {
    val connectionState: StateFlow<ConnectionState>
    fun connect()
    fun disconnect()
}
