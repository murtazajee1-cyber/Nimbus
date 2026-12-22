package com.nimbus.messenger.presentation.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nimbus.messenger.data.service.RealtimeListenerService
import com.nimbus.messenger.domain.model.ThemeMode
import com.nimbus.messenger.presentation.components.NimbusAvatar
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenFirmAdmin: () -> Unit,
    onSignedOut: () -> Unit,
    viewModel: SettingsViewModel = koinViewModel()
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val user by viewModel.currentUser.collectAsStateWithLifecycle()
    val isAdmin by viewModel.isAdmin.collectAsStateWithLifecycle()
    val linkedDevices by viewModel.linkedDevices.collectAsStateWithLifecycle()
    val changePassword by viewModel.changePassword.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* result ignored — the service runs either way */ }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize().navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(top = padding.calculateTopPadding())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Profile editor
            val profile by viewModel.profileEdit.collectAsStateWithLifecycle()
            val avatarPicker = rememberLauncherForActivityResult(
                ActivityResultContracts.GetContent()
            ) { uri ->
                if (uri == null) return@rememberLauncherForActivityResult
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                }.getOrNull()?.let(viewModel::updateAvatar)
            }
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.clickable { avatarPicker.launch("image/*") }) {
                            NimbusAvatar(
                                name = user?.displayName ?: "",
                                size = 60.dp,
                                imageUrl = user?.avatarUrl
                            )
                        }
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text("Your profile", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Tap the photo to change it. Name and about are visible to colleagues.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    OutlinedTextField(
                        value = profile.name,
                        onValueChange = viewModel::onProfileNameChange,
                        label = { Text("Display name") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        enabled = !profile.isSaving
                    )
                    OutlinedTextField(
                        value = profile.about,
                        onValueChange = viewModel::onProfileAboutChange,
                        label = { Text("About") },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !profile.isSaving
                    )
                    profile.error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    profile.message?.let {
                        Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(
                        onClick = viewModel::saveProfile,
                        enabled = profile.name.isNotBlank() && !profile.isSaving,
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text(if (profile.isSaving) "Saving…" else "Save profile")
                    }
                }
            }

            SectionTitle("Firm")
            if (isAdmin) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onOpenFirmAdmin
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.GroupAdd, contentDescription = null)
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text("Manage firm invites", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Add employees without SQL — they appear in New chat after sign-in",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            SectionTitle("Security")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("End-to-end encryption", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Messages are encrypted on this device before leaving. " +
                            "Supabase stores ciphertext only. Open a chat and tap the shield " +
                            "icon to verify a safety number with your contact.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
            ChangePasswordCard(viewModel = viewModel)

            // Appearance
            SectionTitle("Appearance")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Theme", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.width(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectableGroup()
                            .padding(top = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.themeMode == mode,
                                onClick = { viewModel.setThemeMode(mode) },
                                label = { Text(mode.label()) }
                            )
                        }
                    }
                }
            }

            // Chat behaviour
            SectionTitle("Chats")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column {
                    SettingSwitchRow(
                        title = "Message notifications",
                        subtitle = "Alerts on locked screen via live Realtime (no Firebase). Shows a quiet “Listening…” status.",
                        checked = settings.messageNotificationsEnabled,
                        onCheckedChange = { enabled ->
                            viewModel.setMessageNotifications(enabled)
                            if (enabled) {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                                RealtimeListenerService.start(context)
                            } else if (!settings.keepConnected) {
                                RealtimeListenerService.stop(context)
                            }
                        }
                    )
                    SettingSwitchRow(
                        title = "Enter key sends",
                        subtitle = "Press the keyboard send action to send",
                        checked = settings.enterToSend,
                        onCheckedChange = viewModel::setEnterToSend
                    )
                    SettingSwitchRow(
                        title = "Stay connected in background",
                        subtitle = "Keeps Supabase Realtime alive with a silent status notification",
                        checked = settings.keepConnected,
                        onCheckedChange = { enabled ->
                            viewModel.setKeepConnected(enabled)
                            if (enabled) {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                                RealtimeListenerService.start(context)
                            } else if (!settings.messageNotificationsEnabled) {
                                RealtimeListenerService.stop(context)
                            }
                        }
                    )
                }
            }

            SectionTitle("Devices")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Linked devices", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "This phone keeps a live Realtime connection for locked-screen alerts (WhatsApp-style without Google push). Full multi-device key sync is not enabled yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp, bottom = 8.dp)
                    )
                    if (linkedDevices.isEmpty()) {
                        Text(
                            "Sign in to see this device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        linkedDevices.forEach { device ->
                            Text(
                                text = device.deviceLabel ?: device.platform,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.width(8.dp))
            TextButton(
                onClick = {
                    RealtimeListenerService.stop(context)
                    viewModel.signOut(onSignedOut)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Sign out")
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun ThemeMode.label(): String = when (this) {
    ThemeMode.SYSTEM -> "System"
    ThemeMode.LIGHT -> "Light"
    ThemeMode.DARK -> "Dark"
}

@Composable
private fun ChangePasswordCard(viewModel: SettingsViewModel) {
    val state by viewModel.changePassword.collectAsStateWithLifecycle()

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Change password", style = MaterialTheme.typography.titleMedium)
            Text(
                "Updates your login password and re-uploads your encrypted key backup for new devices.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = state.currentPassword,
                onValueChange = viewModel::onCurrentPasswordChange,
                label = { Text("Current password") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                enabled = !state.isSubmitting
            )
            OutlinedTextField(
                value = state.newPassword,
                onValueChange = viewModel::onNewPasswordChange,
                label = { Text("New password") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                enabled = !state.isSubmitting
            )
            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            state.message?.let {
                Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
            }
            TextButton(
                onClick = viewModel::changePassword,
                enabled = state.canSubmit,
                modifier = Modifier.align(Alignment.End)
            ) {
                Text(if (state.isSubmitting) "Updating…" else "Update password")
            }
        }
    }
}
