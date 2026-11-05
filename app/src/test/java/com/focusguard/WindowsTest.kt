package com.focusguard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WindowsTest {
    private fun m(h: Int, mi: Int = 0) = h * 60 + mi
    private val evening = Window(m(18), m(19))          // every day
    private val night = Window(m(22), m(1))             // crosses midnight
    private val weekdays = Window(m(9), m(10), 0b0011111)

    @Test fun openInsideClosedOutside() {
        assertTrue(Windows.isOpen(m(18), 3, evening)); assertTrue(Windows.isOpen(m(18, 59), 3, evening))
        assertFalse(Windows.isOpen(m(19), 3, evening)); assertFalse(Windows.isOpen(m(17, 59), 3, evening))
    }
    @Test fun crossingMidnight() {
        assertTrue(Windows.isOpen(m(23), 2, night)); assertTrue(Windows.isOpen(m(0, 30), 3, night))
        assertFalse(Windows.isOpen(m(1), 3, night)); assertFalse(Windows.isOpen(m(12), 3, night))
    }
    @Test fun crossingMidnightUsesPreviousDayForTheMorningPart() {
        val fridayNight = Window(m(22), m(1), 0b0010000)       // Friday only
        assertTrue(Windows.isOpen(m(23), 5, fridayNight))      // Fri 23:00
        assertTrue(Windows.isOpen(m(0, 30), 6, fridayNight))   // Sat 00:30 belongs to Friday's window
        assertFalse(Windows.isOpen(m(0, 30), 5, fridayNight))  // Fri 00:30 does not
        assertFalse(Windows.isOpen(m(23), 6, fridayNight))
    }
    @Test fun dayFilter() {
        assertTrue(Windows.isOpen(m(9, 30), 1, weekdays)); assertFalse(Windows.isOpen(m(9, 30), 6, weekdays))
        assertFalse(Windows.isOpen(m(9, 30), 3, Window(m(9), m(10), 0)))
    }
    @Test fun allDayWhenStartEqualsEnd() {
        assertTrue(Windows.isOpen(m(3), 2, Window(0, 0))); assertFalse(Windows.isOpen(m(3), 6, Window(0, 0, 0b0011111)))
    }
    @Test fun untilOpen() {
        assertEquals(0, Windows.minutesUntilOpen(m(18, 30), 2, evening))
        assertEquals(60, Windows.minutesUntilOpen(m(17), 2, evening))
        assertEquals(23 * 60, Windows.minutesUntilOpen(m(19), 2, evening))                 // tomorrow 18:00
        assertEquals(0, Windows.minutesUntilOpen(m(9, 30), 5, weekdays))                          // Fri 09:30 is inside the window
        assertEquals(3 * 1440 + m(9) - m(10, 30), Windows.minutesUntilOpen(m(10, 30), 5, weekdays)) // Fri 10:30 -> Mon 09:00
        assertNull(Windows.minutesUntilOpen(m(9), 1, Window(m(9), m(10), 0)))
    }
    @Test fun untilClose() {
        assertEquals(30, Windows.minutesUntilClose(m(18, 30), 2, evening))
        assertEquals(120, Windows.minutesUntilClose(m(23), 2, night))
        assertEquals(30, Windows.minutesUntilClose(m(0, 30), 3, night))
        assertNull(Windows.minutesUntilClose(m(12), 2, evening)); assertNull(Windows.minutesUntilClose(m(3), 2, Window(0, 0)))
    }
    @Test fun closedSet() {
        val all = mapOf("a" to evening, "b" to night)
        assertEquals(setOf("b"), Windows.closedSet(all, m(18, 30), 2))
        assertEquals(setOf("a"), Windows.closedSet(all, m(23), 2))
    }
    @Test fun looseningRules() {
        assertTrue(Windows.isLoosening(evening, Window(m(18), m(20)))); assertTrue(Windows.isLoosening(evening, null))
        assertTrue(Windows.isLoosening(evening, evening.copy(days = Windows.ALL_DAYS).copy(startMin = m(17))))
        assertFalse(Windows.isLoosening(evening, Window(m(18), m(18, 30)))); assertFalse(Windows.isLoosening(null, evening))
        assertFalse(Windows.isLoosening(evening, evening))
        assertFalse(Windows.isLoosening(evening, evening.copy(days = 0b0011111)))
    }
    @Test fun labels() {
        assertEquals("18:00 to 19:00", Windows.label(evening)); assertEquals("All day", Windows.label(Window(0, 0)))
        assertEquals("Every day", Windows.daysLabel(Windows.ALL_DAYS)); assertEquals("Weekdays", Windows.daysLabel(0b0011111))
        assertEquals("Mon, Wed", Windows.daysLabel(0b0000101)); assertEquals(0b0000101, Windows.toggleDay(0b0000001, 2))
    }
    @Test fun policyWindowClosed() {
        val s = GuardState(emptySet(), false, emptySet(), false, closedWindow = setOf("insta"))
        assertEquals(Verdict.WINDOW_CLOSED, Policy.decide("insta", s, setOf("launcher")))
        assertEquals(Verdict.ALLOW, Policy.decide("launcher", s.copy(closedWindow = setOf("launcher")), setOf("launcher")))
        assertEquals(Verdict.LIMIT_REACHED, Policy.decide("insta", s.copy(overLimit = setOf("insta")), setOf("launcher")))
    }
}
