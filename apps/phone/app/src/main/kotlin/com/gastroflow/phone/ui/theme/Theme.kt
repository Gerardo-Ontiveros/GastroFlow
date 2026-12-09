package com.gastroflow.phone.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color

/**
 * Wraps MaterialTheme and overrides EVERYTHING (DESIGN.md section 11): colorScheme, typography and
 * shapes. Every slot of the color scheme gets one of our tokens, so a Material component we forgot to
 * style can never show the default purple.
 */
@Composable
fun GastroFlowTheme(dark: Boolean = false, content: @Composable () -> Unit) {
    val colors = if (dark) DarkColors else LightColors
    val scheme = colors.toColorScheme()
    CompositionLocalProvider(LocalGastroColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = GastroTypography, shapes = GastroMaterialShapes) {
            CompositionLocalProvider(LocalContentColor provides colors.text, content = content)
        }
    }
}

/** Short access from any composable: `Gastro.colors.text`. */
object Gastro {
    val colors: GastroColors
        @Composable @ReadOnlyComposable get() = LocalGastroColors.current
}

private fun GastroColors.toColorScheme() = if (isDark) {
    darkColorScheme(
        primary = Palette.achiote, onPrimary = onAccent,
        primaryContainer = surfaceRaised, onPrimaryContainer = text,
        inversePrimary = Palette.achiote,
        secondary = Palette.maiz, onSecondary = onAccent,
        secondaryContainer = surfaceRaised, onSecondaryContainer = text,
        tertiary = Palette.agave, onTertiary = onAccent,
        tertiaryContainer = surfaceRaised, onTertiaryContainer = text,
        background = background, onBackground = text,
        surface = surface, onSurface = text,
        surfaceVariant = surfaceRaised, onSurfaceVariant = textMuted,
        surfaceTint = Color.Transparent,
        inverseSurface = Palette.masa, inverseOnSurface = Palette.tinta,
        error = Palette.chile, onError = onAccent,
        errorContainer = surfaceRaised, onErrorContainer = text,
        outline = hairline, outlineVariant = hairline,
        scrim = Palette.noche,
        surfaceBright = surfaceRaised, surfaceDim = background,
        surfaceContainer = surface, surfaceContainerHigh = surfaceRaised,
        surfaceContainerHighest = surfaceRaised, surfaceContainerLow = surface,
        surfaceContainerLowest = background,
    )
} else {
    lightColorScheme(
        primary = Palette.achiote, onPrimary = onAccent,
        primaryContainer = surfaceRaised, onPrimaryContainer = text,
        inversePrimary = Palette.achiote,
        secondary = Palette.maiz, onSecondary = onAccent,
        secondaryContainer = surfaceRaised, onSecondaryContainer = text,
        tertiary = Palette.agave, onTertiary = onAccent,
        tertiaryContainer = surfaceRaised, onTertiaryContainer = text,
        background = background, onBackground = text,
        surface = surface, onSurface = text,
        surfaceVariant = surfaceRaised, onSurfaceVariant = textMuted,
        surfaceTint = Color.Transparent,
        inverseSurface = Palette.tinta, inverseOnSurface = Palette.papel,
        error = Palette.chile, onError = onAccent,
        errorContainer = surfaceRaised, onErrorContainer = text,
        outline = hairline, outlineVariant = hairline,
        scrim = Palette.noche,
        surfaceBright = surface, surfaceDim = background,
        surfaceContainer = surface, surfaceContainerHigh = surfaceRaised,
        surfaceContainerHighest = surfaceRaised, surfaceContainerLow = surface,
        surfaceContainerLowest = surface,
    )
}
