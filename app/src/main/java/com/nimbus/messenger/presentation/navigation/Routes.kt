package com.nimbus.messenger.presentation.navigation

object Routes {
    const val ONBOARDING = "onboarding"
    const val CHATS = "chats"
    const val CONVERSATION = "conversation/{chatId}"
    const val NEW_CHAT = "new_chat"
    const val CREATE_GROUP = "create_group"
    const val SETTINGS = "settings"
    const val FIRM_ADMIN = "firm_admin"
    const val CHAT_INFO = "chat_info/{chatId}"

    fun conversation(chatId: String): String = "conversation/$chatId"
    fun chatInfo(chatId: String): String = "chat_info/$chatId"

    const val ARG_CHAT_ID = "chatId"
}
