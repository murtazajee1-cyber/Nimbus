package com.nimbus.messenger.data.remote.supabase

import com.nimbus.messenger.core.util.NimbusCloudLog
import com.nimbus.messenger.data.crypto.LocalIdentityBundle
import com.nimbus.messenger.data.crypto.OneTimePrekeyLocal
import com.nimbus.messenger.data.crypto.RemotePrekeyBundle
import com.nimbus.messenger.data.util.DemoSeed
import com.nimbus.messenger.data.local.entity.ChatEntity
import com.nimbus.messenger.data.local.entity.MessageEntity
import com.nimbus.messenger.data.local.entity.UserEntity
import com.nimbus.messenger.data.remote.NetworkConfig
import com.nimbus.messenger.domain.model.MessageStatus
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.storage.storage
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class SupabaseMessengerDataSource(
    private val client: SupabaseClient
) {

    val isReady: Boolean get() = NetworkConfig.isConfigured

    suspend fun sessionEmail(): String? =
        client.auth.currentUserOrNull()?.email?.trim()?.lowercase()

    suspend fun isFirmMember(email: String): Boolean {
        val normalized = email.trim().lowercase()
        return runCatching {
            val rows = client.from("firm_members")
                .select { filter { eq("email", normalized) } }
                .decodeList<FirmMemberRow>()
            val active = rows.any { it.isActive }
            if (!active) {
                NimbusCloudLog.warn("firm_members: no active invite for $normalized")
            } else {
                NimbusCloudLog.ok("firm_members: invite found for $normalized")
            }
            active
        }.onFailure { NimbusCloudLog.fail("firm_members lookup failed for $normalized", it) }
            .getOrDefault(false)
    }

    suspend fun fetchFirmMemberRole(email: String): String? = runCatching {
        client.from("firm_members")
            .select { filter { eq("email", email.trim().lowercase()) } }
            .decodeList<FirmMemberRow>()
            .firstOrNull { it.isActive }
            ?.role
    }.getOrNull()

    suspend fun fetchAllFirmMembers(): Result<List<FirmMemberRow>> = runCatching {
        client.from("firm_members")
            .select()
            .decodeList<FirmMemberRow>()
    }.onFailure { NimbusCloudLog.fail("firm_members list failed", it) }

    suspend fun upsertFirmMember(email: String, displayName: String, role: String): Result<Unit> =
        runCatching {
            NimbusCloudLog.step("UPSERT firm_members email=$email role=$role")
            client.from("firm_members").upsert(
                FirmMemberRow(
                    email = email,
                    displayName = displayName,
                    role = role,
                    isActive = true
                )
            )
            NimbusCloudLog.ok("firm_members invited email=$email")
            Unit
        }.onFailure { NimbusCloudLog.fail("firm_members invite failed", it) }

    suspend fun setFirmMemberActive(email: String, active: Boolean): Result<Unit> = runCatching {
        NimbusCloudLog.step("UPDATE firm_members is_active=$active email=$email")
        val existing = client.from("firm_members")
            .select { filter { eq("email", email) } }
            .decodeList<FirmMemberRow>()
            .firstOrNull() ?: error("Firm member not found: $email")
        client.from("firm_members").upsert(existing.copy(isActive = active))
        NimbusCloudLog.ok("firm_members updated email=$email active=$active")
        Unit
    }.onFailure { NimbusCloudLog.fail("firm_members update failed", it) }

    suspend fun upsertProfile(user: UserEntity, email: String? = null): Result<Unit> = runCatching {
        NimbusCloudLog.step("UPSERT profiles → id=${user.id}, name=${user.displayName}, email=$email")
        client.from("profiles").upsert(
            SupabaseProfileRow(
                id = user.id,
                displayName = user.displayName,
                phoneNumber = user.phoneNumber.ifBlank { null },
                email = email?.lowercase(),
                avatarUrl = user.avatarUrl,
                about = user.about
            )
        )
        NimbusCloudLog.ok("profiles upserted id=${user.id}")
        Unit
    }.recoverCatching { firstError ->
        NimbusCloudLog.warn("profiles upsert with email failed, retrying without email: ${firstError.message}")
        client.from("profiles").upsert(
            SupabaseProfileRow(
                id = user.id,
                displayName = user.displayName,
                phoneNumber = user.phoneNumber.ifBlank { null },
                email = null,
                avatarUrl = user.avatarUrl,
                about = user.about
            )
        )
        NimbusCloudLog.ok("profiles upserted (legacy schema) id=${user.id}")
        Unit
    }.onFailure { NimbusCloudLog.fail("profiles upsert failed", it) }

    suspend fun upsertProfiles(users: List<UserEntity>): Result<Unit> = runCatching {
        if (users.isEmpty()) return@runCatching
        val rows = users.map {
            SupabaseProfileRow(
                id = it.id,
                displayName = it.displayName,
                phoneNumber = it.phoneNumber.ifBlank { null },
                avatarUrl = it.avatarUrl,
                about = it.about
            )
        }
        client.from("profiles").upsert(rows)
        Unit
    }.onFailure { NimbusCloudLog.fail("profiles bulk upsert failed", it) }

    suspend fun fetchFirmProfiles(): Result<List<SupabaseProfileRow>> = runCatching {
        client.from("profiles").select().decodeList<SupabaseProfileRow>()
    }

    suspend fun fetchFirmPeerProfilesRpc(): Result<List<SupabaseProfileRow>> = runCatching {
        client.postgrest.rpc("get_firm_peer_profiles").decodeList<SupabaseProfileRow>()
    }.onFailure {
        NimbusCloudLog.warn("get_firm_peer_profiles RPC failed — run supabase/get_firm_peer_profiles.sql")
    }

    /** Firm colleagues: signed-in profiles + invites still waiting for first sign-in. */
    suspend fun fetchFirmDirectory(
        currentUserId: String,
        currentUserEmail: String
    ): Result<FirmDirectoryResult> = runCatching {
        val myEmail = currentUserEmail.trim().lowercase()
        val invites = client.from("firm_members")
            .select { filter { eq("is_active", true) } }
            .decodeList<FirmMemberRow>()
            .filter { it.email.lowercase() != myEmail }

        if (invites.isEmpty()) {
            NimbusCloudLog.warn("firm_members has no other invites for $myEmail")
            return@runCatching FirmDirectoryResult(ready = emptyList(), pending = emptyList())
        }

        val rpcPeers = fetchFirmPeerProfilesRpc().getOrDefault(emptyList())
            .filter { it.id != currentUserId }

        val ready = if (rpcPeers.isNotEmpty()) {
            NimbusCloudLog.ok("Firm peers via RPC: ${rpcPeers.size}")
            rpcPeers
        } else {
            val profiles = client.from("profiles").select().decodeList<SupabaseProfileRow>()
            NimbusCloudLog.info("profiles SELECT returned ${profiles.size} row(s) for uid=$currentUserId")
            val demoIds = DemoSeed.contacts.map { it.id }.toSet()
            val others = profiles.filter { it.id != currentUserId && it.id !in demoIds }
            val inviteEmails = invites.map { it.email.lowercase() }.toSet()
            val byEmail = others.filter { it.email?.lowercase() in inviteEmails }
            when {
                byEmail.isNotEmpty() -> byEmail
                others.isNotEmpty() -> {
                    NimbusCloudLog.warn(
                        "Using ${others.size} profile(s) without email match — check profiles RLS + email column"
                    )
                    others
                }
                else -> emptyList()
            }
        }

        val registeredEmails = ready.mapNotNull { it.email?.lowercase() }.toSet()
        val pending = if (registeredEmails.isEmpty() && ready.isNotEmpty()) {
            // RPC matched by auth email but profile.email null — no pending
            emptyList()
        } else {
            invites.filter { invite ->
                invite.email.lowercase() !in registeredEmails &&
                    ready.none { peer ->
                        peer.email?.lowercase() == invite.email.lowercase() ||
                            peer.displayName.equals(invite.displayName, ignoreCase = true)
                    }
            }
        }

        NimbusCloudLog.ok(
            "Firm directory ready=${ready.size} pending=${pending.size} invites=${invites.size}"
        )
        FirmDirectoryResult(ready = ready, pending = pending)
    }.onFailure { NimbusCloudLog.fail("fetchFirmDirectory failed", it) }

    /** @deprecated use [fetchFirmDirectory] */
    suspend fun fetchRegisteredFirmPeers(
        currentUserId: String,
        currentUserEmail: String
    ): Result<List<SupabaseProfileRow>> =
        fetchFirmDirectory(currentUserId, currentUserEmail).map { it.ready }

    suspend fun fetchProfile(userId: String): SupabaseProfileRow? = runCatching {
        client.from("profiles")
            .select { filter { eq("id", userId) } }
            .decodeList<SupabaseProfileRow>()
            .firstOrNull()
    }.getOrNull()

    suspend fun fetchChatMembersForUser(userId: String): Result<List<ChatMemberRow>> = runCatching {
        client.from("chat_members")
            .select { filter { eq("user_id", userId) } }
            .decodeList<ChatMemberRow>()
    }.onFailure { NimbusCloudLog.fail("chat_members SELECT failed — run supabase/chat_members_setup.sql", it) }

    suspend fun fetchChatMembers(chatId: String): Result<List<ChatMemberRow>> = runCatching {
        client.from("chat_members")
            .select { filter { eq("chat_id", chatId) } }
            .decodeList<ChatMemberRow>()
    }

    suspend fun fetchChats(chatIds: List<String>): Result<List<SupabaseChatRow>> = runCatching {
        if (chatIds.isEmpty()) return@runCatching emptyList()
        client.from("chats")
            .select { filter { isIn("id", chatIds) } }
            .decodeList<SupabaseChatRow>()
    }

    /** All 1:1 cloud chats shared with [peerId] (there may be duplicates until cleaned up). */
    suspend fun findAllDirectChatIds(currentUserId: String, peerId: String): List<String> = runCatching {
        val myChats = client.from("chat_members")
            .select { filter { eq("user_id", currentUserId) } }
            .decodeList<ChatMemberRow>()
        val matches = mutableListOf<String>()
        for (membership in myChats) {
            val members = client.from("chat_members")
                .select { filter { eq("chat_id", membership.chatId) } }
                .decodeList<ChatMemberRow>()
            if (members.size != 2) continue
            if (members.none { it.userId == peerId }) continue
            val chat = client.from("chats")
                .select { filter { eq("id", membership.chatId) } }
                .decodeList<SupabaseChatRow>()
                .firstOrNull() ?: continue
            if (!chat.isGroup) matches += chat.id
        }
        matches.distinct()
    }.getOrDefault(emptyList())

    /** Existing 1:1 chat shared by both users (prefers richest history). */
    suspend fun findDirectChatId(currentUserId: String, peerId: String): String? =
        findAllDirectChatIds(currentUserId, peerId).firstOrNull()

    /**
     * Server-authoritative 1:1 chat id (requires supabase/phase0_stabilize.sql).
     * Falls back to local discovery if the RPC is not installed yet.
     */
    suspend fun getOrCreateDirectChatRemote(peerId: String): String? = runCatching {
        client.postgrest.rpc(
            function = "get_or_create_direct_chat",
            parameters = buildJsonObject {
                put("p_peer_id", peerId)
            }
        ).decodeList<DirectChatIdRow>().firstOrNull()?.chatId
    }.onFailure {
        NimbusCloudLog.warn(
            "get_or_create_direct_chat RPC failed — run supabase/phase0_stabilize.sql (${it.message})"
        )
    }.getOrNull()

    suspend fun upsertChat(chat: ChatEntity): Result<Unit> = runCatching {
        client.from("chats").upsert(
            SupabaseChatRow(
                id = chat.id,
                title = chat.title,
                isGroup = chat.isGroup,
                peerId = chat.peerId
            )
        )
        Unit
    }.onFailure { NimbusCloudLog.fail("chats upsert failed", it) }

    suspend fun upsertChats(chats: List<ChatEntity>): Result<Unit> = runCatching {
        if (chats.isEmpty()) return@runCatching
        client.from("chats").upsert(
            chats.map {
                SupabaseChatRow(id = it.id, title = it.title, isGroup = it.isGroup, peerId = it.peerId)
            }
        )
        Unit
    }.onFailure { NimbusCloudLog.fail("chats bulk upsert failed", it) }

    suspend fun upsertChatMembers(chatId: String, userIds: List<String>, adminIds: Set<String> = emptySet()): Result<Unit> = runCatching {
        val rows = userIds.map { uid ->
            ChatMemberRow(
                chatId = chatId,
                userId = uid,
                role = if (uid in adminIds) "admin" else "member"
            )
        }
        client.from("chat_members").upsert(rows)
        NimbusCloudLog.ok("chat_members upserted chat=$chatId users=${userIds.size}")
        Unit
    }.onFailure { NimbusCloudLog.fail("chat_members upsert failed", it) }

    suspend fun deleteChatMember(chatId: String, userId: String): Result<Unit> = runCatching {
        client.from("chat_members").delete {
            filter {
                eq("chat_id", chatId)
                eq("user_id", userId)
            }
        }
        Unit
    }.onFailure { NimbusCloudLog.fail("chat_members delete failed", it) }

    suspend fun insertEncryptedMessage(
        message: MessageEntity,
        ciphertext: String,
        messageType: String,
        ratchetHeader: String,
        mediaKeyCiphertext: String? = null,
        senderCopy: String? = null
    ): Result<SupabaseMessageRow> = runCatching {
        NimbusCloudLog.step(
            "INSERT encrypted messages → id=${message.id} type=$messageType " +
                "(plaintext NOT sent to server)"
        )
        val row = SupabaseMessageRow(
            id = message.id,
            chatId = message.chatId,
            senderId = message.senderId,
            text = null,
            ciphertext = ciphertext,
            messageType = messageType,
            ratchetHeader = ratchetHeader,
            type = message.type,
            mediaUrl = message.mediaUrl,
            mediaKeyCiphertext = mediaKeyCiphertext,
            senderCopy = senderCopy,
            status = MessageStatus.SENT.name,
            replyToId = message.replyToId
        )
        try {
            upsertEncryptedMessageRow(row, message)
        } catch (err: Throwable) {
            if (senderCopy != null && isMissingSenderCopyColumn(err)) {
                NimbusCloudLog.warn(
                    "sender_copy column missing — sent without it. " +
                        "Run supabase/phase3_identity_backup.sql in Supabase SQL Editor."
                )
                upsertEncryptedMessageRow(row.copy(senderCopy = null), message)
            } else if (row.replyToId != null && isMissingReplyToColumn(err)) {
                NimbusCloudLog.warn(
                    "reply_to_id column missing — sent without it. " +
                        "Run supabase/phase7_wave1.sql in Supabase SQL Editor."
                )
                upsertEncryptedMessageRow(row.copy(replyToId = null), message)
            } else {
                throw err
            }
        }
    }.onFailure { err ->
        val hint = when {
            isMissingSenderCopyColumn(err) ->
                " — Run supabase/phase3_identity_backup.sql in Supabase SQL Editor, then retry"
            err.message?.contains("ciphertext", ignoreCase = true) == true ->
                " — Run supabase/messages_e2e_setup.sql in Supabase SQL Editor, then retry"
            isDuplicateKey(err) ->
                " — message already on server (will mark sent)"
            else -> ""
        }
        NimbusCloudLog.fail("encrypted insert failed$hint", err)
    }

    private suspend fun upsertEncryptedMessageRow(
        row: SupabaseMessageRow,
        message: MessageEntity
    ): SupabaseMessageRow {
        val saved = client.from("messages").upsert(row) { select() }.decodeSingle<SupabaseMessageRow>()
        NimbusCloudLog.ok("encrypted message stored id=${saved.id}")
        runCatching {
            client.from("message_audit").insert(
                MessageAuditRow(
                    chatId = message.chatId,
                    senderId = message.senderId,
                    messageId = message.id,
                    event = "SEND"
                )
            )
        }
        return saved
    }

    private fun isMissingSenderCopyColumn(err: Throwable?): Boolean {
        var t = err
        while (t != null) {
            val msg = t.message.orEmpty()
            if (msg.contains("sender_copy", ignoreCase = true) &&
                (msg.contains("PGRST204", ignoreCase = true) ||
                    msg.contains("schema cache", ignoreCase = true))
            ) {
                return true
            }
            t = t.cause
        }
        return false
    }

    private fun isMissingReplyToColumn(err: Throwable?): Boolean {
        var t = err
        while (t != null) {
            val msg = t.message.orEmpty()
            if (msg.contains("reply_to_id", ignoreCase = true) &&
                (msg.contains("PGRST204", ignoreCase = true) ||
                    msg.contains("schema cache", ignoreCase = true))
            ) {
                return true
            }
            t = t.cause
        }
        return false
    }

    suspend fun markMessageDeletedForEveryone(messageId: String): Result<Unit> = runCatching {
        // Explicit JSON — defaulted Kotlin fields serialize to {} and never reach the peer.
        val fullPatch = buildJsonObject {
            put("deleted_for_everyone", true)
            put("type", "SYSTEM")
            put("status", "DELETED")
            put("ciphertext", JsonNull)
            put("text", JsonNull)
            put("sender_copy", JsonNull)
            put("owner_copy", JsonNull)
            put("media_key_ciphertext", JsonNull)
        }
        val legacyPatch = buildJsonObject {
            put("type", "SYSTEM")
            put("status", "DELETED")
            put("ciphertext", JsonNull)
            put("text", JsonNull)
        }
        try {
            client.from("messages").update(fullPatch) { filter { eq("id", messageId) } }
        } catch (err: Throwable) {
            if (isMissingDeletedForEveryoneColumn(err) || isMissingSenderCopyColumn(err)) {
                NimbusCloudLog.warn(
                    "Tombstone columns missing — using type/status only. " +
                        "Run supabase/phase7_wave1.sql for full delete-for-everyone."
                )
                client.from("messages").update(legacyPatch) { filter { eq("id", messageId) } }
            } else {
                throw err
            }
        }
        NimbusCloudLog.ok("message deleted for everyone id=$messageId")
        Unit
    }.onFailure { NimbusCloudLog.fail("delete-for-everyone failed id=$messageId", it) }

    private fun isMissingDeletedForEveryoneColumn(err: Throwable?): Boolean {
        var t = err
        while (t != null) {
            val msg = t.message.orEmpty()
            if (msg.contains("deleted_for_everyone", ignoreCase = true) &&
                (msg.contains("PGRST204", ignoreCase = true) ||
                    msg.contains("schema cache", ignoreCase = true) ||
                    msg.contains("42703"))
            ) {
                return true
            }
            t = t.cause
        }
        return false
    }

    suspend fun uploadPublicAvatar(userId: String, bytes: ByteArray): Result<String> = runCatching {
        val path = "$userId/avatar.jpg"
        client.storage.from("avatars").upload(path, bytes) { upsert = true }
        client.storage.from("avatars").publicUrl(path)
    }.onFailure { NimbusCloudLog.fail("avatar upload failed", it) }

    suspend fun updateOwnerCopy(messageId: String, ownerCopy: String): Result<Unit> = runCatching {
        client.from("messages").update(
            buildJsonObject { put("owner_copy", ownerCopy) }
        ) {
            filter { eq("id", messageId) }
        }
        Unit
    }.onFailure {
        if (it.message?.contains("owner_copy", ignoreCase = true) == true) {
            NimbusCloudLog.warn("owner_copy column missing — run supabase/phase3b_owner_copy.sql")
        } else {
            NimbusCloudLog.fail("owner_copy update failed id=$messageId", it)
        }
    }

    /** Advance delivery/read ticks on the cloud row (peer → DELIVERED, open chat → READ). */
    suspend fun updateMessageStatus(messageId: String, status: String): Result<Unit> = runCatching {
        client.from("messages").update(MessageStatusPatch(status = status)) {
            filter { eq("id", messageId) }
        }
        Unit
    }.onFailure { NimbusCloudLog.fail("updateMessageStatus failed id=$messageId", it) }

    suspend fun updateMessagesStatusForSender(
        chatId: String,
        senderId: String,
        status: String
    ): Result<Unit> = runCatching {
        client.from("messages").update(MessageStatusPatch(status = status)) {
            filter {
                eq("chat_id", chatId)
                eq("sender_id", senderId)
            }
        }
        Unit
    }.onFailure { NimbusCloudLog.fail("bulk status update failed chat=$chatId", it) }

    private fun isDuplicateKey(err: Throwable): Boolean {
        var t: Throwable? = err
        while (t != null) {
            if (t.message?.contains("duplicate key", ignoreCase = true) == true) return true
            if (t.message?.contains("23505") == true) return true
            t = t.cause
        }
        return false
    }

    /** @deprecated plaintext path — prefer insertEncryptedMessage */
    suspend fun insertMessage(message: MessageEntity): Result<SupabaseMessageRow> =
        insertEncryptedMessage(
            message = message,
            ciphertext = message.ciphertext ?: message.text,
            messageType = message.messageType ?: "WHISPER",
            ratchetHeader = message.ratchetHeader ?: "",
            mediaKeyCiphertext = message.mediaKeyCiphertext
        )

    suspend fun fetchAllMessages(): Result<List<SupabaseMessageRow>> = runCatching {
        NimbusCloudLog.step("SELECT messages (ciphertext)")
        val rows = client.from("messages").select().decodeList<SupabaseMessageRow>()
        NimbusCloudLog.ok("SELECT messages returned ${rows.size} row(s)")
        rows
    }.onFailure { NimbusCloudLog.fail("SELECT messages failed", it) }

    suspend fun deleteMessage(messageId: String): Result<Unit> = runCatching {
        NimbusCloudLog.step("DELETE messages WHERE id=$messageId")
        val existing = client.from("messages").select { filter { eq("id", messageId) } }
            .decodeList<SupabaseMessageRow>()
        if (existing.isEmpty()) {
            NimbusCloudLog.warn("No cloud row for id=$messageId — skip DELETE")
            return@runCatching
        }
        val deleted = client.from("messages").delete {
            select()
            filter { eq("id", messageId) }
        }.decodeList<SupabaseMessageRow>()
        if (deleted.isEmpty()) {
            error("Row exists but DELETE removed 0 rows — check RLS delete policy")
        }
        NimbusCloudLog.ok("messages deleted from cloud id=$messageId")
        Unit
    }.onFailure { NimbusCloudLog.fail("messages delete failed", it) }

    suspend fun fetchUserKeys(userId: String): UserKeysRow? = runCatching {
        client.from("user_keys").select { filter { eq("user_id", userId) } }
            .decodeList<UserKeysRow>()
            .firstOrNull()
    }.getOrNull()

    /** Remove unused OTPKs the server may still hold after a new-device login. */
    suspend fun purgeUnusedOneTimePrekeys(userId: String): Result<Unit> = runCatching {
        val unused = client.from("one_time_prekeys")
            .select { filter { eq("user_id", userId) } }
            .decodeList<OtpkRow>()
            .filter { it.consumedAt == null }
        if (unused.isEmpty()) return@runCatching
        NimbusCloudLog.step("Purge ${unused.size} stale unused OTPK(s) for user=$userId")
        unused.forEach { row ->
            client.from("one_time_prekeys").delete {
                filter {
                    eq("user_id", userId)
                    eq("key_id", row.keyId)
                }
            }
        }
        NimbusCloudLog.ok("Stale OTPKs purged for user=$userId")
        Unit
    }.onFailure { NimbusCloudLog.fail("purgeUnusedOneTimePrekeys failed", it) }

    suspend fun publishKeys(
        userId: String,
        identity: LocalIdentityBundle,
        oneTime: List<OneTimePrekeyLocal>
    ): Result<Unit> = runCatching {
        val existing = fetchUserKeys(userId)
        val identityRotated = existing != null &&
            existing.identityKeyPub != identity.identityPublicB64
        if (identityRotated) {
            NimbusCloudLog.warn(
                "Identity key rotated for user=$userId — purging orphan server OTPKs"
            )
            purgeUnusedOneTimePrekeys(userId).getOrThrow()
        }
        NimbusCloudLog.step("Publish public keys + ${oneTime.size} OTPKs for user=$userId")
        client.from("user_keys").upsert(
            UserKeysRow(
                userId = userId,
                identityKeyPub = identity.identityPublicB64,
                signedPrekeyPub = identity.signedPrekeyPublicB64,
                signedPrekeySig = identity.signedPrekeySigB64,
                signedPrekeyId = identity.signedPrekeyId,
                registrationId = identity.registrationId,
                deviceId = identity.deviceId
            )
        )
        runCatching {
            client.from("devices").upsert(
                DeviceRow(
                    userId = userId,
                    deviceId = identity.deviceId,
                    deviceName = "android-primary",
                    identityKeyPub = identity.identityPublicB64,
                    revoked = false
                )
            )
        }.onFailure { NimbusCloudLog.warn("devices upsert skipped: ${it.message}") }
        if (oneTime.isNotEmpty()) {
            // Server pool must match private keys on this device only.
            if (!identityRotated) purgeUnusedOneTimePrekeys(userId).getOrThrow()
            client.from("one_time_prekeys").upsert(
                oneTime.map {
                    OtpkRow(userId = userId, keyId = it.keyId, publicKey = it.publicB64)
                }
            )
        } else if (identityRotated) {
            NimbusCloudLog.fail(
                "Identity rotated for $userId but no OTPKs supplied — E2E send will fail until Sign in again"
            )
        }
        NimbusCloudLog.ok("Key directory published")
        Unit
    }.onFailure { NimbusCloudLog.fail("publishKeys failed", it) }

    suspend fun fetchSenderSignedPrekeyPub(userId: String): String? = runCatching {
        client.from("user_keys").select { filter { eq("user_id", userId) } }
            .decodeList<UserKeysRow>()
            .firstOrNull()
            ?.signedPrekeyPub
    }.getOrNull()

    suspend fun fetchPrekeyBundle(userId: String): RemotePrekeyBundle? {
        val keys = runCatching {
            client.from("user_keys").select { filter { eq("user_id", userId) } }
                .decodeList<UserKeysRow>()
                .firstOrNull()
        }.onFailure {
            NimbusCloudLog.fail("fetchPrekeyBundle query failed for peer=$userId", it)
        }.getOrNull()
        if (keys == null) {
            NimbusCloudLog.warn(
                "No user_keys row for peer=$userId — they must Sign out + Sign in " +
                    "(after running supabase/e2e_keys_setup.sql)"
            )
            return null
        }
        // SPK-only X3DH for 1:1 — avoids stale OTPK mismatches when a peer switches devices.
        return RemotePrekeyBundle(
            userId = userId,
            identityKeyPub = keys.identityKeyPub,
            signedPrekeyPub = keys.signedPrekeyPub,
            signedPrekeySig = keys.signedPrekeySig,
            signedPrekeyId = keys.signedPrekeyId,
            registrationId = keys.registrationId,
            oneTimePrekeyId = null,
            oneTimePrekeyPub = null
        )
    }

    /** Atomically consume one OTPK (requires phase0_stabilize.sql). */
    private suspend fun claimOneTimePrekey(ownerUserId: String): Pair<Int, String>? = runCatching {
        val rows = client.postgrest.rpc(
            function = "claim_one_time_prekey",
            parameters = buildJsonObject {
                put("p_owner_id", ownerUserId)
            }
        ).decodeList<ClaimedOtpkRow>()
        rows.firstOrNull()?.let { it.keyId to it.publicKey }
    }.onFailure {
        NimbusCloudLog.warn("claim_one_time_prekey RPC unavailable — using non-atomic fallback")
    }.getOrNull()

    /** How many of our OTPKs are still unused on the server. */
    suspend fun countUnusedOtpks(userId: String): Int = runCatching {
        client.from("one_time_prekeys")
            .select { filter { eq("user_id", userId) } }
            .decodeList<OtpkRow>()
            .count { it.consumedAt == null }
    }.getOrDefault(0)

    /** Returns bucket-relative object path (private bucket — use downloadAuthenticated). */
    suspend fun uploadEncryptedMedia(objectPath: String, bytes: ByteArray): Result<String> = runCatching {
        NimbusCloudLog.step("Storage upload $objectPath bytes=${bytes.size}")
        val bucket = client.storage.from("chat-media")
        bucket.upload(objectPath, bytes) { upsert = true }
        NimbusCloudLog.ok("Storage uploaded path=$objectPath")
        objectPath
    }.onFailure { NimbusCloudLog.fail("Storage upload failed", it) }

    suspend fun downloadEncryptedMedia(objectPath: String): Result<ByteArray> = runCatching {
        client.storage.from("chat-media").downloadAuthenticated(objectPath)
    }.onFailure { NimbusCloudLog.fail("Storage download failed", it) }

    /** Success(null) means no backup exists. A failed lookup must never be treated as "no backup". */
    suspend fun fetchIdentityBackup(userId: String): Result<IdentityBackupRow?> = runCatching {
        client.from("identity_backups").select { filter { eq("user_id", userId) } }
            .decodeList<IdentityBackupRow>()
            .firstOrNull()
    }.onFailure {
        NimbusCloudLog.fail(
            "identity_backups fetch failed — if the table is missing run supabase/phase3_identity_backup.sql",
            it
        )
    }

    suspend fun uploadIdentityBackup(userId: String, saltB64: String, ciphertextB64: String): Result<Unit> =
        runCatching {
            client.from("identity_backups").upsert(
                IdentityBackupRow(userId = userId, salt = saltB64, ciphertext = ciphertextB64)
            )
            NimbusCloudLog.ok("Identity backup uploaded for $userId")
            Unit
        }.onFailure { NimbusCloudLog.fail("Identity backup upload failed", it) }

    suspend fun fetchMessageById(messageId: String): Result<SupabaseMessageRow?> = runCatching {
        client.from("messages").select {
            filter { eq("id", messageId) }
        }.decodeList<SupabaseMessageRow>().firstOrNull()
    }.onFailure { NimbusCloudLog.fail("messages fetch id=$messageId failed", it) }

    suspend fun updatePresence(userId: String, isOnline: Boolean, lastSeenMs: Long): Result<Unit> =
        runCatching {
            val iso = java.time.Instant.ofEpochMilli(lastSeenMs).toString()
            client.from("profiles").update(
                ProfilePresencePatch(isOnline = isOnline, lastSeenAt = iso)
            ) {
                filter { eq("id", userId) }
            }
            Unit
        }.onFailure {
            if (it.message?.contains("is_online", ignoreCase = true) == true ||
                it.message?.contains("last_seen", ignoreCase = true) == true
            ) {
                NimbusCloudLog.warn("Presence columns missing — run supabase/phase4_presence.sql")
            } else {
                NimbusCloudLog.fail("updatePresence failed", it)
            }
        }

    suspend fun upsertPushToken(userId: String, token: String, deviceLabel: String): Result<Unit> =
        runCatching {
            NimbusCloudLog.step("UPSERT device_push_tokens user=$userId")
            client.from("device_push_tokens").upsert(
                DevicePushTokenRow(
                    userId = userId,
                    fcmToken = token,
                    deviceLabel = deviceLabel,
                    platform = "android"
                )
            )
            NimbusCloudLog.ok("device_push_tokens saved")
            Unit
        }.onFailure { NimbusCloudLog.fail("device_push_tokens upsert failed", it) }

    suspend fun deletePushToken(userId: String, token: String): Result<Unit> = runCatching {
        client.from("device_push_tokens").delete {
            filter {
                eq("user_id", userId)
                eq("fcm_token", token)
            }
        }
        Unit
    }.onFailure { NimbusCloudLog.fail("device_push_tokens delete failed", it) }

    suspend fun fetchLinkedDevices(userId: String): Result<List<DevicePushTokenRow>> = runCatching {
        client.from("device_push_tokens")
            .select { filter { eq("user_id", userId) } }
            .decodeList<DevicePushTokenRow>()
    }.onFailure { NimbusCloudLog.fail("device_push_tokens list failed", it) }
}

@Serializable
data class DevicePushTokenRow(
    val id: String? = null,
    @SerialName("user_id") val userId: String,
    @SerialName("fcm_token") val fcmToken: String,
    val platform: String = "android",
    @SerialName("device_label") val deviceLabel: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
)

@Serializable
data class FirmMemberRow(
    val email: String,
    @SerialName("display_name") val displayName: String? = null,
    val role: String = "member",
    @SerialName("is_active") val isActive: Boolean = true
)

data class FirmDirectoryResult(
    val ready: List<SupabaseProfileRow>,
    val pending: List<FirmMemberRow>
)

@Serializable
data class ProfilePresencePatch(
    @SerialName("is_online") val isOnline: Boolean,
    @SerialName("last_seen_at") val lastSeenAt: String
)

@Serializable
data class SupabaseProfileRow(
    val id: String,
    @SerialName("display_name") val displayName: String,
    @SerialName("phone_number") val phoneNumber: String? = null,
    val email: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    val about: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("is_online") val isOnline: Boolean? = null,
    @SerialName("last_seen_at") val lastSeenAt: String? = null
)

@Serializable
data class SupabaseChatRow(
    val id: String,
    val title: String,
    @SerialName("is_group") val isGroup: Boolean = false,
    @SerialName("peer_id") val peerId: String? = null
)

@Serializable
data class ChatMemberRow(
    @SerialName("chat_id") val chatId: String,
    @SerialName("user_id") val userId: String,
    val role: String = "member"
)

@Serializable
data class DirectChatIdRow(
    @SerialName("chat_id") val chatId: String
)

@Serializable
data class SupabaseMessageRow(
    val id: String? = null,
    @SerialName("chat_id") val chatId: String,
    @SerialName("sender_id") val senderId: String,
    val text: String? = null,
    val ciphertext: String? = null,
    @SerialName("message_type") val messageType: String? = null,
    @SerialName("ratchet_header") val ratchetHeader: String? = null,
    val type: String = "TEXT",
    @SerialName("media_url") val mediaUrl: String? = null,
    @SerialName("media_key_ciphertext") val mediaKeyCiphertext: String? = null,
    @SerialName("sender_copy") val senderCopy: String? = null,
    @SerialName("owner_copy") val ownerCopy: String? = null,
    val status: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("reply_to_id") val replyToId: String? = null,
    @SerialName("deleted_for_everyone") val deletedForEveryone: Boolean = false
) {
    fun isCloudTombstone(): Boolean {
        if (deletedForEveryone) return true
        if (status.equals("DELETED", ignoreCase = true)) return true
        val system = type.equals("SYSTEM", ignoreCase = true) || type.equals("DELETED", ignoreCase = true)
        return system && ciphertext.isNullOrBlank() && text.isNullOrBlank()
    }
}

@Serializable
data class MessageStatusPatch(
    val status: String
)

@Serializable
data class IdentityBackupRow(
    @SerialName("user_id") val userId: String,
    val salt: String,
    val ciphertext: String
)

@Serializable
data class UserKeysRow(
    @SerialName("user_id") val userId: String,
    @SerialName("identity_key_pub") val identityKeyPub: String,
    @SerialName("signed_prekey_pub") val signedPrekeyPub: String,
    @SerialName("signed_prekey_sig") val signedPrekeySig: String,
    @SerialName("signed_prekey_id") val signedPrekeyId: Int,
    @SerialName("registration_id") val registrationId: Int,
    @SerialName("device_id") val deviceId: Int = 1
)

@Serializable
data class OtpkRow(
    @SerialName("user_id") val userId: String,
    @SerialName("key_id") val keyId: Int,
    @SerialName("public_key") val publicKey: String,
    @SerialName("consumed_at") val consumedAt: String? = null
)

@Serializable
data class ClaimedOtpkRow(
    @SerialName("key_id") val keyId: Int,
    @SerialName("public_key") val publicKey: String
)

@Serializable
data class DeviceRow(
    @SerialName("user_id") val userId: String,
    @SerialName("device_id") val deviceId: Int,
    @SerialName("device_name") val deviceName: String? = null,
    @SerialName("identity_key_pub") val identityKeyPub: String,
    val revoked: Boolean = false
)

@Serializable
data class MessageAuditRow(
    @SerialName("chat_id") val chatId: String? = null,
    @SerialName("sender_id") val senderId: String? = null,
    @SerialName("message_id") val messageId: String? = null,
    val event: String
)
