package com.focusguard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CalendarGridTest {
    private val gym = Template(1, "Gym", since = 8)

    @Test fun routineRowHasDoneMissedPendingNone() {
        // days 6..12, today = 12. Gym exists since day 8. Done on 9, 12 left pending, 10 and 11 missed.
        var tasks = Tasks.rollover(listOf(gym), emptyList(), 9)
        tasks = Tasks.toggle(tasks, tasks.single().id, 1)
        tasks = Tasks.rollover(listOf(gym), tasks, 12)
        val row = CalendarGrid.build(tasks, listOf(gym), endDay = 12, days = 7, today = 12).single()
        assertEquals(listOf(Cell.NONE, Cell.NONE, Cell.MISSED, Cell.DONE, Cell.MISSED, Cell.MISSED, Cell.PENDING), row.cells)
        assertTrue(row.daily); assertEquals(tasks.single { it.day == 12L }.id, row.todayTaskId)
    }
    @Test fun futureColumnsAreBlankWhenPagedForward() {
        val row = CalendarGrid.build(emptyList(), listOf(Template(1, "Read", since = 0)), endDay = 14, days = 7, today = 12).single()
        assertEquals(listOf(Cell.MISSED, Cell.MISSED, Cell.MISSED, Cell.MISSED, Cell.PENDING, Cell.NONE, Cell.NONE), row.cells)
    }
    @Test fun oneOffsOnlyShowOnTheirDay() {
        var t = Tasks.add(emptyList(), "Call dentist", 10)
        t = Tasks.add(t, "Pay rent", 12)
        t = Tasks.toggle(t, 1, 5)
        val rows = CalendarGrid.build(t, emptyList(), 12, 7, 12)
        assertEquals(listOf("Call dentist", "Pay rent"), rows.map { it.title })
        assertEquals(Cell.DONE, rows[0].cells[4]); assertEquals(Cell.NONE, rows[0].cells[6])
        assertEquals(Cell.PENDING, rows[1].cells[6]); assertEquals(t[1].id, rows[1].todayTaskId)
    }
    @Test fun dailyRowsComeFirstAndPriorityLeadsOneOffs() {
        var t = Tasks.add(emptyList(), "a", 12); t = Tasks.add(t, "b", 12); t = Tasks.setPriority(t, 2, true)
        val rows = CalendarGrid.build(t, listOf(Template(9, "Daily one", since = 12)), 12, 7, 12)
        assertEquals(listOf("Daily one", "b", "a"), rows.map { it.title })
        assertTrue(rows[1].priority)
    }
    @Test fun disabledOrRemovedRoutineIsNotARowButDoneHistoryIsKept() {
        var t = Tasks.rollover(listOf(gym.copy(since = 0)), emptyList(), 12)
        t = Tasks.toggle(t, t.single().id, 1)
        assertEquals(emptyList(), CalendarGrid.build(emptyList(), listOf(gym.copy(enabled = false)), 12, 7, 12).map { it.title })
        val rows = CalendarGrid.build(t, emptyList(), 12, 7, 12)       // routine deleted, finished copy remains
        assertEquals(listOf("Gym"), rows.map { it.title }); assertEquals(Cell.DONE, rows[0].cells[6])
    }
    @Test fun sameTitleOnDifferentDaysSharesARow() {
        var t = Tasks.add(emptyList(), "Laundry", 10); t = Tasks.add(t, "laundry", 12)
        assertEquals(1, CalendarGrid.build(t, emptyList(), 12, 7, 12).size)
    }
    @Test fun paging() { assertEquals(100, CalendarGrid.endDay(100, 0)); assertEquals(86, CalendarGrid.endDay(100, 2)); assertEquals(100, CalendarGrid.endDay(100, -3)) }
}
