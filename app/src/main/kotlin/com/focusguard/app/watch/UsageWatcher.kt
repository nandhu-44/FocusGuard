package com.focusguard.app.watch

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import com.focusguard.app.system.Health
import com.focusguard.core.watch.ForegroundTracker
import com.focusguard.core.watch.Transition
import com.focusguard.core.watch.UsageKind
import com.focusguard.core.watch.UsageSignal

class UsageWatcher(
    private val context: Context,
    private val tracker: ForegroundTracker,
    private val deliver: (List<Transition>) -> Unit,
    private val onAccess: (Boolean) -> Unit,
    private val onStillInFront: (String) -> Unit = {},
    private val onPolling: (Boolean) -> Unit = {},
    private val interactive: () -> Boolean = { context.getSystemService(PowerManager::class.java)?.isInteractive != false },
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("focusguard-watch")
    private var worker: Handler? = null
    private var access: Boolean? = null
    private var lastStillAt = Long.MIN_VALUE
    private val usage: UsageStatsManager? = context.getSystemService(UsageStatsManager::class.java)

    @Volatile
    var polling: Boolean = false
        private set

    private val tick = object : Runnable {
        override fun run() {
            if (!polling) return
            check()
            if (polling) worker?.postDelayed(this, INTERVAL_MS)
        }
    }

    fun start() {
        thread.start()
        worker = Handler(thread.looper)
    }

    fun resume() {
        val handler = worker ?: return
        if (polling) return
        polling = true
        onPolling(true)
        handler.post(tick)
    }

    fun pause() {
        val was = polling
        polling = false
        worker?.removeCallbacks(tick)
        if (was) onPolling(false)
    }

    fun clockChanged() {
        worker?.post { tracker.clockChanged(System.currentTimeMillis()) }
    }

    fun quit() {
        pause()
        main.removeCallbacksAndMessages(null)
        thread.quitSafely()
        worker = null
    }

    internal val looper: Looper? get() = worker?.looper

    private fun check() {
        if (!interactive()) {
            pause()
            return
        }
        val granted = Health.usageAccess(context)
        if (granted != access) {
            access = granted
            main.post { onAccess(granted) }
        }
        if (!granted) return
        val now = System.currentTimeMillis()
        val signals = read(tracker.begin(now), now) ?: return
        val transitions = tracker.accept(signals, now)
        if (transitions.isNotEmpty()) {
            lastStillAt = clock()
            main.post { deliver(transitions) }
            return
        }
        val front = tracker.front ?: return
        val at = clock()
        if (lastStillAt != Long.MIN_VALUE && at - lastStillAt < STILL_MS) return
        lastStillAt = at
        main.post { onStillInFront(front) }
    }

    private fun read(begin: Long, end: Long): List<UsageSignal>? = try {
        val events = usage?.queryEvents(begin, end) ?: return null
        val signals = ArrayList<UsageSignal>()
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val kind = KINDS[event.eventType] ?: continue
            val pkg: String = event.packageName ?: continue
            signals += UsageSignal(event.timeStamp, pkg, event.className, kind)
        }
        signals
    } catch (e: RuntimeException) {
        null
    }

    companion object {
        const val INTERVAL_MS = 1_000L
        const val STILL_MS = 2_000L
        private val KINDS = mapOf(1 to UsageKind.RESUMED, 2 to UsageKind.PAUSED, 23 to UsageKind.STOPPED)
    }
}
