package com.nimbus.messenger.data.repository

import androidx.room.withTransaction
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import androidx.work.BackoffPolicy
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.nimbus.messenger.BuildConfig
import com.nimbus.messenger.core.util.DispatcherProvider
import com.nimbus.messenger.core.network.NetworkMonitor
import com.nimbus.messenger.data.local.NimbusDatabase
import com.nimbus.messenger.core.util.CloudTime
import com.nimbus.messenger.core.util.Ids
import com.nimbus.messenger.core.util.ImageCompress
import com.nimbus.messenger.core.util.MediaStoragePath
import com.nimbus.messenger.core.util.NimbusCloudLog
import com.nimbus.messenger.core.util.NimbusCryptoLog
import com.nimbus.messenger.data.crypto.GroupFanoutEnvelope
import com.nimbus.messenger.data.crypto.CryptoPrimitives
import com.nimbus.messenger.data.crypto.DecryptRetryGate
import com.nimbus.messenger.data.crypto.KeyManager
import com.nimbus.messenger.data.crypto.MediaCipher
import com.nimbus.messenger.data.crypto.MediaMessagePayload
import com.nimbus.messenger.data.crypto.MessageEnvelope
import com.nimbus.messenger.data.crypto.RatchetHeader
import com.nimbus.messenger.data.crypto.SenderMessageCopy
import com.nimbus.messenger.data.crypto.SignalCipher
import com.nimbus.messenger.data.crypto.TextBodyEnvelope
import com.nimbus.messenger.data.local.dao.ChatDao
import com.nimbus.messenger.data.local.dao.ChatMemberDao
import com.nimbus.messenger.data.local.dao.MessageDao
import com.nimbus.messenger.data.local.dao.UserDao
import com.nimbus.messenger.data.local.entity.ChatEntity
import com.nimbus.messenger.data.local.entity.ChatMemberEntity
import com.nimbus.messenger.data.local.entity.MessageEntity
import com.nimbus.messenger.data.local.entity.UserEntity
import com.nimbus.messenger.data.media.MediaLocalCache
import com.nimbus.messenger.data.mapper.InboundMessageCompose
import com.nimbus.messenger.data.mapper.toDomain
import com.nimbus.messenger.data.preferences.UserPreferencesDataSource
import com.nimbus.messenger.data.remote.supabase.SupabaseChatRow
import com.nimbus.messenger.data.remote.supabase.SupabaseMessageRow
import com.nimbus.messenger.data.remote.supabase.SupabaseMessengerDataSource
import com.nimbus.messenger.data.remote.supabase.toUserEntity
import com.nimbus.messenger.data.util.DemoSeed
import com.nimbus.messenger.data.worker.SendMessageWorker
import com.nimbus.messenger.data.worker.WorkKeys
import com.nimbus.messenger.domain.model.FirmDirectory
import com.nimbus.messenger.domain.model.FirmMember
import com.nimbus.messenger.domain.model.GroupMember
import com.nimbus.messenger.domain.model.Chat
import com.nimbus.messenger.domain.model.Message
import com.nimbus.messenger.domain.model.MessageStatus
import com.nimbus.messenger.domain.model.MessageType
import com.nimbus.messenger.domain.repository.ChatRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import android.content.Context
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class ChatRepositoryImpl(
    private val chatDao: ChatDao,
    private val messageDao: MessageDao,
    private val chatMemberDao: ChatMemberDao,
    private val userDao: UserDao,
    private val prefs: UserPreferencesDataSource,
    private val workManager: WorkManager,
    private val dispatchers: DispatcherProvider,
    private val cloud: SupabaseMessengerDataSource,
    private val signalCipher: SignalCipher,
    private val keyManager: KeyManager,
    private val database: NimbusDatabase,
    private val appContext: Context,
    private val networkMonitor: NetworkMonitor
) : ChatRepository {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val decryptRetryGate = DecryptRetryGate()
    private val mergedRows = MergedRowCache<SupabaseMessageRow>()

    override fun observeChats(): Flow<List<Chat>> =
        combine(
            prefs.preferences.map { it.currentUserId }.distinctUntilChanged(),
            chatDao.observeChats(),
            userDao.observePeers(),
            networkMonitor.isOnline
        ) { uid, chats, peers, online ->
            val peerMap = peers.associateBy { it.id }
            collapseDirectChatsForList(
                chats.filter { chat ->
                    chat.isGroup || chat.peerId == null || chat.peerId != uid
                }
            ).map { entity ->
                entity.toDomain(uid, peer = entity.peerId?.let { peerMap[it] }, networkOnline = online)
            }
        }
            .distinctUntilChanged { old, new -> chatListUiEqual(old, new) }
            .flowOn(dispatchers.io)

    /** Same rows in same order with same preview/unread/ticks → skip LazyColumn reset. */
    private fun chatListUiEqual(a: List<Chat>, b: List<Chat>): Boolean {
        if (a.size != b.size) return false
        return a.indices.all { i ->
            val x = a[i]
            val y = b[i]
            (x.peerId ?: x.id) == (y.peerId ?: y.id) &&
                x.id == y.id &&
                x.title == y.title &&
                x.lastMessagePreview == y.lastMessagePreview &&
                x.lastMessageAt == y.lastMessageAt &&
                x.unreadCount == y.unreadCount &&
                x.lastMessageStatus == y.lastMessageStatus &&
                x.lastMessageOutgoing == y.lastMessageOutgoing &&
                x.isOnline == y.isOnline &&
                x.peerLastSeen == y.peerLastSeen &&
                x.mutedUntil == y.mutedUntil &&
                x.archived == y.archived &&
                x.pinned == y.pinned
        }
    }

    /** One row per direct peer in the UI (WhatsApp-style), even if Room has legacy duplicates. */
    private fun collapseDirectChatsForList(chats: List<ChatEntity>): List<ChatEntity> {
        val (direct, other) = chats.partition { !it.isGroup && it.peerId != null }
        val onePerPeer = direct
            .groupBy { it.peerId!! }
            .map { (_, group) ->
                val best = group.maxWithOrNull(
                    compareBy<ChatEntity>(
                        { if (it.lastMessageText.isNotBlank()) 1 else 0 },
                        { it.lastMessageAt },
                        { it.unreadCount }
                    ).thenBy { it.id }
                ) ?: group.first()
                best.copy(
                    unreadCount = group.sumOf { it.unreadCount },
                    mutedUntil = group.maxOf { it.mutedUntil },
                    archived = group.any { it.archived },
                    pinned = group.any { it.pinned },
                    pinnedAt = group.maxOf { it.pinnedAt }
                )
            }
        return (onePerPeer + other).sortedWith(
            compareByDescending<ChatEntity> { it.pinned }
                .thenByDescending { it.pinnedAt }
                .thenByDescending { it.lastMessageAt }
        )
    }

    override fun observeChat(chatId: String): Flow<Chat?> =
        chatDao.observeChat(chatId).flatMapLatest { chat ->
            val peerId = chat?.peerId
            if (chat == null) {
                kotlinx.coroutines.flow.flowOf(null)
            } else if (peerId == null) {
                combine(prefs.preferences, networkMonitor.isOnline) { p, online ->
                    chat.toDomain(p.currentUserId, networkOnline = online)
                }
            } else {
                combine(prefs.preferences, userDao.observeUser(peerId), networkMonitor.isOnline) { p, peer, online ->
                    chat.toDomain(p.currentUserId, peer, networkOnline = online)
                }
            }
        }.flowOn(dispatchers.io)

    override fun observeMessages(chatId: String): Flow<PagingData<Message>> =
        chatDao.observeChat(chatId)
            .map { it?.peerId }
            .distinctUntilChanged()
            .flatMapLatest { peerId ->
                if (peerId != null) {
                    chatDao.observeDirectChatIdsForPeer(peerId)
                        .distinctUntilChanged()
                        .flatMapLatest { ids ->
                            messagesPagerForChatIds(ids.ifEmpty { listOf(chatId) })
                        }
                } else {
                    messagesPagerForChatIds(listOf(chatId))
                }
            }
            .flowOn(dispatchers.io)

    private fun messagesPagerForChatIds(chatIds: List<String>): Flow<PagingData<Message>> =
        prefs.preferences
            .map { it.currentUserId }
            .distinctUntilChanged()
            .flatMapLatest { userId ->
                Pager(
                    config = PagingConfig(pageSize = 30, prefetchDistance = 10, enablePlaceholders = false)
                ) {
                    if (chatIds.size == 1) {
                        messageDao.pagingSource(chatIds.first())
                    } else {
                        messageDao.pagingSourceForChats(chatIds)
                    }
                }
                    .flow
                    .map { paging -> paging.map { entity -> entity.toDomain(userId) } }
            }

    override suspend fun getOrCreateDirectChat(peerId: String): String {
        val currentUserId = prefs.preferences.first().currentUserId ?: error("Not signed in")
        chatDao.getAllDirectWithPeer(peerId).maxByOrNull { it.lastMessageAt }?.let {
            return resolveCanonicalChatId(it.id)
        }
        if (cloud.isReady) {
            cloud.getOrCreateDirectChatRemote(peerId)?.let { cloudChatId ->
                ensureChatFromCloud(cloudChatId)
                return resolveCanonicalChatId(
                    chatDao.getAllDirectWithPeer(peerId).maxByOrNull { it.lastMessageAt }?.id
                        ?: cloudChatId
                )
            }
            cloud.findDirectChatId(currentUserId, peerId)?.let { cloudChatId ->
                ensureChatFromCloud(cloudChatId)
                val localId = chatDao.getAllDirectWithPeer(peerId).maxByOrNull { it.lastMessageAt }?.id
                    ?: cloudChatId
                return resolveCanonicalChatId(localId)
            }
        }
        val peer = userDao.getById(peerId)
        val now = System.currentTimeMillis()
        val chatId = Ids.random()
        val chat = ChatEntity(
            id = chatId,
            title = peer?.displayName ?: "Unknown",
            avatarUrl = peer?.avatarUrl,
            isGroup = false,
            peerId = peerId,
            lastMessageText = "",
            lastMessageAt = now,
            lastMessageStatus = null,
            lastMessageSenderId = null,
            unreadCount = 0,
            isPeerOnline = peer?.isOnline ?: false,
            createdAt = now
        )
        chatDao.upsert(chat)
        if (cloud.isReady) {
            peer?.let { cloud.upsertProfile(it) }
            cloud.upsertChat(chat)
            cloud.upsertChatMembers(chatId, listOf(currentUserId, peerId))
        }
        return resolveCanonicalChatId(chatId)
    }

    override suspend fun createGroup(title: String, memberIds: List<String>): String {
        val currentUserId = prefs.preferences.first().currentUserId ?: error("Not signed in")
        val others = memberIds.filter { it != currentUserId }.distinct()
        require(others.isNotEmpty()) { "Pick at least one colleague" }
        val chatId = Ids.random()
        val now = System.currentTimeMillis()
        val name = title.trim().ifBlank { "Group" }
        val members = (others + currentUserId).distinct()
        val chat = ChatEntity(
            id = chatId,
            title = name,
            avatarUrl = null,
            isGroup = true,
            peerId = null,
            lastMessageText = "",
            lastMessageAt = now,
            lastMessageStatus = null,
            lastMessageSenderId = null,
            unreadCount = 0,
            isPeerOnline = false,
            createdAt = now
        )
        val memberRows = members.map { uid ->
            ChatMemberEntity(
                chatId = chatId,
                userId = uid,
                role = if (uid == currentUserId) "admin" else "member",
                joinedAt = now
            )
        }
        database.withTransaction {
            chatDao.upsert(chat)
            chatMemberDao.upsertAll(memberRows)
        }
        if (cloud.isReady) {
            cloud.upsertChat(chat)
            cloud.upsertChatMembers(chatId, members, adminIds = setOf(currentUserId))
        }
        postGroupSystem(chatId, "${actorName()} created this group")
        return chatId
    }

    override suspend fun addGroupMembers(chatId: String, memberIds: List<String>) {
        val me = prefs.preferences.first().currentUserId ?: return
        val chat = chatDao.getById(chatId) ?: return
        if (!chat.isGroup) return
        if (chatMemberDao.roleFor(chatId, me) != "admin") return
        val existing = chatMemberDao.userIdsForChat(chatId).toSet()
        val added = memberIds.filter { it !in existing && it != me }.distinct()
        if (added.isEmpty()) return
        val now = System.currentTimeMillis()
        chatMemberDao.upsertAll(
            added.map { ChatMemberEntity(chatId, it, "member", now) }
        )
        if (cloud.isReady) {
            cloud.upsertChatMembers(chatId, added)
        }
        val names = added.map { userDao.getById(it)?.displayName ?: "member" }
        postGroupSystem(chatId, "${actorName()} added ${names.joinToString()}")
    }

    override suspend fun removeGroupMember(chatId: String, userId: String) {
        val me = prefs.preferences.first().currentUserId ?: return
        if (chatMemberDao.roleFor(chatId, me) != "admin") return
        if (userId == me) {
            leaveGroup(chatId)
            return
        }
        val name = userDao.getById(userId)?.displayName ?: "member"
        chatMemberDao.deleteMember(chatId, userId)
        if (cloud.isReady) cloud.deleteChatMember(chatId, userId)
        postGroupSystem(chatId, "${actorName()} removed $name")
    }

    override suspend fun leaveGroup(chatId: String) {
        val me = prefs.preferences.first().currentUserId ?: return
        if (cloud.isReady) cloud.deleteChatMember(chatId, me)
        database.withTransaction {
            chatMemberDao.deleteForChat(chatId)
            messageDao.deleteByChatIds(listOf(chatId))
            chatDao.deleteByIds(listOf(chatId))
        }
    }

    override fun observeGroupMembers(chatId: String): Flow<List<GroupMember>> =
        combine(
            chatMemberDao.observeForChat(chatId),
            userDao.observePeers(),
            userDao.observeSelf()
        ) { members, peers, self ->
            val map = peers.associateBy { it.id }.toMutableMap()
            self?.let { map[it.id] = it }
            members.map { row ->
                val user = map[row.userId]
                GroupMember(
                    userId = row.userId,
                    displayName = user?.displayName ?: "Member",
                    avatarUrl = user?.avatarUrl,
                    role = row.role,
                    about = user?.about.orEmpty()
                )
            }.sortedWith(
                compareByDescending<GroupMember> { it.isAdmin }.thenBy { it.displayName.lowercase() }
            )
        }.flowOn(dispatchers.io)

    override fun observeGroupMemberCount(chatId: String): Flow<Int> =
        chatMemberDao.observeCount(chatId)

    override suspend fun sendText(chatId: String, text: String, replyToId: String?) {
        var activeId = resolveCanonicalChatId(chatId)
        var chat = chatDao.getById(activeId)
        if (chat == null) {
            runCatching { ensureChatFromCloud(chatId) }
            activeId = resolveCanonicalChatId(chatId)
            chat = chatDao.getById(activeId)
        }
        val currentUserId = prefs.preferences.first().currentUserId
            ?: error("Not signed in — cannot send")
        requireNotNull(chat) { "Chat not found locally for id=$chatId (resolved=$activeId)" }
        val resolvedChat = chat
        val peerId = resolvedChat.peerId
        val now = nextMessageTime(activeId, peerId)
        val messageId = Ids.random()
        val preview = text.take(80)
        val (replyId, replySnippet) = quoteSnapshot(replyToId)
        val encryptPlain = TextBodyEnvelope.encode(text, replyId, mentionIdsFor(activeId, text))

        // 1) Optimistic local write — chat list + conversation update instantly (before network/crypto).
        val pending = MessageEntity(
            id = messageId,
            chatId = activeId,
            senderId = currentUserId,
            text = text,
            type = MessageType.TEXT.name,
            status = MessageStatus.SENDING.name,
            mediaUrl = null,
            createdAt = now,
            senderCopyPlain = encryptPlain,
            replyToId = replyId,
            replyPreview = replySnippet
        )
        NimbusCloudLog.step("1/3 LOCAL save id=$messageId")
        database.withTransaction {
            messageDao.insert(pending)
            applyOutgoingPreview(activeId, peerId, preview, now, MessageStatus.SENDING.name, currentUserId)
        }

        var envelopeJson: String? = null
        var messageType = "WHISPER"
        var ratchetHeader = ""
        var ready = pending

        if (BuildConfig.E2E_ENCRYPTION_ENABLED && cloud.isReady) {
            ensureOwnKeysPublished()
            if (resolvedChat.isGroup) {
                NimbusCryptoLog.step("E2E group fan-out chat=$activeId")
                val fanout = encryptGroupCopies(activeId, currentUserId, encryptPlain)
                if (fanout == null) {
                    ready = pending.copy(status = MessageStatus.FAILED.name)
                    messageDao.insert(ready)
                    applyOutgoingPreview(
                        activeId, peerId, preview, now, MessageStatus.FAILED.name, currentUserId
                    )
                    return
                }
                envelopeJson = fanout
                messageType = GroupFanoutEnvelope.MESSAGE_TYPE
                ratchetHeader = ""
                ready = pending.copy(
                    ciphertext = envelopeJson,
                    messageType = messageType,
                    ratchetHeader = ratchetHeader
                )
                messageDao.insert(ready)
            } else if (peerId != null) {
            NimbusCryptoLog.step("E2E encrypt before upload peer=$peerId")
            val bundle = cloud.fetchPrekeyBundle(peerId)
            if (!signalCipher.hasSession(peerId) && bundle == null) {
                NimbusCryptoLog.fail(
                    "No prekey bundle for peer=$peerId — they must Sign in on their phone " +
                        "(publishes keys to user_keys). Also run supabase/e2e_keys_setup.sql once."
                )
                ready = pending.copy(status = MessageStatus.FAILED.name)
                messageDao.insert(ready)
                applyOutgoingPreview(
                    activeId, peerId, preview, now, MessageStatus.FAILED.name, currentUserId
                )
                return
            }
            val envelope = signalCipher.encryptForPeer(peerId, encryptPlain, bundle)
            envelopeJson = json.encodeToString(MessageEnvelope.serializer(), envelope)
            messageType = envelope.messageType
            ratchetHeader = envelope.ratchetHeaderB64
            ready = pending.copy(
                ciphertext = envelopeJson,
                messageType = messageType,
                ratchetHeader = ratchetHeader
            )
            messageDao.insert(ready)
            }
        }

        if (cloud.isReady) {
            NimbusCloudLog.step("2/3 CLOUD upload (ciphertext only)")
            if (!resolvedChat.isGroup) {
                cloud.upsertChat(resolvedChat)
                cloud.upsertChatMembers(activeId, listOfNotNull(currentUserId, peerId))
            }
            val upload = if (envelopeJson != null) {
                cloud.insertEncryptedMessage(
                    message = ready,
                    ciphertext = envelopeJson,
                    messageType = messageType,
                    ratchetHeader = ratchetHeader,
                    senderCopy = sealSenderCopy(encryptPlain)
                )
            } else {
                cloud.insertMessage(ready)
            }
            upload.onSuccess {
                applyOutgoingStatus(messageId, activeId, peerId, preview, now, currentUserId, MessageStatus.SENT)
                NimbusCloudLog.ok("2/3 CLOUD upload SUCCESS id=$messageId")
            }.onFailure { err ->
                if (isDuplicateKey(err)) {
                    applyOutgoingStatus(messageId, activeId, peerId, preview, now, currentUserId, MessageStatus.SENT)
                    NimbusCloudLog.ok("2/3 CLOUD upload already stored id=$messageId")
                } else {
                    applyOutgoingStatus(messageId, activeId, peerId, preview, now, currentUserId, MessageStatus.FAILED)
                    NimbusCloudLog.fail("2/3 CLOUD upload FAILED", err)
                }
            }
        }

        enqueueSend(messageId)
    }

    private suspend fun nextMessageTime(chatId: String, peerId: String?): Long {
        val ids = if (peerId != null) {
            chatDao.getAllDirectWithPeer(peerId).map { it.id }.ifEmpty { listOf(chatId) }
        } else {
            listOf(chatId)
        }
        val latest = messageDao.maxCreatedAt(ids) ?: 0L
        return maxOf(System.currentTimeMillis(), latest + 1L)
    }

    private suspend fun applyOutgoingPreview(
        chatId: String,
        peerId: String?,
        text: String,
        at: Long,
        status: String?,
        senderId: String
    ) {
        if (peerId != null) {
            chatDao.applyOutgoingPreviewForPeer(peerId, text, at, status, senderId)
        } else {
            chatDao.applyOutgoingPreview(chatId, text, at, status, senderId)
        }
    }

    private suspend fun applyInboundPreview(
        chatId: String,
        text: String,
        at: Long,
        status: String?,
        senderId: String?,
        unreadDelta: Int
    ) {
        val peerId = chatDao.getById(chatId)?.peerId
        if (peerId != null) {
            chatDao.applyInboundPreviewForPeer(
                peerId = peerId,
                unreadChatId = chatId,
                text = text,
                at = at,
                status = status,
                senderId = senderId,
                unreadDelta = unreadDelta
            )
        } else {
            chatDao.applyInboundPreview(
                chatId = chatId,
                text = text,
                at = at,
                status = status,
                senderId = senderId,
                unreadDelta = unreadDelta
            )
        }
    }

    private suspend fun applyOutgoingStatus(
        messageId: String,
        chatId: String,
        peerId: String?,
        text: String,
        createdAt: Long,
        senderId: String,
        status: MessageStatus
    ) {
        messageDao.updateStatusIfAdvanced(messageId, status.name)
        val chat = chatDao.getById(chatId)
        if (chat != null &&
            chat.lastMessageSenderId == senderId &&
            chat.lastMessageText == text &&
            status != MessageStatus.SENDING
        ) {
            if (peerId != null) {
                chatDao.updateLastMessageStatusForPeer(peerId, status.name)
            } else {
                chatDao.updateLastMessageStatus(chatId, status.name)
            }
        } else {
            applyOutgoingPreview(chatId, peerId, text, createdAt, status.name, senderId)
        }
    }

    override suspend fun sendEncryptedMedia(
        chatId: String,
        bytes: ByteArray,
        mimeHint: String,
        type: MessageType,
        filename: String?,
        durationMs: Long
    ) {
        val activeId = resolveCanonicalChatId(chatId)
        val currentUserId = prefs.preferences.first().currentUserId ?: return
        val chat = chatDao.getById(activeId) ?: return
        val peerId = chat.peerId
        require(cloud.isReady) { "Supabase required for media" }
        require(chat.isGroup || peerId != null) { "Media send requires a chat peer" }
        require(bytes.isNotEmpty()) { "Empty attachment" }
        require(bytes.size <= MAX_ATTACHMENT_BYTES) { "File is too large (max 20 MB)" }

        val blob = if (type == MessageType.IMAGE) ImageCompress.forUpload(bytes) else bytes
        val caption = MediaMessagePayload.fallbackCaption(type.name, filename)
        val now = nextMessageTime(activeId, peerId)
        val messageId = Ids.random()
        MediaLocalCache.save(appContext, messageId, blob)

        val pending = MessageEntity(
            id = messageId,
            chatId = activeId,
            senderId = currentUserId,
            text = caption,
            type = type.name,
            status = MessageStatus.SENDING.name,
            mediaUrl = null,
            createdAt = now,
            senderCopyPlain = null
        )
        database.withTransaction {
            messageDao.insert(pending)
            applyOutgoingPreview(activeId, peerId, caption, now, MessageStatus.SENDING.name, currentUserId)
        }

        NimbusCryptoLog.step("Encrypt media type=${type.name} bytes=${blob.size}")
        ensureOwnKeysPublished()
        val mediaCipher = MediaCipher(signalCipher)
        val encrypted = mediaCipher.encryptBytes(blob, activeId)
        val storagePath = cloud.uploadEncryptedMedia(encrypted.storageObjectName, encrypted.encryptedBytes)
            .getOrElse { throw it }

        val payload = MediaMessagePayload(
            caption = caption,
            mime = mimeHint,
            mediaKeyB64 = encrypted.mediaKeyPlainB64,
            filename = filename,
            sizeBytes = blob.size.toLong(),
            durationMs = durationMs
        )
        val senderCopyPlain = MediaMessagePayload.encode(payload)
        val envelopeJson: String
        val outboundType: String
        val ratchetHeader: String
        if (chat.isGroup) {
            val fanout = encryptGroupCopies(activeId, currentUserId, senderCopyPlain)
            if (fanout == null) {
                messageDao.insert(pending.copy(status = MessageStatus.FAILED.name))
                applyOutgoingPreview(activeId, peerId, caption, now, MessageStatus.FAILED.name, currentUserId)
                return
            }
            envelopeJson = fanout
            outboundType = GroupFanoutEnvelope.MESSAGE_TYPE
            ratchetHeader = ""
        } else {
            val directPeer = peerId!!
            val bundle = cloud.fetchPrekeyBundle(directPeer)
            if (!signalCipher.hasSession(directPeer) && bundle == null) {
                NimbusCryptoLog.fail("Media send blocked — peer $directPeer has no published keys")
                messageDao.insert(pending.copy(status = MessageStatus.FAILED.name))
                applyOutgoingPreview(activeId, peerId, caption, now, MessageStatus.FAILED.name, currentUserId)
                return
            }
            val envelope = signalCipher.encryptForPeer(directPeer, senderCopyPlain, bundle)
            envelopeJson = json.encodeToString(MessageEnvelope.serializer(), envelope)
            outboundType = envelope.messageType
            ratchetHeader = envelope.ratchetHeaderB64
        }

        val message = pending.copy(
            mediaUrl = storagePath,
            ciphertext = envelopeJson,
            messageType = outboundType,
            ratchetHeader = ratchetHeader,
            senderCopyPlain = senderCopyPlain
        )
        messageDao.insert(message)

        cloud.insertEncryptedMessage(
            message,
            envelopeJson,
            outboundType,
            ratchetHeader,
            null,
            sealSenderCopy(senderCopyPlain)
        ).onSuccess {
            applyOutgoingStatus(message.id, activeId, peerId, caption, now, currentUserId, MessageStatus.SENT)
            NimbusCryptoLog.ok("Encrypted media message sent id=${message.id}")
        }.onFailure {
            applyOutgoingStatus(message.id, activeId, peerId, caption, now, currentUserId, MessageStatus.FAILED)
            NimbusCryptoLog.fail("Media message upload failed", it)
        }
        enqueueSend(message.id)
    }

    override suspend fun loadMediaBytes(messageId: String): ByteArray? {
        val msg = messageDao.getById(messageId) ?: return null
        if (msg.type !in MEDIA_BLOB_TYPES) return null
        val currentUserId = prefs.preferences.first().currentUserId ?: return null

        MediaLocalCache.load(appContext, messageId)?.let { return it }

        val storagePath = MediaStoragePath.fromMediaUrl(msg.mediaUrl) ?: return null
        val encrypted = cloud.downloadEncryptedMedia(storagePath).getOrNull() ?: return null
        val mediaKey = resolveMediaKeyB64(msg, currentUserId) ?: return null
        return runCatching {
            MediaCipher(signalCipher).decryptBytes(encrypted, mediaKey)
        }.onSuccess { plain ->
            MediaLocalCache.save(appContext, messageId, plain)
        }.onFailure {
            NimbusCryptoLog.fail("Media decrypt failed id=$messageId", it)
        }.getOrNull()
    }

    private suspend fun resolveMediaKeyB64(msg: MessageEntity, currentUserId: String): String? {
        val chat = chatDao.getById(msg.chatId) ?: return null

        if (msg.senderId == currentUserId) {
            resolveOwnMediaKeyB64(msg)?.let { return it }
        }

        if (!msg.ciphertext.isNullOrBlank() && msg.senderId != currentUserId) {
            val (plain, failed) = attemptDecrypt(msg.senderId, msg.ciphertext, msg.messageType)
            if (!failed) {
                MediaMessagePayload.decodeOrNull(plain)?.mediaKeyB64?.let { return it }
            }
        }

        val peerId = chat.peerId ?: return null
        val decryptPeer = if (msg.senderId == currentUserId) peerId else msg.senderId
        msg.mediaKeyCiphertext?.let { wrapped ->
            return runCatching {
                MediaCipher(signalCipher).unwrapMediaKeyFromPeer(decryptPeer, wrapped, currentUserId)
            }.getOrNull()
        }
        return null
    }

    private suspend fun resolveOwnMediaKeyB64(msg: MessageEntity): String? {
        msg.senderCopyPlain?.let { plain ->
            MediaMessagePayload.decodeOrNull(plain)?.mediaKeyB64?.let { return it }
        }
        val row = cloud.fetchMessageById(msg.id).getOrNull() ?: return null
        val opened = SenderMessageCopy.open(row.senderCopy, keyManager) ?: return null
        val key = MediaMessagePayload.decodeOrNull(opened)?.mediaKeyB64 ?: return null
        messageDao.insert(msg.copy(senderCopyPlain = opened))
        return key
    }

    override suspend fun retryMessage(messageId: String) {
        val message = messageDao.getById(messageId) ?: return
        val chat = chatDao.getById(message.chatId) ?: return
        val peerId = chat.peerId
        messageDao.updateStatus(messageId, MessageStatus.SENDING.name)

        var working = message
        var ciphertext = working.ciphertext
        var messageType = working.messageType ?: "WHISPER"
        var ratchetHeader = working.ratchetHeader.orEmpty()

        if (BuildConfig.E2E_ENCRYPTION_ENABLED && cloud.isReady && ciphertext.isNullOrBlank()) {
            ensureOwnKeysPublished()
            val encryptPlain = working.senderCopyPlain
                ?: TextBodyEnvelope.encode(working.text, working.replyToId)
            if (chat.isGroup) {
                val fanout = encryptGroupCopies(chat.id, working.senderId, encryptPlain)
                if (fanout == null) {
                    messageDao.updateStatus(messageId, MessageStatus.FAILED.name)
                    return
                }
                ciphertext = fanout
                messageType = GroupFanoutEnvelope.MESSAGE_TYPE
                ratchetHeader = ""
                working = working.copy(
                    status = MessageStatus.SENDING.name,
                    ciphertext = ciphertext,
                    messageType = messageType,
                    ratchetHeader = ratchetHeader,
                    senderCopyPlain = working.senderCopyPlain ?: encryptPlain
                )
                messageDao.insert(working)
            } else if (peerId != null) {
            val bundle = cloud.fetchPrekeyBundle(peerId)
            if (!signalCipher.hasSession(peerId) && bundle == null) {
                messageDao.updateStatus(messageId, MessageStatus.FAILED.name)
                NimbusCryptoLog.fail(
                    "Retry blocked — peer=$peerId has no encryption keys. Ask them to Sign out + Sign in."
                )
                return
            }
            val envelope = signalCipher.encryptForPeer(peerId, encryptPlain, bundle)
            ciphertext = json.encodeToString(MessageEnvelope.serializer(), envelope)
            messageType = envelope.messageType
            ratchetHeader = envelope.ratchetHeaderB64
            working = working.copy(
                status = MessageStatus.SENDING.name,
                ciphertext = ciphertext,
                messageType = messageType,
                ratchetHeader = ratchetHeader,
                senderCopyPlain = working.senderCopyPlain ?: encryptPlain
            )
            messageDao.insert(working)
            }
        }

        if (cloud.isReady) {
            val updated = working.copy(
                status = MessageStatus.SENDING.name,
                ciphertext = ciphertext,
                messageType = messageType,
                ratchetHeader = ratchetHeader
            )
            val upload = if (!ciphertext.isNullOrBlank()) {
                cloud.insertEncryptedMessage(
                    updated,
                    ciphertext,
                    messageType,
                    ratchetHeader,
                    senderCopy = sealSenderCopy(updated)
                )
            } else {
                cloud.insertMessage(updated)
            }
            upload.onSuccess { messageDao.updateStatus(messageId, MessageStatus.SENT.name) }
                .onFailure { err ->
                    if (isDuplicateKey(err)) {
                        messageDao.updateStatus(messageId, MessageStatus.SENT.name)
                    } else {
                        messageDao.updateStatus(messageId, MessageStatus.FAILED.name)
                    }
                }
        }
        enqueueSend(messageId)
    }

    private suspend fun ensureOwnKeysPublished() {
        val uid = prefs.preferences.first().currentUserId ?: return
        val identity = keyManager.getOrCreateIdentity()
        val cloudKeys = cloud.fetchUserKeys(uid)
        val identityRotated = cloudKeys?.identityKeyPub != identity.identityPublicB64
        val cloudUnused = if (identityRotated) 0 else cloud.countUnusedOtpks(uid)
        val freshOtpk = if (identityRotated || cloudUnused < 10) {
            keyManager.generateOneTimePrekeys(
                if (identityRotated) 20 else (10 - cloudUnused).coerceAtLeast(20)
            )
        } else {
            emptyList()
        }
        cloud.publishKeys(uid, identity, freshOtpk)
            .onSuccess {
                if (freshOtpk.isEmpty()) {
                    NimbusCryptoLog.ok("Identity keys confirmed (cloud OTPKs=$cloudUnused)")
                } else {
                    NimbusCryptoLog.ok("Published identity + ${freshOtpk.size} OTPKs (cloud was $cloudUnused)")
                }
            }
            .onFailure {
                NimbusCryptoLog.fail(
                    "Could not publish your keys — run supabase/e2e_keys_setup.sql then Sign out + Sign in",
                    it
                )
            }
    }

    override suspend fun deleteMessage(messageId: String, forEveryone: Boolean) {
        val message = messageDao.getById(messageId) ?: return
        val currentUserId = prefs.preferences.first().currentUserId
        val everyone = forEveryone && currentUserId != null && message.senderId == currentUserId
        if (everyone) {
            messageDao.markDeletedForEveryone(messageId)
            refreshChatPreviewAfterDelete(message.chatId)
            if (cloud.isReady) {
                val uploaded = cloud.markMessageDeletedForEveryone(messageId)
                if (uploaded.isFailure) {
                    NimbusCloudLog.warn("Tombstone update failed — not deleting cloud row so peer can still sync")
                }
            }
        } else {
            messageDao.deleteById(messageId)
            refreshChatPreviewAfterDelete(message.chatId)
        }
    }

    override suspend fun markChatUnread(chatId: String) {
        val activeId = resolveCanonicalChatId(chatId)
        val peerId = chatDao.getById(activeId)?.peerId
        if (peerId != null) chatDao.markUnreadForPeer(peerId) else chatDao.markUnread(activeId)
    }

    override suspend fun setChatMuted(chatId: String, muted: Boolean) {
        val until = if (muted) Long.MAX_VALUE else 0L
        applyToChatOrPeer(chatId, { chatDao.setMutedUntilForPeer(it, until) }) {
            chatDao.setMutedUntil(it, until)
        }
    }

    override suspend fun setChatArchived(chatId: String, archived: Boolean) {
        applyToChatOrPeer(chatId, { chatDao.setArchivedForPeer(it, archived) }) {
            chatDao.setArchived(it, archived)
        }
    }

    override suspend fun setChatPinned(chatId: String, pinned: Boolean) {
        val at = if (pinned) System.currentTimeMillis() else 0L
        applyToChatOrPeer(chatId, { chatDao.setPinnedForPeer(it, pinned, at) }) {
            chatDao.setPinned(it, pinned, at)
        }
    }

    override suspend fun searchMessages(chatId: String, query: String): List<Message> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val uid = prefs.preferences.first().currentUserId
        return messageDao.searchInChats(relatedChatIds(chatId), q).map { it.toDomain(uid) }
    }

    override suspend fun loadChatImages(chatId: String): List<Message> {
        val uid = prefs.preferences.first().currentUserId
        return messageDao.imagesForChats(relatedChatIds(chatId)).map { it.toDomain(uid) }
    }

    override suspend fun setMessageStarred(messageId: String, starred: Boolean) {
        messageDao.setStarred(messageId, starred)
    }

    override suspend fun forwardMessage(messageId: String, toChatId: String) {
        val source = messageDao.getById(messageId) ?: return
        if (source.deletedForEveryone) return
        val target = resolveCanonicalChatId(toChatId)
        when (source.type) {
            MessageType.IMAGE.name,
            MessageType.DOCUMENT.name,
            MessageType.AUDIO.name,
            MessageType.VIDEO.name -> {
                val bytes = loadMediaBytes(messageId) ?: return
                val mime = when (source.type) {
                    MessageType.IMAGE.name -> "image/jpeg"
                    MessageType.AUDIO.name -> "audio/mp4"
                    MessageType.VIDEO.name -> "video/mp4"
                    else -> "application/octet-stream"
                }
                val filename = source.text.removePrefix("📄 ").takeIf { source.type == MessageType.DOCUMENT.name }
                sendEncryptedMedia(target, bytes, mime, MessageType.valueOf(source.type), filename, 0L)
            }
            MessageType.SYSTEM.name -> return
            else -> {
                val body = source.text.trim()
                if (body.isBlank()) return
                sendText(target, body, replyToId = null)
            }
        }
    }

    private suspend fun applyToChatOrPeer(
        chatId: String,
        peerOp: suspend (String) -> Unit,
        chatOp: suspend (String) -> Unit
    ) {
        val activeId = resolveCanonicalChatId(chatId)
        val peerId = chatDao.getById(activeId)?.peerId
        if (peerId != null) peerOp(peerId) else chatOp(activeId)
    }

    private suspend fun relatedChatIds(chatId: String): List<String> {
        val activeId = resolveCanonicalChatId(chatId)
        val peerId = chatDao.getById(activeId)?.peerId
        return if (peerId != null) {
            chatDao.getAllDirectWithPeer(peerId).map { it.id }.ifEmpty { listOf(activeId) }
        } else {
            listOf(activeId)
        }
    }

    private suspend fun quoteSnapshot(replyToId: String?): Pair<String?, String?> {
        if (replyToId.isNullOrBlank()) return null to null
        val parent = messageDao.getById(replyToId)
        return replyToId to InboundMessageCompose.quotePreview(parent)
    }

    private suspend fun refreshChatPreviewAfterDelete(chatId: String) {
        val latest = messageDao.getLatestForChat(chatId)
        if (latest == null) {
            chatDao.updateLastMessage(chatId, "", 0L, null, null)
        } else {
            chatDao.updateLastMessage(
                chatId, latest.text, latest.createdAt, latest.status, latest.senderId
            )
        }
    }

    override suspend fun markChatRead(chatId: String) {
        val activeId = resolveCanonicalChatId(chatId)
        chatDao.clearUnread(activeId)
        val peerId = chatDao.getById(activeId)?.peerId ?: return
        val currentUserId = prefs.preferences.first().currentUserId ?: return

        if (cloud.isReady) {
            val relatedIds = buildSet {
                add(activeId)
                cloud.findAllDirectChatIds(currentUserId, peerId).forEach { add(it) }
            }
            relatedIds.forEach { cid ->
                // Cloud: mark peer's outgoing rows READ → they see blue ticks (✓✓).
                cloud.updateMessagesStatusForSender(cid, peerId, MessageStatus.READ.name)
            }
            NimbusCloudLog.ok("Read receipt → peer=$peerId chats=${relatedIds.size}")
        }
    }

    /** Pull cloud status for our outgoing messages (catch-up when realtime was offline). */
    private suspend fun syncOutgoingStatusesForChat(chatId: String) {
        if (!cloud.isReady) return
        val currentUserId = prefs.preferences.first().currentUserId ?: return
        val rows = cloud.fetchAllMessages().getOrNull().orEmpty()
            .filter { it.chatId == chatId && it.senderId == currentUserId }
        var advanced = 0
        rows.forEach { row ->
            val id = row.id ?: return@forEach
            val cloudStatus = row.status ?: return@forEach
            if (messageDao.updateStatusIfAdvanced(id, cloudStatus) > 0) {
                advanced++
            }
        }
        if (advanced > 0) {
            messageDao.getLatestForChat(chatId)?.let { latest ->
                if (latest.senderId == currentUserId) {
                    chatDao.updateLastMessageStatus(chatId, latest.status)
                }
            }
            NimbusCloudLog.info("Synced $advanced outgoing tick(s) for chat=$chatId")
        }
    }

    override suspend fun seedIfEmpty() {
        if (chatDao.count() == 0) {
            refreshFirmDirectory()
        }
    }

    override suspend fun refreshFirmDirectory(): FirmDirectory {
        val prefsSnapshot = prefs.preferences.first()
        val currentUserId = prefsSnapshot.currentUserId ?: return FirmDirectory()
        val myEmail = prefsSnapshot.email.ifBlank { cloud.sessionEmail().orEmpty() }
        purgeDemoData()
        userDao.clearContacts()
        if (!cloud.isReady || myEmail.isBlank()) {
            NimbusCloudLog.warn("Cannot refresh firm directory — not configured or no email")
            return FirmDirectory()
        }
        userDao.observeSelf().first()?.let { self ->
            ensureOwnKeysPublished()
            cloud.upsertProfile(self, myEmail.ifBlank { null })
                .onFailure { NimbusCloudLog.fail("Could not sync your profile to Supabase", it) }
        }
        return cloud.fetchFirmDirectory(currentUserId, myEmail).fold(
            onSuccess = { result ->
                val contacts = result.ready.map { row ->
                    row.toUserEntity(isSelf = false, isContact = true)
                }
                userDao.upsertAll(contacts)
                val pending = result.pending.map { row ->
                    FirmMember(
                        email = row.email,
                        displayName = row.displayName.orEmpty().ifBlank {
                            row.email.substringBefore("@")
                        },
                        role = row.role,
                        isActive = row.isActive
                    )
                }
                NimbusCloudLog.ok(
                    "Firm directory refreshed contacts=${contacts.size} pending=${pending.size}"
                )
                FirmDirectory(
                    contacts = contacts.map { it.toDomain() },
                    pendingInvites = pending
                )
            },
            onFailure = {
                NimbusCloudLog.fail("Could not refresh firm directory", it)
                FirmDirectory()
            }
        )
    }

    override suspend fun clearLocalMessagingData() {
        database.withTransaction {
            messageDao.deleteAll()
            chatMemberDao.deleteAll()
            chatDao.deleteAll()
            userDao.clearContacts()
        }
        NimbusCloudLog.ok("Local chats/messages cleared for account switch")
    }

    override suspend fun syncChatsFromCloud(repairDuplicates: Boolean) {
        if (!cloud.isReady) return
        val currentUserId = prefs.preferences.first().currentUserId ?: return
        NimbusCloudLog.step(
            "syncChatsFromCloud → pull chat_members + chats repair=$repairDuplicates"
        )
        val memberships = cloud.fetchChatMembersForUser(currentUserId).getOrElse {
            NimbusCloudLog.fail("syncChatsFromCloud failed", it)
            return
        }
        val chatIds = memberships.map { it.chatId }.distinct()
        if (chatIds.isEmpty()) {
            NimbusCloudLog.info("syncChatsFromCloud: no cloud chats yet")
            return
        }
        val chats = cloud.fetchChats(chatIds).getOrElse {
            NimbusCloudLog.fail("syncChatsFromCloud chats fetch failed", it)
            return
        }
        var merged = 0
        chats.forEach { row ->
            mergeCloudChat(row, currentUserId)
            if (row.isGroup) refreshMembersFromCloud(row.id)
            merged++
        }
        NimbusCloudLog.ok("syncChatsFromCloud merged $merged chat(s)")
        if (repairDuplicates) {
            repairAndDedupeChats(currentUserId)
        }
    }

    private suspend fun repairAndDedupeChats(currentUserId: String) {
        database.withTransaction {
            repairLocalDirectChatPeers(currentUserId)
            dedupeDirectChatsByPeer(currentUserId)
        }
    }

    override suspend fun ensureChatFromCloud(chatId: String) {
        if (!cloud.isReady) return
        val currentUserId = prefs.preferences.first().currentUserId ?: return
        if (chatDao.getById(chatId) == null) {
            val row = cloud.fetchChats(listOf(chatId)).getOrNull()?.firstOrNull() ?: return
            mergeCloudChat(row, currentUserId)
        }
        if (chatDao.getById(chatId)?.isGroup == true) refreshMembersFromCloud(chatId)
    }

    private suspend fun mergeCloudChat(row: SupabaseChatRow, currentUserId: String) {
        if (!row.isGroup) {
            val peerId = resolveDirectChatPeerId(row.id, currentUserId, row.peerId) ?: run {
                NimbusCloudLog.warn("skip direct chat ${row.id} — could not resolve peer")
                return
            }
            upsertLocalDirectChat(row, currentUserId, peerId, chatDao.getById(row.id))
            return
        }
        val peerId = row.peerId
        upsertLocalDirectChat(row, currentUserId, peerId, chatDao.getById(row.id))
    }

    private suspend fun upsertLocalDirectChat(
        row: SupabaseChatRow,
        currentUserId: String,
        peerId: String?,
        existing: ChatEntity?
    ) {
        val peer = peerId?.let { id -> loadOrFetchPeer(id) }
        val displayTitle = when {
            !row.isGroup && peer != null -> peer.displayName
            else -> peer?.displayName ?: row.title
        }
        val now = System.currentTimeMillis()
        chatDao.upsert(
            ChatEntity(
                id = row.id,
                title = displayTitle,
                avatarUrl = peer?.avatarUrl,
                isGroup = row.isGroup,
                peerId = peerId,
                lastMessageText = existing?.lastMessageText.orEmpty(),
                lastMessageAt = existing?.lastMessageAt ?: now,
                lastMessageStatus = existing?.lastMessageStatus,
                lastMessageSenderId = existing?.lastMessageSenderId,
                unreadCount = existing?.unreadCount ?: 0,
                isPeerOnline = peer?.isOnline ?: false,
                createdAt = existing?.createdAt ?: now,
                mutedUntil = existing?.mutedUntil ?: 0L,
                archived = existing?.archived ?: false,
                pinned = existing?.pinned ?: false,
                pinnedAt = existing?.pinnedAt ?: 0L
            )
        )
    }

    private suspend fun loadOrFetchPeer(id: String): UserEntity? =
        userDao.getById(id) ?: cloud.fetchProfile(id)?.let { profile ->
            profile.toUserEntity(isSelf = false, isContact = true).also { userDao.upsert(it) }
        }

    /** peer_id in cloud is from the creator's view — always resolve the other member locally. */
    private suspend fun resolveDirectChatPeerId(
        chatId: String,
        currentUserId: String,
        cloudPeerId: String?
    ): String? {
        val fromMembers = resolvePeerId(chatId, currentUserId)
        if (fromMembers != null && fromMembers != currentUserId) return fromMembers
        return cloudPeerId?.takeUnless { it == currentUserId }
    }

    private suspend fun repairLocalDirectChatPeers(currentUserId: String) {
        chatDao.getAllDirect().forEach { chat ->
            val needsRepair = chat.peerId == null ||
                chat.peerId == currentUserId ||
                chat.title.equals(userDao.getById(currentUserId)?.displayName, ignoreCase = true)
            if (!needsRepair) return@forEach
            val correctPeer = resolveDirectChatPeerId(chat.id, currentUserId, chat.peerId) ?: return@forEach
            val peer = loadOrFetchPeer(correctPeer) ?: return@forEach
            chatDao.upsert(
                chat.copy(peerId = correctPeer, title = peer.displayName, avatarUrl = peer.avatarUrl)
            )
            NimbusCloudLog.info("Repaired chat ${chat.id} title → ${peer.displayName}")
        }
    }

    private suspend fun dedupeDirectChatsByPeer(currentUserId: String) {
        val resolved = mutableListOf<ChatEntity>()
        for (chat in chatDao.getAllDirect()) {
            val peer = resolveDirectChatPeerId(chat.id, currentUserId, chat.peerId)
                ?: chat.peerId?.takeUnless { it == currentUserId }
            if (peer == null || peer == currentUserId) continue
            if (chat.peerId != peer) {
                val peerUser = loadOrFetchPeer(peer)
                chatDao.upsert(
                    chat.copy(
                        peerId = peer,
                        title = peerUser?.displayName ?: chat.title,
                        avatarUrl = peerUser?.avatarUrl ?: chat.avatarUrl
                    )
                )
            }
            resolved += chat.copy(peerId = peer)
        }
        for ((peerId, chats) in resolved.groupBy { it.peerId!! }) {
            if (chats.size <= 1) continue
            var keep = chats.first()
            var keepMessageCount = messageDao.countForChat(keep.id)
            for (candidate in chats.drop(1)) {
                val count = messageDao.countForChat(candidate.id)
                if (count > keepMessageCount ||
                    (count == keepMessageCount && candidate.lastMessageAt > keep.lastMessageAt)
                ) {
                    keep = candidate
                    keepMessageCount = count
                }
            }
            // Re-check keep still exists (stale snapshot after concurrent merges).
            if (chatDao.getById(keep.id) == null) continue
            for (dup in chats.filter { it.id != keep.id }) {
                mergeChatMessagesInto(dup.id, keep.id)
            }
            val latest = messageDao.getLatestForChat(keep.id)
            if (latest != null) {
                chatDao.updateLastMessage(
                    keep.id,
                    latest.text.take(80),
                    latest.createdAt,
                    latest.status,
                    latest.senderId
                )
            }
        }
    }

    private suspend fun dedupeLocalDirectChats(peerId: String?, canonicalChatId: String) {
        if (peerId == null) return
        if (chatDao.getById(canonicalChatId) == null) {
            NimbusCloudLog.warn("Skip dedupe — target chat $canonicalChatId missing")
            return
        }
        chatDao.getAllDirectWithPeer(peerId)
            .filter { it.id != canonicalChatId }
            .forEach { dup -> mergeChatMessagesInto(dup.id, canonicalChatId) }
    }

    /**
     * Move messages from [fromChatId] → [toChatId], then delete the empty source chat.
     * Never throws FK errors: target must exist; source delete is best-effort.
     */
    private suspend fun mergeChatMessagesInto(fromChatId: String, toChatId: String) {
        if (fromChatId == toChatId) return
        if (chatDao.getById(toChatId) == null) {
            NimbusCloudLog.warn("Skip merge $fromChatId → $toChatId (target missing)")
            return
        }
        if (chatDao.getById(fromChatId) == null) {
            // Orphan messages pointing at a deleted chat — try move if any remain.
            runCatching { messageDao.reassignChatId(fromChatId, toChatId) }
            return
        }
        runCatching {
            messageDao.reassignChatId(fromChatId, toChatId)
            chatDao.deleteByIds(listOf(fromChatId))
            NimbusCloudLog.info("Merged chat $fromChatId → $toChatId")
        }.onFailure { err ->
            NimbusCloudLog.fail("Merge chat failed $fromChatId → $toChatId", err)
            // Last resort: drop the duplicate chat only if it has no messages left.
            if (messageDao.countForChat(fromChatId) == 0) {
                runCatching { chatDao.deleteByIds(listOf(fromChatId)) }
            }
        }
    }

    override suspend fun syncMessagesForChat(chatId: String) {
        if (!cloud.isReady) return
        val activeId = ensureLocalChatId(chatId) ?: return
        ensureChatFromCloud(activeId)
        val currentUserId = prefs.preferences.first().currentUserId
        val peerId = chatDao.getById(activeId)?.peerId
        val relatedChatIds = collectRelatedChatIds(activeId, peerId, currentUserId)
        val rows = cloud.fetchAllMessages().getOrElse {
            NimbusCloudLog.fail("syncMessagesForChat failed", it)
            return
        }
        var written = 0
        rows.filter { it.chatId in relatedChatIds }
            .sortedBy { parseCloudTimestamp(it.createdAt) }
            .forEach { row ->
                if (mergeCloudMessage(row, currentUserId, activeId)) written++
            }
        NimbusCloudLog.ok(
            "syncMessagesForChat chat=$activeId related=${relatedChatIds.size} merged $written message(s)"
        )
        redDecryptChatMessages(activeId)
        rebuildChatPreviewsFromMessages()
    }

    override suspend fun resolveConversationLocal(chatId: String): String {
        val openedPeerId = chatDao.getById(chatId)?.peerId
            ?: resolvePeerId(chatId, prefs.preferences.first().currentUserId.orEmpty())

        var resolved = chatDao.getById(chatId)?.let { resolveCanonicalChatId(it.id) }
        if (resolved == null && openedPeerId != null) {
            resolved = chatDao.getAllDirectWithPeer(openedPeerId)
                .maxByOrNull { it.lastMessageAt }
                ?.let { resolveCanonicalChatId(it.id) }
        }
        if (resolved == null && networkMonitor.isOnline.value && cloud.isReady) {
            runCatching { ensureChatFromCloud(chatId) }
                .onFailure { NimbusCloudLog.fail("ensureChatFromCloud failed", it) }
            resolved = chatDao.getById(chatId)?.let { resolveCanonicalChatId(it.id) } ?: chatId
        }
        return chatDao.getById(resolved ?: chatId)?.let { resolveCanonicalChatId(it.id) }
            ?: resolved
            ?: chatId
    }

    override suspend fun syncConversationInBackground(chatId: String) {
        if (!networkMonitor.isOnline.value || !cloud.isReady) return
        val resolved = resolveConversationLocal(chatId)
        runCatching { syncMessagesForChat(resolved) }
            .onFailure { NimbusCloudLog.fail("syncMessagesForChat failed", it) }
        runCatching { redDecryptChatMessages(resolved) }
        runCatching { syncOutgoingStatusesForChat(resolved) }
    }

    override suspend fun prepareConversation(chatId: String): String {
        val resolved = resolveConversationLocal(chatId)
        syncConversationInBackground(resolved)
        return chatDao.getById(resolved)?.let { resolveCanonicalChatId(it.id) } ?: resolved
    }

    /** Prefer an existing local chat id (after dedupe may have removed [chatId]). */
    private suspend fun ensureLocalChatId(
        chatId: String,
        peerHint: String? = null
    ): String? {
        chatDao.getById(chatId)?.let { return resolveCanonicalChatId(it.id) }
        val peerId = peerHint
            ?: resolvePeerId(chatId, prefs.preferences.first().currentUserId.orEmpty())
        if (peerId != null) {
            val siblings = chatDao.getAllDirectWithPeer(peerId)
            if (siblings.isNotEmpty()) {
                return resolveCanonicalChatId(siblings.first().id)
            }
        }
        return null
    }

    private suspend fun collectRelatedChatIds(
        activeId: String,
        peerId: String?,
        currentUserId: String?
    ): Set<String> = buildSet {
        add(activeId)
        if (peerId != null) {
            chatDao.getAllDirectWithPeer(peerId).forEach { add(it.id) }
            if (currentUserId != null) {
                cloud.findAllDirectChatIds(currentUserId, peerId).forEach { add(it) }
            }
        }
    }

    private suspend fun consolidatePeerMessages(peerId: String, canonicalChatId: String) {
        val targetId = when {
            chatDao.getById(canonicalChatId) != null -> canonicalChatId
            else -> chatDao.getAllDirectWithPeer(peerId).maxByOrNull { it.lastMessageAt }?.id
        } ?: return

        chatDao.getAllDirectWithPeer(peerId)
            .filter { it.id != targetId }
            .forEach { dup -> mergeChatMessagesInto(dup.id, targetId) }

        messageDao.getLatestForChat(targetId)?.let { latest ->
            chatDao.updateLastMessage(
                targetId,
                latest.text.take(80),
                latest.createdAt,
                latest.status,
                latest.senderId
            )
        }
    }

    override suspend fun resolveCanonicalChatId(chatId: String): String {
        val currentUserId = prefs.preferences.first().currentUserId
        val local = chatDao.getById(chatId)
        val peerId = local?.peerId ?: resolvePeerId(chatId, currentUserId.orEmpty())

        if (peerId != null) {
            val siblings = chatDao.getAllDirectWithPeer(peerId)
            if (siblings.isNotEmpty()) {
                var best = siblings.first()
                var bestScore = chatScore(best)
                for (candidate in siblings.drop(1)) {
                    val score = chatScore(candidate)
                    if (isBetterChatScore(score, bestScore)) {
                        best = candidate
                        bestScore = score
                    }
                }
                return best.id
            }
        }
        // Never claim a deleted id is canonical when we still have the row? If missing, keep input
        // for cloud fetch — callers must use ensureLocalChatId when opening UI.
        return chatId
    }

    private suspend fun chatScore(chat: ChatEntity): Triple<Int, Int, Long> =
        Triple(
            messageDao.countForChat(chat.id),
            if (chat.lastMessageText.isNotBlank()) 1 else 0,
            chat.lastMessageAt
        )

    private fun isBetterChatScore(
        score: Triple<Int, Int, Long>,
        best: Triple<Int, Int, Long>
    ): Boolean {
        if (score.first != best.first) return score.first > best.first
        if (score.second != best.second) return score.second > best.second
        return score.third > best.third
    }

    override suspend fun redDecryptAllChats() {
        signalCipher.clearAllSessions()
        decryptRetryGate.reset()
        mergedRows.clear()
        chatDao.getAll().forEach { chat ->
            runCatching { redDecryptChatMessages(chat.id) }
        }
        runCatching { restoreHistoryFromSealedCopies() }
        rebuildChatPreviewsFromMessages()
        NimbusCryptoLog.ok("Re-decrypted all local chats after login")
    }

    /**
     * Multi-device history: identity-sealed [owner_copy] / [sender_copy] survive a new phone
     * after identity backup restore (ratchet sessions do not).
     */
    private suspend fun restoreHistoryFromSealedCopies() {
        if (!cloud.isReady) return
        val uid = prefs.preferences.first().currentUserId ?: return
        val rows = cloud.fetchAllMessages().getOrElse { return }
        var fixed = 0
        var backfilled = 0
        rows.forEach { row ->
            val id = row.id ?: return@forEach
            val local = messageDao.getById(id) ?: return@forEach
            val opened = openSealedHistory(row, uid)
            if (local.decryptFailed && opened != null) {
                val text = MediaMessagePayload.displayText(local.type, opened, false)
                messageDao.insert(
                    local.copy(
                        text = text,
                        decryptFailed = false,
                        senderCopyPlain = opened
                    )
                )
                fixed++
            } else if (!local.decryptFailed &&
                local.text.isNotBlank() &&
                !local.text.startsWith("Message unavailable") &&
                row.ownerCopy.isNullOrBlank()
            ) {
                if (uploadOwnerCopy(id, SenderMessageCopy.plainForSeal(local))) backfilled++
            }
        }
        if (fixed > 0 || backfilled > 0) {
            NimbusCryptoLog.ok("Sealed history restored=$fixed ownerCopyBackfill=$backfilled")
        }
    }

    private fun openSealedHistory(row: SupabaseMessageRow, currentUserId: String): String? {
        openSenderCopy(row.ownerCopy)?.let { return it }
        if (row.senderId == currentUserId) {
            openSenderCopy(row.senderCopy)?.let { return it }
        }
        return null
    }

    private suspend fun uploadOwnerCopy(messageId: String, plaintext: String): Boolean {
        if (plaintext.isBlank() || plaintext.startsWith("Message unavailable")) return false
        val sealed = sealSenderCopy(plaintext) ?: return false
        return cloud.updateOwnerCopy(messageId, sealed).isSuccess
    }

    override suspend fun ensureOwnerCopyUploaded(messageId: String, plaintext: String) {
        uploadOwnerCopy(messageId, plaintext)
    }

    private fun localIdentityKey(): String = keyManager.getOrCreateIdentity().identityPublicB64

    override suspend fun redDecryptChatMessages(chatId: String) {
        val currentUserId = prefs.preferences.first().currentUserId ?: return
        val identityKey = localIdentityKey()
        val candidateIds = messageDao.getPendingDecrypt(chatId, currentUserId)
            .map { it.id }
            .filter { decryptRetryGate.canTry(it, identityKey) }
            .toSet()
        if (candidateIds.isEmpty()) return
        var totalFixed = 0
        for (pass in 1..5) {
            val pending = messageDao.getPendingDecrypt(chatId, currentUserId)
                .filter { it.id in candidateIds }
            if (pending.isEmpty()) break
            var fixedThisPass = 0
            pending.groupBy { it.senderId }.forEach { (senderId, messages) ->
                signalCipher.retryKeepingSession(senderId) {
                    val fixedBefore = fixedThisPass
                    signalCipher.clearSession(senderId)
                    messages.sortedBy { it.createdAt }.forEach { msg ->
                        val ct = msg.ciphertext ?: return@forEach
                        val (plain, failed) = attemptDecrypt(senderId, ct, msg.messageType)
                        if (!failed) {
                            val (text, replyTo) = InboundMessageCompose.displayAndReply(
                                plain, msg.type, false, msg.replyToId
                            )
                            val replyPreview = replyTo?.let {
                                InboundMessageCompose.quotePreview(messageDao.getById(it))
                            }
                            messageDao.insert(
                                msg.copy(
                                    text = text,
                                    decryptFailed = false,
                                    replyToId = replyTo,
                                    replyPreview = replyPreview ?: msg.replyPreview
                                )
                            )
                            uploadOwnerCopy(msg.id, plain)
                            decryptRetryGate.recordSuccess(msg.id)
                            fixedThisPass++
                        }
                    }
                    fixedThisPass > fixedBefore
                }
            }
            totalFixed += fixedThisPass
            if (fixedThisPass == 0) {
                pending.forEach { decryptRetryGate.recordFailure(it.id, identityKey) }
                break
            }
        }
        if (totalFixed > 0) {
            messageDao.getLatestForChat(chatId)?.let { latest ->
                chatDao.updateLastMessage(
                    chatId,
                    latest.text.take(80),
                    latest.createdAt,
                    latest.status,
                    latest.senderId
                )
            }
            NimbusCryptoLog.ok("Re-decrypted $totalFixed message(s) in chat=$chatId")
        }
    }

    override suspend fun decryptInbound(
        senderId: String,
        ciphertext: String,
        cloudMessageType: String?
    ): Pair<String, Boolean> {
        val localUserId = prefs.preferences.first().currentUserId ?: return "" to true
        val inner = if (GroupFanoutEnvelope.isFanout(ciphertext, cloudMessageType)) {
            val copy = GroupFanoutEnvelope.copyFor(ciphertext, localUserId) ?: return "" to true
            json.encodeToString(MessageEnvelope.serializer(), copy) to copy.messageType
        } else {
            ciphertext to cloudMessageType
        }
        val first = attemptDecrypt(senderId, inner.first, inner.second)
        if (!first.second) return first
        signalCipher.clearSession(senderId)
        NimbusCryptoLog.step("Retry decrypt after clearing stale session peer=$senderId")
        return attemptDecrypt(senderId, inner.first, inner.second, forcePrekeyHandshake = true)
    }

    private suspend fun attemptDecrypt(
        senderId: String,
        ciphertext: String,
        cloudMessageType: String?,
        forcePrekeyHandshake: Boolean = false
    ): Pair<String, Boolean> {
        return try {
            val localUserId = prefs.preferences.first().currentUserId
                ?: error("Not signed in")
            var envelope = json.decodeFromString(MessageEnvelope.serializer(), ciphertext)
            val header = runCatching {
                val headerBytes = CryptoPrimitives.fromB64(envelope.ratchetHeaderB64)
                json.decodeFromString<RatchetHeader>(String(headerBytes))
            }.getOrNull()
            val shouldPrekey = forcePrekeyHandshake ||
                cloudMessageType == "PREKEY" ||
                header?.sendCounter == 0 ||
                !envelope.senderSignedPrekeyPubB64.isNullOrBlank()
            if (shouldPrekey && envelope.messageType != "PREKEY") {
                envelope = envelope.copy(messageType = "PREKEY")
            }
            if (envelope.messageType == "PREKEY" && envelope.senderSignedPrekeyPubB64.isNullOrBlank()) {
                cloud.fetchSenderSignedPrekeyPub(senderId)?.let { spk ->
                    envelope = envelope.copy(senderSignedPrekeyPubB64 = spk)
                }
            }
            signalCipher.decryptFromPeer(senderId, envelope, localUserId) to false
        } catch (t: Throwable) {
            NimbusCryptoLog.fail("decrypt inbound from $senderId", t)
            "" to true
        }
    }

    private suspend fun resolvePeerId(chatId: String, currentUserId: String): String? {
        val members = cloud.fetchChatMembers(chatId).getOrNull().orEmpty()
        return members.map { it.userId }.firstOrNull { it != currentUserId }
    }

    private suspend fun purgeDemoData() {
        val demoUserIds = DemoSeed.contacts.map { it.id }
        val demoChatIds = DemoSeed.contacts.map { it.chatId }
        messageDao.deleteByChatIds(demoChatIds)
        chatDao.deleteByIds(demoChatIds)
        userDao.deleteByIds(demoUserIds)
        NimbusCloudLog.ok("Purged demo seed data from local DB")
    }

    override suspend fun syncFromCloud() {
        if (!cloud.isReady) return
        NimbusCloudLog.step("syncFromCloud → pull ciphertext messages")
        val rows = cloud.fetchAllMessages().getOrElse {
            NimbusCloudLog.fail("syncFromCloud failed", it)
            return
        }
        val currentUserId = prefs.preferences.first().currentUserId
        var written = 0
        val affectedChats = mutableSetOf<String>()
        val identityKey = localIdentityKey()
        val localIds = messageDao.getAllIds().toHashSet()
        val unconfirmedIds = messageDao.getUnconfirmedIds().toHashSet()
        // Most rows are the same on every poll: only handle new, changed or retry-due ones.
        val pendingRows = rows.filterNot { row ->
            val id = row.id
            id != null && id in localIds && id !in unconfirmedIds &&
                mergedRows.isUnchanged(id, row, identityKey) &&
                !decryptRetryGate.isRetryDue(id, identityKey)
        }
        rows.map { it.chatId }.distinct().forEach { ensureChatFromCloud(it) }
        pendingRows.sortedBy { parseCloudTimestamp(it.createdAt) }.forEach { row ->
            val targetId = resolveCanonicalChatId(row.chatId)
            if (mergeCloudMessage(row, currentUserId, targetId)) {
                written++
                affectedChats.add(targetId)
            }
            row.id?.let { mergedRows.record(it, row, identityKey) }
        }
        affectedChats.forEach { chatId ->
            runCatching { redDecryptChatMessages(chatId) }
        }
        rebuildChatPreviewsFromMessages()
        NimbusCloudLog.ok("syncFromCloud merged $written message(s), checked ${pendingRows.size} of ${rows.size}")
    }

    /** After cloud pull, fix chat-list previews from the latest stored message per chat. */
    private suspend fun rebuildChatPreviewsFromMessages() {
        val currentUserId = prefs.preferences.first().currentUserId
        chatDao.getAll().forEach { chat ->
            val chatIds = if (!chat.isGroup && chat.peerId != null) {
                chatDao.getAllDirectWithPeer(chat.peerId).map { it.id }.ifEmpty { listOf(chat.id) }
            } else {
                listOf(chat.id)
            }
            val latest = chatIds.mapNotNull { messageDao.getLatestForChat(it) }
                .maxByOrNull { it.createdAt } ?: return@forEach
            val preview = previewTextForMessage(latest, currentUserId)
            chatDao.updateLastMessage(
                chat.id,
                preview,
                latest.createdAt,
                latest.status,
                latest.senderId
            )
        }
    }

    private fun previewTextForMessage(msg: MessageEntity, currentUserId: String?): String {
        if (msg.deletedForEveryone) return "This message was deleted"
        if (msg.decryptFailed) {
            return when (msg.type) {
                MessageType.IMAGE.name -> "📷 Photo"
                MessageType.DOCUMENT.name -> "📄 Document"
                MessageType.AUDIO.name -> "🎤 Voice message"
                MessageType.VIDEO.name -> "🎬 Video"
                else -> "Encrypted message"
            }
        }
        if (msg.text.isNotBlank()) return msg.text.take(80)
        return placeholderForSyncedMessage(msg, msg.senderId == currentUserId)
    }

    private fun placeholderForMessageType(type: String, isOwn: Boolean): String = when (type) {
        MessageType.IMAGE.name -> "📷 Photo"
        MessageType.DOCUMENT.name -> "📄 Document"
        MessageType.AUDIO.name -> "🎤 Voice message"
        MessageType.VIDEO.name -> "🎬 Video"
        else -> if (isOwn) "You sent a message" else "Message"
    }

    private fun placeholderForSyncedMessage(msg: MessageEntity, isOwn: Boolean): String =
        placeholderForMessageType(msg.type, isOwn)

    private suspend fun mergeCloudMessage(
        row: SupabaseMessageRow,
        currentUserId: String?,
        targetChatId: String = row.chatId
    ): Boolean {
        val id = row.id ?: return false
        if (chatDao.getById(targetChatId) == null) return false
        if (row.isCloudTombstone()) {
            val local = messageDao.getById(id)
            if (local?.deletedForEveryone == true) return false
            if (local != null) {
                messageDao.markDeletedForEveryone(id)
            } else {
                messageDao.insert(
                    MessageEntity(
                        id = id,
                        chatId = targetChatId,
                        senderId = row.senderId,
                        text = "This message was deleted",
                        type = MessageType.SYSTEM.name,
                        status = MessageStatus.READ.name,
                        mediaUrl = null,
                        createdAt = parseCloudTimestamp(row.createdAt),
                        deletedForEveryone = true
                    )
                )
            }
            refreshChatPreviewAfterDelete(targetChatId)
            return true
        }
        val existing = messageDao.getById(id)
        if (existing != null) {
            var updated = false
            if (existing.decryptFailed) {
                val opened = openSealedHistory(row, currentUserId.orEmpty())
                if (opened != null) {
                    val text = MediaMessagePayload.displayText(existing.type, opened, false)
                    messageDao.insert(
                        existing.copy(
                            text = text,
                            decryptFailed = false,
                            senderCopyPlain = opened,
                            ciphertext = row.ciphertext ?: existing.ciphertext,
                            messageType = row.messageType ?: existing.messageType,
                            ratchetHeader = row.ratchetHeader ?: existing.ratchetHeader
                        )
                    )
                    updated = true
                } else if (!row.ciphertext.isNullOrBlank() && row.senderId != currentUserId &&
                    decryptRetryGate.canTry(id, localIdentityKey())
                ) {
                    var plain = ""
                    val opened = signalCipher.retryKeepingSession(row.senderId) {
                        val (text, failed) = decryptInbound(row.senderId, row.ciphertext, row.messageType)
                        plain = text
                        !failed
                    }
                    if (opened) {
                        val text = MediaMessagePayload.displayText(existing.type, plain, false)
                        messageDao.insert(
                            existing.copy(
                                text = text,
                                decryptFailed = false,
                                ciphertext = row.ciphertext,
                                messageType = row.messageType,
                                ratchetHeader = row.ratchetHeader
                            )
                        )
                        uploadOwnerCopy(id, plain)
                        decryptRetryGate.recordSuccess(id)
                        updated = true
                    } else {
                        decryptRetryGate.recordFailure(id, localIdentityKey())
                    }
                }
            }
            if (row.senderId == currentUserId && !row.senderCopy.isNullOrBlank()) {
                val opened = openSenderCopy(row.senderCopy)
                if (opened != null && shouldBackfillOwnMessage(existing, opened)) {
                    val display = MediaMessagePayload.displayText(
                        existing.type.ifBlank { row.type.ifBlank { MessageType.TEXT.name } },
                        opened,
                        failed = false
                    )
                    messageDao.insert(
                        existing.copy(
                            text = display,
                            senderCopyPlain = opened,
                            decryptFailed = false
                        )
                    )
                    updated = true
                }
            }
            row.status?.let { cloudStatus ->
                if (messageDao.updateStatusIfAdvanced(id, cloudStatus) > 0) {
                    if (row.senderId == currentUserId) {
                        messageDao.getLatestForChat(targetChatId)?.let { latest ->
                            if (latest.id == id || latest.senderId == currentUserId) {
                                chatDao.updateLastMessageStatus(targetChatId, cloudStatus)
                            }
                        }
                    }
                    updated = true
                }
            }
            return updated
        }

        val isOwn = row.senderId == currentUserId
        var rawPlain = row.text.orEmpty()
        var senderCopyPlain: String? = null
        var failed = false
        if (isOwn) {
            val opened = openSealedHistory(row, currentUserId.orEmpty())
            senderCopyPlain = opened
            rawPlain = opened ?: rawPlain
            if (rawPlain.isBlank() && !row.ciphertext.isNullOrBlank()) {
                rawPlain = placeholderForMessageType(row.type.ifBlank { MessageType.TEXT.name }, isOwn = true)
            }
            failed = opened == null && rawPlain.isBlank()
        } else if (!row.ciphertext.isNullOrBlank()) {
            val sealed = openSealedHistory(row, currentUserId.orEmpty())
            if (sealed != null) {
                rawPlain = sealed
                senderCopyPlain = sealed
                failed = false
            } else {
                val (decrypted, decryptFailed) = decryptInbound(row.senderId, row.ciphertext, row.messageType)
                rawPlain = decrypted
                failed = decryptFailed
                if (!failed) {
                    uploadOwnerCopy(id, decrypted)
                } else if (rawPlain.isBlank()) {
                    rawPlain = placeholderForMessageType(row.type.ifBlank { MessageType.TEXT.name }, isOwn = false)
                }
            }
        }
        val typeName = row.type.ifBlank { MessageType.TEXT.name }
        val (plain, replyTo) = InboundMessageCompose.displayAndReply(
            rawPlain, typeName, failed, row.replyToId
        )
        val replyPreview = replyTo?.let { InboundMessageCompose.quotePreview(messageDao.getById(it)) }
        messageDao.insert(
            MessageEntity(
                id = id,
                chatId = targetChatId,
                senderId = row.senderId,
                text = plain,
                type = typeName,
                status = MessageStatus.DELIVERED.name,
                mediaUrl = row.mediaUrl,
                createdAt = parseCloudTimestamp(row.createdAt),
                ciphertext = row.ciphertext,
                messageType = row.messageType,
                ratchetHeader = row.ratchetHeader,
                mediaKeyCiphertext = row.mediaKeyCiphertext,
                decryptFailed = failed,
                senderCopyPlain = senderCopyPlain,
                replyToId = replyTo,
                replyPreview = replyPreview
            )
        )
        val preview = if (failed) "Message" else plain.take(80)
        val at = parseCloudTimestamp(row.createdAt)
        if (isOwn) {
            chatDao.updateLastMessage(
                targetChatId,
                preview,
                at,
                MessageStatus.DELIVERED.name,
                row.senderId
            )
        } else {
            applyInboundPreview(
                chatId = targetChatId,
                text = preview,
                at = at,
                status = MessageStatus.DELIVERED.name,
                senderId = row.senderId,
                unreadDelta = 1
            )
            if (cloud.isReady) {
                cloud.updateMessageStatus(id, MessageStatus.DELIVERED.name)
            }
        }
        return true
    }

    private fun parseCloudTimestamp(value: String?): Long = CloudTime.epochMillis(value)

    private fun isDuplicateKey(err: Throwable?): Boolean {
        var t = err
        while (t != null) {
            if (t.message?.contains("duplicate key", ignoreCase = true) == true) return true
            if (t.message?.contains("23505") == true) return true
            t = t.cause
        }
        return false
    }

    private fun sealSenderCopy(message: MessageEntity): String? = runCatching {
        SenderMessageCopy.seal(SenderMessageCopy.plainForSeal(message), keyManager)
    }.getOrNull()

    private fun sealSenderCopy(plaintext: String): String? = runCatching {
        SenderMessageCopy.seal(plaintext, keyManager)
    }.getOrNull()

    private fun openSenderCopy(sealed: String?): String? =
        SenderMessageCopy.open(sealed, keyManager)

    private fun shouldBackfillOwnMessage(existing: MessageEntity, openedPlain: String): Boolean {
        if (existing.senderCopyPlain.isNullOrBlank()) return true
        if (existing.text.isBlank() || existing.text == "You sent a message") return true
        if (existing.type in listOf(
                MessageType.IMAGE.name,
                MessageType.DOCUMENT.name,
                MessageType.AUDIO.name,
                MessageType.VIDEO.name
            ) &&
            MediaMessagePayload.isMediaPayload(openedPlain)
        ) {
            return true
        }
        return false
    }

    private fun enqueueSend(messageId: String) {
        val request = OneTimeWorkRequestBuilder<SendMessageWorker>()
            .setInputData(Data.Builder().putString(WorkKeys.KEY_MESSAGE_ID, messageId).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork(
            "${WorkKeys.SEND_MESSAGE_WORK}_$messageId",
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    private suspend fun encryptGroupCopies(chatId: String, me: String, plaintext: String): String? {
        val peers = groupPeerIds(chatId, me)
        val copies = linkedMapOf<String, MessageEnvelope>()
        for (peer in peers) {
            val bundle = cloud.fetchPrekeyBundle(peer)
            if (!signalCipher.hasSession(peer) && bundle == null) {
                NimbusCryptoLog.fail("Group encrypt skip peer=$peer — no published keys")
                continue
            }
            copies[peer] = signalCipher.encryptForPeer(peer, plaintext, bundle)
        }
        if (peers.isNotEmpty() && copies.isEmpty()) return null
        return GroupFanoutEnvelope.encode(copies)
    }

    private suspend fun groupPeerIds(chatId: String, me: String): List<String> {
        var ids = chatMemberDao.userIdsForChat(chatId)
        if (ids.isEmpty()) {
            refreshMembersFromCloud(chatId)
            ids = chatMemberDao.userIdsForChat(chatId)
        }
        return ids.filter { it != me }
    }

    private suspend fun refreshMembersFromCloud(chatId: String) {
        val rows = cloud.fetchChatMembers(chatId).getOrNull() ?: return
        val now = System.currentTimeMillis()
        chatMemberDao.deleteForChat(chatId)
        chatMemberDao.upsertAll(
            rows.map { row ->
                ChatMemberEntity(
                    chatId = row.chatId,
                    userId = row.userId,
                    role = row.role.ifBlank { "member" },
                    joinedAt = now
                )
            }
        )
        rows.forEach { row -> loadOrFetchPeer(row.userId) }
    }

    private suspend fun mentionIdsFor(chatId: String, text: String): List<String> {
        val members = chatMemberDao.getForChat(chatId)
        if (members.isEmpty()) return emptyList()
        return members.mapNotNull { row ->
            val name = userDao.getById(row.userId)?.displayName ?: return@mapNotNull null
            if (text.contains("@$name", ignoreCase = true)) row.userId else null
        }
    }

    private suspend fun actorName(): String {
        val me = prefs.preferences.first().currentUserId ?: return "Someone"
        return userDao.getById(me)?.displayName ?: "Someone"
    }

    private suspend fun postGroupSystem(chatId: String, text: String) {
        val me = prefs.preferences.first().currentUserId ?: return
        val now = nextMessageTime(chatId, null)
        val id = Ids.random()
        val entity = MessageEntity(
            id = id,
            chatId = chatId,
            senderId = me,
            text = text,
            type = MessageType.SYSTEM.name,
            status = MessageStatus.READ.name,
            mediaUrl = null,
            createdAt = now
        )
        database.withTransaction {
            messageDao.insert(entity)
            applyOutgoingPreview(chatId, null, text, now, null, me)
        }
        if (cloud.isReady && BuildConfig.E2E_ENCRYPTION_ENABLED) {
            val fanout = encryptGroupCopies(chatId, me, text) ?: return
            val ready = entity.copy(
                ciphertext = fanout,
                messageType = GroupFanoutEnvelope.MESSAGE_TYPE
            )
            messageDao.insert(ready)
            cloud.insertEncryptedMessage(
                ready,
                fanout,
                GroupFanoutEnvelope.MESSAGE_TYPE,
                "",
                senderCopy = sealSenderCopy(text)
            )
        }
    }

    companion object {
        private const val MAX_ATTACHMENT_BYTES = 20 * 1024 * 1024
        private val MEDIA_BLOB_TYPES = setOf(
            MessageType.IMAGE.name,
            MessageType.DOCUMENT.name,
            MessageType.AUDIO.name,
            MessageType.VIDEO.name
        )
    }
}
