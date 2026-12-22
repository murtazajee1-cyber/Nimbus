package com.nimbus.messenger

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.nimbus.messenger.core.lifecycle.AppLifecyclePresence
import com.nimbus.messenger.core.lifecycle.AppVisibility
import com.nimbus.messenger.core.navigation.PendingNotificationNavigation
import com.nimbus.messenger.core.notification.NimbusNotifications
import com.nimbus.messenger.core.util.NimbusCloudLog
import com.nimbus.messenger.domain.repository.AuthRepository
import com.nimbus.messenger.domain.repository.PresenceRepository
import com.nimbus.messenger.presentation.NimbusAppRoot
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.handleDeeplinks
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

class MainActivity : ComponentActivity() {

    private val supabase: SupabaseClient by inject()
    private val authRepository: AuthRepository by inject()
    private val presenceRepository: PresenceRepository by inject()
    private val appVisibility: AppVisibility by inject()

    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Android 13+ notification permission for message alerts */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ProcessLifecycleOwner.get().lifecycle.addObserver(AppLifecyclePresence(presenceRepository))
        ProcessLifecycleOwner.get().lifecycle.addObserver(appVisibility)
        handleAuthDeepLink(intent)
        handleNotificationIntent(intent)
        requestNotificationPermissionIfNeeded()
        enableEdgeToEdge()
        setContent {
            NimbusAppRoot()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAuthDeepLink(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        val chatId = intent?.getStringExtra(NimbusNotifications.EXTRA_CHAT_ID) ?: return
        PendingNotificationNavigation.openChat(chatId)
        intent.removeExtra(NimbusNotifications.EXTRA_CHAT_ID)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            == PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun handleAuthDeepLink(intent: Intent?) {
        if (intent != null) {
            supabase.handleDeeplinks(intent) { session ->
                NimbusCloudLog.ok("Email-confirm deep link session uid=${session.message}")
                lifecycleScope.launch {
                    runCatching { authRepository.completePendingSession() }
                        .onFailure { NimbusCloudLog.fail("Deep link login failed", it) }
                }
            }
        }
    }
}
