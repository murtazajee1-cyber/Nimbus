package com.nimbus.messenger.core.navigation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.updateAndGet

/** Chat id currently open in [ConversationScreen], or null. */
object ActiveConversationTracker {
    private val _activeChatId = MutableStateFlow<String?>(null)
    val activeChatId: StateFlow<String?> = _activeChatId.asStateFlow()

    fun setActive(chatId: String?) {
        _activeChatId.value = chatId
    }
}

/** Deep link target consumed by [NimbusAppRoot] after login. */
object PendingNotificationNavigation {
    private val _chatId = MutableStateFlow<String?>(null)
    val chatId: StateFlow<String?> = _chatId.asStateFlow()

    fun openChat(chatId: String) {
        _chatId.value = chatId
    }

    fun consume(): String? = _chatId.updateAndGet { null }
}
