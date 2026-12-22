package com.nimbus.messenger.core.util

import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

object ImageCompress {

    private const val MAX_DIMENSION = 1280
    private const val JPEG_QUALITY = 82
    private const val MAX_BYTES = 2 * 1024 * 1024

    /** Downscale + JPEG compress so uploads stay fast on mobile data. */
    fun forUpload(raw: ByteArray): ByteArray {
        if (raw.isEmpty()) return raw
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return raw

        val sample = calculateSampleSize(bounds.outWidth, bounds.outHeight, MAX_DIMENSION)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.size, opts) ?: return raw

        var quality = JPEG_QUALITY
        var output: ByteArray
        do {
            ByteArrayOutputStream().use { stream ->
                bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, quality, stream)
                output = stream.toByteArray()
            }
            quality -= 10
        } while (output.size > MAX_BYTES && quality >= 40)

        if (!bitmap.isRecycled) bitmap.recycle()
        return output
    }

    private fun calculateSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        val longest = max(width, height)
        while (longest / sample > maxDim) sample *= 2
        return sample.coerceAtLeast(1)
    }
}
