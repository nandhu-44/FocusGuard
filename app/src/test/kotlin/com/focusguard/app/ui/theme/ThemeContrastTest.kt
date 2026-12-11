package com.focusguard.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.contentColorFor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ThemeContrastTest {
    private val themes = listOf(
        Triple("Red Panda dark", RedPandaDarkScheme, RedPandaDarkExtras),
        Triple("Red Panda light", RedPandaLightScheme, RedPandaLightExtras),
    )

    private fun ratio(a: Color, b: Color): Double {
        val la = a.luminance().toDouble()
        val lb = b.luminance().toDouble()
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private fun textPairs(s: ColorScheme, extras: ExtraColors) = listOf(
        "onBackground/background" to (s.onBackground to s.background),
        "onSurface/surfaceContainerHigh" to (s.onSurface to s.surfaceContainerHigh),
        "onSurface/surfaceContainerHighest" to (s.onSurface to s.surfaceContainerHighest),
        "onSurfaceVariant/surfaceContainerHigh" to (s.onSurfaceVariant to s.surfaceContainerHigh),
        "onSurfaceVariant/surfaceContainerHighest" to (s.onSurfaceVariant to s.surfaceContainerHighest),
        "onSurfaceVariant/background" to (s.onSurfaceVariant to s.background),
        "primary/background" to (s.primary to s.background),
        "primary/surfaceContainerHigh" to (s.primary to s.surfaceContainerHigh),
        "primary/surfaceContainerHighest" to (s.primary to s.surfaceContainerHighest),
        "onPrimary/primary" to (s.onPrimary to s.primary),
        "onPrimaryContainer/primaryContainer" to (s.onPrimaryContainer to s.primaryContainer),
        "error/surfaceContainerHigh" to (s.error to s.surfaceContainerHigh),
        "onError/error" to (s.onError to s.error),
        "onErrorContainer/errorContainer" to (s.onErrorContainer to s.errorContainer),
        "warn/surfaceContainerHighest" to (extras.warn to s.surfaceContainerHighest),
        "warn/surfaceContainerHigh" to (extras.warn to s.surfaceContainerHigh),
        "muted/background" to (extras.muted to s.background),
        "success/surfaceContainerHigh" to (extras.success to s.surfaceContainerHigh),
    )

    private fun assertAa(name: String, scheme: ColorScheme, extras: ExtraColors) {
        textPairs(scheme, extras).forEach { (pair, colors) ->
            val r = ratio(colors.first, colors.second)
            assertTrue(r >= 4.5, "$name $pair contrast ${"%.2f".format(r)} is below WCAG AA 4.5")
        }
    }

    @Test fun darkThemeMeetsWcagAa() = assertAa("Red Panda dark", RedPandaDarkScheme, RedPandaDarkExtras)

    @Test fun lightThemeMeetsWcagAa() = assertAa("Red Panda light", RedPandaLightScheme, RedPandaLightExtras)

    @Test fun chartBarsStandOutFromTheirCards() = themes.forEach { (name, scheme, extras) ->
        val r = ratio(extras.chartMuted, scheme.surfaceContainerHigh)
        assertTrue(r >= 3.0, "$name chartMuted/surfaceContainerHigh contrast ${"%.2f".format(r)} is below 3.0 for graphics")
    }

    @Test fun containersGetTheSurfaceContentColor() = themes.forEach { (name, s, _) ->
        listOf(
            "surfaceContainerLowest" to s.surfaceContainerLowest,
            "surfaceContainerLow" to s.surfaceContainerLow,
            "surfaceContainer" to s.surfaceContainer,
            "surfaceContainerHigh" to s.surfaceContainerHigh,
            "surfaceContainerHighest" to s.surfaceContainerHighest,
        ).forEach { (role, color) ->
            assertNotEquals(s.surfaceVariant, color, "$name $role equals surfaceVariant")
            assertEquals(s.onSurface, s.contentColorFor(color), "$name content color for $role")
        }
    }
}
