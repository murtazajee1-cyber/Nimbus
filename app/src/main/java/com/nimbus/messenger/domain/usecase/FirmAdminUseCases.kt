package com.nimbus.messenger.domain.usecase

import com.nimbus.messenger.domain.model.FirmMember
import com.nimbus.messenger.domain.repository.FirmAdminRepository

class IsFirmAdminUseCase(private val repository: FirmAdminRepository) {
    suspend operator fun invoke(email: String): Boolean = repository.isCurrentUserAdmin(email)
}

class ListFirmMembersUseCase(private val repository: FirmAdminRepository) {
    suspend operator fun invoke(): Result<List<FirmMember>> = repository.listMembers()
}

class InviteFirmMemberUseCase(private val repository: FirmAdminRepository) {
    suspend operator fun invoke(email: String, displayName: String, role: String = "member") =
        repository.inviteMember(email, displayName, role)
}

class SetFirmMemberActiveUseCase(private val repository: FirmAdminRepository) {
    suspend operator fun invoke(email: String, active: Boolean) =
        repository.setMemberActive(email, active)
}
