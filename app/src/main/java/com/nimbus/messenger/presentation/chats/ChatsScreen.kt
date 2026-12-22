package com.nimbus.messenger.presentation.chats

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nimbus.messenger.core.util.TimeFormat
import com.nimbus.messenger.domain.model.Chat
import com.nimbus.messenger.domain.model.ConnectionState
import com.nimbus.messenger.domain.model.MessageStatus
import com.nimbus.messenger.presentation.components.NimbusAvatar
import com.nimbus.messenger.presentation.theme.LocalNimbusChatColors
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatsScreen(
    onOpenChat: (String) -> Unit,
    onNewChat: () -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: ChatsViewModel = koinViewModel()
) {
    // SnapshotStateList — Compose observes item-level mutations (not full list replace).
    val chats = viewModel.chats
    val connection by viewModel.connection.collectAsStateWithLifecycle()
    val isPullRefreshing by viewModel.isPullRefreshing.collectAsStateWithLifecycle()
    val typingLabelByPeer by viewModel.typingLabelByPeer.collectAsStateWithLifecycle()
    val listQuery by viewModel.listQuery.collectAsStateWithLifecycle()
    val showingArchive by viewModel.showingArchive.collectAsStateWithLifecycle()
    val archivedCount by viewModel.archivedCount.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                if (showingArchive) "Archived" else "Nimbus",
                                fontWeight = FontWeight.SemiBold
                            )
                            if (!showingArchive) ConnectionLabel(connection)
                        }
                    },
                    navigationIcon = {
                        if (showingArchive) {
                            IconButton(onClick = { viewModel.setShowingArchive(false) }) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Rounded.Settings, contentDescription = "Settings")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        titleContentColor = MaterialTheme.colorScheme.onPrimary,
                        actionIconContentColor = MaterialTheme.colorScheme.onPrimary
                    )
                )
                if (isPullRefreshing) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.onPrimary,
                        trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                    )
                }
                if (connection == ConnectionState.DISCONNECTED) {
                    Text(
                        text = "No internet — showing saved chats",
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.errorContainer)
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
                OutlinedTextField(
                    value = listQuery,
                    onValueChange = viewModel::onListQuery,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    placeholder = { Text("Search chats") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true
                )
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNewChat,
                icon = { Icon(Icons.Rounded.Chat, contentDescription = null) },
                text = { Text("New chat") }
            )
        }
    ) { padding ->
        // PullToRefreshBox content is BoxScope — avoid nested layout Box (overload clash).
        PullToRefreshBox(
            isRefreshing = isPullRefreshing,
            onRefresh = { viewModel.refresh() },
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = padding.calculateBottomPadding())
        ) {
            if (chats.isEmpty() && !isPullRefreshing && (showingArchive || archivedCount == 0)) {
                EmptyChats(
                    Modifier
                        .fillMaxSize()
                        .padding(top = padding.calculateTopPadding())
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        top = padding.calculateTopPadding(),
                        bottom = 88.dp
                    )
                ) {
                    items(
                        items = chats,
                        key = { chat: Chat -> chat.peerId ?: chat.id },
                        contentType = { "chat_row" }
                    ) { chat ->
                        ChatRow(
                            chat = chat,
                            typingLabel = chat.peerId?.let { typingLabelByPeer[it] },
                            onClick = { viewModel.resolveAndOpenChat(chat.id, onOpenChat) },
                            onMute = { viewModel.muteChat(chat.id, !chat.isMuted) },
                            onArchive = { viewModel.archiveChat(chat.id, !chat.archived) },
                            onPin = { viewModel.pinChat(chat.id, !chat.pinned) },
                            onMarkUnread = { viewModel.markUnread(chat.id) }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 80.dp),
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                        )
                    }
                    if (!showingArchive && archivedCount > 0 && listQuery.isBlank()) {
                        item(key = "archived_folder") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(onClick = { viewModel.setShowingArchive(true) })
                                    .padding(horizontal = 16.dp, vertical = 16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Archive, contentDescription = null)
                                Spacer(Modifier.width(14.dp))
                                Text(
                                    "Archived",
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    archivedCount.toString(),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectionLabel(connection: ConnectionState) {
    val text = when (connection) {
        ConnectionState.CONNECTED -> "Connected"
        ConnectionState.CONNECTING -> "Connecting…"
        ConnectionState.DISCONNECTED -> "No connection"
    }
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f)
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatRow(
    chat: Chat,
    typingLabel: String? = null,
    onClick: () -> Unit,
    onMute: () -> Unit,
    onArchive: () -> Unit,
    onPin: () -> Unit,
    onMarkUnread: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    val timeLabel = remember(chat.lastMessageAt) { TimeFormat.listStamp(chat.lastMessageAt) }
    val hasUnread = chat.unreadCount > 0
    val preview = when (typingLabel) {
        "typing" -> "typing…"
        "recording" -> "recording…"
        else -> chat.lastMessagePreview.ifBlank { "Tap to start chatting" }
    }

    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp)
                .combinedClickable(onClick = onClick, onLongClick = { menu = true })
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                NimbusAvatar(
                    name = chat.title,
                    size = 52.dp,
                    isGroup = chat.isGroup,
                    imageUrl = chat.avatarUrl
                )
                if (chat.isOnline) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(2.dp)
                            .clip(CircleShape)
                            .background(LocalNimbusChatColors.current.online)
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = chat.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (hasUnread) FontWeight.SemiBold else FontWeight.Normal,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (chat.pinned) {
                        Icon(
                            Icons.Rounded.PushPin,
                            contentDescription = "Pinned",
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    if (chat.isMuted) {
                        Icon(
                            Icons.Rounded.VolumeOff,
                            contentDescription = "Muted",
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = timeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hasUnread) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.size(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (chat.lastMessageOutgoing && chat.lastMessageStatus != null) {
                        StatusTick(chat.lastMessageStatus)
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        text = preview,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (hasUnread) FontWeight.Medium else FontWeight.Normal,
                        color = when {
                            typingLabel != null -> MaterialTheme.colorScheme.primary
                            hasUnread -> MaterialTheme.colorScheme.onSurface
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (hasUnread) {
                        Spacer(Modifier.width(8.dp))
                        UnreadBadge(chat.unreadCount)
                    }
                }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(if (chat.isMuted) "Unmute" else "Mute") },
                onClick = { menu = false; onMute() }
            )
            DropdownMenuItem(
                text = { Text(if (chat.archived) "Unarchive" else "Archive") },
                onClick = { menu = false; onArchive() }
            )
            DropdownMenuItem(
                text = { Text(if (chat.pinned) "Unpin" else "Pin") },
                onClick = { menu = false; onPin() }
            )
            DropdownMenuItem(
                text = { Text("Mark as unread") },
                onClick = { menu = false; onMarkUnread() }
            )
        }
    }
}

@Composable
fun StatusTick(status: MessageStatus, tintOverride: Color? = null) {
    val icon = when (status) {
        MessageStatus.SENDING -> Icons.Rounded.Schedule
        MessageStatus.FAILED -> Icons.Rounded.Schedule
        MessageStatus.SENT -> Icons.Rounded.Check
        MessageStatus.DELIVERED, MessageStatus.READ -> Icons.Rounded.DoneAll
    }
    val tint = tintOverride ?: when (status) {
        MessageStatus.READ -> Color(0xFF53BDEB)
        MessageStatus.FAILED -> MaterialTheme.colorScheme.error
        MessageStatus.SENDING -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Icon(icon, contentDescription = status.name, tint = tint, modifier = Modifier.size(15.dp))
}

@Composable
private fun UnreadBadge(count: Int) {
    Box(
        modifier = Modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (count > 99) "99+" else count.toString(),
            color = MaterialTheme.colorScheme.onPrimary,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun EmptyChats(modifier: Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Rounded.Chat,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(56.dp)
        )
        Spacer(Modifier.size(12.dp))
        Text("No conversations yet", style = MaterialTheme.typography.titleMedium)
        Text(
            "Tap New chat to start one",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
