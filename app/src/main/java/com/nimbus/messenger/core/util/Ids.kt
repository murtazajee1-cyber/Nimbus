package com.nimbus.messenger.core.util

import java.util.UUID

/** Central place for id generation so it can be stubbed in tests. */
object Ids {
    fun random(): String = UUID.randomUUID().toString()
}
