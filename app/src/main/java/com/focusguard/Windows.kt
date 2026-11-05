package com.focusguard

/**
 * An allowed time window for one app, in minutes since midnight. If [endMin] is earlier than [startMin]
 * the window runs past midnight (22:00 to 01:00). If both are equal the app is open all day on those days.
 * [days] is a bit mask: bit 0 = Monday ... bit 6 = Sunday.
 */
data class Window(val startMin: Int, val endMin: Int, val days: Int = Windows.ALL_DAYS)

object Windows {
    const val ALL_DAYS = 0x7F
    private val NAMES = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

    /** [dow] follows java.time: 1 = Monday ... 7 = Sunday. */
    private fun has(days: Int, dow: Int) = days and (1 shl (dow - 1)) != 0
    private fun prev(dow: Int) = if (dow == 1) 7 else dow - 1

    fun isOpen(minute: Int, dow: Int, w: Window): Boolean {
        if (w.days == 0) return false
        if (w.startMin == w.endMin) return has(w.days, dow)
        return if (w.startMin < w.endMin) {
            has(w.days, dow) && minute >= w.startMin && minute < w.endMin
        } else {
            (has(w.days, dow) && minute >= w.startMin) || (has(w.days, prev(dow)) && minute < w.endMin)
        }
    }

    /** Minutes until the window next opens: 0 if open now, null if it never opens. */
    fun minutesUntilOpen(minute: Int, dow: Int, w: Window): Int? {
        if (w.days == 0) return null
        if (isOpen(minute, dow, w)) return 0
        for (offset in 0..7) {
            val d = (dow - 1 + offset) % 7 + 1
            if (has(w.days, d)) {
                val delta = offset * 1440 + w.startMin - minute
                if (delta > 0) return delta
            }
        }
        return null
    }

    /** Minutes until an open window closes, or null if it is closed now or never closes. */
    fun minutesUntilClose(minute: Int, dow: Int, w: Window): Int? {
        if (!isOpen(minute, dow, w) || w.startMin == w.endMin) return null
        return when {
            w.startMin < w.endMin -> w.endMin - minute
            minute >= w.startMin -> 1440 - minute + w.endMin
            else -> w.endMin - minute
        }
    }

    fun closedSet(windows: Map<String, Window>, minute: Int, dow: Int): Set<String> =
        windows.filter { !isOpen(minute, dow, it.value) }.keys

    private fun weeklyMinutes(w: Window): Int {
        val dur = if (w.startMin == w.endMin) 1440 else (w.endMin - w.startMin + 1440) % 1440
        return dur * Integer.bitCount(w.days)
    }

    /** Widening or removing a window loosens protection and needs friction; narrowing does not. */
    fun isLoosening(old: Window?, new: Window?): Boolean =
        old != null && (new == null || weeklyMinutes(new) > weeklyMinutes(old))

    fun fmt(min: Int) = "%02d:%02d".format(min / 60 % 24, min % 60)

    fun label(w: Window) = if (w.startMin == w.endMin) "All day" else "${fmt(w.startMin)} to ${fmt(w.endMin)}"

    fun daysLabel(mask: Int): String = when {
        mask == ALL_DAYS -> "Every day"
        mask == 0 -> "No days"
        mask == 0b0011111 -> "Weekdays"
        mask == 0b1100000 -> "Weekends"
        else -> NAMES.filterIndexed { i, _ -> mask and (1 shl i) != 0 }.joinToString(", ")
    }

    fun toggleDay(mask: Int, index: Int) = mask xor (1 shl index)
}
