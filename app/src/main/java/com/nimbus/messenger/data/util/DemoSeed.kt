package com.nimbus.messenger.data.util

import com.nimbus.messenger.core.util.Ids
import com.nimbus.messenger.data.local.entity.ChatEntity
import com.nimbus.messenger.data.local.entity.MessageEntity
import com.nimbus.messenger.data.local.entity.UserEntity
import com.nimbus.messenger.domain.model.MessageStatus
import com.nimbus.messenger.domain.model.MessageType

/**
 * First-run demo content. Contact / chat ids are **UUIDs** so they can be
 * upserted into Supabase (`uuid` primary keys + foreign keys).
 */
object DemoSeed {

    data class SeedContact(
        val id: String,
        val chatId: String,
        val name: String,
        val phone: String,
        val about: String
    )

    val contacts = listOf(
        SeedContact(
            id = "a1111111-1111-4111-8111-111111111111",
            chatId = "c1111111-1111-4111-8111-111111111111",
            name = "Aria Bennett",
            phone = "+1 202 555 0111",
            about = "Designing in the clouds"
        ),
        SeedContact(
            id = "a2222222-2222-4222-8222-222222222222",
            chatId = "c2222222-2222-4222-8222-222222222222",
            name = "Leo Marsh",
            phone = "+1 202 555 0142",
            about = "Coffee, code, repeat."
        ),
        SeedContact(
            id = "a3333333-3333-4333-8333-333333333333",
            chatId = "c3333333-3333-4333-8333-333333333333",
            name = "Mira Okafor",
            phone = "+44 20 7946 0321",
            about = "Available"
        ),
        SeedContact(
            id = "a4444444-4444-4444-8444-444444444444",
            chatId = "c4444444-4444-4444-8444-444444444444",
            name = "Dev Kapoor",
            phone = "+91 98765 43210",
            about = "At the gym"
        ),
        SeedContact(
            id = "a5555555-5555-4555-8555-555555555555",
            chatId = "c5555555-5555-4555-8555-555555555555",
            name = "Sana Yilmaz",
            phone = "+90 212 555 0198",
            about = "Busy"
        ),
        SeedContact(
            id = "a6666666-6666-4666-8666-666666666666",
            chatId = "c6666666-6666-4666-8666-666666666666",
            name = "Nimbus Team",
            phone = "",
            about = "Welcome aboard!"
        )
    )

    fun contactEntities(): List<UserEntity> = contacts.map {
        UserEntity(
            id = it.id,
            displayName = it.name,
            phoneNumber = it.phone,
            avatarUrl = null,
            about = it.about,
            lastSeen = System.currentTimeMillis(),
            isOnline = it.id == contacts[1].id || it.id == contacts[2].id,
            isSelf = false,
            isContact = true
        )
    }

    /** Build a couple of pre-populated conversations. */
    fun seedChatsAndMessages(currentUserId: String): Pair<List<ChatEntity>, List<MessageEntity>> {
        val now = System.currentTimeMillis()
        val chats = mutableListOf<ChatEntity>()
        val messages = mutableListOf<MessageEntity>()

        fun conversation(
            contact: SeedContact,
            online: Boolean,
            unread: Int,
            lines: List<Pair<Boolean, String>>,
            baseOffset: Long
        ) {
            val chatId = contact.chatId
            var t = now - baseOffset
            var lastText = ""
            var lastSender = ""
            var lastStatus = MessageStatus.READ.name
            lines.forEach { (fromMe, text) ->
                val sender = if (fromMe) currentUserId else contact.id
                messages += MessageEntity(
                    id = Ids.random(),
                    chatId = chatId,
                    senderId = sender,
                    text = text,
                    type = MessageType.TEXT.name,
                    status = if (fromMe) MessageStatus.READ.name else MessageStatus.DELIVERED.name,
                    mediaUrl = null,
                    createdAt = t
                )
                lastText = text
                lastSender = sender
                lastStatus = if (fromMe) MessageStatus.READ.name else MessageStatus.DELIVERED.name
                t += 60_000L
            }
            chats += ChatEntity(
                id = chatId,
                title = contact.name,
                avatarUrl = null,
                isGroup = false,
                peerId = contact.id,
                lastMessageText = lastText,
                lastMessageAt = t,
                lastMessageStatus = lastStatus,
                lastMessageSenderId = lastSender,
                unreadCount = unread,
                isPeerOnline = online,
                createdAt = now - baseOffset
            )
        }

        conversation(
            contacts[0], online = false, unread = 0,
            lines = listOf(
                false to "Hey! Did the new mockups land?",
                true to "Yep, just pushed them to the board",
                false to "Amazing, they look so clean"
            ),
            baseOffset = 3_600_000L
        )
        conversation(
            contacts[1], online = true, unread = 2,
            lines = listOf(
                true to "Standup at 10?",
                false to "yep, see you there",
                false to "bringing coffee, want one?"
            ),
            baseOffset = 1_800_000L
        )
        conversation(
            contacts[2], online = true, unread = 0,
            lines = listOf(
                false to "Thanks for the help earlier!",
                true to "anytime"
            ),
            baseOffset = 7_200_000L
        )
        conversation(
            contacts[5], online = false, unread = 1,
            lines = listOf(
                false to "Welcome to Nimbus! Start a chat and watch Logcat tag NimbusCloud."
            ),
            baseOffset = 10_800_000L
        )

        return chats to messages
    }
}
