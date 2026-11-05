package com.focusguard

import kotlin.math.pow

/** Green-and-black palette as ARGB ints, kept free of Compose so it can be unit-tested. */
object Palette {
    const val BACKGROUND = 0xFF000000.toInt()
    const val SURFACE = 0xFF0B120C.toInt()
    const val SURFACE_VARIANT = 0xFF142016.toInt()
    const val PRIMARY = 0xFF00E676.toInt()
    const val ON_PRIMARY = 0xFF000000.toInt()
    const val SECONDARY = 0xFF69F0AE.toInt()
    const val TEXT = 0xFFE8F5E9.toInt()
    const val MUTED = 0xFF8FAF94.toInt()
    const val OUTLINE = 0xFF1F3A24.toInt()
    const val ERROR = 0xFFFF5252.toInt()
    const val WARN = 0xFFFFB300.toInt()
    const val HEAT_LOW = 0xFF0D2B14.toInt()
    const val HEAT_HIGH = PRIMARY

    /** 0..4 intensity to colour, interpolated from HEAT_LOW to HEAT_HIGH. Level 0 is the surface. */
    fun heat(level: Int): Int {
        if (level <= 0) return SURFACE_VARIANT
        val t = (level.coerceAtMost(4) - 1) / 3.0
        fun ch(shift: Int): Int {
            val a = (HEAT_LOW shr shift) and 0xFF; val b = (HEAT_HIGH shr shift) and 0xFF
            return (a + (b - a) * t).toInt()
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
