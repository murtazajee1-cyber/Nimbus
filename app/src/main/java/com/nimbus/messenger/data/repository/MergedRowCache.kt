package com.nimbus.messenger.data.repository

import java.util.concurrent.ConcurrentHashMap

/**
 * Remembers the cloud rows that were already merged, so a poll can skip the ones that are the same.
 * Rows merged under a different local identity do not count: the new keys may open them.
 */
internal class MergedRowCache<T : Any> {

    private val merged = ConcurrentHashMap<String, Pair<String, T>>()

    fun isUnchanged(id: String, row: T, identityKey: String): Boolean =
        merged[id] == identityKey to row

    fun record(id: String, row: T, identityKey: String) {
        merged[id] = identityKey to row
    }

    fun clear() = merged.clear()
}
