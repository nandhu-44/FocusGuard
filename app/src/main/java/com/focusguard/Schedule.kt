package com.focusguard

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

object Schedule {
    /** Next wall-clock occurrence of hour:minute strictly after [nowMs] (DST-safe). */
    fun nextTrigger(nowMs: Long, hour: Int, minute: Int, zone: ZoneId): Long {
        val now = Instant.ofEpochMilli(nowMs).atZone(zone)
        var t = ZonedDateTime.of(now.toLocalDate(), LocalTime.of(hour, minute), zone)
        if (!t.toInstant().isAfter(now.toInstant())) {
            t = ZonedDateTime.of(now.toLocalDate().plusDays(1), LocalTime.of(hour, minute), zone)
        }
        return t.toInstant().toEpochMilli()
    }

    fun epochDay(nowMs: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().toEpochDay()

    /** Check-in is overdue once today's time has passed and nothing was logged today. */
    fun isOverdue(nowMs: Long, hour: Int, minute: Int, zone: ZoneId, lastCheckinDay: Long?): Boolean {
        val now = Instant.ofEpochMilli(nowMs).atZone(zone)
        val due = ZonedDateTime.of(now.toLocalDate(), LocalTime.of(hour, minute), zone)
        return !now.isBefore(due) && lastCheckinDay != now.toLocalDate().toEpochDay()
    }
}
