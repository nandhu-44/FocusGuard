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
    primary = Color(0xFFF05A4B),
    onPrimary = Color(0xFF240604),
    primaryContainer = Color(0xFF2D1A1A),
    onPrimaryContainer = Color(0xFFFFDAD6),
    secondary = Color(0xFFD4D4DC),
    onSecondary = Color(0xFF1C1C21),
    secondaryContainer = Color(0xFF282830),
    onSecondaryContainer = Color(0xFFF0F0F5),
    background = Color(0xFF000000),
    onBackground = Color(0xFFF4F4F6),
    surface = Color(0xFF0E0E10),
    onSurface = Color(0xFFF4F4F6),
    surfaceVariant = Color(0xFF26262C),
    onSurfaceVariant = Color(0xFFA2A2AD),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF0E0E10),
    surfaceContainer = Color(0xFF141417),
    surfaceContainerHigh = Color(0xFF1A1A1E),
    surfaceContainerHighest = Color(0xFF222227),
    outline = Color(0xFF3E3E47),
    outlineVariant = Color(0xFF2C2C34),
    error = Color(0xFFFF7A93),
    onError = Color(0xFF36000D),
    errorContainer = Color(0xFF45101F),
    onErrorContainer = Color(0xFFFFD9E1),
)

internal val RedPandaLightScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFFBA2D25),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFBE3E1),
    onPrimaryContainer = Color(0xFF3B0907),
    secondary = Color(0xFF4A4A55),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE2E2EA),
    onSecondaryContainer = Color(0xFF1C1C22),
    background = Color(0xFFF6F6F8),
    onBackground = Color(0xFF18181B),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF18181B),
    surfaceVariant = Color(0xFFE7E7ED),
    onSurfaceVariant = Color(0xFF585862),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFAFAFC),
    surfaceContainer = Color(0xFFF2F2F5),
    surfaceContainerHigh = Color(0xFFECECF0),
    surfaceContainerHighest = Color(0xFFE4E4EA),
    outline = Color(0xFFA0A0AC),
    outlineVariant = Color(0xFFD4D4DC),
    error = Color(0xFFA6163C),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFDE0E7),
    onErrorContainer = Color(0xFF3E0414),
)

internal val RedPandaDarkExtras = ExtraColors(warn = Color(0xFFFFBE3B), muted = Color(0xFFA2A2AD), success = Color(0xFF4CD9B0), chartMuted = Color(0xFF6B6B78))
internal val RedPandaLightExtras = ExtraColors(warn = Color(0xFF8E4D00), muted = Color(0xFF585862), success = Color(0xFF146B5C), chartMuted = Color(0xFF727280))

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
