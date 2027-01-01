package com.watranslate.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val WaLightColors = lightColorScheme(
    primary = Color(0xFF075E54),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD8F3DC),
    onPrimaryContainer = Color(0xFF06443D),
    secondary = Color(0xFF128C7E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0F2F1),
    onSecondaryContainer = Color(0xFF004D40),
    tertiaryContainer = Color(0xFFFFF8E1),
    onTertiaryContainer = Color(0xFF92400E),
    background = Color(0xFFF4F7F6),
    onBackground = Color(0xFF111827),
    surface = Color.White,
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFEDF2F0),
    onSurfaceVariant = Color(0xFF4B5563),
    outline = Color(0xFFD1D5DB),
    outlineVariant = Color(0xFFE5EAE8)
)

private val WaDarkColors = darkColorScheme(
    primary = Color(0xFF00A884),
    onPrimary = Color(0xFF0B141A),
    primaryContainer = Color(0xFF0D332B),
    onPrimaryContainer = Color(0xFFA7F3D0),
    secondary = Color(0xFF25D366),
    onSecondary = Color(0xFF0B141A),
    secondaryContainer = Color(0xFF182229),
    onSecondaryContainer = Color(0xFF8696A0),
    tertiaryContainer = Color(0xFF332810),
    onTertiaryContainer = Color(0xFFFCD34D),
    background = Color(0xFF0B141A),
    onBackground = Color(0xFFE9EDEF),
    surface = Color(0xFF111B21),
    onSurface = Color(0xFFE9EDEF),
    surfaceVariant = Color(0xFF1F2C34),
    onSurfaceVariant = Color(0xFF8696A0),
    outline = Color(0xFF374852),
    outlineVariant = Color(0xFF222E35)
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
