package com.focusguard.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class Goal { DAILY_GUARD, EXAM_LOCK_IN, GUARDIAN }

@Serializable
enum class ThemeMode { DARK, LIGHT, SYSTEM }

@Serializable
enum class AppBlocking { ACCESSIBILITY, USAGE_ACCESS }

@Serializable
data class Config(
    val schemaVersion: Int = CURRENT_SCHEMA,
    val onboardingDone: Boolean = false,
    val goal: Goal? = null,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val blocklists: List<Blocklist> = emptyList(),
    val alwaysAllowed: Set<String> = emptySet(),
    val webBlocking: Boolean = true,
    val strictDns: Boolean = false,
    val focus: FocusPrefs = FocusPrefs(),
    val dynamicColor: Boolean = false,
    val hideNotifications: Boolean = false,
    val appBlocking: AppBlocking = AppBlocking.ACCESSIBILITY,
    val customDns: CustomDns = CustomDns(),
    val dnsNotice: Boolean = false,
) {
    fun blocklist(id: String): Blocklist? = blocklists.firstOrNull { it.id == id }

    fun upsert(list: Blocklist): Config =
        if (blocklists.any { it.id == list.id }) copy(blocklists = blocklists.map { if (it.id == list.id) list else it })
        else copy(blocklists = blocklists + list)

    fun remove(id: String): Config = copy(blocklists = blocklists.filterNot { it.id == id })

    fun save(list: Blocklist, newId: () -> String): Config = upsert(if (list.id.isEmpty()) list.copy(id = newId()) else list)

    fun setEnabled(id: String, enabled: Boolean): Config = blocklist(id)?.let { upsert(it.copy(enabled = enabled)) } ?: this

    val hasWebsiteRules: Boolean get() = blocklists.any { it.enabled && it.hasWebsiteRules }

    fun completeOnboarding(goal: Goal, services: Set<String>, newId: () -> String): Config {
        val withList = if (services.isEmpty() || blocklists.isNotEmpty()) this
        else upsert(Blocklist(newId(), DEFAULT_LIST_NAME, services = services))
        return withList.copy(onboardingDone = true, goal = goal)
    }

    companion object {
        const val CURRENT_SCHEMA = 2
        const val DEFAULT_LIST_NAME = "Distractions"
    }
}
