package com.deliciousmeatpop.vrcd.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val VrcdColorScheme = darkColorScheme(
    primary = NeonCyan,
    onPrimary = VoidBlack,
    secondary = NeonMagenta,
    onSecondary = VoidBlack,
    tertiary = NeonGreen,
    background = VoidBlack,
    onBackground = TextPrimary,
    surface = PanelDark,
    onSurface = TextPrimary,
    surfaceVariant = PanelBorder,
    onSurfaceVariant = TextDim,
    error = NeonRed,
    outline = PanelBorder
)

@Composable
fun VrcdTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VrcdColorScheme,
        typography = VrcdTypography,
        content = content
    )
}
