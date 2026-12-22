package com.nimbus.messenger.domain.model

/** Ready-to-chat peers plus invites still waiting for first sign-in. */
data class FirmDirectory(
    val contacts: List<User> = emptyList(),
    val pendingInvites: List<FirmMember> = emptyList()
) {
    val isEmpty: Boolean get() = contacts.isEmpty() && pendingInvites.isEmpty()
}
