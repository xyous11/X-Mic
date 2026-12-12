package com.xmic.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val XMicLiquidGlassColors = darkColorScheme(
    primary = Color(0xFF4F8BFF),
    onPrimary = Color.White,
    secondary = Color(0xFF38BDF8),
    tertiary = Color(0xFF22C55E),
    error = Color(0xFFEF4444),
    background = Color(0xFF070B14),
    surface = Color(0x18FFFFFF),
    surfaceVariant = Color(0x22FFFFFF),
    onBackground = Color(0xFFF8FAFC),
    onSurface = Color(0xFFF8FAFC),
    onSurfaceVariant = Color(0xFF94A3B8)
)

@Composable
fun XMicTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = XMicLiquidGlassColors,
        content = content
    )
}
