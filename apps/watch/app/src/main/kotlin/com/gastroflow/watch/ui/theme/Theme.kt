package com.gastroflow.watch.ui.theme

import androidx.compose.runtime.Composable
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme

/**
 * Wraps Wear's MaterialTheme and overrides EVERYTHING (DESIGN.md section 11): colorScheme,
 * typography and shapes. Every color slot gets one of our tokens, so a component we forgot to style
 * can never show Wear's default lilac.
 */
@Composable
fun GastroFlowTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = GastroColorScheme,
        typography = GastroTypography,
        shapes = GastroWearShapes,
        content = content,
    )
}

private val GastroColorScheme = ColorScheme(
    primary = WatchColors.brand,
    primaryDim = WatchColors.brand,
    primaryContainer = WatchColors.surfaceRaised,
    onPrimary = WatchColors.onAccent,
    onPrimaryContainer = WatchColors.text,
    secondary = WatchColors.orderReady,
    secondaryDim = WatchColors.orderReady,
    secondaryContainer = WatchColors.surfaceRaised,
    onSecondary = WatchColors.onAccent,
    onSecondaryContainer = WatchColors.text,
    tertiary = WatchColors.tableRequest,
    tertiaryDim = WatchColors.tableRequest,
    tertiaryContainer = WatchColors.surfaceRaised,
    onTertiary = WatchColors.onAccent,
    onTertiaryContainer = WatchColors.text,
    surfaceContainerLow = WatchColors.surface,
    surfaceContainer = WatchColors.surface,
    surfaceContainerHigh = WatchColors.surfaceRaised,
    onSurface = WatchColors.text,
    onSurfaceVariant = WatchColors.textMuted,
    outline = WatchColors.hairline,
    outlineVariant = WatchColors.hairline,
    background = WatchColors.background,
    onBackground = WatchColors.text,
    error = WatchColors.error,
    errorDim = WatchColors.error,
    errorContainer = WatchColors.surfaceRaised,
    onError = WatchColors.onAccent,
    onErrorContainer = WatchColors.text,
)
