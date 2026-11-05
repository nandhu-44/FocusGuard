package com.focusguard

import kotlin.math.pow

/** A colour theme as plain ARGB ints so it can be unit-tested without Android. */
data class AppTheme(
    val id: String,
    val name: String,
    val dark: Boolean,
    val background: Int,
    val surface: Int,
    val surfaceVariant: Int,
    val primary: Int,
    val onPrimary: Int,
    val secondary: Int,
    val text: Int,
    val muted: Int,
    val outline: Int,
    val warn: Int,
    val error: Int,
    val heatLow: Int,
)

object Themes {
    private fun c(hex: Long) = (0xFF000000L or hex).toInt()

    val ALL: List<AppTheme> = listOf(
        AppTheme("terminal", "Terminal", true, c(0x000000), c(0x0B120C), c(0x142016), c(0x00E676), c(0x000000),
            c(0x69F0AE), c(0xE8F5E9), c(0x8FAF94), c(0x1F3A24), c(0xFFB300), c(0xFF5252), c(0x0D2B14)),
        AppTheme("midnight", "Midnight", true, c(0x0A0E1F), c(0x111733), c(0x1A2147), c(0x7C9CFF), c(0x0A0E1F),
            c(0xB3C5FF), c(0xE6EAFF), c(0x9AA5D1), c(0x2B3566), c(0xFFC857), c(0xFF6B6B), c(0x34498F)),
        AppTheme("ember", "Ember", true, c(0x0A0605), c(0x150E0B), c(0x211510), c(0xFF8A3D), c(0x1A0A00),
            c(0xFFB27A), c(0xFFEDE0), c(0xC4A08A), c(0x3D2519), c(0xFFD54F), c(0xFF5252), c(0x3A1F10)),
        AppTheme("ocean", "Ocean", true, c(0x03090C), c(0x0A1A20), c(0x10262E), c(0x26C6DA), c(0x00252B),
            c(0x80DEEA), c(0xE0F7FA), c(0x8DB8C0), c(0x17404A), c(0xFFB74D), c(0xFF6E6E), c(0x0B3640)),
        AppTheme("orchid", "Orchid", true, c(0x0B060F), c(0x150C1C), c(0x21132B), c(0xC77DFF), c(0x1A0626),
            c(0xE0AAFF), c(0xF5E9FF), c(0xB79ACB), c(0x3A2150), c(0xFFC857), c(0xFF6B81), c(0x33174A)),
        AppTheme("rose", "Rose", true, c(0x121014), c(0x1B181D), c(0x262229), c(0xFF7EB3), c(0x2B0A18),
            c(0xFFB3D1), c(0xFCE8F0), c(0xC2A2B0), c(0x3A3040), c(0xFFCA6B), c(0xFF6B6B), c(0x4A2538)),
        AppTheme("mono", "Mono", true, c(0x000000), c(0x0F0F0F), c(0x1A1A1A), c(0xFFFFFF), c(0x000000),
            c(0xD0D0D0), c(0xF2F2F2), c(0x9A9A9A), c(0x333333), c(0xFFC107), c(0xFF5252), c(0x2A2A2A)),
        AppTheme("paper", "Paper", false, c(0xFAF6EE), c(0xFFFFFF), c(0xEFE7D6), c(0x5D4037), c(0xFFFFFF),
            c(0x8D6E63), c(0x1F1B16), c(0x5E554A), c(0xD8CDB8), c(0xB26A00), c(0xB3261E), c(0xE4D8BE)),
        AppTheme("sage", "Sage", false, c(0xF3F8F3), c(0xFFFFFF), c(0xE3EEE3), c(0x1B7F3B), c(0xFFFFFF),
            c(0x4CAF6A), c(0x14201A), c(0x4A5E52), c(0xC5D8C8), c(0xA55F00), c(0xB3261E), c(0xCFE6D3)),
    )

    fun byId(id: String): AppTheme = ALL.firstOrNull { it.id == id } ?: ALL[0]

    /** Heat-map colour for intensity 0..4: level 0 is the card colour, then a ramp from heatLow to primary. */
    fun heat(t: AppTheme, level: Int): Int {
        if (level <= 0) return t.surfaceVariant
        val f = (level.coerceAtMost(4) - 1) / 3.0
        fun ch(shift: Int): Int {
            val a = (t.heatLow shr shift) and 0xFF; val b = (t.primary shr shift) and 0xFF
            return (a + (b - a) * f).toInt()
        }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}

object Contrast {
    private fun lin(c: Int): Double {
        val s = c / 255.0
        return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }
    private fun lum(argb: Int): Double =
        0.2126 * lin((argb shr 16) and 0xFF) + 0.7152 * lin((argb shr 8) and 0xFF) + 0.0722 * lin(argb and 0xFF)

    /** WCAG contrast ratio, 1..21. */
    fun ratio(a: Int, b: Int): Double {
        val la = lum(a); val lb = lum(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }
}
