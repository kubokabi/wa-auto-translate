package com.watranslate.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Big Tech Neutral Palette (90% neutral canvas/surfaces, 10% restrained emerald accent)
private val WaLightColors = lightColorScheme(
    primary = Color(0xFF008069),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE7F6F2),
    onPrimaryContainer = Color(0xFF004D40),
    secondary = Color(0xFF00A884),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE8F5F1),
    onSecondaryContainer = Color(0xFF075E54),
    tertiaryContainer = Color(0xFFFFF4E0),
    onTertiaryContainer = Color(0xFF8A5300),
    background = Color(0xFFF6F7F9),
    onBackground = Color(0xFF111827),
    surface = Color.White,
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFECEFF2),
    onSurfaceVariant = Color(0xFF5F6B7A),
    outline = Color(0xFFD0D7DE),
    outlineVariant = Color(0xFFEAEEF2)
)

private val WaDarkColors = darkColorScheme(
    primary = Color(0xFF00A884),
    onPrimary = Color(0xFF062019),
    primaryContainer = Color(0xFF0D3029),
    onPrimaryContainer = Color(0xFF9EF0D8),
    secondary = Color(0xFF25D366),
    onSecondary = Color(0xFF062019),
    secondaryContainer = Color(0xFF18262D),
    onSecondaryContainer = Color(0xFF9BB0BA),
    tertiaryContainer = Color(0xFF2E230E),
    onTertiaryContainer = Color(0xFFFCD34D),
    background = Color(0xFF0B141A),
    onBackground = Color(0xFFE9EDEF),
    surface = Color(0xFF152026),
    onSurface = Color(0xFFE9EDEF),
    surfaceVariant = Color(0xFF1F2C34),
    onSurfaceVariant = Color(0xFF8696A0),
    outline = Color(0xFF32424C),
    outlineVariant = Color(0xFF1E2B33)
)

@Composable
fun WaTranslateTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colors = if (darkTheme) WaDarkColors else WaLightColors
    MaterialTheme(
        colorScheme = colors,
        content = content
    )
}
