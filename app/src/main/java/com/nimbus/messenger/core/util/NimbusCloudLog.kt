package com.nimbus.messenger.core.util

import android.util.Log

/**
 * Learning-focused logs for the Supabase cloud path.
 * Filter Logcat by tag: **NimbusCloud**
 *
 * Methods return [Unit] on purpose — Android's Log.i/w return Int, which would
 * otherwise leak into runCatching { } blocks as Result&lt;Int&gt;.
 */
object NimbusCloudLog {
    const val TAG = "NimbusCloud"

    fun step(message: String) {
        Log.i(TAG, "▶ $message")
    }

    fun ok(message: String) {
        Log.i(TAG, "✓ $message")
    }

    fun info(message: String) {
        Log.i(TAG, "· $message")
    }

    fun warn(message: String) {
        Log.w(TAG, "! $message")
    }

    fun fail(message: String, error: Throwable? = null) {
        if (error != null) Log.e(TAG, "✗ $message — ${error.message}", error)
        else Log.e(TAG, "✗ $message")
    }
}
