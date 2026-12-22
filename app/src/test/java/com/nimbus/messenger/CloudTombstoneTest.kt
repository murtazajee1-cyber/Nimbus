package com.nimbus.messenger

import com.nimbus.messenger.data.remote.supabase.SupabaseMessageRow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudTombstoneTest {

    @Test
    fun `deleted_for_everyone flag is a tombstone`() {
        val row = baseRow().copy(deletedForEveryone = true)
        assertTrue(row.isCloudTombstone())
    }

    @Test
    fun `DELETED status is a tombstone even without the extra column`() {
        val row = baseRow().copy(status = "DELETED", ciphertext = null, text = null, type = "SYSTEM")
        assertTrue(row.isCloudTombstone())
    }

    @Test
    fun `normal text is not a tombstone`() {
        val row = baseRow().copy(ciphertext = "abc", type = "TEXT", status = "SENT")
        assertFalse(row.isCloudTombstone())
    }

    private fun baseRow() = SupabaseMessageRow(
        id = "m1",
        chatId = "c1",
        senderId = "s1"
    )
}
