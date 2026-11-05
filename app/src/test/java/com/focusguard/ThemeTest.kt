package com.focusguard

import kotlin.test.Test
import kotlin.test.assertTrue

class ThemeTest {
    private fun ok(fg: Int, bg: Int, min: Double = 4.5) {
        val r = Contrast.ratio(fg, bg)
        assertTrue(r >= min, "contrast %.2f < %.1f for %08x on %08x".format(r, min, fg, bg))
    }
    @Test fun textReadable() { ok(Palette.TEXT, Palette.BACKGROUND); ok(Palette.TEXT, Palette.SURFACE); ok(Palette.TEXT, Palette.SURFACE_VARIANT) }
    @Test fun mutedReadable() { ok(Palette.MUTED, Palette.BACKGROUND); ok(Palette.MUTED, Palette.SURFACE); ok(Palette.MUTED, Palette.SURFACE_VARIANT) }
    @Test fun buttonLabelReadable() = ok(Palette.ON_PRIMARY, Palette.PRIMARY)
    @Test fun accentVisibleOnBlack() { ok(Palette.PRIMARY, Palette.BACKGROUND, 3.0); ok(Palette.WARN, Palette.BACKGROUND, 3.0); ok(Palette.ERROR, Palette.BACKGROUND, 3.0) }
    @Test fun heatRampDistinct() {
        val c = (0..4).map(Palette::heat)
        assertTrue(c.toSet().size == 5)
        ok(Palette.heat(1), Palette.BACKGROUND, 1.0)
    }
}
