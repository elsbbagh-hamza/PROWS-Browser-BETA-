package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColorScheme = lightColorScheme(
    primary = ProwsBlue,
    onPrimary = Color.White,
    primaryContainer = ProwsAiCardLight,
    onPrimaryContainer = ProwsBlueDark,
    secondary = ProwsCyan,
    onSecondary = Color.White,
    secondaryContainer = ProwsSurfaceVariantLight,
    onSecondaryContainer = ProwsInk,
    tertiary = ProwsEmerald,
    onTertiary = Color.White,
    background = ProwsBackgroundLight,
    onBackground = ProwsInk,
    surface = ProwsSurfaceLight,
    onSurface = ProwsInk,
    surfaceVariant = ProwsSurfaceVariantLight,
    onSurfaceVariant = ProwsSlate,
    outline = ProwsBorderLight,
    error = ProwsErrorRed,
    onError = Color.White,
    errorContainer = ProwsErrorBgLight,
    onErrorContainer = ProwsErrorRed,
)

private val DarkColorScheme = darkColorScheme(
    primary = ProwsBlueNight,
    onPrimary = Color(0xFF0A192F),
    primaryContainer = ProwsAiCardDark,
    onPrimaryContainer = ProwsBlueNight,
    secondary = ProwsCyanNight,
    onSecondary = Color(0xFF0A192F),
    secondaryContainer = ProwsSurfaceVariantDark,
    onSecondaryContainer = ProwsInkDark,
    tertiary = ProwsEmeraldNight,
    onTertiary = Color(0xFF042F2E),
    background = ProwsBackgroundDark,
    onBackground = ProwsInkDark,
    surface = ProwsSurfaceDark,
    onSurface = ProwsInkDark,
    surfaceVariant = ProwsSurfaceVariantDark,
    onSurfaceVariant = ProwsSlateDark,
    outline = ProwsBorderDark,
    error = ProwsErrorRedNight,
    onError = Color(0xFF450A0A),
    errorContainer = ProwsErrorBgDark,
    onErrorContainer = ProwsErrorRedNight,
)

@Composable
fun ProwsAiTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = ProwsAiTypography,
        content = content,
    )
}
