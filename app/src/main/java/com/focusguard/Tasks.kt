package com.focusguard

data class Task(
    val id: Long,
    val title: String,
    val day: Long,                 // epoch day the task belongs to
    val priority: Boolean = false, // one of today's "top 3"
    val doneAt: Long? = null,
    val carried: Int = 0,          // days an unfinished task has been carried over
    val templateId: Long? = null,  // set when this is today's copy of a daily-routine item
) { val done get() = doneAt != null }

/** A recurring daily-routine item; a fresh copy appears in the list every day. */
data class Template(val id: Long, val title: String, val enabled: Boolean = true, val since: Long = 0)

object Tasks {
    const val KEEP_DAYS = 60
    const val MAX_PRIORITY = 3

    /**
     * Brings the list up to date for [today]. Idempotent: calling it twice changes nothing.
     *  - unfinished one-off tasks from earlier days move to today (carried count goes up, star cleared)
     *  - unfinished copies of old routine items are dropped, as are copies whose routine was removed or disabled
     *  - every enabled routine item gets exactly one copy for today
     *  - finished tasks stay as history for [KEEP_DAYS] days
     */
    fun rollover(templates: List<Template>, tasks: List<Task>, today: Long): List<Task> {
        val live = templates.filter { it.enabled }.map { it.id }.toSet()
        val out = ArrayList<Task>()
        for (t in tasks) {
            when {
                t.day < today - KEEP_DAYS -> {}
                t.done -> out += t
                t.templateId != null && (t.day < today || t.templateId !in live) -> {}
                t.day < today -> out += t.copy(day = today, carried = t.carried + (today - t.day).toInt(), priority = false)
                else -> out += t
            }
        }
        var nextId = (tasks.maxOfOrNull { it.id } ?: 0L) + 1
        for (tpl in templates.filter { it.enabled }) {
            if (out.none { it.templateId == tpl.id && it.day == today }) {
                out += Task(nextId++, tpl.title, today, templateId = tpl.id)
            }
        }
        return out
    }

    fun add(tasks: List<Task>, title: String, today: Long): List<Task> {
        val t = title.trim()
        if (t.isEmpty()) return tasks
        return tasks + Task((tasks.maxOfOrNull { it.id } ?: 0L) + 1, t.take(120), today)
    }

    fun toggle(tasks: List<Task>, id: Long, now: Long): List<Task> =
        tasks.map { if (it.id == id) it.copy(doneAt = if (it.done) null else now) else it }

    fun remove(tasks: List<Task>, id: Long) = tasks.filter { it.id != id }

    /** Stars a task as a top priority, refusing a 4th star on the same day. */
    fun setPriority(tasks: List<Task>, id: Long, on: Boolean): List<Task> {
        val target = tasks.find { it.id == id } ?: return tasks
        if (on && tasks.count { it.day == target.day && it.priority && it.id != id } >= MAX_PRIORITY) return tasks
        return tasks.map { if (it.id == id) it.copy(priority = on) else it }
    }

    /** (done, total) for one day. */
    fun stats(tasks: List<Task>, day: Long): Pair<Int, Int> {
        val d = tasks.filter { it.day == day }
        return d.count { it.done } to d.size
    }

    /** Finished tasks whose day is in [from, to]. */
    fun doneBetween(tasks: List<Task>, from: Long, to: Long): Int =
        tasks.count { it.done && it.day in from..to }

    /** Today's list: starred first, then open, then done. */
    fun ordered(tasks: List<Task>, day: Long): List<Task> =
        tasks.filter { it.day == day }
            .sortedWith(compareBy<Task>({ it.done }, { !it.priority }, { it.id }))

    fun addTemplate(templates: List<Template>, title: String, since: Long = 0): List<Template> {
        val t = title.trim()
        if (t.isEmpty()) return templates
        return templates + Template((templates.maxOfOrNull { it.id } ?: 0L) + 1, t.take(120), since = since)
    }

    /** Adds a repeating daily item and today's copy of it in one step. */
    fun addDaily(tasks: List<Task>, templates: List<Template>, title: String, today: Long): Pair<List<Task>, List<Template>> {
        val tpl = addTemplate(templates, title, today)
        return rollover(tpl, tasks, today) to tpl
    }
}
