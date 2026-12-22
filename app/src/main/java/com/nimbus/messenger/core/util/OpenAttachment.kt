package com.nimbus.messenger.core.util

import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File

object OpenAttachment {

    fun view(
        context: Context,
        bytes: ByteArray,
        mime: String,
        filename: String
    ): Boolean {
        if (bytes.isEmpty()) return false
        val safeName = filename.ifBlank { "file" }.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val dir = File(context.cacheDir, "open").apply { mkdirs() }
        val file = File(dir, safeName)
        file.writeBytes(bytes)
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime.ifBlank { guessMime(safeName) })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching {
            context.startActivity(Intent.createChooser(intent, "Open with"))
        }.isSuccess
    }

    fun guessMime(filename: String): String {
        val ext = filename.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }
}
