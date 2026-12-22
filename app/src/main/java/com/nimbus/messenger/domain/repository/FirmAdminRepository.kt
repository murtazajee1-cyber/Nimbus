package com.nimbus.messenger.domain.repository

import com.nimbus.messenger.domain.model.FirmMember

interface FirmAdminRepository {
    suspend fun isCurrentUserAdmin(email: String): Boolean
    suspend fun listMembers(): Result<List<FirmMember>>
    suspend fun inviteMember(email: String, displayName: String, role: String): Result<Unit>
    suspend fun setMemberActive(email: String, active: Boolean): Result<Unit>
}
