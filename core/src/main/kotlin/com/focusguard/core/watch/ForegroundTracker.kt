package com.focusguard.core.watch

data class UsageSignal(val at: Long, val pkg: String, val cls: String?)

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
    private val seen = LinkedHashSet<String>()

    val isCold: Boolean get() = cursor == 0L

    fun begin(now: Long): Long {
        if (isCold) return now - coldLookbackMs
        if (cursor > now + overlapMs) cursor = now - maxWindowMs
        return minOf(cursor, now) - overlapMs
    }

    fun accept(resumes: List<UsageSignal>, now: Long): List<Transition> {
        val cold = isCold
        val fresh = resumes.sortedBy { it.at }.filter { seen.add(key(it)) }
        while (seen.size > MAX_SEEN) seen.remove(seen.first())
        val newest = resumes.maxOfOrNull { it.at } ?: Long.MIN_VALUE
        cursor = maxOf(cursor, newest, now - maxWindowMs)
        val last = fresh.lastOrNull() ?: return emptyList()
        front = last.pkg
        return if (cold) listOf(Transition(last.pkg, last.cls)) else fresh.map { Transition(it.pkg, it.cls) }
    }

    fun clockChanged(now: Long) {
        if (isCold) return
        cursor = now - maxWindowMs
        seen.clear()
    }

    fun reset() {
        cursor = 0L
        front = null
        seen.clear()
    }

    private fun key(signal: UsageSignal): String = "${signal.at}|${signal.pkg}|${signal.cls}"

    companion object {
        const val COLD_LOOKBACK_MS = 30 * 60_000L
        const val OVERLAP_MS = 2_000L
        const val MAX_WINDOW_MS = 10_000L
        private const val MAX_SEEN = 512
    }
}
