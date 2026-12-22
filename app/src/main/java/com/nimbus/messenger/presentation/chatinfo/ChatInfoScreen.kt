package com.nimbus.messenger.presentation.chatinfo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nimbus.messenger.core.util.TimeFormat
import com.nimbus.messenger.presentation.components.NimbusAvatar
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatInfoScreen(
    chatId: String,
    onBack: () -> Unit,
    onOpenSafety: () -> Unit,
    onLeftGroup: () -> Unit,
    viewModel: ChatInfoViewModel = koinViewModel { parametersOf(chatId) }
) {
    val chat by viewModel.chat.collectAsStateWithLifecycle()
    val images by viewModel.images.collectAsStateWithLifecycle()
    val members by viewModel.members.collectAsStateWithLifecycle()
    val candidates by viewModel.addCandidates.collectAsStateWithLifecycle()
    val meId by viewModel.meId.collectAsStateWithLifecycle()
    val isAdmin = members.any { it.userId == meId && it.isAdmin }

    LaunchedEffect(chatId) { viewModel.refresh() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (chat?.isGroup == true) "Group info" else "Contact info", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (chat?.isGroup != true) {
                    IconButton(onClick = onOpenSafety) {
                        Icon(Icons.Rounded.VerifiedUser, contentDescription = "Safety number")
                    }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            NimbusAvatar(
                name = chat?.title.orEmpty(),
                size = 88.dp,
                isGroup = chat?.isGroup == true,
                imageUrl = chat?.avatarUrl
            )
            Spacer(Modifier.size(12.dp))
            Text(chat?.title.orEmpty(), style = MaterialTheme.typography.headlineSmall)
            Text(
                text = when {
                    chat?.isGroup == true -> "${members.size} members · end-to-end encrypted"
                    chat?.isOnline == true -> "online"
                    (chat?.peerLastSeen ?: 0L) > 0L -> TimeFormat.lastSeenLabel(chat!!.peerLastSeen)
                    else -> "End-to-end encrypted"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (chat?.peerAbout?.isNotBlank() == true) {
                Spacer(Modifier.size(8.dp))
                Text(chat!!.peerAbout, style = MaterialTheme.typography.bodyLarge)
            }
            if (chat?.isGroup == true) {
                Spacer(Modifier.size(16.dp))
                Text(
                    "Members",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.fillMaxWidth()
                )
                members.forEach { member ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        NimbusAvatar(name = member.displayName, size = 40.dp, imageUrl = member.avatarUrl)
                        Spacer(Modifier.size(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(member.displayName, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                if (member.isAdmin) "Admin" else "Member",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isAdmin && member.userId != meId) {
                            TextButton(onClick = { viewModel.removeMember(member.userId) }) {
                                Text("Remove")
                            }
                        }
                    }
                }
                if (isAdmin && candidates.isNotEmpty()) {
                    Text(
                        "Add member",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                    )
                    candidates.take(12).forEach { user ->
                        TextButton(onClick = { viewModel.addMember(user.id) }) {
                            Text("+ ${user.displayName}")
                        }
                    }
                }
                TextButton(onClick = { viewModel.leave(onLeftGroup) }) {
                    Text("Leave group", color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.size(20.dp))
            Text(
                "Media",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.fillMaxWidth()
            )
            if (images.isEmpty()) {
                Text(
                    "No photos in this chat yet",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(96.dp),
                    contentPadding = PaddingValues(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(images, key = { it.id }) { msg ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(4.dp)
                        ) {
                            Text("📷", style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            }
        }
    }
}
