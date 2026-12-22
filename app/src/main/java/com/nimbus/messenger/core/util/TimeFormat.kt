package com.nimbus.messenger.core.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Lightweight human-friendly timestamp formatting used across the chat UI.
 */
object TimeFormat {

    private val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault())
    private val dayFmt = SimpleDateFormat("EEE", Locale.getDefault())
    private val dateFmt = SimpleDateFormat("dd MMM", Locale.getDefault())

    /** Short label for chat-list rows (time today, weekday this week, else date). */
    fun listStamp(epochMillis: Long): String {
        if (epochMillis <= 0L) return ""
        val now = Calendar.getInstance()
        val then = Calendar.getInstance().apply { timeInMillis = epochMillis }
        return when {
            isSameDay(now, then) -> timeFmt.format(Date(epochMillis))
            daysBetween(then, now) < 7 -> dayFmt.format(Date(epochMillis))
            else -> dateFmt.format(Date(epochMillis))
        }
    }

    /** Time only, for message bubbles. */
    fun bubbleStamp(epochMillis: Long): String =
        timeFmt.format(Date(epochMillis))

    /** Date divider label shown between message groups. */
    fun dividerStamp(epochMillis: Long): String {
        val now = Calendar.getInstance()
        val then = Calendar.getInstance().apply { timeInMillis = epochMillis }
        return when {
            isSameDay(now, then) -> "Today"
            daysBetween(then, now) == 1 -> "Yesterday"
            else -> dateFmt.format(Date(epochMillis))
        }
    }

    fun dayKey(epochMillis: Long): Long {
        val c = Calendar.getInstance().apply {
            timeInMillis = epochMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return c.timeInMillis
    }

    /** Human-friendly last seen for conversation header (e.g. "last seen today at 3:45 PM"). */
    fun lastSeenLabel(epochMillis: Long): String {
        if (epochMillis <= 0L) return ""
        val now = Calendar.getInstance()
        val then = Calendar.getInstance().apply { timeInMillis = epochMillis }
        val time = timeFmt.format(Date(epochMillis))
        return when {
            isSameDay(now, then) -> "last seen today at $time"
            daysBetween(then, now) == 1 -> "last seen yesterday at $time"
            daysBetween(then, now) < 7 -> "last seen ${dayFmt.format(Date(epochMillis))} at $time"
            else -> "last seen ${dateFmt.format(Date(epochMillis))} at $time"
        }
    }

    private fun isSameDay(a: Calendar, b: Calendar): Boolean =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

    private fun daysBetween(from: Calendar, to: Calendar): Int {
        val millis = to.timeInMillis - from.timeInMillis
        return (millis / (1000 * 60 * 60 * 24)).toInt()
    }
}
