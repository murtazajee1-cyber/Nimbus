package com.nimbus.messenger.presentation.chatinfo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nimbus.messenger.domain.model.Chat
import com.nimbus.messenger.domain.model.GroupMember
import com.nimbus.messenger.domain.model.Message
import com.nimbus.messenger.domain.model.User
import com.nimbus.messenger.domain.repository.ChatRepository
import com.nimbus.messenger.domain.usecase.ObserveChatUseCase
import com.nimbus.messenger.domain.usecase.ObserveCurrentUserUseCase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class ChatInfoViewModel(
    private val chatId: String,
    observeChat: ObserveChatUseCase,
    private val chatRepository: ChatRepository,
    observeCurrentUser: ObserveCurrentUserUseCase
) : ViewModel() {

    val chat: StateFlow<Chat?> = observeChat(chatId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val meId: StateFlow<String?> = observeCurrentUser()
        .map { it?.id }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val members: StateFlow<List<GroupMember>> = chat
        .flatMapLatest { c ->
            if (c?.isGroup == true) chatRepository.observeGroupMembers(c.id) else flowOf(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _images = MutableStateFlow<List<Message>>(emptyList())
    val images: StateFlow<List<Message>> = _images.asStateFlow()

    private val _addCandidates = MutableStateFlow<List<User>>(emptyList())
    val addCandidates: StateFlow<List<User>> = _addCandidates.asStateFlow()

    val isAdmin: Boolean
        get() {
            val me = meId.value ?: return false
            return members.value.any { it.userId == me && it.isAdmin }
        }

    fun refresh() {
        viewModelScope.launch {
            val id = runCatching { chatRepository.resolveCanonicalChatId(chatId) }
                .getOrDefault(chatId)
            _images.value = runCatching { chatRepository.loadChatImages(id) }.getOrDefault(emptyList())
            if (chat.value?.isGroup == true) {
                runCatching { chatRepository.ensureChatFromCloud(id) }
                val directory = runCatching { chatRepository.refreshFirmDirectory() }.getOrNull()
                val inGroup = members.value.map { it.userId }.toSet()
                _addCandidates.value = directory?.contacts.orEmpty().filter { it.id !in inGroup }
            }
        }
    }

    fun addMember(userId: String) {
        viewModelScope.launch {
            runCatching { chatRepository.addGroupMembers(chat.value?.id ?: chatId, listOf(userId)) }
            refresh()
        }
    }

    fun removeMember(userId: String) {
        viewModelScope.launch {
            runCatching { chatRepository.removeGroupMember(chat.value?.id ?: chatId, userId) }
        }
    }

    fun leave(onLeft: () -> Unit) {
        viewModelScope.launch {
            runCatching { chatRepository.leaveGroup(chat.value?.id ?: chatId) }
            onLeft()
        }
    }
}
