package com.nimbus.messenger.domain.model

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val enterToSend: Boolean = true,
    val keepConnected: Boolean = false,
    val messageNotificationsEnabled: Boolean = true
)
