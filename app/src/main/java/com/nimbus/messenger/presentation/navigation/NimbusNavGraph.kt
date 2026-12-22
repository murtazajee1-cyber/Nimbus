package com.nimbus.messenger.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.nimbus.messenger.presentation.admin.FirmAdminScreen
import com.nimbus.messenger.presentation.chatinfo.ChatInfoScreen
import com.nimbus.messenger.presentation.chats.ChatsScreen
import com.nimbus.messenger.presentation.conversation.ConversationScreen
import com.nimbus.messenger.presentation.newchat.CreateGroupScreen
import com.nimbus.messenger.presentation.newchat.NewChatScreen
import com.nimbus.messenger.presentation.onboarding.OnboardingScreen
import com.nimbus.messenger.presentation.settings.SettingsScreen

@Composable
fun NimbusNavGraph(
    navController: NavHostController,
    startDestination: String
) {
    NavHost(navController = navController, startDestination = startDestination) {

        composable(Routes.ONBOARDING) {
            OnboardingScreen(
                onSignedIn = {
                    navController.navigate(Routes.CHATS) {
                        popUpTo(Routes.ONBOARDING) { inclusive = true }
                    }
                }
            )
        }

        composable(Routes.CHATS) {
            ChatsScreen(
                onOpenChat = { chatId -> navController.navigate(Routes.conversation(chatId)) },
                onNewChat = { navController.navigate(Routes.NEW_CHAT) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) }
            )
        }

        composable(
            route = Routes.CONVERSATION,
            arguments = listOf(navArgument(Routes.ARG_CHAT_ID) { type = NavType.StringType })
        ) { entry ->
            val chatId = entry.arguments?.getString(Routes.ARG_CHAT_ID).orEmpty()
            ConversationScreen(
                chatId = chatId,
                onBack = { navController.popBackStack() },
                onOpenInfo = { navController.navigate(Routes.chatInfo(chatId)) }
            )
        }

        composable(
            route = Routes.CHAT_INFO,
            arguments = listOf(navArgument(Routes.ARG_CHAT_ID) { type = NavType.StringType })
        ) { entry ->
            val chatId = entry.arguments?.getString(Routes.ARG_CHAT_ID).orEmpty()
            ChatInfoScreen(
                chatId = chatId,
                onBack = { navController.popBackStack() },
                onOpenSafety = {
                    navController.popBackStack()
                },
                onLeftGroup = {
                    navController.popBackStack(Routes.CHATS, inclusive = false)
                }
            )
        }

        composable(Routes.NEW_CHAT) {
            NewChatScreen(
                onBack = { navController.popBackStack() },
                onChatReady = { chatId ->
                    navController.navigate(Routes.conversation(chatId)) {
                        popUpTo(Routes.NEW_CHAT) { inclusive = true }
                    }
                },
                onNewGroup = { navController.navigate(Routes.CREATE_GROUP) }
            )
        }

        composable(Routes.CREATE_GROUP) {
            CreateGroupScreen(
                onBack = { navController.popBackStack() },
                onCreated = { chatId ->
                    navController.navigate(Routes.conversation(chatId)) {
                        popUpTo(Routes.NEW_CHAT) { inclusive = true }
                    }
                }
            )
        }

        composable(Routes.SETTINGS) {
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenFirmAdmin = { navController.navigate(Routes.FIRM_ADMIN) },
                onSignedOut = {
                    navController.navigate(Routes.ONBOARDING) {
                        popUpTo(0) { inclusive = true }
                    }
                }
            )
        }

        composable(Routes.FIRM_ADMIN) {
            FirmAdminScreen(onBack = { navController.popBackStack() })
        }
    }
}
