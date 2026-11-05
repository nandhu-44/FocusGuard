package com.focusguard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ThemeTest {
    private fun ratio(a: Int, b: Int) = Contrast.ratio(a, b)

    @Test fun everyThemeHasReadableText() {
        for (t in Themes.ALL) for (bg in listOf(t.background, t.surface, t.surfaceVariant)) {
            assertTrue(ratio(t.text, bg) >= 4.5, "${t.id}: text %.2f on %08x".format(ratio(t.text, bg), bg))
            assertTrue(ratio(t.muted, bg) >= 4.5, "${t.id}: muted %.2f on %08x".format(ratio(t.muted, bg), bg))
        }
    }
    @Test fun everyThemeHasReadableButtons() {
        for (t in Themes.ALL) assertTrue(ratio(t.onPrimary, t.primary) >= 4.5, "${t.id}: onPrimary %.2f".format(ratio(t.onPrimary, t.primary)))
    }
    @Test fun accentsAreVisibleOnEveryCard() {
        for (t in Themes.ALL) for (bg in listOf(t.background, t.surface, t.surfaceVariant)) {
            assertTrue(ratio(t.primary, bg) >= 3.0, "${t.id}: primary %.2f on %08x".format(ratio(t.primary, bg), bg))
            assertTrue(ratio(t.warn, bg) >= 3.0, "${t.id}: warn %.2f on %08x".format(ratio(t.warn, bg), bg))
            assertTrue(ratio(t.error, bg) >= 3.0, "${t.id}: error %.2f on %08x".format(ratio(t.error, bg), bg))
        }
    }
    @Test fun heatRampIsDistinctAndVisible() {
        for (t in Themes.ALL) {
            val ramp = (0..4).map { Themes.heat(t, it) }
            assertEquals(5, ramp.toSet().size, "${t.id} ramp has duplicates")
            assertTrue(ratio(ramp[1], t.surfaceVariant) >= 1.1, "${t.id}: weakest heat step vanishes into the card")
        }
    }
    @Test fun idsAreUniqueAndLookupFallsBack() {
        assertEquals(Themes.ALL.size, Themes.ALL.map { it.id }.toSet().size)
        assertEquals("terminal", Themes.byId("nope").id); assertEquals("paper", Themes.byId("paper").id)
        assertTrue(Themes.ALL.size >= 9); assertTrue(Themes.ALL.any { !it.dark } && Themes.ALL.any { it.dark })
    }
}
