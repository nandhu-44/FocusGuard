package com.focusguard

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val GreenBlack = darkColorScheme(
    primary = Color(Palette.PRIMARY),
    onPrimary = Color(Palette.ON_PRIMARY),
    primaryContainer = Color(0xFF0B3D1E),
    onPrimaryContainer = Color(Palette.TEXT),
    secondary = Color(Palette.SECONDARY),
    onSecondary = Color(Palette.ON_PRIMARY),
    secondaryContainer = Color(0xFF0F3A22),
    onSecondaryContainer = Color(Palette.TEXT),
    background = Color(Palette.BACKGROUND),
    onBackground = Color(Palette.TEXT),
    surface = Color(Palette.SURFACE),
    onSurface = Color(Palette.TEXT),
    surfaceVariant = Color(Palette.SURFACE_VARIANT),
    onSurfaceVariant = Color(Palette.MUTED),
    surfaceContainerLowest = Color(Palette.BACKGROUND),
    surfaceContainerLow = Color(Palette.SURFACE),
    surfaceContainer = Color(Palette.SURFACE),
    surfaceContainerHigh = Color(Palette.SURFACE_VARIANT),
    surfaceContainerHighest = Color(Palette.SURFACE_VARIANT),
    outline = Color(Palette.OUTLINE),
    outlineVariant = Color(Palette.OUTLINE),
    error = Color(Palette.ERROR),
    onError = Color(Palette.ON_PRIMARY),
)

/** Always-dark green-on-black theme (true black saves power on OLED screens). */
@Composable
fun FocusTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = GreenBlack, content = content)
