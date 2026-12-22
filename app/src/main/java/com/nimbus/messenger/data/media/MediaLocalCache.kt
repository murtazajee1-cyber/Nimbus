package com.nimbus.messenger.data.media

import android.content.Context
import java.io.File

/** Plain attachment bytes for outgoing media (sender cannot decrypt own Signal envelope). */
object MediaLocalCache {

    private fun dir(context: Context): File =
        File(context.cacheDir, "media-out").apply { mkdirs() }

    fun save(context: Context, messageId: String, bytes: ByteArray) {
        File(dir(context), messageId).writeBytes(bytes)
    }

    fun load(context: Context, messageId: String): ByteArray? {
        val modern = File(dir(context), messageId)
        if (modern.isFile) return modern.readBytes()
        val legacyJpg = File(dir(context), "$messageId.jpg")
        return if (legacyJpg.isFile) legacyJpg.readBytes() else null
    }
}
