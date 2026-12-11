package com.xmic.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val XMicDarkColors = darkColorScheme(
    primary = Color(0xFF4F8BFF),
    onPrimary = Color.White,
    secondary = Color(0xFF22C55E),
    error = Color(0xFFEF4444),
    background = Color(0xFF0D1117),
    surface = Color(0xFF161B22),
    surfaceVariant = Color(0xFF21262D),
    onBackground = Color(0xFFF0F6FC),
    onSurface = Color(0xFFF0F6FC),
    onSurfaceVariant = Color(0xFF8B949E)
)

@Composable
fun XMicTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = XMicDarkColors,
        content = content
    )
}
