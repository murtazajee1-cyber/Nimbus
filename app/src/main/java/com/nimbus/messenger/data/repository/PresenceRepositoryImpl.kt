package com.nimbus.messenger.data.repository

import com.nimbus.messenger.core.network.NetworkMonitor
import com.nimbus.messenger.core.network.PresenceRules
import com.nimbus.messenger.data.local.dao.ChatDao
import com.nimbus.messenger.data.local.dao.UserDao
import com.nimbus.messenger.data.preferences.UserPreferencesDataSource
import com.nimbus.messenger.data.remote.realtime.RealtimePresenceObserver
import com.nimbus.messenger.data.remote.realtime.TypingBroadcast
import com.nimbus.messenger.data.remote.supabase.SupabaseMessengerDataSource
import com.nimbus.messenger.domain.model.PeerPresence
import com.nimbus.messenger.domain.repository.PresenceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class PresenceRepositoryImpl(
    private val cloud: SupabaseMessengerDataSource,
    private val userDao: UserDao,
    private val chatDao: ChatDao,
    private val prefs: UserPreferencesDataSource,
    private val realtime: RealtimePresenceObserver,
    private val networkMonitor: NetworkMonitor
) : PresenceRepository, com.nimbus.messenger.data.remote.realtime.TypingEventSink {

    /** chatId → set of userIds currently typing */
    private val typingUsers = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    /** chatId → last activity label ("typing" / "recording") */
    private val lastActivityByChat = ConcurrentHashMap<String, String>()
    /** peerId → activity label ("typing" / "recording") */
    private val typingByPeer = MutableStateFlow<Map<String, String>>(emptyMap())
    private val expiryJobs = ConcurrentHashMap<String, Job>()
    private var scope: CoroutineScope? = null
    private var heartbeatJob: Job? = null

    override fun start(scope: CoroutineScope, userId: String) {
        this.scope = scope
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (true) {
                runCatching { setOnline(true) }
                delay(HEARTBEAT_MS)
            }
        }
        scope.launch {
            networkMonitor.isOnline.collect { online ->
                if (online && cloud.isReady) {
                    realtime.start(scope, userId)
                    runCatching { setOnline(true) }
                } else {
                    realtime.stop()
                    runCatching { setOnline(false) }
                    typingUsers.value = emptyMap()
                    typingByPeer.value = emptyMap()
                }
            }
        }
    }

    override fun stop() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        expiryJobs.values.forEach { it.cancel() }
        expiryJobs.clear()
        typingUsers.value = emptyMap()
        typingByPeer.value = emptyMap()
        scope = null
        realtime.stop()
    }

    override suspend fun setOnline(online: Boolean) {
        val uid = prefs.preferences.first().currentUserId ?: return
        val now = System.currentTimeMillis()
        val reachable = networkMonitor.isOnline.value && cloud.isReady
        val effectiveOnline = online && reachable
        userDao.updatePresence(uid, effectiveOnline, now)
        if (reachable) {
            cloud.updatePresence(uid, effectiveOnline, now)
        }
    }

    override fun observePeer(peerId: String): Flow<PeerPresence> =
        combine(
            userDao.observeUser(peerId),
            networkMonitor.isOnline
        ) { user, networkOnline ->
            PeerPresence(
                isOnline = PresenceRules.isPeerOnline(
                    isOnlineFlag = user?.isOnline == true,
                    lastSeenMs = user?.lastSeen ?: 0L,
                    networkOnline = networkOnline
                ),
                lastSeen = user?.lastSeen ?: 0L
            )
        }.distinctUntilChanged()

    override fun observePeerTyping(chatId: String): Flow<Boolean> =
        combine(typingUsers, networkMonitor.isOnline) { map, online ->
            if (!online) return@combine false
            val others = map[chatId].orEmpty()
            others.isNotEmpty()
        }.distinctUntilChanged()

    override fun observeTypingLabelByPeer(): Flow<Map<String, String>> =
        combine(typingByPeer, networkMonitor.isOnline) { labels, online ->
            if (online) labels else emptyMap()
        }

    override suspend fun setTyping(chatId: String, typing: Boolean, activity: String) {
        if (!networkMonitor.isOnline.value) return
        val uid = prefs.preferences.first().currentUserId ?: return
        realtime.broadcastTyping(
            TypingBroadcast(
                chatId = chatId,
                userId = uid,
                typing = typing,
                activity = if (activity.isBlank()) "typing" else activity
            )
        )
    }

    override fun onRemoteTyping(event: TypingBroadcast) {
        if (!networkMonitor.isOnline.value) return
        val scope = scope ?: return
        if (event.typing) {
            lastActivityByChat[event.chatId] = event.activity.ifBlank { "typing" }
            typingUsers.update { current ->
                val set = current[event.chatId]?.toMutableSet() ?: mutableSetOf()
                set.add(event.userId)
                current + (event.chatId to set)
            }
            scope.launch { refreshTypingByPeer() }
            scheduleTypingExpiry(scope, event.chatId, event.userId)
        } else {
            removeTyping(event.chatId, event.userId)
        }
    }

    private suspend fun refreshTypingByPeer() {
        val map = mutableMapOf<String, String>()
        typingUsers.value.forEach { (chatId, users) ->
            if (users.isEmpty()) return@forEach
            val peerId = chatDao.getById(chatId)?.peerId ?: return@forEach
            map[peerId] = lastActivityByChat[chatId] ?: "typing"
        }
        typingByPeer.value = map
    }

    private fun scheduleTypingExpiry(scope: CoroutineScope, chatId: String, userId: String) {
        val key = "$chatId:$userId"
        expiryJobs[key]?.cancel()
        expiryJobs[key] = scope.launch {
            delay(TYPING_TTL_MS)
            removeTyping(chatId, userId)
            expiryJobs.remove(key)
        }
    }

    private fun removeTyping(chatId: String, userId: String) {
        typingUsers.update { current ->
            val set = current[chatId]?.toMutableSet() ?: return@update current
            set.remove(userId)
            if (set.isEmpty()) current - chatId else current + (chatId to set)
        }
        scope?.launch { refreshTypingByPeer() }
    }

    companion object {
        private const val HEARTBEAT_MS = 45_000L
        private const val TYPING_TTL_MS = 3_500L
    }
}
