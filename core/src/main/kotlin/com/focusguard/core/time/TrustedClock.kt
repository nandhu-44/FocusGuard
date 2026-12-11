package com.focusguard.core.time

import kotlinx.serialization.Serializable

@Serializable
data class ClockAnchor(val wallMs: Long, val elapsedMs: Long, val bootCount: Int)

data class ClockSample(
    val wallMs: Long,
    val elapsedMs: Long,
    val bootCount: Int,
    val autoTime: Boolean,
    val networkMs: Long? = null,
    val networkClock: Boolean = false,
) {
    fun anchor(trusted: Long = wallMs): ClockAnchor = ClockAnchor(trusted, elapsedMs, bootCount)
}

data class TrustedTime(val now: Long, val anchor: ClockAnchor)

object TrustedClock {
    const val TOLERANCE_MS = 2 * 60_000L

    fun read(anchor: ClockAnchor?, sample: ClockSample): TrustedTime {
        if (anchor == null) return TrustedTime(sample.wallMs, sample.anchor())
        val sameBoot = anchor.bootCount == sample.bootCount && sample.elapsedMs >= anchor.elapsedMs
        val network = sample.networkMs
        val trusted = when {
            network != null -> maxOf(network, anchor.wallMs)
            sameBoot -> {
                val projected = anchor.wallMs + (sample.elapsedMs - anchor.elapsedMs)
                val close = sample.autoTime && kotlin.math.abs(sample.wallMs - projected) <= TOLERANCE_MS
                maxOf(if (close) sample.wallMs else projected, anchor.wallMs)
            }
            sample.autoTime && !sample.networkClock -> maxOf(sample.wallMs, anchor.wallMs)
            else -> anchor.wallMs + sample.elapsedMs
        }
        return TrustedTime(trusted, sample.anchor(trusted))
    }
}
