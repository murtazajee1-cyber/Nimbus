package com.nimbus.messenger.presentation.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.nimbus.messenger.domain.model.ThemeMode

/** Extra brand colors not covered by the Material [androidx.compose.material3.ColorScheme]. */
data class NimbusChatColors(
    val outgoingBubble: Color,
    val incomingBubble: Color,
    val chatBackground: Color,
    val online: Color
)

val LocalNimbusChatColors = staticCompositionLocalOf {
    NimbusChatColors(
        outgoingBubble = OutgoingBubbleLight,
        incomingBubble = IncomingBubbleLight,
        chatBackground = ChatBackgroundLight,
        online = Aqua
    )
}

private val LightColors = lightColorScheme(
    primary = Violet,
    onPrimary = Color.White,
    primaryContainer = VioletLight,
    onPrimaryContainer = VioletDark,
    secondary = Aqua,
    onSecondary = Color.White,
    background = Cloud,
    onBackground = Ink,
    surface = CloudSurface,
    onSurface = Ink,
    surfaceVariant = Color(0xFFE8E5F5),
    onSurfaceVariant = Color(0xFF5B5670)
)

private val DarkColors = darkColorScheme(
    primary = VioletLight,
    onPrimary = Ink,
    primaryContainer = VioletDark,
    onPrimaryContainer = Color.White,
    secondary = Aqua,
    onSecondary = Ink,
    background = Ink,
    onBackground = Cloud,
    surface = InkSurface,
    onSurface = Cloud,
    surfaceVariant = InkSurfaceHigh,
    onSurfaceVariant = Color(0xFFB4AECB)
)

@Composable
fun NimbusTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val colorScheme = if (dark) DarkColors else LightColors
    val chatColors = if (dark) {
        NimbusChatColors(OutgoingBubbleDark, IncomingBubbleDark, ChatBackgroundDark, Aqua)
    } else {
        NimbusChatColors(OutgoingBubbleLight, IncomingBubbleLight, ChatBackgroundLight, Aqua)
    }

    CompositionLocalProvider(LocalNimbusChatColors provides chatColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = NimbusTypography,
            content = content
        )
    }
}
