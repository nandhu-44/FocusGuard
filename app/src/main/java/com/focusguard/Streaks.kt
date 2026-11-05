package com.focusguard

data class Checkin(
    val day: Long,            // epoch day
    val rating: Int,          // 1..5 how focused the day felt
    val goalDone: Boolean,
    val note: String,
    val screenMinutes: Int,   // -1 when unknown
)

object Streaks {
    /** Consecutive check-in days ending today (or yesterday, if today isn't logged yet). */
    fun streak(days: Set<Long>, today: Long): Int {
        var d = if (today in days) today else today - 1
        var n = 0
        while (d in days) { n++; d-- }
        return n
    }

    fun averageRating(list: List<Checkin>): Double =
        if (list.isEmpty()) 0.0 else list.map { it.rating }.average()
}

/** Friction for risky changes (removing a blocked app, unlocking Settings). */
sealed class Gate {
    object NeedPin : Gate()
    object StartWait : Gate()
    data class Waiting(val remainingMs: Long) : Gate()
    object Open : Gate()

    companion object {
        fun check(hasPin: Boolean, requestedAt: Long?, now: Long, waitMs: Long): Gate = when {
            hasPin -> NeedPin
            requestedAt == null -> StartWait
            now - requestedAt >= waitMs -> Open
            else -> Waiting(waitMs - (now - requestedAt))
        }
    }
}
