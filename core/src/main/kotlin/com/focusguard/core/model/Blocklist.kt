package com.focusguard.core.model

import com.focusguard.core.catalog.ServiceCatalog
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed interface Activation {
    @Serializable
    @SerialName("always")
    data object Always : Activation

    @Serializable
    @SerialName("schedule")
    data class Scheduled(val schedule: WeeklySchedule) : Activation

    @Serializable
    @SerialName("limit")
    data class Limited(val limit: DailyLimit) : Activation
}

@Serializable
data class DailyLimit(
    val minutes: Int? = null,
    val opens: Int? = null,
    val hours: WeeklySchedule? = null,
) {
    val budgetMs: Long? get() = minutes?.takeIf { it > 0 }?.let { it * MINUTE_MS }
    val opensPerDay: Int? get() = opens?.takeIf { it > 0 }

    val isValid: Boolean
        get() {
            val window = hours
            val hoursValid = window == null || (window.days and WeeklySchedule.ALL_DAYS != 0 && window.ranges.isNotEmpty())
            return hoursValid && (budgetMs != null || opensPerDay != null || window != null)
        }

    companion object {
        const val MINUTE_MS = 60_000L
    }
}

@Serializable
data class Blocklist(
    val id: String,
    val name: String,
    val apps: Set<String> = emptySet(),
    val services: Set<String> = emptySet(),
    val domains: Set<String> = emptySet(),
    val activation: Activation = Activation.Always,
    val enabled: Boolean = true,
) {
    val isEmpty: Boolean get() = apps.isEmpty() && services.isEmpty() && domains.isEmpty()

    val packages: Set<String> get() = apps + ServiceCatalog.packagesFor(services)

    val hasWebsiteRules: Boolean get() = domains.isNotEmpty() || services.any { ServiceCatalog.byId(it)?.appOnly == false }
}
