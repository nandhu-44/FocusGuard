package com.focusguard.core.model

import com.focusguard.core.exam.Exam
import com.focusguard.core.exam.VaultApp
import com.focusguard.core.lock.Attempts
import com.focusguard.core.lock.IntegrityEvent
import com.focusguard.core.lock.Lock
import com.focusguard.core.lock.LockBreak
import com.focusguard.core.lock.Partner
import com.focusguard.core.time.ClockAnchor
import kotlinx.serialization.Serializable

@Serializable
data class FocusSession(
    val id: String,
    val startedAt: Long,
    val endsAt: Long,
    val listIds: Set<String> = emptySet(),
    val allowedApps: Set<String>? = null,
    val goal: String = "",
) {
    val allowOnly: Boolean get() = allowedApps != null
    val window: Window get() = Window(Long.MIN_VALUE, endsAt)
    val lengthMs: Long get() = endsAt - startedAt

    fun isActiveAt(epochMs: Long): Boolean = epochMs < endsAt

    fun remainingMs(now: Long): Long = (endsAt - now).coerceAtLeast(0)

    fun focusedMs(stoppedAt: Long): Long = (minOf(stoppedAt, endsAt) - startedAt).coerceAtLeast(0)

    fun extendedBy(ms: Long, now: Long): FocusSession = copy(endsAt = (maxOf(endsAt, now) + ms).coerceAtMost(now + MAX_LENGTH_MS))

    companion object {
        const val MIN_MINUTES = 5
        const val MAX_MINUTES = 12 * 60
        const val MAX_LENGTH_MS = MAX_MINUTES * 60_000L

        fun start(
            id: String,
            now: Long,
            minutes: Int,
            listIds: Set<String>,
            allowedApps: Set<String>?,
            goal: String,
        ): FocusSession = FocusSession(
            id = id,
            startedAt = now,
            endsAt = now + minutes.coerceIn(MIN_MINUTES, MAX_MINUTES) * 60_000L,
            listIds = listIds,
            allowedApps = allowedApps,
            goal = goal.trim().take(MAX_GOAL),
        )

        const val MAX_GOAL = 60
    }
}

@Serializable
data class FocusPreset(
    val id: String,
    val name: String,
    val minutes: Int,
    val allowOnly: Boolean = false,
    val listIds: Set<String>? = null,
    val allowedApps: Set<String> = emptySet(),
    val locked: Boolean = false,
) {
    fun applyTo(prefs: FocusPrefs): FocusPrefs = prefs.copy(
        minutes = minutes.coerceIn(FocusSession.MIN_MINUTES, FocusSession.MAX_MINUTES),
        allowOnly = allowOnly,
        listIds = listIds,
        allowedApps = allowedApps,
        locked = locked,
    )

    fun matches(prefs: FocusPrefs): Boolean = applyTo(prefs) == prefs

    companion object {
        const val MAX_NAME = 24

        fun from(id: String, name: String, prefs: FocusPrefs): FocusPreset =
            FocusPreset(id, name.trim().take(MAX_NAME), prefs.minutes, prefs.allowOnly, prefs.listIds, prefs.allowedApps, prefs.locked)
    }
}

@Serializable
data class FocusPrefs(
    val minutes: Int = 45,
    val allowOnly: Boolean = false,
    val listIds: Set<String>? = null,
    val allowedApps: Set<String> = emptySet(),
    val locked: Boolean = false,
    val presets: List<FocusPreset> = emptyList(),
) {
    val canSavePreset: Boolean get() = presets.size < MAX_PRESETS

    fun withPreset(preset: FocusPreset): FocusPrefs = when {
        preset.name.isBlank() -> this
        presets.any { it.id == preset.id } -> copy(presets = presets.map { if (it.id == preset.id) preset else it })
        presets.size >= MAX_PRESETS -> this
        else -> copy(presets = presets + preset)
    }

    fun withoutPreset(id: String): FocusPrefs = copy(presets = presets.filterNot { it.id == id })

    fun renamePreset(id: String, name: String): FocusPrefs {
        val clean = name.trim().take(FocusPreset.MAX_NAME)
        if (clean.isEmpty()) return this
        return copy(presets = presets.map { if (it.id == id) it.copy(name = clean) else it })
    }

    fun apply(preset: FocusPreset): FocusPrefs = preset.applyTo(this)

    fun sessionLists(config: Config): Set<String> =
        if (allowOnly) {
            config.blocklists.filter { it.enabled && it.hasWebsiteRules }.mapTo(LinkedHashSet()) { it.id }
        } else {
            val chosen = listIds
            config.blocklists.filter { !it.isEmpty && (if (chosen == null) it.enabled else it.id in chosen) }.mapTo(LinkedHashSet()) { it.id }
        }

    fun canStart(config: Config): Boolean = allowOnly || sessionLists(config).isNotEmpty()

    companion object {
        const val MAX_PRESETS = 4
    }
}

@Serializable
data class RuntimeState(
    val schemaVersion: Int = CURRENT_SCHEMA,
    val session: FocusSession? = null,
    val locks: List<Lock> = emptyList(),
    val breaks: List<LockBreak> = emptyList(),
    val partner: Partner? = null,
    val attempts: Attempts = Attempts(),
    val clock: ClockAnchor? = null,
    val integrity: List<IntegrityEvent> = emptyList(),
    val exam: Exam? = null,
    val vault: List<VaultApp> = emptyList(),
) {
    companion object {
        const val CURRENT_SCHEMA = 1
    }
}
