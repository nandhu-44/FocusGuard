package com.focusguard.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.focusguard.core.model.ThemeMode

@Immutable
data class ExtraColors(val warn: Color, val muted: Color, val success: Color, val chartMuted: Color)

val LocalExtraColors = staticCompositionLocalOf { RedPandaDarkExtras }

internal val RedPandaDarkScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFFF4684F),
    onPrimary = Color(0xFF260804),
    primaryContainer = Color(0xFF4A1B13),
    onPrimaryContainer = Color(0xFFFFDAD2),
    secondary = Color(0xFFF2A57E),
    onSecondary = Color(0xFF2B1106),
    secondaryContainer = Color(0xFF381E17),
    onSecondaryContainer = Color(0xFFF9DFD2),
    background = Color(0xFF000000),
    onBackground = Color(0xFFF7ECE8),
    surface = Color(0xFF120B0A),
    onSurface = Color(0xFFF7ECE8),
    surfaceVariant = Color(0xFF2E1E1A),
    onSurfaceVariant = Color(0xFFBBA09A),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF120B0A),
    surfaceContainer = Color(0xFF18100E),
    surfaceContainerHigh = Color(0xFF201513),
    surfaceContainerHighest = Color(0xFF2A1B18),
    outline = Color(0xFF5D3E38),
    outlineVariant = Color(0xFF3E2824),
    error = Color(0xFFFF758F),
    onError = Color(0xFF36000D),
    errorContainer = Color(0xFF470E1E),
    onErrorContainer = Color(0xFFFFD9E0),
)

internal val RedPandaLightScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFFAC2C1A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFCDAD3),
    onPrimaryContainer = Color(0xFF3D0A03),
    secondary = Color(0xFF8C4834),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF4DFD6),
    onSecondaryContainer = Color(0xFF30130A),
    background = Color(0xFFFAF4F1),
    onBackground = Color(0xFF231715),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF231715),
    surfaceVariant = Color(0xFFEDE0DA),
    onSurfaceVariant = Color(0xFF634B45),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFCF8F6),
    surfaceContainer = Color(0xFFF6EDE9),
    surfaceContainerHigh = Color(0xFFEFE3DD),
    surfaceContainerHighest = Color(0xFFE8D9D2),
    outline = Color(0xFFB59C95),
    outlineVariant = Color(0xFFDAC8C2),
    error = Color(0xFFA6163C),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFDE0E7),
    onErrorContainer = Color(0xFF3E0414),
)

internal val RedPandaDarkExtras = ExtraColors(warn = Color(0xFFFFBE3B), muted = Color(0xFFBBA09A), success = Color(0xFF4CD9B0), chartMuted = Color(0xFF8C5E54))
internal val RedPandaLightExtras = ExtraColors(warn = Color(0xFF8E4D00), muted = Color(0xFF634B45), success = Color(0xFF146B5C), chartMuted = Color(0xFF85665E))

private val AppTypography = Typography().run {
    copy(
        displaySmall = displaySmall.copy(fontWeight = FontWeight.Bold),
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Bold),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

val TimerStyle = TextStyle(fontSize = 56.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp)

fun dynamicColorAvailable(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

@Composable
fun isDarkTheme(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
}

@Composable
fun FocusGuardTheme(mode: ThemeMode = ThemeMode.DARK, dynamicColor: Boolean = false, content: @Composable () -> Unit) {
    val dark = isDarkTheme(mode)
    val context = LocalContext.current
    val scheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> RedPandaDarkScheme
        else -> RedPandaLightScheme
    }
    CompositionLocalProvider(LocalExtraColors provides if (dark) RedPandaDarkExtras else RedPandaLightExtras) {
        MaterialTheme(
            colorScheme = scheme,
            typography = AppTypography,
            content = content,
        )
    }
}
