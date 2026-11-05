package com.focusguard

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** The active theme, for colours that Material doesn't have (warning amber, heat-map ramp). */
val LocalAppTheme = staticCompositionLocalOf { Themes.ALL[0] }

private fun scheme(t: AppTheme): androidx.compose.material3.ColorScheme {
    val bg = Color(t.background); val surf = Color(t.surface); val variant = Color(t.surfaceVariant)
    return if (t.dark) darkColorScheme(
        primary = Color(t.primary), onPrimary = Color(t.onPrimary),
        primaryContainer = variant, onPrimaryContainer = Color(t.text),
        secondary = Color(t.secondary), onSecondary = Color(t.onPrimary),
        secondaryContainer = variant, onSecondaryContainer = Color(t.text),
        background = bg, onBackground = Color(t.text), surface = surf, onSurface = Color(t.text),
        surfaceVariant = variant, onSurfaceVariant = Color(t.muted),
        surfaceContainerLowest = bg, surfaceContainerLow = surf, surfaceContainer = surf,
        surfaceContainerHigh = variant, surfaceContainerHighest = variant,
        outline = Color(t.outline), outlineVariant = Color(t.outline),
        error = Color(t.error), onError = Color(t.onPrimary),
    ) else lightColorScheme(
        primary = Color(t.primary), onPrimary = Color(t.onPrimary),
        primaryContainer = variant, onPrimaryContainer = Color(t.text),
        secondary = Color(t.secondary), onSecondary = Color(t.onPrimary),
        secondaryContainer = variant, onSecondaryContainer = Color(t.text),
        background = bg, onBackground = Color(t.text), surface = surf, onSurface = Color(t.text),
        surfaceVariant = variant, onSurfaceVariant = Color(t.muted),
        surfaceContainerLowest = bg, surfaceContainerLow = surf, surfaceContainer = surf,
        surfaceContainerHigh = variant, surfaceContainerHighest = variant,
        outline = Color(t.outline), outlineVariant = Color(t.outline),
        error = Color(t.error), onError = Color(t.onPrimary),
    )
}

@Composable
fun FocusTheme(theme: AppTheme = Themes.ALL[0], content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalAppTheme provides theme) {
        MaterialTheme(colorScheme = scheme(theme), content = content)
    }
}
