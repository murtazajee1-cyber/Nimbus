package com.nimbus.messenger.presentation.conversation

import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nimbus.messenger.core.util.OpenAttachment
import com.nimbus.messenger.domain.model.Message
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DocumentBubble(
    message: Message,
    loadMedia: suspend (String) -> ByteArray?,
    onLongPress: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = {
                    scope.launch {
                        val bytes = loadMedia(message.id) ?: return@launch
                        OpenAttachment.view(
                            context,
                            bytes,
                            "application/pdf",
                            message.text.removePrefix("📄 ").ifBlank { "document" }
                        )
                    }
                },
                onLongClick = onLongPress
            )
            .padding(4.dp)
    ) {
        Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(8.dp))
        Text(message.text, style = MaterialTheme.typography.bodyLarge)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideoBubble(
    message: Message,
    loadMedia: suspend (String) -> ByteArray?,
    onLongPress: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = {
                    scope.launch {
                        val bytes = loadMedia(message.id) ?: return@launch
                        OpenAttachment.view(context, bytes, "video/mp4", "video.mp4")
                    }
                },
                onLongClick = onLongPress
            )
            .padding(4.dp)
    ) {
        Icon(Icons.Rounded.Videocam, contentDescription = null, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(8.dp))
        Text(message.text.ifBlank { "🎬 Video" }, style = MaterialTheme.typography.bodyLarge)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AudioBubble(
    message: Message,
    loadMedia: suspend (String) -> ByteArray?,
    onLongPress: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var playing by remember(message.id) { mutableStateOf(false) }
    var loading by remember(message.id) { mutableStateOf(false) }
    var error by remember(message.id) { mutableStateOf(false) }
    var player by remember(message.id) { mutableStateOf<MediaPlayer?>(null) }
    var readyBytes by remember(message.id) { mutableStateOf<ByteArray?>(null) }

    DisposableEffect(message.id) {
        onDispose {
            player?.release()
            player = null
        }
    }

    fun togglePlayback() {
        if (loading) return
        val existing = player
        if (playing && existing != null) {
            existing.pause()
            playing = false
            return
        }
        if (existing != null && readyBytes != null) {
            existing.start()
            playing = true
            return
        }
        scope.launch {
            loading = true
            error = false
            val bytes = readyBytes ?: runCatching { loadMedia(message.id) }.getOrNull()
            readyBytes = bytes
            loading = false
            if (bytes == null || bytes.isEmpty()) {
                error = true
                return@launch
            }
            val file = withContext(Dispatchers.IO) {
                File(context.cacheDir, "play-${message.id}.m4a").also { it.writeBytes(bytes) }
            }
            runCatching {
                player?.release()
                val next = MediaPlayer()
                next.setDataSource(file.absolutePath)
                next.setOnCompletionListener {
                    Handler(Looper.getMainLooper()).post { playing = false }
                }
                next.setOnErrorListener { _, _, _ ->
                    Handler(Looper.getMainLooper()).post {
                        playing = false
                        error = true
                    }
                    true
                }
                next.prepare()
                next.start()
                player = next
                playing = true
                error = false
            }.onFailure {
                error = true
                playing = false
            }
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = { togglePlayback() },
                onLongClick = onLongPress
            )
            .padding(vertical = 4.dp)
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
        } else {
            Icon(
                if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (playing) "Pause" else "Play",
                modifier = Modifier.size(32.dp),
                tint = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.width(8.dp))
        Column {
            Text("Voice message", style = MaterialTheme.typography.bodyLarge)
            Text(
                text = when {
                    error -> "Tap to retry"
                    loading -> "Loading…"
                    playing -> "Playing"
                    else -> "Tap to play"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (error) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
