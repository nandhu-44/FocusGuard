package com.focusguard.core.policy

import com.focusguard.core.model.DailyLimit
import com.focusguard.core.model.DayUsage

data class LimitProgress(
    val usedMs: Long,
    val budgetMs: Long?,
    val opens: Int,
    val opensLimit: Int?,
) {
    val timeFraction: Float? get() = budgetMs?.let { fraction(usedMs.toDouble(), it.toDouble()) }
    val opensFraction: Float? get() = opensLimit?.let { fraction(opens.toDouble(), it.toDouble()) }
    val timeUsedUp: Boolean get() = budgetMs != null && usedMs >= budgetMs
    val opensUsedUp: Boolean get() = opensLimit != null && opens >= opensLimit
    val usedUp: Boolean get() = timeUsedUp || opensUsedUp
    val nearlyUsedUp: Boolean get() = !usedUp && listOfNotNull(timeFraction, opensFraction).any { it >= WARN }
    val hasBars: Boolean get() = budgetMs != null || opensLimit != null

    private fun fraction(used: Double, total: Double): Float = if (total <= 0.0) 1f else (used / total).coerceIn(0.0, 1.0).toFloat()

    companion object {
        const val WARN = 0.8f

        fun of(limit: DailyLimit, packages: Collection<String>, usage: DayUsage?): LimitProgress = LimitProgress(
            usedMs = usage?.usedMs(packages) ?: 0L,
            budgetMs = limit.budgetMs,
            opens = usage?.opensOf(packages) ?: 0,
            opensLimit = limit.opensPerDay,
        )
    }
}
