package com.focusguard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TasksTest {
    private val gym = Template(1, "Gym")
    private val read = Template(2, "Read 20 pages")

    @Test fun routineAppearsOncePerDay() {
        val a = Tasks.rollover(listOf(gym, read), emptyList(), 10)
        assertEquals(listOf("Gym", "Read 20 pages"), a.map { it.title })
        assertEquals(a, Tasks.rollover(listOf(gym, read), a, 10))          // idempotent
    }
    @Test fun disabledRoutineIgnoredAndRemoved() {
        val a = Tasks.rollover(listOf(gym), emptyList(), 10)
        assertEquals(0, Tasks.rollover(listOf(gym.copy(enabled = false)), a, 10).size)
        assertEquals(0, Tasks.rollover(emptyList(), a, 10).size)
    }
    @Test fun doneRoutineCopyKeptAndNotDuplicated() {
        val a = Tasks.toggle(Tasks.rollover(listOf(gym), emptyList(), 10), 1, 1234)
        val b = Tasks.rollover(listOf(gym), a, 10)
        assertEquals(1, b.size); assertTrue(b[0].done)
    }
    @Test fun newDayGetsFreshRoutineAndDropsOldUndoneCopy() {
        val a = Tasks.rollover(listOf(gym), emptyList(), 10)
        val b = Tasks.rollover(listOf(gym), a, 11)
        assertEquals(1, b.size); assertEquals(11L, b[0].day); assertEquals(0, b[0].carried)
    }
    @Test fun doneRoutineStaysAsHistory() {
        val a = Tasks.toggle(Tasks.rollover(listOf(gym), emptyList(), 10), 1, 5)
        val b = Tasks.rollover(listOf(gym), a, 11)
        assertEquals(2, b.size); assertEquals(setOf(10L, 11L), b.map { it.day }.toSet())
    }
    @Test fun unfinishedOneOffsCarryOver() {
        var t = Tasks.add(emptyList(), "  Call dentist ", 10)
        t = Tasks.setPriority(t, 1, true)
        val b = Tasks.rollover(emptyList(), t, 13)
        assertEquals(1, b.size); assertEquals(13L, b[0].day); assertEquals(3, b[0].carried)
        assertEquals("Call dentist", b[0].title); assertEquals(false, b[0].priority)
        assertEquals(b, Tasks.rollover(emptyList(), b, 13))
    }
    @Test fun finishedOneOffsDoNotCarry() {
        val t = Tasks.toggle(Tasks.add(emptyList(), "x", 10), 1, 9)
        val b = Tasks.rollover(emptyList(), t, 12)
        assertEquals(1, b.size); assertEquals(10L, b[0].day)
    }
    @Test fun oldHistoryPruned() {
        val t = Tasks.toggle(Tasks.add(emptyList(), "old", 1), 1, 9)
        assertEquals(0, Tasks.rollover(emptyList(), t, 1L + Tasks.KEEP_DAYS + 1).size)
    }
    @Test fun blankTitleRejected() { assertEquals(0, Tasks.add(emptyList(), "   ", 1).size); assertEquals(0, Tasks.addTemplate(emptyList(), "").size) }
    @Test fun toggleTwiceRestores() {
        val t = Tasks.add(emptyList(), "a", 1)
        assertEquals(t, Tasks.toggle(Tasks.toggle(t, 1, 5), 1, 6))
    }
    @Test fun maxThreePriorities() {
        var t = emptyList<Task>()
        repeat(4) { t = Tasks.add(t, "t$it", 5) }
        (1L..4L).forEach { t = Tasks.setPriority(t, it, true) }
        assertEquals(3, t.count { it.priority }); assertEquals(false, t[3].priority)
        t = Tasks.setPriority(t, 1, false); t = Tasks.setPriority(t, 4, true)
        assertEquals(true, t[3].priority)
    }
    @Test fun statsAndOrdering() {
        var t = emptyList<Task>()
        listOf("a", "b", "c").forEach { t = Tasks.add(t, it, 5) }
        t = Tasks.setPriority(Tasks.toggle(t, 1, 9), 3, true)
        assertEquals(1 to 3, Tasks.stats(t, 5)); assertEquals(0 to 0, Tasks.stats(t, 6))
        assertEquals(listOf("c", "b", "a"), Tasks.ordered(t, 5).map { it.title })  // starred, open, done
    }
    @Test fun idsNeverReused() {
        var t = Tasks.add(emptyList(), "a", 1); t = Tasks.add(t, "b", 1)
        t = Tasks.remove(t, 1); t = Tasks.add(t, "c", 1)
        assertEquals(listOf(2L, 3L), t.map { it.id })
    }
}

class TasksCountTest {
    @Test fun doneBetweenCountsOnlyFinishedInRange() {
        var t = emptyList<Task>()
        listOf(1L, 2L, 3L, 9L).forEach { t = Tasks.add(t, "d$it", it) }
        t = Tasks.toggle(Tasks.toggle(Tasks.toggle(t, 1, 5), 2, 5), 4, 5)
        assertEquals(2, Tasks.doneBetween(t, 1, 3)); assertEquals(3, Tasks.doneBetween(t, 1, 9)); assertEquals(0, Tasks.doneBetween(t, 4, 8))
    }
}

class AddDailyTest {
    @Test fun dailyAddCreatesRoutineAndTodaysCopy() {
        val (tasks, tpls) = Tasks.addDaily(emptyList(), emptyList(), "  Meditate ", 20)
        assertEquals(1, tpls.size); assertEquals(20L, tpls[0].since); assertEquals("Meditate", tpls[0].title)
        assertEquals(1, tasks.size); assertEquals(tpls[0].id, tasks[0].templateId); assertEquals(20L, tasks[0].day)
    }
    @Test fun dailyAddIgnoresBlankAndKeepsExistingTasks() {
        val base = Tasks.add(emptyList(), "keep", 20)
        val (tasks, tpls) = Tasks.addDaily(base, emptyList(), "  ", 20)
        assertEquals(base, tasks); assertEquals(0, tpls.size)
        val (t2, _) = Tasks.addDaily(base, emptyList(), "Gym", 20)
        assertEquals(listOf("keep", "Gym"), t2.map { it.title })
    }
}
