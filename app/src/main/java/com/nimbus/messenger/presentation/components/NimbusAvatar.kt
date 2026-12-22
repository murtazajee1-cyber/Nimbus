package com.nimbus.messenger.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.absoluteValue

/**
 * Deterministic, initials-based avatar with a brand-tinted gradient. Original assets,
 * no external images required — colour is derived from the seed so each contact is stable.
 */
@Composable
fun NimbusAvatar(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    isGroup: Boolean = false,
    imageUrl: String? = null
) {
    val palette = avatarGradients[(name.hashCode().absoluteValue) % avatarGradients.size]
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.linearGradient(palette)),
        contentAlignment = Alignment.Center
    ) {
        if (!imageUrl.isNullOrBlank()) {
            coil.compose.AsyncImage(
                model = imageUrl,
                contentDescription = name,
                modifier = Modifier.size(size),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop
            )
        } else {
            Text(
                text = if (isGroup) "#" else initials(name),
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = (size.value / 2.4f).sp,
                style = MaterialTheme.typography.titleMedium
            )
        }
    }
}

private fun initials(name: String): String {
    val parts = name.trim().split(" ").filter { it.isNotBlank() }
    return when {
        parts.isEmpty() -> "?"
        parts.size == 1 -> parts[0].take(1).uppercase()
        else -> (parts.first().take(1) + parts.last().take(1)).uppercase()
    }
}

private val avatarGradients = listOf(
    listOf(Color(0xFF6C4DF5), Color(0xFF9B7BFF)),
    listOf(Color(0xFF2ED0C6), Color(0xFF1AA6B8)),
    listOf(Color(0xFFF5734D), Color(0xFFF59E4D)),
    listOf(Color(0xFF4D9BF5), Color(0xFF4DD0F5)),
    listOf(Color(0xFFE44DF5), Color(0xFF9B4DF5)),
    listOf(Color(0xFF4DF58A), Color(0xFF2EBFA0))
)
