package com.nimbus.messenger

import com.nimbus.messenger.data.crypto.TextBodyEnvelope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TextBodyEnvelopeTest {

    @Test
    fun `plain text stays unwrapped when there is no reply`() {
        assertEquals("hello", TextBodyEnvelope.encode("hello", null))
    }

    @Test
    fun `reply metadata round-trips inside envelope`() {
        val encoded = TextBodyEnvelope.encode("hello", "parent-id")
        val parsed = TextBodyEnvelope.parse(encoded)
        assertEquals("hello", parsed.body)
        assertEquals("parent-id", parsed.replyToId)
    }

    @Test
    fun `legacy plaintext parses without reply`() {
        val parsed = TextBodyEnvelope.parse("just text")
        assertEquals("just text", parsed.body)
        assertNull(parsed.replyToId)
    }
}
