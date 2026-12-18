package com.focusguard.core.watch

enum class UsageKind { RESUMED, PAUSED, STOPPED }

data class UsageSignal(val at: Long, val pkg: String, val cls: String?, val kind: UsageKind = UsageKind.RESUMED)

data class Transition(val pkg: String, val cls: String?)

class ForegroundTracker(
    private val coldLookbackMs: Long = COLD_LOOKBACK_MS,
    private val overlapMs: Long = OVERLAP_MS,
    private val maxWindowMs: Long = MAX_WINDOW_MS,
) {
    var cursor: Long = 0L
        private set
    var front: String? = null
        private set
    var frontClass: String? = null
        private set
    private val seen = LinkedHashSet<String>()

    val isCold: Boolean get() = cursor == 0L

    fun begin(now: Long): Long {
        if (isCold) return now - coldLookbackMs
        if (cursor > now + overlapMs) cursor = now - maxWindowMs
        return minOf(cursor, now) - overlapMs
    }

    fun accept(signals: List<UsageSignal>, now: Long): List<Transition> {
        val cold = isCold
        val fresh = signals.sortedBy { it.at }.filter { seen.add(key(it)) }
        while (seen.size > MAX_SEEN) seen.remove(seen.first())
        val newest = signals.maxOfOrNull { it.at } ?: Long.MIN_VALUE
        cursor = maxOf(cursor, newest, now - maxWindowMs)
        val moves = ArrayList<Transition>()
        var lastResume: UsageSignal? = null
        for (signal in fresh) {
            when (signal.kind) {
                UsageKind.RESUMED -> {
                    front = signal.pkg
                    frontClass = signal.cls
                    lastResume = signal
                    if (!cold) moves += Transition(signal.pkg, signal.cls)
                }
                UsageKind.PAUSED, UsageKind.STOPPED -> if (leaves(signal)) {
                    front = null
                    frontClass = null
                }
            }
        }
        if (cold) lastResume?.takeIf { it.pkg == front }?.let { moves += Transition(it.pkg, it.cls) }
        return moves
    }

    private fun leaves(signal: UsageSignal): Boolean =
        signal.pkg == front && (signal.cls == null || frontClass == null || signal.cls == frontClass)

    fun clockChanged(now: Long) {
        if (isCold) return
        cursor = now - maxWindowMs
        seen.clear()
    }

    fun reset() {
        cursor = 0L
        front = null
        frontClass = null
        seen.clear()
    }

    private fun key(signal: UsageSignal): String = "${signal.at}|${signal.pkg}|${signal.cls}|${signal.kind}"

    companion object {
        const val COLD_LOOKBACK_MS = 30 * 60_000L
        const val OVERLAP_MS = 2_000L
        const val MAX_WINDOW_MS = 10_000L
        private const val MAX_SEEN = 512
    }
}
