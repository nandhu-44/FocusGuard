package com.focusguard.app.watch

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.focusguard.app.enforce.BlockActivity
import com.focusguard.core.policy.Verdict
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

object BlockAcks {
    private val issued = AtomicLong(0)
    private val shown = AtomicLong(0)
    private val _heldBack = MutableStateFlow(false)
    val heldBack: StateFlow<Boolean> = _heldBack.asStateFlow()

    fun issue(): Long = issued.incrementAndGet()

    fun ack(token: Long) {
        if (token > 0) shown.accumulateAndGet(token) { a, b -> maxOf(a, b) }
    }

    fun wasShown(token: Long): Boolean = shown.get() >= token

    internal fun settle(shownOnTime: Boolean) {
        _heldBack.value = !shownOnTime
    }
}

class BlockLauncher(private val context: Context, private val ackMs: Long = ACK_MS) {
    private val handler = Handler(Looper.getMainLooper())
    private val timeoutToken = Any()
    private var pending: String? = null

    fun show(pkg: String, block: Verdict.Block) {
        if (pending == pkg) return
        pending = pkg
        val token = BlockAcks.issue()
        val intent = BlockActivity.intent(context, pkg, block).putExtra(BlockActivity.EXTRA_TOKEN, token)
        val started = try {
            context.startActivity(intent)
            true
        } catch (e: RuntimeException) {
            false
        }
        handler.postAtTime({ settle(pkg, block, token) }, timeoutToken, SystemClock.uptimeMillis() + if (started) ackMs else 0L)
    }

    fun dispose() {
        handler.removeCallbacksAndMessages(timeoutToken)
        pending = null
    }

    private fun settle(pkg: String, block: Verdict.Block, token: Long) {
        pending = null
        val shown = BlockAcks.wasShown(token)
        BlockAcks.settle(shown)
        if (!shown) WatchNotifications.nudge(context, pkg, block)
    }

    companion object {
        const val ACK_MS = 1_500L
    }
}
