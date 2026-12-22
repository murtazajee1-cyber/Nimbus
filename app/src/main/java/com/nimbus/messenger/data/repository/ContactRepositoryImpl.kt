package com.nimbus.messenger.data.repository

import com.nimbus.messenger.data.local.dao.UserDao
import com.nimbus.messenger.data.mapper.toDomain
import com.nimbus.messenger.domain.model.User
import com.nimbus.messenger.domain.repository.ContactRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ContactRepositoryImpl(
    private val userDao: UserDao
) : ContactRepository {
    override fun observeContacts(): Flow<List<User>> =
        userDao.observeContacts().map { list -> list.map { it.toDomain() } }
}
