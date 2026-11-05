package com.focusguard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProgressTest {
    @Test fun emptyDayScoresZero() = assertEquals(0, Progress.score(DayStat(1), 180, 60))

    @Test fun perfectDayScores100() =
        assertEquals(100, Progress.score(DayStat(1, screenMin = 120, focusMin = 90, rating = 5), 180, 60))

    @Test fun goalExactlyMetCountsFully() =
        assertEquals(80, Progress.score(DayStat(1, screenMin = 180, focusMin = 60, rating = 0), 180, 60))

    @Test fun overGoalScreenTimeLosesPoints() {
        // 270 min vs goal 180 -> half credit on the 50-point screen part
        assertEquals(25, Progress.score(DayStat(1, screenMin = 270, focusMin = 0, rating = 0), 180, 60))
        assertEquals(0, Progress.score(DayStat(1, screenMin = 999, focusMin = 0, rating = 0, blocks = 3), 180, 60))
    }

    @Test fun levels() {
        assertEquals(listOf(0, 1, 2, 3, 4), listOf(0, 10, 30, 60, 90).map(Progress::level))
    }

    @Test fun windowFillsMissingDays() {
        val w = Progress.window(mapOf(9L to DayStat(9, focusMin = 30)), today = 10, n = 3)
        assertEquals(listOf(8L, 9L, 10L), w.map { it.day })
        assertEquals(30, w[1].focusMin); assertEquals(false, w[0].hasData)
    }

    @Test fun weekSummaryIgnoresUnknownScreenDays() {
        val days = (1L..7L).associateWith { DayStat(it, screenMin = if (it <= 2) 100 else -1, focusMin = 10, rating = if (it == 1L) 4 else 0, blocks = 1) }
        val (cur, prev) = Progress.thisAndLastWeek(days, today = 7)
        assertEquals(100, cur.screenAvg); assertEquals(70, cur.focusTotal)
        assertEquals(4.0, cur.ratingAvg); assertEquals(7, cur.blocks)
        assertEquals(-1, prev.screenAvg); assertEquals(0, prev.focusTotal)
    }

    @Test fun trendDirection() {
        assertNull(Progress.trend(100.0, 0.0, true))
        val down = assertNotNull(Progress.trend(80.0, 100.0, lowerIsBetter = true))
        assertEquals(-20, down.pct); assertTrue(down.good)
        val up = assertNotNull(Progress.trend(150.0, 100.0, lowerIsBetter = true))
        assertEquals(50, up.pct); assertTrue(!up.good)
        assertTrue(assertNotNull(Progress.trend(150.0, 100.0, lowerIsBetter = false)).good)
    }

    @Test fun mergeCombinesSources() {
        val m = Progress.merge(
            screen = mapOf(5L to 200),
            sessions = listOf(SessionRec(5, 45, 45, true, false), SessionRec(5, 30, 10, false, false)),
            blocks = mapOf(5L to 4, 6L to 1),
            checkins = listOf(Checkin(6, 3, true, "", 90)),
        )
        assertEquals(DayStat(5, 200, 55, 4, 0), m[5L])
        assertEquals(DayStat(6, 90, 0, 1, 3), m[6L])   // falls back to the check-in's screen time
    }
}
