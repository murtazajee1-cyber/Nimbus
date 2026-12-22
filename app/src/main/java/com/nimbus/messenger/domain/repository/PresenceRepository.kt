package com.nimbus.messenger.domain.repository

import com.nimbus.messenger.domain.model.PeerPresence
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow

interface PresenceRepository {
    /** Go online/offline + update last seen on Supabase profiles. */
    suspend fun setOnline(online: Boolean)

    fun observePeer(peerId: String): Flow<PeerPresence>

    /** True when someone else is typing in this chat. */
    fun observePeerTyping(chatId: String): Flow<Boolean>

    /** peerId → "typing" (for chat list subtitle). */
    fun observeTypingLabelByPeer(): Flow<Map<String, String>>

    /** Debounced typing / recording broadcast while composing. */
    suspend fun setTyping(chatId: String, typing: Boolean, activity: String = "typing")

    fun start(scope: CoroutineScope, userId: String)
    fun stop()
}
