package com.nimbus.messenger.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.rememberNavController
import com.nimbus.messenger.core.navigation.PendingNotificationNavigation
import com.nimbus.messenger.presentation.crypto.CryptoUnlockScreen
import com.nimbus.messenger.presentation.navigation.NimbusNavGraph
import com.nimbus.messenger.presentation.navigation.Routes
import com.nimbus.messenger.presentation.theme.NimbusTheme
import org.koin.androidx.compose.koinViewModel

@Composable
fun NimbusAppRoot(rootViewModel: RootViewModel = koinViewModel()) {
    val state by rootViewModel.uiState.collectAsStateWithLifecycle()

    NimbusTheme(themeMode = state.themeMode) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            when {
                state.isLoggedIn == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }

                state.needsCryptoUnlock -> {
                    CryptoUnlockScreen(
                        onUnlocked = { /* RootUiState will refresh via flows */ }
                    )
                }

                else -> {
                    val navController = rememberNavController()
                    val pendingChatId by PendingNotificationNavigation.chatId
                        .collectAsStateWithLifecycle()

                    LaunchedEffect(state.isLoggedIn, pendingChatId) {
                        if (state.isLoggedIn == true) {
                            val chatId = PendingNotificationNavigation.consume()
                            if (!chatId.isNullOrBlank()) {
                                navController.navigate(Routes.conversation(chatId)) {
                                    launchSingleTop = true
                                }
                            }
                        }
                    }

                    NimbusNavGraph(
                        navController = navController,
                        startDestination = if (state.isLoggedIn == true) Routes.CHATS else Routes.ONBOARDING
                    )
                }
            }
        }
    }
}
