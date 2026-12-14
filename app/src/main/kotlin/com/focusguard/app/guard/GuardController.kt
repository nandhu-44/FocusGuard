package com.focusguard.app.guard

import android.os.Handler
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.focusguard.core.guard.GuardClassifier
import com.focusguard.core.guard.GuardIdentity
import com.focusguard.core.guard.GuardSession
import com.focusguard.core.guard.GuardSurface
import com.focusguard.core.guard.GuardScope
import com.focusguard.core.guard.ScreenSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface CaptureState {
    data object Idle : CaptureState

    data class Waiting(val untilElapsed: Long) : CaptureState

    data class Done(val snapshot: ScreenSnapshot) : CaptureState
}

class GuardCapture(private val scope: CoroutineScope?, private val elapsed: () -> Long = SystemClock::elapsedRealtime) {
    private val _state = MutableStateFlow<CaptureState>(CaptureState.Idle)
    val state: StateFlow<CaptureState> = _state.asStateFlow()
    private var expiry: Job? = null

    fun arm(windowMs: Long = WINDOW_MS) {
        expiry?.cancel()
        val waiting = CaptureState.Waiting(elapsed() + windowMs)
        _state.value = waiting
        expiry = scope?.launch {
            delay(windowMs)
            _state.compareAndSet(waiting, CaptureState.Idle)
        }
    }

    fun waiting(): Boolean {
        val waiting = _state.value as? CaptureState.Waiting ?: return false
        if (elapsed() <= waiting.untilElapsed) return true
        _state.compareAndSet(waiting, CaptureState.Idle)
        return false
    }

    fun done(snapshot: ScreenSnapshot) {
        expiry?.cancel()
        _state.value = CaptureState.Done(snapshot)
    }

    fun clear() {
        expiry?.cancel()
        _state.value = CaptureState.Idle
    }

    companion object {
        const val WINDOW_MS = 30_000L
    }
}

class GuardController(
    private val handler: Handler,
    private val root: () -> AccessibilityNodeInfo?,
    private val identity: () -> GuardIdentity,
    private val armed: () -> Boolean,
    private val onHit: (GuardSurface) -> Unit,
    private val capture: GuardCapture? = null,
    private val onCaptured: (ScreenSnapshot) -> Unit = {},
    private val uptime: () -> Long = SystemClock::uptimeMillis,
    private val scope: GuardScope = GuardScope.DEFAULT,
) {
    private val session = GuardSession(scope)
    private val token = Any()

    fun onWindow(pkg: String, cls: String?) {
        if (pkg == SYSTEM_UI) return
        handler.removeCallbacksAndMessages(token)
        session.onWindow(pkg, cls, uptime())
        if (!scope.watches(pkg, cls)) return
        if (capture?.waiting() == true) {
            handler.postAtTime({ captureNow(pkg, cls) }, token, uptime() + CAPTURE_DELAY_MS)
            return
        }
        if (!armed()) return
        RETRIES_MS.forEach { delay -> handler.postAtTime({ check(pkg, cls) }, token, uptime() + delay) }
    }

    fun stop() {
        handler.removeCallbacksAndMessages(token)
    }

    private fun check(pkg: String, cls: String?) {
        if (!armed()) return
        val snapshot = read(pkg, cls) ?: return
        val surface = GuardClassifier.classify(snapshot, identity(), session.uninstallFlow(pkg, uptime()), scope) ?: return
        handler.removeCallbacksAndMessages(token)
        onHit(surface)
    }

    private fun captureNow(pkg: String, cls: String?) {
        val snapshot = read(pkg, cls) ?: return
        capture?.done(snapshot)
        onCaptured(snapshot)
    }

    private fun read(pkg: String, cls: String?): ScreenSnapshot? {
        val node = root() ?: return null
        return try {
            if (node.packageName?.toString() != pkg) null else GuardSensor.snapshot(node, pkg, cls)
        } finally {
            GuardSensor.release(node)
        }
    }

    companion object {
        private const val SYSTEM_UI = "com.android.systemui"
        val RETRIES_MS = listOf(0L, 150L, 500L)
        const val CAPTURE_DELAY_MS = 900L
    }
}
