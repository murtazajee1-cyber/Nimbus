package com.nimbus.messenger.data.repository

import com.nimbus.messenger.data.remote.supabase.SupabaseMessengerDataSource
import com.nimbus.messenger.domain.model.FirmMember
import com.nimbus.messenger.domain.repository.FirmAdminRepository

class FirmAdminRepositoryImpl(
    private val cloud: SupabaseMessengerDataSource
) : FirmAdminRepository {

    override suspend fun isCurrentUserAdmin(email: String): Boolean =
        cloud.fetchFirmMemberRole(email.trim().lowercase()) == "admin"

    override suspend fun listMembers(): Result<List<FirmMember>> =
        cloud.fetchAllFirmMembers().map { rows ->
            rows.map { row ->
                FirmMember(
                    email = row.email,
                    displayName = row.displayName.orEmpty().ifBlank { row.email.substringBefore("@") },
                    role = row.role,
                    isActive = row.isActive
                )
            }.sortedBy { it.displayName.lowercase() }
        }

    override suspend fun inviteMember(email: String, displayName: String, role: String): Result<Unit> {
        val normalized = email.trim().lowercase()
        require(normalized.contains("@")) { "Enter a valid email address" }
        require(displayName.isNotBlank()) { "Display name is required" }
        require(role in setOf("member", "admin")) { "Role must be member or admin" }
        return cloud.upsertFirmMember(normalized, displayName.trim(), role)
    }

    override suspend fun setMemberActive(email: String, active: Boolean): Result<Unit> =
        cloud.setFirmMemberActive(email.trim().lowercase(), active)
}
