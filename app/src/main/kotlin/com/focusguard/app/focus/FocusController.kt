package com.focusguard.app.focus

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.focusguard.app.FocusGuardApp
import com.focusguard.app.data.ConfigStore
import com.focusguard.app.data.StateStore
import com.focusguard.app.data.UsageLedger
import com.focusguard.app.system.Alarms
import com.focusguard.core.lock.LockMachine
import com.focusguard.core.model.Config
import com.focusguard.core.model.FocusPrefs
import com.focusguard.core.model.FocusSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId

class FocusController(
    private val context: Context,
    private val stateStore: StateStore,
    private val configStore: ConfigStore,
    private val ledger: UsageLedger,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val toWall: (Long) -> Long = { it },
    private val ready: suspend () -> Unit = {},
) {
    val session: StateFlow<FocusSession?> = stateStore.state.map { it.session }.stateIn(scope, SharingStarted.Eagerly, null)

    fun start(prefs: FocusPrefs, config: Config, goal: String, newId: () -> String): Job = scope.launch {
        ready()
        val now = clock()
        if (LockMachine.sessionLock(stateStore.state.first(), now) != null) return@launch
        val started = FocusSession.start(newId(), now, prefs.minutes, prefs.sessionLists(config), prefs.allowedApps.takeIf { prefs.allowOnly }, goal)
        configStore.update { it.copy(focus = prefs.copy(presets = it.focus.presets)) }
        stateStore.update { it.copy(session = started) }
        scheduleEnd(started)
        FocusNotifications.showOngoing(context, started, now)
    }

    fun extend(minutes: Int): Job = scope.launch {
        ready()
        val now = clock()
        val updated = stateStore.update { state ->
            state.copy(session = state.session?.takeIf { it.isActiveAt(now) }?.extendedBy(minutes * 60_000L, now) ?: state.session)
        }.session ?: return@launch
        if (!updated.isActiveAt(now)) return@launch
        scheduleEnd(updated)
        FocusNotifications.showOngoing(context, updated, now)
    }

    fun stop(): Job = scope.launch {
        ready()
        val now = clock()
        if (LockMachine.sessionLock(stateStore.state.first(), now) != null) return@launch
        finish(now, notify = false)
    }

    fun onAlarm(): Job = scope.launch {
        ready()
        val current = stateStore.state.first().session ?: return@launch
        if (clock() >= current.endsAt) finish(current.endsAt, notify = true) else scheduleEnd(current)
    }

    fun restore(): Job = scope.launch {
        ready()
        val current = stateStore.state.first().session ?: return@launch
        val now = clock()
        if (now >= current.endsAt) {
            finish(current.endsAt, notify = false)
        } else {
            scheduleEnd(current)
            FocusNotifications.showOngoing(context, current, now)
        }
    }

    private suspend fun finish(stoppedAt: Long, notify: Boolean) {
        var ended: FocusSession? = null
        stateStore.update { state ->
            ended = state.session
            state.copy(session = null)
        }
        val done = ended ?: return
        val focusedMs = done.focusedMs(stoppedAt)
        if (focusedMs > 0) ledger.persist { it.addFocus(done.startedAt, done.startedAt + focusedMs, zone()) }
        Alarms.cancel(context, alarmIntent())
        FocusNotifications.cancelOngoing(context)
        if (notify) FocusNotifications.showDone(context, done, focusedMs)
    }

    private fun scheduleEnd(session: FocusSession) {
        Alarms.setExact(context, toWall(session.endsAt), alarmIntent())
    }

    private fun alarmIntent(): PendingIntent = PendingIntent.getBroadcast(
        context, 1, Intent(context, SessionAlarmReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

class SessionAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val graph = (context.applicationContext as FocusGuardApp).graph
        val result = goAsync()
        graph.focusController.onAlarm().invokeOnCompletion { result.finish() }
    }
}
