package com.nimbus.messenger.presentation.conversation

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.graphics.BitmapFactory
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.nimbus.messenger.core.util.TimeFormat
import com.nimbus.messenger.domain.model.Message
import com.nimbus.messenger.domain.model.MessageStatus
import com.nimbus.messenger.domain.model.MessageType
import com.nimbus.messenger.presentation.chats.StatusTick
import com.nimbus.messenger.presentation.components.NimbusAvatar
import com.nimbus.messenger.presentation.theme.LocalNimbusChatColors
import kotlinx.coroutines.yield
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationScreen(
    chatId: String,
    onBack: () -> Unit,
    onOpenInfo: () -> Unit,
    viewModel: ConversationViewModel = koinViewModel { parametersOf(chatId) }
) {
    val isReady by viewModel.isReady.collectAsStateWithLifecycle()
    val chat by viewModel.chat.collectAsStateWithLifecycle()
    val draft by viewModel.draft.collectAsStateWithLifecycle()
    val enterToSend by viewModel.enterToSend.collectAsStateWithLifecycle()
    val pendingDelete by viewModel.messagePendingDelete.collectAsStateWithLifecycle()
    val pendingAction by viewModel.messagePendingAction.collectAsStateWithLifecycle()
    val pendingForward by viewModel.pendingForward.collectAsStateWithLifecycle()
    val chatsForForward by viewModel.chatsForForward.collectAsStateWithLifecycle()
    val replyTarget by viewModel.replyTarget.collectAsStateWithLifecycle()
    val searchOpen by viewModel.searchOpen.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchHits by viewModel.searchHits.collectAsStateWithLifecycle()
    val showSafety by viewModel.showSafety.collectAsStateWithLifecycle()
    val safetyNumber by viewModel.safetyNumber.collectAsStateWithLifecycle()
    val headerSubtitle by viewModel.headerSubtitle.collectAsStateWithLifecycle()
    val memberCount by viewModel.memberCount.collectAsStateWithLifecycle()
    val scrollToLatest by viewModel.scrollToLatest.collectAsStateWithLifecycle()
    val messages = viewModel.messages.collectAsLazyPagingItems()
    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current
    val chatColors = LocalNimbusChatColors.current
    // Show cached messages immediately; spinner only when there is nothing local yet.
    val showInitialLoading = !isReady ||
        (messages.loadState.refresh is LoadState.Loading && messages.itemCount == 0 && isReady)
    val messagesEmpty = isReady &&
        messages.loadState.refresh is LoadState.NotLoading &&
        messages.itemCount == 0

    LaunchedEffect(isReady) {
        if (isReady) viewModel.markRead()
    }

    // Newest message id (index 0 with reverseLayout). Item keys preserve scroll on insert,
    // so without an explicit scroll the new bubble sits just off-screen under the composer.
    val newestMessageId = messages.itemSnapshotList.items.firstOrNull()?.id

    // After own send — always pin to the new bubble.
    LaunchedEffect(scrollToLatest) {
        if (scrollToLatest == 0) return@LaunchedEffect
        repeat(6) {
            if (messages.itemCount > 0) {
                listState.scrollToItem(0)
            }
            yield()
            withFrameMillis { }
        }
        if (messages.itemCount > 0) listState.scrollToItem(0)
    }

    // Inbound / list growth — only if already near the bottom (don't yank while reading history).
    LaunchedEffect(messages.itemCount, newestMessageId) {
        if (messages.itemCount <= 0) return@LaunchedEffect
        viewModel.markRead()
        if (listState.firstVisibleItemIndex <= 1) {
            yield()
            listState.scrollToItem(0)
            withFrameMillis { }
            listState.scrollToItem(0)
        }
    }

    if (showSafety) {
        AlertDialog(
            onDismissRequest = viewModel::dismissSafety,
            title = { Text("Safety number") },
            text = {
                Column {
                    Text("Compare this number with your contact out-of-band (like WhatsApp).")
                    Spacer(Modifier.size(12.dp))
                    Text(
                        text = safetyNumber.orEmpty(),
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::markPeerVerified) { Text("Mark verified") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissSafety) { Text("Close") }
            }
        )
    }

    pendingAction?.let { message ->
        AlertDialog(
            onDismissRequest = viewModel::dismissAction,
            title = { Text("Message") },
            text = { Text(message.text.take(120).ifBlank { "Photo" }) },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = viewModel::actionReply) { Text("Reply") }
                    if (!message.deletedForEveryone && message.type != MessageType.SYSTEM) {
                        TextButton(
                            onClick = {
                                val copyText = message.text.ifBlank {
                                    when (message.type) {
                                        MessageType.IMAGE -> "Photo"
                                        MessageType.AUDIO -> "Voice message"
                                        MessageType.VIDEO -> "Video"
                                        MessageType.DOCUMENT -> message.text.ifBlank { "Document" }
                                        else -> ""
                                    }
                                }
                                if (copyText.isNotBlank()) clipboard.setText(AnnotatedString(copyText))
                                viewModel.dismissAction()
                            }
                        ) { Text("Copy") }
                        TextButton(onClick = viewModel::actionStar) {
                            Text(if (message.starred) "Unstar" else "Star")
                        }
                        TextButton(onClick = viewModel::actionForward) { Text("Forward") }
                    }
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = viewModel::actionDelete) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = viewModel::dismissAction) { Text("Cancel") }
                }
            }
        )
    }

    pendingForward?.let { forwarding ->
        AlertDialog(
            onDismissRequest = viewModel::dismissForward,
            title = { Text("Forward to") },
            text = {
                Column {
                    Text(
                        forwarding.text.take(80).ifBlank { "Attachment" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    chatsForForward.filter { it.id != chat?.id }.forEach { target ->
                        Text(
                            text = target.title,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.confirmForward(target.id) }
                                .padding(vertical = 10.dp),
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                    if (chatsForForward.none { it.id != chat?.id }) {
                        Text(
                            "No other chats yet",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::dismissForward) { Text("Cancel") }
            }
        )
    }

    pendingDelete?.let { message ->
        AlertDialog(
            onDismissRequest = viewModel::dismissDelete,
            title = { Text("Delete message?") },
            text = {
                Text(
                    if (message.isOutgoing) {
                        "Delete for me removes it only on this phone. Delete for everyone removes it from the cloud for both of you."
                    } else {
                        "Removes this message from this phone only. Your colleague still has it."
                    }
                )
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { viewModel.confirmDelete(forEveryone = false) }) {
                        Text("Delete for me", color = MaterialTheme.colorScheme.error)
                    }
                    if (message.isOutgoing && !message.deletedForEveryone) {
                        TextButton(onClick = { viewModel.confirmDelete(forEveryone = true) }) {
                            Text("Delete for everyone", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDelete) { Text("Cancel") }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        modifier = Modifier.clickable(onClick = onOpenInfo),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        NimbusAvatar(
                            name = chat?.title ?: "",
                            size = 38.dp,
                            isGroup = chat?.isGroup == true,
                            imageUrl = chat?.avatarUrl
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = chat?.title ?: "",
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (chat?.isGroup == true && memberCount > 0) {
                                    "$memberCount members · end-to-end encrypted"
                                } else {
                                    headerSubtitle
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f)
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.setSearchOpen(!searchOpen) }) {
                        Icon(
                            if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = "Search in chat",
                            tint = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                    if (chat?.isGroup != true) {
                    IconButton(onClick = viewModel::openSafetyNumber) {
                        Icon(
                            Icons.Rounded.VerifiedUser,
                            contentDescription = "Verify safety number",
                            tint = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        },
        containerColor = chatColors.chatBackground
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .imePadding()
        ) {
            if (searchOpen) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(8.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = viewModel::onSearchQuery,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Search this chat") },
                        singleLine = true
                    )
                    searchHits.take(8).forEach { hit ->
                        Text(
                            text = hit.text.take(80),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp)
            ) {
                if (showInitialLoading) {
                    item(key = "loading") {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                } else if (messagesEmpty) {
                    item(key = "empty") {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "No messages yet — send one to start",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    items(
                        count = messages.itemCount,
                        key = messages.itemKey { it.id }
                    ) { index ->
                        val message = messages[index] ?: return@items
                        val older = if (index + 1 < messages.itemCount) messages[index + 1] else null
                        val showDayDivider = older == null ||
                            TimeFormat.dayKey(message.createdAt) !=
                            TimeFormat.dayKey(older?.createdAt ?: 0L)
                        if (showDayDivider) {
                            DayDivider(label = TimeFormat.dividerStamp(message.createdAt))
                        }
                        MessageBubble(
                            message = message,
                            onRetry = { viewModel.retry(message.id) },
                            onLongPress = { viewModel.requestAction(message) },
                            loadMedia = { viewModel.loadMediaBytes(it) }
                        )
                    }
                }
            }

            MessageComposer(
                draft = draft,
                enterToSend = enterToSend,
                replyTarget = replyTarget,
                onClearReply = viewModel::clearReply,
                onDraftChange = viewModel::onDraftChange,
                onSend = viewModel::send,
                onSendAttachment = { bytes, mime, type, filename, duration ->
                    viewModel.sendMedia(bytes, mime, type, filename, duration)
                },
                onRecordingChanged = viewModel::setComposerActivity
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    message: Message,
    onRetry: () -> Unit,
    onLongPress: () -> Unit,
    loadMedia: suspend (String) -> ByteArray?
) {
    var fullScreen by remember(message.id) { mutableStateOf(false) }

    val chatColors = LocalNimbusChatColors.current
    val alignment = if (message.type == MessageType.SYSTEM) Alignment.Center
        else if (message.isOutgoing) Alignment.CenterEnd else Alignment.CenterStart
    val bubbleColor = if (message.type == MessageType.SYSTEM) Color.Transparent
        else if (message.isOutgoing) chatColors.outgoingBubble else chatColors.incomingBubble
    val shape = RoundedCornerShape(
        topStart = 16.dp,
        topEnd = 16.dp,
        bottomStart = if (message.isOutgoing) 16.dp else 4.dp,
        bottomEnd = if (message.isOutgoing) 4.dp else 16.dp
    )

    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), contentAlignment = alignment) {
        Column(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(shape)
                .background(bubbleColor)
                .then(
                    if (message.type == MessageType.TEXT ||
                        message.decryptFailed ||
                        message.deletedForEveryone
                    ) {
                        Modifier.combinedClickable(
                            onClick = {
                                if (message.status == MessageStatus.FAILED) onRetry()
                            },
                            onLongClick = onLongPress
                        )
                    } else {
                        Modifier
                    }
                )
                .padding(horizontal = if (message.type == MessageType.IMAGE) 4.dp else 12.dp, vertical = 8.dp)
        ) {
            if (!message.replyToId.isNullOrBlank() && !message.deletedForEveryone) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.padding(bottom = 6.dp)
                ) {
                    Text(
                        text = message.replyPreview ?: "Message",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            if (message.type == MessageType.SYSTEM) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            } else if (message.type == MessageType.IMAGE && !message.decryptFailed) {
                MediaImageBubble(
                    messageId = message.id,
                    loadMedia = loadMedia,
                    onOpenFullScreen = { fullScreen = true },
                    onLongPress = onLongPress
                )
            } else if (message.type == MessageType.DOCUMENT && !message.decryptFailed) {
                DocumentBubble(message = message, loadMedia = loadMedia, onLongPress = onLongPress)
            } else if (message.type == MessageType.AUDIO && !message.decryptFailed) {
                AudioBubble(message = message, loadMedia = loadMedia, onLongPress = onLongPress)
            } else if (message.type == MessageType.VIDEO && !message.decryptFailed) {
                VideoBubble(message = message, loadMedia = loadMedia, onLongPress = onLongPress)
            } else {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (message.decryptFailed) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurface
                )
            }
            if (message.type != MessageType.SYSTEM) {
            Spacer(Modifier.size(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (message.status == MessageStatus.FAILED) {
                    Icon(
                        Icons.Rounded.Refresh,
                        contentDescription = "Retry",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = if (message.status == MessageStatus.FAILED) "Failed · tap to retry"
                    else TimeFormat.bubbleStamp(message.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (message.status == MessageStatus.FAILED)
                        MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (message.isOutgoing && message.status != MessageStatus.FAILED) {
                    Spacer(Modifier.width(4.dp))
                    StatusTick(message.status)
                }
                if (message.starred) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        Icons.Rounded.Star,
                        contentDescription = "Starred",
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            }
        }
    }

    if (fullScreen) {
        FullScreenImageDialog(
            messageId = message.id,
            loadMedia = loadMedia,
            onDismiss = { fullScreen = false }
        )
    }
}

@Composable
private fun MediaImageBubble(
    messageId: String,
    loadMedia: suspend (String) -> ByteArray?,
    onOpenFullScreen: () -> Unit,
    onLongPress: () -> Unit
) {
    var bytes by remember(messageId) { mutableStateOf<ByteArray?>(null) }
    var loading by remember(messageId) { mutableStateOf(true) }
    var error by remember(messageId) { mutableStateOf(false) }

    LaunchedEffect(messageId) {
        loading = true
        error = false
        bytes = runCatching { loadMedia(messageId) }.getOrNull()
        loading = false
        error = bytes == null
    }

    when {
        loading -> Box(
            Modifier
                .size(width = 220.dp, height = 160.dp),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(Modifier.size(28.dp))
        }
        error -> Text(
            text = "Could not load photo",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(8.dp)
        )
        else -> {
            val bitmap = remember(bytes) {
                bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
            }
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = "Photo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .widthIn(max = 260.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .combinedClickable(onClick = onOpenFullScreen, onLongClick = onLongPress)
                )
            }
        }
    }
}

@Composable
private fun FullScreenImageDialog(
    messageId: String,
    loadMedia: suspend (String) -> ByteArray?,
    onDismiss: () -> Unit
) {
    var bytes by remember(messageId) { mutableStateOf<ByteArray?>(null) }
    LaunchedEffect(messageId) {
        bytes = runCatching { loadMedia(messageId) }.getOrNull()
    }
    val bitmap = remember(bytes) {
        bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        text = {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = "Photo full screen",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        }
    )
}

@Composable
private fun DayDivider(label: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
            shape = RoundedCornerShape(8.dp)
        ) {
            Text(
                text = label,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

