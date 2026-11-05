package com.focusguard

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** One day of everything we track. screenMin is -1 when unknown. rating is 0 when no check-in. */
data class DayStat(
    val day: Long,
    val screenMin: Int = -1,
    val focusMin: Int = 0,
    val blocks: Int = 0,
    val rating: Int = 0,
) {
    val hasData get() = screenMin >= 0 || focusMin > 0 || rating > 0 || blocks > 0
}

/** A finished focus session. */
data class SessionRec(
    val day: Long,
    val plannedMin: Int,
    val actualMin: Int,
    val completed: Boolean,
    val strict: Boolean,
)

data class Week(
    val screenAvg: Int,      // average over days that have screen data, -1 if none
    val focusTotal: Int,
    val ratingAvg: Double,   // over days with a check-in, 0 if none
    val blocks: Int,
)

/** Percent change; "good" says whether the direction is an improvement. */
data class Trend(val pct: Int, val good: Boolean)

object Progress {
    const val SCREEN_WEIGHT = 50
    const val FOCUS_WEIGHT = 30
    const val RATING_WEIGHT = 20

    /**
     * Daily score 0..100: staying under the screen-time goal (50), hitting the focus-minutes
     * goal (30) and how the day felt, 1..5 (20). Days with no data at all score 0.
     */
    fun score(d: DayStat, screenGoal: Int, focusGoal: Int): Int {
        if (!d.hasData) return 0
        val screen = when {
            d.screenMin < 0 -> 0.0
            d.screenMin <= screenGoal -> 1.0
            else -> max(0.0, 1.0 - (d.screenMin - screenGoal).toDouble() / max(1, screenGoal))
        }
        val focus = min(1.0, d.focusMin.toDouble() / max(1, focusGoal))
        val rating = d.rating / 5.0
        return (SCREEN_WEIGHT * screen + FOCUS_WEIGHT * focus + RATING_WEIGHT * rating).roundToInt()
    }

    /** Heat-map intensity 0..4. */
    fun level(score: Int): Int = when {
        score <= 0 -> 0
        score < 25 -> 1
        score < 50 -> 2
        score < 75 -> 3
        else -> 4
    }

    /** The last [n] days ending at [today], oldest first. Missing days become empty DayStats. */
    fun window(days: Map<Long, DayStat>, today: Long, n: Int): List<DayStat> =
        (today - n + 1..today).map { days[it] ?: DayStat(it) }

    fun week(list: List<DayStat>): Week {
        val screens = list.filter { it.screenMin >= 0 }
        val rated = list.filter { it.rating > 0 }
        return Week(
            screenAvg = if (screens.isEmpty()) -1 else screens.sumOf { it.screenMin } / screens.size,
            focusTotal = list.sumOf { it.focusMin },
            ratingAvg = if (rated.isEmpty()) 0.0 else rated.map { it.rating }.average(),
            blocks = list.sumOf { it.blocks },
        )
    }

    /** Last 7 days vs the 7 before. */
    fun thisAndLastWeek(days: Map<Long, DayStat>, today: Long): Pair<Week, Week> {
        val two = window(days, today, 14)
        return week(two.takeLast(7)) to week(two.take(7))
    }

    /** Percent change from [prev] to [cur]; null when there's nothing to compare. */
    fun trend(cur: Double, prev: Double, lowerIsBetter: Boolean): Trend? {
        if (prev <= 0.0) return null
        val pct = ((cur - prev) / prev * 100).roundToInt()
        return Trend(pct, good = if (lowerIsBetter) pct <= 0 else pct >= 0)
    }

    /** Builds the per-day map from the raw stores. */
    fun merge(
        screen: Map<Long, Int>,
        sessions: List<SessionRec>,
        blocks: Map<Long, Int>,
        checkins: List<Checkin>,
    ): Map<Long, DayStat> {
        val all = screen.keys + sessions.map { it.day } + blocks.keys + checkins.map { it.day }
        return all.associateWith { d ->
            val ci = checkins.find { it.day == d }
            DayStat(
                day = d,
                screenMin = screen[d] ?: ci?.screenMinutes?.takeIf { it >= 0 } ?: -1,
                focusMin = sessions.filter { it.day == d }.sumOf { it.actualMin },
                blocks = blocks[d] ?: 0,
                rating = ci?.rating ?: 0,
            )
        }
    }
}
