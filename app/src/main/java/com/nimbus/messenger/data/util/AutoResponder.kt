package com.nimbus.messenger.data.util

import kotlin.random.Random

/**
 * Generates lightweight, context-flavoured replies so a conversation feels alive
 * without a real backend. Purely local; swap for real inbound socket frames when a
 * server is wired up.
 */
object AutoResponder {

    private val greetings = listOf("hey!", "hi there 👋", "hello!", "yo")
    private val questions = listOf(
        "how's your day going?",
        "what are you up to?",
        "did you get a chance to look at it?",
        "want to catch up later?"
    )
    private val acks = listOf(
        "got it, thanks!",
        "makes sense 👍",
        "sounds good to me",
        "sure, let's do that",
        "haha nice",
        "on it!"
    )

    fun replyTo(incoming: String): String {
        val lower = incoming.lowercase().trim()
        return when {
            lower.isEmpty() -> acks.random()
            lower.contains("hi") || lower.contains("hey") || lower.contains("hello") ->
                greetings.random()
            lower.endsWith("?") -> acks.random()
            Random.nextInt(100) < 35 -> questions.random()
            else -> acks.random()
        }
    }

    /** Rough "typing" delay before the reply lands. */
    fun replyDelayMillis(): Long = Random.nextLong(900L, 2200L)
}
