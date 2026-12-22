package com.nimbus.messenger.data.repository

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MergedRowCacheTest {

    private val cache = MergedRowCache<String>()

    @Test
    fun `only an identical row merged with the same keys is unchanged`() {
        assertFalse(cache.isUnchanged("m1", "SENT", "key-a"))
        cache.record("m1", "SENT", "key-a")
        assertTrue(cache.isUnchanged("m1", "SENT", "key-a"))
        assertFalse(cache.isUnchanged("m1", "READ", "key-a"))
        assertFalse(cache.isUnchanged("m1", "SENT", "key-b"))
    }

    @Test
    fun `clear forgets merged rows`() {
        cache.record("m1", "SENT", "key-a")
        cache.clear()
        assertFalse(cache.isUnchanged("m1", "SENT", "key-a"))
    }
}
