package com.focusguard.core.time

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

object DayMath {
    const val MINUTES_PER_DAY = 1440

    fun epochDay(epochMs: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate().toEpochDay()

    fun startOfDay(epochDay: Long, zone: ZoneId): Long =
        LocalDate.ofEpochDay(epochDay).atStartOfDay(zone).toInstant().toEpochMilli()

    fun minuteOfDay(epochMs: Long, zone: ZoneId): Int {
        val t = Instant.ofEpochMilli(epochMs).atZone(zone)
        return t.hour * 60 + t.minute
    }

    fun dayOfWeek(epochMs: Long, zone: ZoneId): Int =
        Instant.ofEpochMilli(epochMs).atZone(zone).dayOfWeek.value

    fun at(epochDay: Long, minuteOfDay: Int, zone: ZoneId): Long = atAll(epochDay, minuteOfDay, zone).first()

    fun atAll(epochDay: Long, minuteOfDay: Int, zone: ZoneId): List<Long> {
        val local = LocalDateTime.of(LocalDate.ofEpochDay(epochDay), LocalTime.of(minuteOfDay / 60, minuteOfDay % 60))
        val offsets = zone.rules.getValidOffsets(local)
        return if (offsets.isEmpty()) {
            listOf(zone.rules.getTransition(local).instant.toEpochMilli())
        } else {
            offsets.map { local.toInstant(it).toEpochMilli() }.sorted()
        }
    }

    fun transitionsBetween(fromMs: Long, toMs: Long, zone: ZoneId): List<Long> {
        val out = ArrayList<Long>()
        var next = zone.rules.nextTransition(Instant.ofEpochMilli(fromMs))
        while (next != null && next.instant.toEpochMilli() < toMs) {
            out += next.instant.toEpochMilli()
            next = zone.rules.nextTransition(next.instant)
        }
        return out
    }

    fun nextOccurrence(afterMs: Long, minuteOfDay: Int, zone: ZoneId): Long {
        val today = epochDay(afterMs, zone)
        val candidate = at(today, minuteOfDay, zone)
        return if (candidate > afterMs) candidate else at(today + 1, minuteOfDay, zone)
    }

    fun splitByDay(fromMs: Long, toMs: Long, zone: ZoneId): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>()
        var cursor = fromMs
        while (cursor < toMs) {
            val day = epochDay(cursor, zone)
            val end = minOf(toMs, startOfDay(day + 1, zone))
            out += day to (end - cursor)
            cursor = end
        }
        return out
    }
}
