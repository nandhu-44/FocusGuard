package com.focusguard.core.lock

import kotlinx.serialization.Serializable

@Serializable
data class Lock(
    val id: String,
    val listIds: Set<String> = emptySet(),
    val sessionId: String? = null,
    val startedAt: Long,
    val endsAt: Long? = null,
    val cooldownHours: Int = DEFAULT_COOLDOWN_HOURS,
    val strictDns: Boolean = true,
    val emergencyAt: Long? = null,
    val emergencyNotified: Boolean = false,
    val guard: Boolean = false,
) {
    fun isActiveAt(now: Long): Boolean = endsAt == null || now < endsAt

    val emergencyReadyAt: Long? get() = emergencyAt?.let { it + cooldownHours * HOUR_MS }

    fun emergencyReady(now: Long): Boolean = emergencyReadyAt?.let { now >= it } == true

    companion object {
        const val HOUR_MS = 3_600_000L
        const val DEFAULT_COOLDOWN_HOURS = 24
        val COOLDOWNS = listOf(12, 24, 48, 72, 168)
    }
}

@Serializable
data class LockBreak(val lockId: String, val listIds: Set<String>, val startedAt: Long, val endsAt: Long) {
    fun isActiveAt(now: Long): Boolean = now in startedAt until endsAt
}

@Serializable
data class Partner(
    val sealedSecret: String,
    val recoveryHash: String,
    val recoverySalt: String,
    val pinHash: String? = null,
    val pinSalt: String? = null,
    val lastStep: Long = Long.MIN_VALUE,
    val pairedAt: Long,
) {
    val hasPin: Boolean get() = pinHash != null && pinSalt != null
}

@Serializable
data class Attempts(val failures: Int = 0, val blockedUntil: Long = 0, val lastFailureAt: Long = 0)

@Serializable
enum class IntegrityKind {
    LOCK_STARTED,
    LOCK_ENDED,
    EMERGENCY_REQUESTED,
    EMERGENCY_CANCELLED,
    EMERGENCY_USED,
    GUARDIAN_UNLOCKED,
    GUARDIAN_BREAK,
    RECOVERY_USED,
    WRONG_CODES,
    CLOCK_CHANGED,
    WEBSITE_BLOCKING_STOPPED,
    BLOCKER_STOPPED,
    PRIVATE_DNS_CHANGED,
    GUARDIAN_ADDED,
    GUARDIAN_REMOVED,
    EXAM_STARTED,
    APP_REINSTALLED,
    GUARD_BLOCKED,
    ADMIN_DISABLED,
    WATCHER_STOPPED,
    USAGE_ACCESS_OFF,
    ENGINE_CHANGED,
}

@Serializable
data class IntegrityEvent(val at: Long, val kind: IntegrityKind, val detail: String = "")
