package com.nimbus.messenger.domain.repository

import com.nimbus.messenger.domain.model.User
import kotlinx.coroutines.flow.Flow

interface ContactRepository {
    fun observeContacts(): Flow<List<User>>
}
