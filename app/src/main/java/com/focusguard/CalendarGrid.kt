package com.focusguard

enum class Cell { DONE, MISSED, PENDING, NONE }

/** One row of the calendar: a task title and one [Cell] per day, oldest first. */
data class CalRow(
    val title: String,
    val priority: Boolean,
    val daily: Boolean,
    val cells: List<Cell>,
    /** Today's task id for this row (tap the today cell to toggle it), if one exists. */
    val todayTaskId: Long?,
)

object CalendarGrid {
    /**
     * Builds the tasks-by-days grid for the [days] days ending on [endDay].
     * Daily routine items get a row every day; one-off tasks get a row only on the days they exist.
     */
    fun build(tasks: List<Task>, templates: List<Template>, endDay: Long, days: Int, today: Long): List<CalRow> {
        val range = (endDay - days + 1..endDay).toList()
        val live = templates.filter { it.enabled }
        val liveIds = live.map { it.id }.toSet()
        val rows = ArrayList<CalRow>()

        for (tpl in live) {
            val mine = tasks.filter { it.templateId == tpl.id }
            val cells = range.map { d ->
                val t = mine.find { it.day == d }
                when {
                    d < tpl.since || d > today -> Cell.NONE
                    t?.done == true -> Cell.DONE
                    d == today -> Cell.PENDING
                    else -> Cell.MISSED
                }
            }
            val todayTask = mine.find { it.day == today }
            rows += CalRow(tpl.title, todayTask?.priority == true, true, cells, todayTask?.id)
        }

        // One-off tasks (and finished copies of routine items that were since removed), grouped by title.
        val oneOffs = tasks.filter { (it.templateId == null || it.templateId !in liveIds) && it.day in range }
        oneOffs.groupBy { it.title.trim().lowercase() }.values
            .sortedWith(compareBy({ g -> !g.any { it.priority } }, { g -> g.minOf { it.id } }))
            .forEach { g ->
                val cells = range.map { d ->
                    val t = g.find { it.day == d }
                    when {
                        t == null -> Cell.NONE
                        t.done -> Cell.DONE
                        d == today -> Cell.PENDING
                        else -> Cell.MISSED
                    }
                }
                val todayTask = g.find { it.day == today }
                rows += CalRow(g.first().title, g.any { it.priority }, false, cells, todayTask?.id)
            }
        return rows
    }

    /** Last day shown when paged back [weeksBack] weeks from today. */
    fun endDay(today: Long, weeksBack: Int): Long = today - 7L * weeksBack.coerceAtLeast(0)
}
