package com.nimbus.messenger.presentation.conversation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.nimbus.messenger.core.network.NetworkMonitor
import com.nimbus.messenger.core.navigation.ActiveConversationTracker
import com.nimbus.messenger.core.util.DispatcherProvider
import com.nimbus.messenger.core.util.NimbusCloudLog
import com.nimbus.messenger.core.util.TimeFormat
import com.nimbus.messenger.data.crypto.SignalCipher
import com.nimbus.messenger.domain.model.Chat
import com.nimbus.messenger.domain.model.Message
import com.nimbus.messenger.domain.model.MessageType
import com.nimbus.messenger.domain.model.PeerPresence
import com.nimbus.messenger.domain.repository.ChatRepository
import com.nimbus.messenger.domain.repository.PresenceRepository
import com.nimbus.messenger.domain.repository.SettingsRepository
import com.nimbus.messenger.domain.usecase.DeleteMessageUseCase
import com.nimbus.messenger.domain.usecase.MarkChatReadUseCase
import com.nimbus.messenger.domain.usecase.ObserveChatUseCase
import com.nimbus.messenger.domain.usecase.ObserveMessagesUseCase
import com.nimbus.messenger.domain.usecase.RetryMessageUseCase
import com.nimbus.messenger.domain.usecase.SendEncryptedMediaUseCase
import com.nimbus.messenger.domain.usecase.SendMessageUseCase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class ConversationViewModel(
    initialChatId: String,
    observeChat: ObserveChatUseCase,
    observeMessages: ObserveMessagesUseCase,
    private val sendMessage: SendMessageUseCase,
    private val sendEncryptedMedia: SendEncryptedMediaUseCase,
    private val markChatRead: MarkChatReadUseCase,
    private val retryMessage: RetryMessageUseCase,
    private val deleteMessage: DeleteMessageUseCase,
    private val chatRepository: ChatRepository,
    private val presenceRepository: PresenceRepository,
    private val networkMonitor: NetworkMonitor,
    settingsRepository: SettingsRepository,
    private val signalCipher: SignalCipher,
    private val dispatchers: DispatcherProvider
) : ViewModel() {

    private val activeChatId = MutableStateFlow<String?>(null)
    private var typingJob: Job? = null

    val chatsForForward: StateFlow<List<Chat>> = chatRepository.observeChats()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val isReady: StateFlow<Boolean> = activeChatId
        .map { it != null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    val isNetworkOnline: StateFlow<Boolean> = networkMonitor.isOnline
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), networkMonitor.isOnline.value)

    val chat: StateFlow<Chat?> = activeChatId
        .filterNotNull()
        .flatMapLatest { id -> observeChat(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val peerTyping: StateFlow<Boolean> = activeChatId
        .filterNotNull()
        .flatMapLatest { id -> presenceRepository.observePeerTyping(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val peerPresence: StateFlow<PeerPresence> = chat
        .flatMapLatest { c ->
            val peerId = c?.peerId
            if (peerId.isNullOrBlank()) flowOf(PeerPresence())
            else presenceRepository.observePeer(peerId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PeerPresence())

    val headerSubtitle: StateFlow<String> = combine(
        networkMonitor.isOnline,
        peerTyping,
        presenceRepository.observeTypingLabelByPeer(),
        peerPresence,
        chat
    ) { online, typing, labels, presence, c ->
        val activity = c?.peerId?.let { labels[it] }
        when {
            !online -> "Waiting for connection…"
            c?.isGroup == true -> "Group · end-to-end encrypted"
            activity == "recording" -> "recording…"
            typing || activity == "typing" -> "typing…"
            presence.isOnline -> "online"
            presence.lastSeen > 0L -> TimeFormat.lastSeenLabel(presence.lastSeen)
            c?.isOnline == true -> "online"
            c?.peerLastSeen?.let { it > 0L } == true -> TimeFormat.lastSeenLabel(c.peerLastSeen)
            else -> "End-to-end encrypted"
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "End-to-end encrypted")

    val memberCount: StateFlow<Int> = activeChatId
        .filterNotNull()
        .flatMapLatest { id -> chatRepository.observeGroupMemberCount(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val messages: Flow<PagingData<Message>> = activeChatId
        .filterNotNull()
        .flatMapLatest { id -> observeMessages(id) }
        .cachedIn(viewModelScope)

    val enterToSend: StateFlow<Boolean> = settingsRepository.settings
        .map { it.enterToSend }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    private val _draft = MutableStateFlow("")
    val draft: StateFlow<String> = _draft.asStateFlow()

    private val _replyTarget = MutableStateFlow<Message?>(null)
    val replyTarget: StateFlow<Message?> = _replyTarget.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchHits = MutableStateFlow<List<Message>>(emptyList())
    val searchHits: StateFlow<List<Message>> = _searchHits.asStateFlow()

    private val _searchOpen = MutableStateFlow(false)
    val searchOpen: StateFlow<Boolean> = _searchOpen.asStateFlow()

    /** Bumped when the user sends — UI should pin the reversed list to the newest bubble. */
    private val _scrollToLatest = MutableStateFlow(0)
    val scrollToLatest: StateFlow<Int> = _scrollToLatest.asStateFlow()

    private val _messagePendingDelete = MutableStateFlow<Message?>(null)
    val messagePendingDelete: StateFlow<Message?> = _messagePendingDelete.asStateFlow()

    private val _messagePendingAction = MutableStateFlow<Message?>(null)
    val messagePendingAction: StateFlow<Message?> = _messagePendingAction.asStateFlow()

    private val _pendingForward = MutableStateFlow<Message?>(null)
    val pendingForward: StateFlow<Message?> = _pendingForward.asStateFlow()

    private val _safetyNumber = MutableStateFlow<String?>(null)
    val safetyNumber: StateFlow<String?> = _safetyNumber.asStateFlow()

    private val _showSafety = MutableStateFlow(false)
    val showSafety: StateFlow<Boolean> = _showSafety.asStateFlow()

    init {
        viewModelScope.launch(dispatchers.io) {
            val resolved = runCatching { chatRepository.resolveConversationLocal(initialChatId) }
                .onFailure { NimbusCloudLog.fail("resolveConversationLocal crashed", it) }
                .getOrDefault(initialChatId)
            activeChatId.value = resolved
            ActiveConversationTracker.setActive(resolved)
            runCatching { markChatRead(resolved) }
            _isSyncing.value = true
            runCatching { chatRepository.syncConversationInBackground(resolved) }
                .onFailure { NimbusCloudLog.fail("syncConversationInBackground failed", it) }
            _isSyncing.value = false
        }
    }

    override fun onCleared() {
        ActiveConversationTracker.setActive(null)
        typingJob?.cancel()
        val chatId = activeChatId.value
        if (chatId != null) {
            viewModelScope.launch { runCatching { presenceRepository.setTyping(chatId, false) } }
        }
        super.onCleared()
    }

    fun onDraftChange(value: String) {
        _draft.value = value
        val chatId = activeChatId.value ?: return
        typingJob?.cancel()
        if (value.isBlank()) {
            viewModelScope.launch { runCatching { presenceRepository.setTyping(chatId, false) } }
            return
        }
        typingJob = viewModelScope.launch {
            runCatching { presenceRepository.setTyping(chatId, true) }
            delay(TYPING_IDLE_MS)
            runCatching { presenceRepository.setTyping(chatId, false) }
        }
    }

    fun send() {
        val text = _draft.value.trim()
        if (text.isEmpty()) return
        val chatId = activeChatId.value ?: return
        val replyTo = _replyTarget.value?.id
        _draft.value = ""
        _replyTarget.value = null
        typingJob?.cancel()
        viewModelScope.launch { runCatching { presenceRepository.setTyping(chatId, false) } }
        viewModelScope.launch {
            runCatching { sendMessage(chatId, text, replyTo) }
                .onSuccess { _scrollToLatest.value = _scrollToLatest.value + 1 }
                .onFailure {
                    _draft.value = text
                    if (replyTo != null) {
                        // reply bar is gone; user can re-send without quote
                    }
                }
        }
    }

    fun setReplyTarget(message: Message?) {
        if (message?.deletedForEveryone == true) return
        _replyTarget.value = message
    }

    fun clearReply() {
        _replyTarget.value = null
    }

    fun setSearchOpen(open: Boolean) {
        _searchOpen.value = open
        if (!open) {
            _searchQuery.value = ""
            _searchHits.value = emptyList()
        }
    }

    fun onSearchQuery(value: String) {
        _searchQuery.value = value
        val chatId = activeChatId.value ?: return
        viewModelScope.launch(dispatchers.io) {
            _searchHits.value = runCatching { chatRepository.searchMessages(chatId, value) }
                .getOrDefault(emptyList())
        }
    }

    fun sendMedia(
        bytes: ByteArray,
        mimeHint: String = "image/jpeg",
        type: com.nimbus.messenger.domain.model.MessageType = com.nimbus.messenger.domain.model.MessageType.IMAGE,
        filename: String? = null,
        durationMs: Long = 0L
    ) {
        val chatId = activeChatId.value ?: return
        viewModelScope.launch {
            runCatching {
                sendEncryptedMedia(chatId, bytes, mimeHint, type, filename, durationMs)
            }.onSuccess { _scrollToLatest.value = _scrollToLatest.value + 1 }
        }
    }

    fun setComposerActivity(recording: Boolean) {
        val chatId = activeChatId.value ?: return
        viewModelScope.launch {
            runCatching {
                presenceRepository.setTyping(
                    chatId,
                    recording,
                    if (recording) "recording" else "typing"
                )
            }
        }
    }

    suspend fun loadMediaBytes(messageId: String): ByteArray? =
        withContext(dispatchers.io) { chatRepository.loadMediaBytes(messageId) }

    fun retry(messageId: String) {
        viewModelScope.launch { retryMessage(messageId) }
    }

    fun requestAction(message: Message) {
        _messagePendingAction.value = message
    }

    fun dismissAction() {
        _messagePendingAction.value = null
    }

    fun actionReply() {
        val message = _messagePendingAction.value ?: return
        _messagePendingAction.value = null
        setReplyTarget(message)
    }

    fun actionDelete() {
        val message = _messagePendingAction.value ?: return
        _messagePendingAction.value = null
        _messagePendingDelete.value = message
    }

    fun actionStar() {
        val message = _messagePendingAction.value ?: return
        _messagePendingAction.value = null
        viewModelScope.launch(dispatchers.io) {
            runCatching { chatRepository.setMessageStarred(message.id, !message.starred) }
        }
    }

    fun actionForward() {
        val message = _messagePendingAction.value ?: return
        if (message.deletedForEveryone || message.type == MessageType.SYSTEM) {
            _messagePendingAction.value = null
            return
        }
        _messagePendingAction.value = null
        _pendingForward.value = message
    }

    fun dismissForward() {
        _pendingForward.value = null
    }

    fun confirmForward(toChatId: String) {
        val message = _pendingForward.value ?: return
        _pendingForward.value = null
        viewModelScope.launch(dispatchers.io) {
            runCatching { chatRepository.forwardMessage(message.id, toChatId) }
        }
    }

    fun requestDelete(message: Message) {
        _messagePendingDelete.value = message
    }

    fun dismissDelete() {
        _messagePendingDelete.value = null
    }

    fun confirmDelete(forEveryone: Boolean) {
        val message = _messagePendingDelete.value ?: return
        _messagePendingDelete.value = null
        viewModelScope.launch { deleteMessage(message.id, forEveryone) }
    }

    fun openSafetyNumber() {
        viewModelScope.launch {
            val peerId = chat.first()?.peerId ?: return@launch
            _safetyNumber.value = signalCipher.safetyNumber(peerId)
                ?: "Chat once to establish a session, then verify."
            _showSafety.value = true
        }
    }

    fun dismissSafety() {
        _showSafety.value = false
    }

    fun markPeerVerified() {
        viewModelScope.launch {
            val peerId = chat.first()?.peerId ?: return@launch
            signalCipher.setPeerVerified(peerId, true)
            _showSafety.value = false
        }
    }

    fun markRead() {
        val chatId = activeChatId.value ?: return
        viewModelScope.launch { markChatRead(chatId) }
    }

    companion object {
        private const val TYPING_IDLE_MS = 2_500L
    }
}
