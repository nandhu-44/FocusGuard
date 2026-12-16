package com.focusguard.app.watch

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import com.focusguard.app.system.Health
import com.focusguard.core.watch.ForegroundTracker
import com.focusguard.core.watch.Transition
import com.focusguard.core.watch.UsageSignal

class UsageWatcher(
    private val context: Context,
    private val tracker: ForegroundTracker,
    private val deliver: (List<Transition>) -> Unit,
    private val onAccess: (Boolean) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("focusguard-watch")
    private var worker: Handler? = null
    private var access: Boolean? = null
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
        handler.post(tick)
    }

    fun pause() {
        polling = false
        worker?.removeCallbacks(tick)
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
        val granted = Health.usageAccess(context)
        if (granted != access) {
            access = granted
            main.post { onAccess(granted) }
        }
        if (!granted) return
        val now = System.currentTimeMillis()
        val events = try {
            usage?.queryEvents(tracker.begin(now), now)
        } catch (e: RuntimeException) {
            null
        } ?: return
        val resumes = ArrayList<UsageSignal>()
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == RESUMED) resumes += UsageSignal(event.timeStamp, event.packageName, event.className)
        }
        val transitions = tracker.accept(resumes, now)
        if (transitions.isNotEmpty()) main.post { deliver(transitions) }
    }

    companion object {
        const val INTERVAL_MS = 1_000L
        private const val RESUMED = 1
    }
}
