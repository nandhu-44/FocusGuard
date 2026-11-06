package com.focusguard

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZoneId

/** All persistent state, in SharedPreferences. */
class Store(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("focusguard", Context.MODE_PRIVATE)

    // ---- blocklist (package -> label)
    var blocked: Map<String, String>
        get() {
            val o = JSONObject(p.getString("blocked", "{}")!!)
            return o.keys().asSequence().associateWith { o.getString(it) }
        }
        set(v) { p.edit().putString("blocked", JSONObject(v).toString()).apply() }

    fun addBlocked(pkg: String, label: String) { blocked = blocked + (pkg to label) }
    fun removeBlocked(pkg: String) { blocked = blocked - pkg }

    // ---- focus session
    var sessionEnd: Long
        get() = p.getLong("sessionEnd", 0)
        set(v) { p.edit().putLong("sessionEnd", v).apply() }
    var sessionAllowed: Set<String>
        get() = p.getStringSet("sessionAllowed", emptySet())!!.toSet()
        set(v) { p.edit().putStringSet("sessionAllowed", v).apply() }
    var sessionStrict: Boolean
        get() = p.getBoolean("sessionStrict", false)
        set(v) { p.edit().putBoolean("sessionStrict", v).apply() }
    var sessionGoal: String
        get() = p.getString("sessionGoal", "") ?: ""
        set(v) { p.edit().putString("sessionGoal", v).apply() }

    fun sessionActive(now: Long = System.currentTimeMillis()) = now < sessionEnd

    private var sessionStart: Long
        get() = p.getLong("sessionStart", 0)
        set(v) { p.edit().putLong("sessionStart", v).apply() }
    private var sessionPlanned: Int
        get() = p.getInt("sessionPlanned", 0)
        set(v) { p.edit().putInt("sessionPlanned", v).apply() }
    private var sessionLogged: Boolean
        get() = p.getBoolean("sessionLogged", true)
        set(v) { p.edit().putBoolean("sessionLogged", v).apply() }

    fun startSession(minutes: Int, allowed: Set<String>, strict: Boolean, goal: String) {
        finalizeSession()
        val now = System.currentTimeMillis()
        sessionAllowed = allowed; sessionStrict = strict; sessionGoal = goal
        sessionStart = now; sessionPlanned = minutes; sessionLogged = false
        sessionEnd = now + minutes * 60_000L
    }

    /** Ends the session early and records the minutes actually focused. */
    fun endSession() { finalizeSession(early = true); sessionEnd = 0 }

    /**
     * Records the current session in the history exactly once, whether it was ended early or
     * ran out by itself. Safe to call often.
     */
    fun finalizeSession(now: Long = System.currentTimeMillis(), early: Boolean = false) {
        if (sessionLogged || sessionStart == 0L) return
        val completed = now >= sessionEnd
        if (!completed && !early) return   // still running: nothing to record yet
        val actual = if (completed) sessionPlanned
            else ((now - sessionStart) / 60_000L).toInt().coerceIn(0, sessionPlanned)
        sessionLogged = true
        if (actual > 0) logSession(SessionRec(
            Schedule.epochDay(sessionStart, ZoneId.systemDefault()), sessionPlanned, actual, completed, sessionStrict))
    }

    // ---- progress history
    var sessions: List<SessionRec>
        get() {
            val a = JSONArray(p.getString("sessions", "[]")!!)
            return (0 until a.length()).map {
                val o = a.getJSONObject(it)
                SessionRec(o.getLong("day"), o.getInt("planned"), o.getInt("actual"), o.getBoolean("done"), o.getBoolean("strict"))
            }
        }
        private set(v) {
            val a = JSONArray()
            v.takeLast(300).forEach {
                a.put(JSONObject().put("day", it.day).put("planned", it.plannedMin).put("actual", it.actualMin)
                    .put("done", it.completed).put("strict", it.strict))
            }
            p.edit().putString("sessions", a.toString()).apply()
        }
    private fun logSession(r: SessionRec) { sessions = sessions + r }

    private fun readMap(key: String): Map<Long, Int> {
        val o = JSONObject(p.getString(key, "{}")!!)
        return o.keys().asSequence().associate { it.toLong() to o.getInt(it) }
    }
    private fun writeMap(key: String, m: Map<Long, Int>) {
        val o = JSONObject()
        m.entries.sortedByDescending { it.key }.take(120).forEach { o.put(it.key.toString(), it.value) }
        p.edit().putString(key, o.toString()).apply()
    }

    /** Daily screen-time snapshots (minutes), kept because Android only remembers about a week. */
    val screenMinutes: Map<Long, Int> get() = readMap("screen")
    fun saveScreenMinutes(day: Long, minutes: Int) { writeMap("screen", screenMinutes + (day to minutes)) }

    /** Times a blocked / off-list app was bounced, per day. */
    val blockCounts: Map<Long, Int> get() = readMap("blocks")
    fun incBlocks(now: Long = System.currentTimeMillis()) {
        val d = Schedule.epochDay(now, ZoneId.systemDefault())
        val m = blockCounts
        writeMap("blocks", m + (d to (m[d] ?: 0) + 1))
    }
    var installsRemoved: Int
        get() = p.getInt("installsRemoved", 0)
        set(v) { p.edit().putInt("installsRemoved", v).apply() }

    var screenGoalMin: Int
        get() = p.getInt("screenGoal", 180)
        set(v) { p.edit().putInt("screenGoal", v.coerceIn(30, 720)).apply() }
    var focusGoalMin: Int
        get() = p.getInt("focusGoal", 60)
        set(v) { p.edit().putInt("focusGoal", v.coerceIn(10, 480)).apply() }

    fun dayStats(): Map<Long, DayStat> = Progress.merge(screenMinutes, sessions, blockCounts, checkins)

    // ---- PIN / friction
    var pinHash: String?
        get() = p.getString("pin", null)
        set(v) { p.edit().putString("pin", v).apply() }
    val hasPin get() = pinHash != null
    var unlockedUntil: Long
        get() = p.getLong("unlockedUntil", 0)
        set(v) { p.edit().putLong("unlockedUntil", v).apply() }
    fun settingsUnlocked(now: Long = System.currentTimeMillis()) = now < unlockedUntil
    var unlockRequestedAt: Long?
        get() = p.getLong("unlockReq", -1).takeIf { it >= 0 }
        set(v) { p.edit().putLong("unlockReq", v ?: -1).apply() }

    fun removalRequest(pkg: String): Long? =
        JSONObject(p.getString("removeReq", "{}")!!).optLong(pkg, -1).takeIf { it >= 0 }
    fun setRemovalRequest(pkg: String, at: Long?) {
        val o = JSONObject(p.getString("removeReq", "{}")!!)
        if (at == null) o.remove(pkg) else o.put(pkg, at)
        p.edit().putString("removeReq", o.toString()).apply()
    }

    // ---- uninstalls we started (so the service may auto-confirm the dialog)
    var pendingUninstall: Set<String>
        get() = p.getStringSet("pending", emptySet())!!.toSet()
        set(v) { p.edit().putStringSet("pending", v).apply() }

    // ---- daily check-in
    var checkinEnabled: Boolean
        get() = p.getBoolean("ciEnabled", true)
        set(v) { p.edit().putBoolean("ciEnabled", v).apply() }
    var checkinHour: Int
        get() = p.getInt("ciHour", 21)
        set(v) { p.edit().putInt("ciHour", v).apply() }
    var checkinMinute: Int
        get() = p.getInt("ciMin", 0)
        set(v) { p.edit().putInt("ciMin", v).apply() }
    var checkinGate: Boolean
        get() = p.getBoolean("ciGate", false)
        set(v) { p.edit().putBoolean("ciGate", v).apply() }

    var checkins: List<Checkin>
        get() {
            val a = JSONArray(p.getString("checkins", "[]")!!)
            return (0 until a.length()).map {
                val o = a.getJSONObject(it)
                Checkin(o.getLong("day"), o.getInt("rating"), o.getBoolean("goalDone"),
                    o.getString("note"), o.getInt("screen"))
            }
        }
        set(v) {
            val a = JSONArray()
            v.forEach {
                a.put(JSONObject().put("day", it.day).put("rating", it.rating)
                    .put("goalDone", it.goalDone).put("note", it.note).put("screen", it.screenMinutes))
            }
            p.edit().putString("checkins", a.toString()).apply()
        }

    fun saveCheckin(c: Checkin) { checkins = (checkins.filter { it.day != c.day } + c).sortedBy { it.day } }

    fun checkinOverdue(now: Long = System.currentTimeMillis()): Boolean =
        checkinEnabled && Schedule.isOverdue(now, checkinHour, checkinMinute,
            ZoneId.systemDefault(), checkins.maxOfOrNull { it.day })

    // ---- per-app daily limits
    var limits: Map<String, Int>
        get() {
            val o = JSONObject(p.getString("limits", "{}")!!)
            return o.keys().asSequence().associateWith { o.getInt(it) }
        }
        set(v) { p.edit().putString("limits", JSONObject(v).toString()).apply() }

    private fun readTally(): Pair<Long, MutableMap<String, Long>> {
        val o = JSONObject(p.getString("tally", "{\"d\":-1,\"m\":{}}")!!)
        val m = o.getJSONObject("m")
        return o.getLong("d") to m.keys().asSequence().associateWithTo(HashMap()) { m.getLong(it) }
    }

    /** Foreground milliseconds per package for today, from our own tracking. */
    fun usedToday(now: Long = System.currentTimeMillis()): Map<String, Long> {
        val (d, m) = readTally()
        return if (d == Schedule.epochDay(now, ZoneId.systemDefault())) m else emptyMap()
    }

    /** Adds the interval [fromMs, toMs) of foreground time to [pkg], split at midnight. */
    fun addUsage(pkg: String, fromMs: Long, toMs: Long) {
        var (d, m) = readTally()
        for ((day, ms) in Limits.splitByDay(fromMs, toMs, ZoneId.systemDefault())) {
            if (day > d) { d = day; m = HashMap(); p.edit().putStringSet("warned", emptySet()).apply() }
            if (day == d) m[pkg] = (m[pkg] ?: 0L) + ms
        }
        val mo = JSONObject(); m.forEach { (k, v) -> mo.put(k, v) }
        p.edit().putString("tally", JSONObject().put("d", d).put("m", mo).toString()).apply()
    }

    fun warnedToday(pkg: String) = pkg in p.getStringSet("warned", emptySet())!!
    fun markWarned(pkg: String) { p.edit().putStringSet("warned", p.getStringSet("warned", emptySet())!! + pkg).apply() }

    // ---- to-do list and daily routine
    var tasks: List<Task>
        get() {
            val a = JSONArray(p.getString("tasks", "[]")!!)
            return (0 until a.length()).map {
                val o = a.getJSONObject(it)
                Task(o.getLong("id"), o.getString("title"), o.getLong("day"), o.getBoolean("pri"),
                    o.optLong("done", -1).takeIf { d -> d >= 0 }, o.getInt("carried"),
                    o.optLong("tpl", -1).takeIf { d -> d >= 0 })
            }
        }
        set(v) {
            val a = JSONArray()
            v.forEach {
                a.put(JSONObject().put("id", it.id).put("title", it.title).put("day", it.day).put("pri", it.priority)
                    .put("done", it.doneAt ?: -1).put("carried", it.carried).put("tpl", it.templateId ?: -1))
            }
            p.edit().putString("tasks", a.toString()).apply()
        }

    var templates: List<Template>
        get() {
            val a = JSONArray(p.getString("templates", "[]")!!)
            val today = Schedule.epochDay(System.currentTimeMillis(), ZoneId.systemDefault())
            return (0 until a.length()).map {
                val o = a.getJSONObject(it)
                // routine items saved before 1.3 have no start day: count them from today
                Template(o.getLong("id"), o.getString("title"), o.getBoolean("on"), o.optLong("since", today))
            }
        }
        set(v) {
            val a = JSONArray()
            v.forEach { a.put(JSONObject().put("id", it.id).put("title", it.title).put("on", it.enabled).put("since", it.since)) }
            p.edit().putString("templates", a.toString()).apply()
        }

    /** Writes the start day into routine items saved by older versions, so it stops moving forward each day. */
    fun migrate() { val t = templates; if (t.isNotEmpty()) templates = t }

    // ---- per-app allowed time windows
    var windows: Map<String, Window>
        get() {
            val o = JSONObject(p.getString("windows", "{}")!!)
            return o.keys().asSequence().associateWith { k ->
                val w = o.getJSONObject(k); Window(w.getInt("s"), w.getInt("e"), w.getInt("d"))
            }
        }
        set(v) {
            val o = JSONObject()
            v.forEach { (k, w) -> o.put(k, JSONObject().put("s", w.startMin).put("e", w.endMin).put("d", w.days)) }
            p.edit().putString("windows", o.toString()).apply()
        }

    // ---- blocked websites (domains)
    var sites: Set<String>
        get() {
            val a = JSONArray(p.getString("sites", "[]")!!)
            return (0 until a.length()).map { a.getString(it) }.toSet()
        }
        set(v) { p.edit().putString("sites", JSONArray(v.sorted()).toString()).apply() }

    // ---- appearance / first run
    var themeId: String
        get() = p.getString("theme", "terminal") ?: "terminal"
        set(v) { p.edit().putString("theme", v).apply() }
    var welcomeSeen: Boolean
        get() = p.getBoolean("welcomeSeen", false)
        set(v) { p.edit().putBoolean("welcomeSeen", v).apply() }

    /** Applies the daily rollover (routine copies, carry-over). Writes only when something changed. */
    fun syncTasks(today: Long) {
        val before = tasks
        val after = Tasks.rollover(templates, before, today)
        if (after != before) tasks = after
    }

    var planEnabled: Boolean
        get() = p.getBoolean("planEnabled", true)
        set(v) { p.edit().putBoolean("planEnabled", v).apply() }
    var planHour: Int
        get() = p.getInt("planHour", 8)
        set(v) { p.edit().putInt("planHour", v).apply() }
    var planMinute: Int
        get() = p.getInt("planMin", 0)
        set(v) { p.edit().putInt("planMin", v).apply() }

    fun guardState(
        now: Long = System.currentTimeMillis(),
        overLimit: Set<String> = emptySet(),
        closedWindow: Set<String> = emptySet(),
    ) = GuardState(
        overLimit = overLimit,
        closedWindow = closedWindow,
        blocked = blocked.keys,
        sessionActive = sessionActive(now),
        sessionAllowed = sessionAllowed,
        checkinGate = checkinGate && checkinOverdue(now),
    )
}
