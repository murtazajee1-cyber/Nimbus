package com.nimbus.messenger.data.mapper

import com.nimbus.messenger.data.crypto.MediaMessagePayload
import com.nimbus.messenger.data.crypto.TextBodyEnvelope
import com.nimbus.messenger.data.local.entity.MessageEntity
import com.nimbus.messenger.domain.model.MessageType

object InboundMessageCompose {
    fun displayAndReply(
        rawPlain: String,
        type: String,
        failed: Boolean,
        cloudReplyToId: String?
    ): Pair<String, String?> {
        val parsed = TextBodyEnvelope.parse(rawPlain)
        val display = MediaMessagePayload.displayText(type, parsed.body, failed)
        return display to (parsed.replyToId ?: cloudReplyToId)
    }

    fun quotePreview(parent: MessageEntity?): String {
        if (parent == null) return "Message"
        if (parent.deletedForEveryone) return "This message was deleted"
        if (parent.type == MessageType.IMAGE.name) return "Photo"
        if (parent.type == MessageType.DOCUMENT.name) return "Document"
        if (parent.type == MessageType.AUDIO.name) return "Voice message"
        if (parent.type == MessageType.VIDEO.name) return "Video"
        return parent.text.take(80).ifBlank { "Message" }
    }
}
