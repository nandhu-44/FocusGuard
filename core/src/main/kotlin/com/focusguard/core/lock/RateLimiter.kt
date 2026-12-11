package com.focusguard.core.lock

object RateLimiter {
    const val FREE_TRIES = 5
    const val WINDOW_MS = 15 * 60_000L
    val BACKOFF_MS = listOf(30_000L, 2 * 60_000L, 10 * 60_000L, 30 * 60_000L)

    fun waitMs(attempts: Attempts, now: Long): Long = (attempts.blockedUntil - now).coerceAtLeast(0)

    fun canTry(attempts: Attempts, now: Long): Boolean = waitMs(attempts, now) == 0L

    fun failed(attempts: Attempts, now: Long): Attempts {
        val quietSince = maxOf(attempts.lastFailureAt, attempts.blockedUntil)
        val previous = if (now - quietSince > WINDOW_MS) 0 else attempts.failures
        val failures = previous + 1
        val wait = if (failures >= FREE_TRIES) BACKOFF_MS[minOf(failures - FREE_TRIES, BACKOFF_MS.lastIndex)] else 0L
        return Attempts(failures, now + wait, now)
    }

    fun succeeded(): Attempts = Attempts()
}
