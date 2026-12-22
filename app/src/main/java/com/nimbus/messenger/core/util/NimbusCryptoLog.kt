package com.nimbus.messenger.core.util

import android.util.Log

/** Crypto-path logs. Never log plaintext. Filter Logcat: NimbusCrypto */
object NimbusCryptoLog {
    const val TAG = "NimbusCrypto"

    fun step(msg: String) = Log.i(TAG, "▶ $msg")
    fun ok(msg: String) = Log.i(TAG, "✓ $msg")
    fun info(msg: String) = Log.i(TAG, "· $msg")
    fun warn(msg: String) = Log.w(TAG, "! $msg")
    fun fail(msg: String, t: Throwable? = null) {
        if (t != null) Log.e(TAG, "✗ $msg — ${t.message}", t)
        else Log.e(TAG, "✗ $msg")
    }
}
