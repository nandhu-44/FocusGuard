package com.focusguard.app.ui.format

import com.focusguard.core.model.TimeRange
import com.focusguard.core.model.WeeklySchedule
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

object TimeText {
    private val dayLetters = listOf("M", "T", "W", "T", "F", "S", "S")

    fun clock(minuteOfDay: Int, is24h: Boolean): String {
        val h = minuteOfDay / 60 % 24
        val m = minuteOfDay % 60
        if (is24h) return "%02d:%02d".format(h, m)
        val h12 = if (h % 12 == 0) 12 else h % 12
        return "%d:%02d %s".format(h12, m, if (h < 12) "AM" else "PM")
    }

    fun until(untilMs: Long, nowMs: Long, zone: ZoneId, is24h: Boolean, locale: Locale = Locale.getDefault()): String {
        val target = Instant.ofEpochMilli(untilMs).atZone(zone)
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        if (target.toLocalDate() == today.plusDays(1) && target.toLocalTime() == LocalTime.MIDNIGHT) return "midnight"
        val time = DateTimeFormatter.ofPattern(if (is24h) "HH:mm" else "h:mm a", locale).format(target)
        return when {
            target.toLocalDate() == today -> time
            target.toLocalDate() == today.plusDays(1) -> "tomorrow $time"
            target.toLocalDate().isAfter(today.plusDays(WEEK_DAYS)) -> "${DateTimeFormatter.ofPattern("EEE d MMM", locale).format(target)} $time"
            else -> "${target.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)} $time"
        }
    }

    private const val WEEK_DAYS = 6L

    fun stamp(atMs: Long, nowMs: Long, zone: ZoneId, is24h: Boolean, locale: Locale = Locale.getDefault()): String {
        val at = Instant.ofEpochMilli(atMs).atZone(zone)
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val time = DateTimeFormatter.ofPattern(if (is24h) "HH:mm" else "h:mm a", locale).format(at)
        return when (at.toLocalDate()) {
            today -> time
            today.minusDays(1) -> "yesterday $time"
            else -> "${DateTimeFormatter.ofPattern("EEE d MMM", locale).format(at)} $time"
        }
    }

    fun days(mask: Int): String = when (mask and WeeklySchedule.ALL_DAYS) {
        WeeklySchedule.ALL_DAYS -> "Every day"
        WeeklySchedule.WEEKDAYS -> "Weekdays"
        WeeklySchedule.WEEKENDS -> "Weekends"
        0 -> "No days"
        else -> listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").filterIndexed { i, _ -> mask and (1 shl i) != 0 }.joinToString(", ")
    }

    fun dayLetter(index: Int): String = dayLetters[index]

    fun duration(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0 -> "$m min"
            m == 0 -> "$h h"
            else -> "$h h $m min"
        }
    }

    fun durationMs(ms: Long): String = duration((ms / 60_000L).toInt())

    fun countdown(ms: Long): String {
        val total = (ms.coerceAtLeast(0) + 999) / 1000
        val h = total / 3600
        val m = total % 3600 / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }

    fun range(range: TimeRange, is24h: Boolean): String =
        if (range.isAllDay) "All day" else "${clock(range.startMinute, is24h)} – ${clock(range.endMinute, is24h)}"

    fun schedule(schedule: WeeklySchedule, is24h: Boolean): String =
        "${days(schedule.days)}, ${schedule.ranges.joinToString(", ") { range(it, is24h) }}"
}
