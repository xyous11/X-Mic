package com.xmic.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.xmic.app.R

val GoogleSans = FontFamily(
    Font(R.font.google_sans_regular, FontWeight.Normal),
    Font(R.font.google_sans_medium, FontWeight.Medium),
    Font(R.font.google_sans_medium, FontWeight.SemiBold),
    Font(R.font.google_sans_bold, FontWeight.Bold)
)

private val BaseTypography = Typography()
private val XMicTypography = Typography(
    displayLarge = BaseTypography.displayLarge.copy(fontFamily = GoogleSans),
    displayMedium = BaseTypography.displayMedium.copy(fontFamily = GoogleSans),
    headlineMedium = BaseTypography.headlineMedium.copy(fontFamily = GoogleSans),
    titleLarge = BaseTypography.titleLarge.copy(fontFamily = GoogleSans),
    titleMedium = BaseTypography.titleMedium.copy(fontFamily = GoogleSans),
    bodyLarge = BaseTypography.bodyLarge.copy(fontFamily = GoogleSans),
    bodyMedium = BaseTypography.bodyMedium.copy(fontFamily = GoogleSans),
    bodySmall = BaseTypography.bodySmall.copy(fontFamily = GoogleSans),
    labelLarge = BaseTypography.labelLarge.copy(fontFamily = GoogleSans),
    labelMedium = BaseTypography.labelMedium.copy(fontFamily = GoogleSans),
    labelSmall = BaseTypography.labelSmall.copy(fontFamily = GoogleSans)
)

private val XMicLiquidGlassColors = darkColorScheme(
    primary = Color(0xFF4F8BFF),
    onPrimary = Color.White,
    secondary = Color(0xFF34C759),
    error = Color(0xFFEF4444),
    background = Color(0xFF04060A),
    surface = Color(0x20FFFFFF),
    surfaceVariant = Color(0x24FFFFFF),
    onBackground = Color.White,
    onSurface = Color.White,
    onSurfaceVariant = Color(0xFF94A3B8)
)

@Composable
fun XMicTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = XMicLiquidGlassColors,
        typography = XMicTypography,
        content = content
    )
}
