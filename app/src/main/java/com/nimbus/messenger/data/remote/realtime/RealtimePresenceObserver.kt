package com.nimbus.messenger.data.remote.realtime

import com.nimbus.messenger.core.util.NimbusCloudLog
import com.nimbus.messenger.data.local.dao.ChatDao
import com.nimbus.messenger.data.local.dao.UserDao
import com.nimbus.messenger.data.remote.supabase.SupabaseProfileRow
import com.nimbus.messenger.data.remote.supabase.parseCloudTimestamp
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.broadcastFlow
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.decodeRecord
import io.github.jan.supabase.realtime.httpSend
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/**
 * Live peer presence (profiles postgres) + typing broadcasts (ephemeral).
 */
class RealtimePresenceObserver(
    private val supabase: SupabaseClient,
    private val userDao: UserDao,
    private val chatDao: ChatDao
) {
    var typingSink: TypingEventSink? = null
    private var job: Job? = null
    private var scope: CoroutineScope? = null
    private var typingChannel: io.github.jan.supabase.realtime.RealtimeChannel? = null

    fun start(scope: CoroutineScope, currentUserId: String) {
        stop()
        this.scope = scope
        NimbusCloudLog.step("Realtime subscribe → profiles + typing")
        job = scope.launch {
            try {
                supabase.realtime.connect()

                val profilesChannel = supabase.channel("profiles-presence")
                profilesChannel.postgresChangeFlow<PostgresAction>(schema = "public") {
                    table = "profiles"
                }.onEach { action ->
                    val row = when (action) {
                        is PostgresAction.Insert -> action.decodeRecord<SupabaseProfileRow>()
                        is PostgresAction.Update -> action.decodeRecord<SupabaseProfileRow>()
                        else -> return@onEach
                    }
                    if (row.id == currentUserId) return@onEach
                    applyProfilePresence(row)
                }.launchIn(this)

                profilesChannel.subscribe(blockUntilSubscribed = true)

                val typing = supabase.channel("nimbus-typing")
                typingChannel = typing
                typing.broadcastFlow<TypingBroadcast>(event = "typing")
                    .onEach { evt ->
                        if (evt.userId == currentUserId) return@onEach
                        typingSink?.onRemoteTyping(evt)
                    }
                    .launchIn(this)
                typing.subscribe(blockUntilSubscribed = true)

                NimbusCloudLog.ok("Realtime subscribed to profiles + typing")
            } catch (t: Throwable) {
                NimbusCloudLog.fail("Presence realtime subscribe failed", t)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        scope = null
        typingChannel = null
    }

    suspend fun broadcastTyping(payload: TypingBroadcast) {
        val channel = typingChannel ?: return
        runCatching {
            // supabase-kt 3.7+: broadcast() takes BroadcastPayload; httpSend encodes @Serializable JSON.
            channel.httpSend("typing", payload)
        }.onFailure {
            NimbusCloudLog.warn("typing broadcast failed: ${it.message}")
        }
    }

    private suspend fun applyProfilePresence(row: SupabaseProfileRow) {
        val lastSeen = parseCloudTimestamp(row.lastSeenAt)
        val online = row.isOnline == true
        userDao.updatePresence(row.id, online, lastSeen)
        chatDao.setPeerOnline(row.id, online)
        NimbusCloudLog.info("Presence peer=${row.id} online=$online")
    }
}

/** Receives remote typing events from [RealtimePresenceObserver]. */
fun interface TypingEventSink {
    fun onRemoteTyping(event: TypingBroadcast)
}
