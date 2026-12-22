package com.nimbus.messenger.presentation.conversation

import android.Manifest
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.nimbus.messenger.data.media.VoiceNoteRecorder
import com.nimbus.messenger.domain.model.Message
import com.nimbus.messenger.domain.model.MessageType
import kotlinx.coroutines.delay
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageComposer(
    draft: String,
    enterToSend: Boolean,
    replyTarget: Message?,
    onClearReply: () -> Unit,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onSendAttachment: (bytes: ByteArray, mime: String, type: MessageType, filename: String?, durationMs: Long) -> Unit,
    onRecordingChanged: (Boolean) -> Unit
) {
    val context = LocalContext.current
    var attachMenu by remember { mutableStateOf(false) }
    var emojiSheet by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var elapsedMs by remember { mutableLongStateOf(0L) }
    var level by remember { mutableFloatStateOf(0f) }
    val recorder = remember { VoiceNoteRecorder(context.applicationContext) }
    var captureUri by remember { mutableStateOf<Uri?>(null) }

    fun readUri(uri: Uri): Pair<ByteArray, String>? {
        val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull() ?: return null
        return bytes to mime
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val (bytes, mime) = readUri(uri) ?: return@rememberLauncherForActivityResult
        onSendAttachment(bytes, mime, MessageType.IMAGE, null, 0L)
    }
    val documents = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val (bytes, mime) = readUri(uri) ?: return@rememberLauncherForActivityResult
        val name = uri.lastPathSegment?.substringAfterLast('/') ?: "document"
        onSendAttachment(bytes, mime, MessageType.DOCUMENT, name, 0L)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (!ok) return@rememberLauncherForActivityResult
        val uri = captureUri ?: return@rememberLauncherForActivityResult
        val (bytes, _) = readUri(uri) ?: return@rememberLauncherForActivityResult
        onSendAttachment(bytes, "image/jpeg", MessageType.IMAGE, "camera.jpg", 0L)
    }
    val video = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { ok ->
        if (!ok) return@rememberLauncherForActivityResult
        val uri = captureUri ?: return@rememberLauncherForActivityResult
        val (bytes, mime) = readUri(uri) ?: return@rememberLauncherForActivityResult
        onSendAttachment(bytes, mime.ifBlank { "video/mp4" }, MessageType.VIDEO, "video.mp4", 0L)
    }
    val cameraPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    DisposableEffect(Unit) {
        onDispose { recorder.stopDiscard() }
    }

    LaunchedEffect(recording) {
        onRecordingChanged(recording)
        if (!recording) return@LaunchedEffect
        while (recording) {
            elapsedMs = recorder.elapsedMs()
            level = (recorder.amplitude() / 32767f).coerceIn(0f, 1f)
            delay(80)
        }
    }

    fun launchCamera(photo: Boolean) {
        val camGranted = androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!camGranted) {
            cameraPermission.launch(Manifest.permission.CAMERA)
            return
        }
        val dir = File(context.cacheDir, "capture").apply { mkdirs() }
        val file = File(dir, if (photo) "photo.jpg" else "video.mp4")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        captureUri = uri
        if (photo) camera.launch(uri) else video.launch(uri)
    }

    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp) {
        Column {
            replyTarget?.let { quoted ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Replying", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        Text(
                            quoted.text.take(80).ifBlank { "Attachment" },
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onClearReply) {
                        Icon(Icons.Rounded.Close, contentDescription = "Cancel reply")
                    }
                }
            }
            if (recording) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.error)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(formatDuration(elapsedMs), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.width(12.dp))
                    Box(
                        Modifier
                            .weight(1f)
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(level.coerceAtLeast(0.08f))
                                .height(8.dp)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                    Text("  Tap mic to send", style = MaterialTheme.typography.labelSmall)
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    IconButton(onClick = { attachMenu = true }) {
                        Icon(Icons.Rounded.Add, contentDescription = "Attach")
                    }
                    DropdownMenu(expanded = attachMenu, onDismissRequest = { attachMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Camera") },
                            leadingIcon = { Icon(Icons.Rounded.CameraAlt, null) },
                            onClick = { attachMenu = false; launchCamera(true) }
                        )
                        DropdownMenuItem(
                            text = { Text("Gallery") },
                            leadingIcon = { Icon(Icons.Rounded.Image, null) },
                            onClick = { attachMenu = false; gallery.launch("image/*") }
                        )
                        DropdownMenuItem(
                            text = { Text("Video") },
                            leadingIcon = { Icon(Icons.Rounded.Videocam, null) },
                            onClick = { attachMenu = false; launchCamera(false) }
                        )
                        DropdownMenuItem(
                            text = { Text("Document") },
                            leadingIcon = { Icon(Icons.Rounded.Description, null) },
                            onClick = {
                                attachMenu = false
                                documents.launch(
                                    arrayOf(
                                        "application/pdf",
                                        "application/msword",
                                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                        "application/vnd.ms-excel",
                                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                                    )
                                )
                            }
                        )
                    }
                }
                IconButton(onClick = { emojiSheet = true }) {
                    Icon(Icons.Rounded.EmojiEmotions, contentDescription = "Emoji")
                }
                TextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(if (recording) "Recording…" else "Message") },
                    enabled = !recording,
                    maxLines = 5,
                    shape = RoundedCornerShape(24.dp),
                    keyboardOptions = KeyboardOptions(
                        imeAction = if (enterToSend) ImeAction.Send else ImeAction.Default
                    ),
                    keyboardActions = KeyboardActions(onSend = { onSend() }),
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                )
                Spacer(Modifier.width(8.dp))
                val showMic = draft.isBlank()
                FloatingActionButton(
                    onClick = {
                        if (!showMic) {
                            onSend()
                            return@FloatingActionButton
                        }
                        val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO
                        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                        if (!granted) {
                            micPermission.launch(Manifest.permission.RECORD_AUDIO)
                            return@FloatingActionButton
                        }
                        if (recording) {
                            recording = false
                            recorder.stopToBytes()?.let { (bytes, duration) ->
                                onSendAttachment(bytes, "audio/mp4", MessageType.AUDIO, "voice.m4a", duration)
                            }
                        } else if (recorder.start()) {
                            recording = true
                        }
                    },
                    modifier = Modifier.size(50.dp),
                    containerColor = if (recording) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary
                ) {
                    Icon(
                        if (showMic) Icons.Rounded.Mic else Icons.AutoMirrored.Rounded.Send,
                        contentDescription = when {
                            !showMic -> "Send"
                            recording -> "Stop recording"
                            else -> "Record voice message"
                        },
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
        }
    }

    if (emojiSheet) {
        ModalBottomSheet(onDismissRequest = { emojiSheet = false }) {
            Text(
                "Emoji",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            LazyVerticalGrid(
                columns = GridCells.Adaptive(44.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp)
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(NimbusEmoji.ALL) { emoji ->
                    TextButton(onClick = {
                        onDraftChange(draft + emoji)
                        emojiSheet = false
                    }) {
                        Text(emoji, style = MaterialTheme.typography.headlineSmall)
                    }
                }
            }
        }
    }
}

private fun formatDuration(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(total / 60, total % 60)
}

private object NimbusEmoji {
    val ALL = listOf(
        "😀", "😁", "😂", "🤣", "😊", "😍", "🤩", "😘", "😎", "🤔",
        "😴", "😭", "😡", "👍", "👎", "👏", "🙏", "🔥", "✅", "❌",
        "🎉", "💯", "📌", "📎", "📷", "🎤", "📁", "📄", "💡", "☕"
    )
}
