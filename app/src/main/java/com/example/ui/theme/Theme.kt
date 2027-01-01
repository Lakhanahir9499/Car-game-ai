package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val RacingColorScheme = darkColorScheme(
    primary = NitroRed,
    onPrimary = HudTextPrimary,
    primaryContainer = NitroRedBright,
    onPrimaryContainer = HudTextPrimary,
    secondary = GoldAccent,
    onSecondary = NightIndigo,
    tertiary = SpeedCyan,
    onTertiary = NightIndigo,
    background = NightIndigo,
    onBackground = HudTextPrimary,
    surface = NightSurface,
    onSurface = HudTextPrimary,
    surfaceVariant = NightSurfaceDeep,
    onSurfaceVariant = HudTextSecondary,
    outline = NightBorder,
)

@Composable
fun HighwayRacerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = RacingColorScheme,
        typography = AppTypography,
        content = content,
    )
}
