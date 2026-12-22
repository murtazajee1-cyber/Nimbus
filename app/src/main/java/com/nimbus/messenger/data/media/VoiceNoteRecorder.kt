package com.nimbus.messenger.data.media

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

class VoiceNoteRecorder(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var output: File? = null
    private var startedAt = 0L

    val isRecording: Boolean get() = recorder != null

    fun start(): Boolean {
        stopDiscard()
        val file = File(context.cacheDir, "voice-${System.currentTimeMillis()}.m4a")
        val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        return runCatching {
            rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            rec.setAudioSamplingRate(44100)
            rec.setAudioEncodingBitRate(96_000)
            rec.setOutputFile(file.absolutePath)
            rec.prepare()
            rec.start()
            recorder = rec
            output = file
            startedAt = System.currentTimeMillis()
            true
        }.getOrDefault(false)
    }

    fun amplitude(): Int = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)

    fun elapsedMs(): Long = if (startedAt == 0L) 0L else System.currentTimeMillis() - startedAt

    fun stopToBytes(): Pair<ByteArray, Long>? {
        val file = output
        val duration = elapsedMs()
        runCatching {
            recorder?.stop()
            recorder?.release()
        }
        recorder = null
        output = null
        startedAt = 0L
        if (file == null || !file.isFile) return null
        val bytes = file.readBytes()
        file.delete()
        if (bytes.size < 256 || duration < 250L) return null
        return bytes to duration
    }

    fun stopDiscard() {
        runCatching {
            recorder?.stop()
            recorder?.release()
        }
        recorder = null
        output?.delete()
        output = null
        startedAt = 0L
    }
}
