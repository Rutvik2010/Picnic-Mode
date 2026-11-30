package com.picnicmode.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val PicnicDarkColorScheme = darkColorScheme(
    primary = Color(0xFF4ADE80),
    onPrimary = Color(0xFF052E16),
    primaryContainer = Color(0xFF14532D),
    onPrimaryContainer = Color(0xFFBBF7D0),
    secondary = Color(0xFF38BDF8),
    onSecondary = Color(0xFF082F49),
    secondaryContainer = Color(0xFF0C4A6E),
    onSecondaryContainer = Color(0xFFE0F2FE),
    tertiary = Color(0xFFFBBF24),
    onTertiary = Color(0xFF451A03),
    background = Color(0xFF0B1410),
    onBackground = Color(0xFFE8F5EE),
    surface = Color(0xFF111D17),
    onSurface = Color(0xFFE8F5EE),
    surfaceVariant = Color(0xFF1B2B23),
    onSurfaceVariant = Color(0xFFA7C4B5),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
)

@Composable
fun PicnicModeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PicnicDarkColorScheme,
        content = content,
    )
}
