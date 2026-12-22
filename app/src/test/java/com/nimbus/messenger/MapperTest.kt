package com.nimbus.messenger

import com.nimbus.messenger.data.local.entity.MessageEntity
import com.nimbus.messenger.data.mapper.toDomain
import com.nimbus.messenger.domain.model.MessageDirection
import com.nimbus.messenger.domain.model.MessageStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class MapperTest {

    private fun message(sender: String) = MessageEntity(
        id = "m1",
        chatId = "c1",
        senderId = sender,
        text = "hi",
        type = "TEXT",
        status = "SENT",
        mediaUrl = null,
        createdAt = 0L
    )

    @Test
    fun `message from current user maps to outgoing`() {
        val domain = message(sender = "me").toDomain(currentUserId = "me")
        assertEquals(MessageDirection.OUTGOING, domain.direction)
    }

    @Test
    fun `message from peer maps to incoming`() {
        val domain = message(sender = "peer").toDomain(currentUserId = "me")
        assertEquals(MessageDirection.INCOMING, domain.direction)
    }

    @Test
    fun `unknown status falls back to SENT`() {
        val domain = message(sender = "me").copy(status = "GARBAGE").toDomain("me")
        assertEquals(MessageStatus.SENT, domain.status)
    }
}
