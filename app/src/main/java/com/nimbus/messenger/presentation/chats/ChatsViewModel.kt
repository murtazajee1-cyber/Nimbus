package com.nimbus.messenger.presentation.chats

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nimbus.messenger.core.network.NetworkMonitor
import com.nimbus.messenger.core.util.DispatcherProvider
import com.nimbus.messenger.data.preferences.UserPreferencesDataSource
import com.nimbus.messenger.data.remote.realtime.RealtimeMessageObserver
import com.nimbus.messenger.domain.model.Chat
import com.nimbus.messenger.domain.model.ConnectionState
import com.nimbus.messenger.domain.repository.ChatRepository
import com.nimbus.messenger.domain.repository.ConnectionRepository
import com.nimbus.messenger.domain.repository.PresenceRepository
import com.nimbus.messenger.domain.repository.PushRepository
import com.nimbus.messenger.domain.usecase.MarkChatUnreadUseCase
import com.nimbus.messenger.domain.usecase.ObserveChatsUseCase
import com.nimbus.messenger.domain.usecase.ObserveCurrentUserUseCase
import com.nimbus.messenger.domain.usecase.SetChatArchivedUseCase
import com.nimbus.messenger.domain.usecase.SetChatMutedUseCase
import com.nimbus.messenger.domain.usecase.SetChatPinnedUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * WhatsApp-style chat list: Room emits full lists, but we [patch] into a
 * [SnapshotStateList] so Compose only recomposes the row(s) that changed.
 * Chats bubble to the top only when a *new* message timestamp advances — not on tick updates.
 */
class ChatsViewModel(
    observeChats: ObserveChatsUseCase,
    private val chatRepository: ChatRepository,
    private val connectionRepository: ConnectionRepository,
    private val realtime: RealtimeMessageObserver,
    private val presenceRepository: PresenceRepository,
    private val pushRepository: PushRepository,
    private val networkMonitor: NetworkMonitor,
    private val prefs: UserPreferencesDataSource,
    private val observeCurrentUser: ObserveCurrentUserUseCase,
    private val markChatUnread: MarkChatUnreadUseCase,
    private val setChatMuted: SetChatMutedUseCase,
    private val setChatArchived: SetChatArchivedUseCase,
    private val setChatPinned: SetChatPinnedUseCase,
    private val dispatchers: DispatcherProvider
) : ViewModel() {

    private val _chats: SnapshotStateList<Chat> = mutableStateListOf()
    val chats: SnapshotStateList<Chat> = _chats

    private val _listQuery = MutableStateFlow("")
    val listQuery: StateFlow<String> = _listQuery.asStateFlow()

    private val _showingArchive = MutableStateFlow(false)
    val showingArchive: StateFlow<Boolean> = _showingArchive.asStateFlow()

    private val _archivedCount = MutableStateFlow(0)
    val archivedCount: StateFlow<Int> = _archivedCount.asStateFlow()

    private var latestIncoming: List<Chat> = emptyList()

    val connection: StateFlow<ConnectionState> = connectionRepository.connectionState
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = ConnectionState.DISCONNECTED
        )

    private val _isPullRefreshing = MutableStateFlow(false)
    val isPullRefreshing: StateFlow<Boolean> = _isPullRefreshing.asStateFlow()

    val typingLabelByPeer: StateFlow<Map<String, String>> =
        presenceRepository.observeTypingLabelByPeer()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private var lastSyncedUserId: String? = null

    init {
        connectionRepository.connect()
        viewModelScope.launch(dispatchers.io) {
            observeChats().collect { incoming ->
                latestIncoming = incoming
                withContext(dispatchers.main) {
                    _archivedCount.value = incoming.count { it.archived }
                    patchChats(visibleChats(incoming))
                }
            }
        }
        viewModelScope.launch(dispatchers.io) {
            observeCurrentUser()
                .map { it?.id }
                .distinctUntilChanged()
                .collect { userId ->
                    if (userId == null) {
                        lastSyncedUserId = null
                        withContext(dispatchers.main) {
                            realtime.stop()
                            presenceRepository.stop()
                            _chats.clear()
                        }
                        return@collect
                    }
                    val backgroundListener = prefs.preferences.first().let {
                        it.messageNotificationsEnabled || it.keepConnected
                    }
                    if (backgroundListener) {
                        // Service owns Realtime for locked-screen delivery.
                        runCatching { pushRepository.syncBackgroundListener() }
                    } else {
                        withContext(dispatchers.main) {
                            realtime.start(viewModelScope, userId)
                            presenceRepository.start(viewModelScope, userId)
                        }
                    }
                    if (userId != lastSyncedUserId) {
                        lastSyncedUserId = userId
                        syncInBackground()
                    }
                }
        }
        viewModelScope.launch(dispatchers.io) {
            var wasOnline = networkMonitor.isOnline.value
            networkMonitor.isOnline.collect { online ->
                if (online && !wasOnline && lastSyncedUserId != null) {
                    syncInBackground()
                }
                wasOnline = online
            }
        }
    }

    /**
     * Diff [incoming] against the displayed list.
     * Order always follows Room (pinned, then last message time) so received
     * chats stay in recency sequence. Reuse equal [Chat] instances to skip recomposition.
     */
    private fun patchChats(incoming: List<Chat>) {
        if (incoming.isEmpty()) {
            if (_chats.isEmpty()) return
            return
        }

        if (_chats.isEmpty()) {
            _chats.addAll(incoming)
            return
        }

        val prevByKey = _chats.associateBy { rowKey(it) }
        val reused = incoming.map { next ->
            val prev = prevByKey[rowKey(next)]
            if (prev != null && prev == next) prev else next
        }
        applyListDiff(_chats, reused)
    }

    private fun applyListDiff(target: SnapshotStateList<Chat>, next: List<Chat>) {
        // Same size & same keys in order → only patch changed indices
        if (target.size == next.size &&
            target.indices.all { i -> rowKey(target[i]) == rowKey(next[i]) }
        ) {
            for (i in next.indices) {
                if (target[i] !== next[i] && target[i] != next[i]) {
                    target[i] = next[i]
                } else if (target[i] !== next[i] && target[i] == next[i]) {
                    // equal content — keep existing instance (no notify)
                }
            }
            return
        }

        // Structural change: replace contents without clearing to empty first
        // (clearing would remount LazyColumn → blink)
        when {
            target.isEmpty() -> target.addAll(next)
            next.isEmpty() -> { /* keep last non-empty display */ }
            else -> {
                // Sync size then assign
                while (target.size > next.size) target.removeAt(target.lastIndex)
                for (i in next.indices) {
                    if (i < target.size) {
                        if (target[i] != next[i]) target[i] = next[i]
                    } else {
                        target.add(next[i])
                    }
                }
            }
        }
    }

    private fun rowKey(chat: Chat): String = chat.peerId ?: chat.id

    private fun visibleChats(incoming: List<Chat>): List<Chat> {
        val archive = _showingArchive.value
        val q = _listQuery.value.trim()
        return incoming.filter { chat ->
            chat.archived == archive &&
                (q.isEmpty() ||
                    chat.title.contains(q, ignoreCase = true) ||
                    chat.lastMessagePreview.contains(q, ignoreCase = true))
        }
    }

    fun onListQuery(value: String) {
        _listQuery.value = value
        patchChats(visibleChats(latestIncoming))
    }

    fun setShowingArchive(value: Boolean) {
        _showingArchive.value = value
        patchChats(visibleChats(latestIncoming))
    }

    fun muteChat(chatId: String, muted: Boolean) {
        viewModelScope.launch(dispatchers.io) { setChatMuted(chatId, muted) }
    }

    fun archiveChat(chatId: String, archived: Boolean) {
        viewModelScope.launch(dispatchers.io) { setChatArchived(chatId, archived) }
    }

    fun pinChat(chatId: String, pinned: Boolean) {
        viewModelScope.launch(dispatchers.io) { setChatPinned(chatId, pinned) }
    }

    fun markUnread(chatId: String) {
        viewModelScope.launch(dispatchers.io) { markChatUnread(chatId) }
    }

    fun refresh() {
        viewModelScope.launch(dispatchers.io) {
            if (_isPullRefreshing.value) return@launch
            if (!networkMonitor.isOnline.value) return@launch
            _isPullRefreshing.value = true
            try {
                chatRepository.refreshFirmDirectory()
                chatRepository.syncChatsFromCloud(repairDuplicates = true)
                chatRepository.syncFromCloud()
            } finally {
                _isPullRefreshing.value = false
            }
        }
    }

    override fun onCleared() {
        // If background listener is on, RealtimeListenerService owns the subscription —
        // stopping here would kill locked-screen notifications when leaving Chats.
        val keepBackground = runCatching {
            kotlinx.coroutines.runBlocking {
                prefs.preferences.first().let {
                    it.messageNotificationsEnabled || it.keepConnected
                }
            }
        }.getOrDefault(false)
        if (!keepBackground) {
            realtime.stop()
            presenceRepository.stop()
        }
        super.onCleared()
    }

    private fun syncInBackground() {
        viewModelScope.launch(dispatchers.io) {
            if (!networkMonitor.isOnline.value) return@launch
            runCatching {
                chatRepository.seedIfEmpty()
                chatRepository.syncChatsFromCloud(repairDuplicates = false)
                chatRepository.syncFromCloud()
            }
        }
    }

    fun resolveAndOpenChat(chatId: String, onOpen: (String) -> Unit) {
        viewModelScope.launch(dispatchers.io) {
            val resolved = runCatching { chatRepository.resolveCanonicalChatId(chatId) }
                .getOrDefault(chatId)
            withContext(dispatchers.main) { onOpen(resolved) }
        }
    }
}
