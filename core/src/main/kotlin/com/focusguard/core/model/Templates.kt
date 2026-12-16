package com.focusguard.core.model

import com.focusguard.core.catalog.ServiceCatalog
import com.focusguard.core.catalog.ServiceCategory

enum class ListTemplate(val title: String) {
    NIGHT_WIND_DOWN("Night wind-down"),
    STUDY_HOURS("Study hours"),
    SOCIAL_LIMIT("Social media 30 min/day"),
}

object Templates {
    private val distractions = setOf(ServiceCategory.SOCIAL, ServiceCategory.SHORT_VIDEO, ServiceCategory.VIDEO, ServiceCategory.GAMES)
    private val social = setOf(ServiceCategory.SOCIAL, ServiceCategory.SHORT_VIDEO)

    fun categories(template: ListTemplate): Set<ServiceCategory> = when (template) {
        ListTemplate.NIGHT_WIND_DOWN, ListTemplate.STUDY_HOURS -> distractions
        ListTemplate.SOCIAL_LIMIT -> social
    }

    fun build(template: ListTemplate, installedPackages: Set<String>): Blocklist {
        val services = ServiceCatalog.services
            .filter { it.category in categories(template) && it.packages.any(installedPackages::contains) }
            .mapTo(LinkedHashSet()) { it.id }
        return Blocklist(id = "", name = listName(template), services = services, activation = activation(template))
    }

    fun listName(template: ListTemplate): String = when (template) {
        ListTemplate.NIGHT_WIND_DOWN -> "Night wind-down"
        ListTemplate.STUDY_HOURS -> "Study hours"
        ListTemplate.SOCIAL_LIMIT -> "Social media"
    }

    fun activation(template: ListTemplate): Activation = when (template) {
        ListTemplate.NIGHT_WIND_DOWN -> Activation.Scheduled(WeeklySchedule(WeeklySchedule.ALL_DAYS, listOf(TimeRange(22 * 60, 7 * 60))))
        ListTemplate.STUDY_HOURS -> Activation.Scheduled(WeeklySchedule(WeeklySchedule.WEEKDAYS, listOf(TimeRange(9 * 60, 17 * 60))))
        ListTemplate.SOCIAL_LIMIT -> Activation.Limited(DailyLimit(minutes = 30))
    }
}
