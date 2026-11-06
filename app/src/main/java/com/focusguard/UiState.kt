package com.focusguard

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.ZoneId

/**
 * Everything the screens show, held as Compose state. Screens read from here, and every change is
 * written through to [Store]. That is what makes a new task show up the moment it is added,
 * instead of only after switching tabs.
 */
class UiState(context: Context) {
    val app: Context = context.applicationContext
    val store = Store(app)
    private val zone get() = ZoneId.systemDefault()

    init { store.migrate() }

    /** Ticks once a second; only read it where a clock or countdown is shown. */
    var now by mutableLongStateOf(System.currentTimeMillis()); private set
    /** The current epoch day. Changes only at midnight, so reading it does not redraw every second. */
    var today by mutableLongStateOf(Schedule.epochDay(System.currentTimeMillis(), ZoneId.systemDefault())); private set

    var tasks by mutableStateOf(store.tasks); private set
    var templates by mutableStateOf(store.templates); private set
    var checkins by mutableStateOf(store.checkins); private set
    var blocked by mutableStateOf(store.blocked); private set
    var limits by mutableStateOf(store.limits); private set
    var windows by mutableStateOf(store.windows); private set
    var sites by mutableStateOf(store.sites); private set
    var themeId by mutableStateOf(store.themeId); private set
    var welcomeSeen by mutableStateOf(store.welcomeSeen); private set
    var screenGoal by mutableStateOf(store.screenGoalMin); private set
    var focusGoal by mutableStateOf(store.focusGoalMin); private set

    val theme: AppTheme get() = Themes.byId(themeId)

    init { syncTasks() }

    fun tick() {
        now = System.currentTimeMillis()
        store.finalizeSession(now)
        val d = Schedule.epochDay(now, zone)
        if (d != today) { today = d; syncTasks() }
    }

    /** Re-reads everything from storage (call when the app returns to the foreground). */
    fun reload() {
        tasks = store.tasks; templates = store.templates; checkins = store.checkins
        blocked = store.blocked; limits = store.limits; windows = store.windows; sites = store.sites
        themeId = store.themeId; welcomeSeen = store.welcomeSeen
        screenGoal = store.screenGoalMin; focusGoal = store.focusGoalMin
        tick(); syncTasks()
    }

    fun sessionActive() = store.sessionActive(now)

    // ---- tasks
    private fun writeTasks(v: List<Task>) { tasks = v; store.tasks = v }
    private fun writeTemplates(v: List<Template>) { templates = v; store.templates = v }

    /** Applies the daily rollover: today's copies of routine items, carried-over tasks. */
    fun syncTasks() { writeTasks(Tasks.rollover(templates, tasks, today)) }

    fun addTask(title: String, daily: Boolean) {
        if (title.isBlank()) return
        if (daily) {
            val (t, tpl) = Tasks.addDaily(tasks, templates, title, today)
            writeTemplates(tpl); writeTasks(t)
        } else writeTasks(Tasks.add(tasks, title, today))
    }
    fun toggleTask(id: Long) = writeTasks(Tasks.toggle(tasks, id, System.currentTimeMillis()))
    fun removeTask(id: Long) = writeTasks(Tasks.remove(tasks, id))
    /** Returns false when a 4th priority was refused. */
    fun setPriority(id: Long, on: Boolean): Boolean {
        val next = Tasks.setPriority(tasks, id, on)
        val ok = next != tasks || !on
        writeTasks(next); return ok
    }
    fun setRoutineEnabled(id: Long, on: Boolean) {
        writeTemplates(templates.map { if (it.id == id) it.copy(enabled = on) else it }); syncTasks()
    }
    fun removeRoutine(id: Long) { writeTemplates(templates.filter { it.id != id }); syncTasks() }

    // ---- check-ins
    fun saveCheckin(c: Checkin) { store.saveCheckin(c); checkins = store.checkins }

    // ---- apps
    fun updateBlocked(v: Map<String, String>) { blocked = v; store.blocked = v }
    fun updateLimits(v: Map<String, Int>) { limits = v; store.limits = v }
    fun updateWindows(v: Map<String, Window>) { windows = v; store.windows = v }
    fun updateSites(v: Set<String>) { sites = v; store.sites = v }

    // ---- look and goals
    fun setTheme(id: String) { themeId = id; store.themeId = id }
    fun dismissWelcome() { welcomeSeen = true; store.welcomeSeen = true }
    fun changeScreenGoal(delta: Int) { store.screenGoalMin = screenGoal + delta; screenGoal = store.screenGoalMin }
    fun changeFocusGoal(delta: Int) { store.focusGoalMin = focusGoal + delta; focusGoal = store.focusGoalMin }
}
