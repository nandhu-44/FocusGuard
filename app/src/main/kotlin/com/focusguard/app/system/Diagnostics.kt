package com.focusguard.app.system

import com.focusguard.app.ui.AppUiState
import com.focusguard.core.exam.ExamMachine
import com.focusguard.core.exam.UninstallStatus
import com.focusguard.core.lock.LockMachine
import com.focusguard.core.model.Activation

object Diagnostics {
    private const val RECENT_EVENTS = 15

    fun report(state: AppUiState, version: String, device: String, android: String): String {
        val config = state.config
        val runtime = state.runtime
        val now = state.now
        val web = state.web
        val active = LockMachine.active(runtime, now)
        val exam = ExamMachine.running(runtime, now)
        val lines = buildList {
            add("FocusGuard $version")
            add("Android $android · $device")
            add("Blocker: ${blocker(state.health)} · engine ${if (state.health.usageEngine) "usage access" else "accessibility"}")
            if (state.health.usageEngine) {
                add(
                    "Usage engine: usage access ${yes(state.health.usageAccess)} · block screen allowed ${yes(state.health.overlayAllowed)} · " +
                        "running ${yes(state.health.watcherRunning)} · polling ${yes(state.health.watcherPolling)} · notifications allowed ${yes(state.health.notificationsAllowed)} · start refused ${yes(state.health.watcherRefused)} · held back ${yes(state.health.blockHeldBack)} · battery unrestricted ${yes(state.health.batteryUnrestricted)} · " +
                        "accessibility still on ${yes(state.health.accessibilityEnabled || state.health.protectionEnabled)}",
                )
            }
            add("Notification hiding: ${on(config.hideNotifications)} · access ${yes(state.health.notificationAccess)} · running ${yes(state.health.notificationListening)}")
            add(
                "Website blocking: ${web.state.name.lowercase()} · switched ${on(config.webBlocking)} · strict ${on(web.strict)} · " +
                    "private DNS ${if (web.privateDnsHost != null) "set" else "off"} · always-on ${yes(web.alwaysOn)} · custom DNS ${if (config.customDns.isSet) "on (${config.customDns.servers.size})" else "off"} · encrypted ${yes(config.customDns.encrypted)} · encrypted failing ${yes(web.encryptedDnsFailing)} · wifi sign-in ${yes(web.captive)}",
            )
            add(
                "Lists: ${config.blocklists.size} (${config.blocklists.count { it.enabled }} on, ${config.blocklists.count { !it.enabled }} paused) · " +
                    "with sites ${config.blocklists.count { it.hasWebsiteRules }} · scheduled ${config.blocklists.count { it.activation is Activation.Scheduled }} · " +
                    "limited ${config.blocklists.count { it.activation is Activation.Limited }}",
            )
            add("Never-blocked apps: ${config.alwaysAllowed.size}")
            add("Locks: ${active.size} running · ${active.count { it.guard }} protected · ${active.count { it.endsAt == null }} open-ended · guardian ${yes(runtime.partner != null)} · uninstall shield ${yes(state.health.deviceAdmin)} · protection service ${yes(state.health.protectionOn)}")
            add(
                "Exam: " + (exam?.let { e -> "running · queue ${e.queue.size} (${e.queue.count { it.status == UninstallStatus.REMOVED }} removed) · preinstalled ${e.keep.size}" } ?: "none") +
                    " · vault ${runtime.vault.size}",
            )
            add("Focus session: ${if (state.session != null) "running" else "none"}")
            add("Theme: ${config.themeMode.name.lowercase()}${if (config.dynamicColor) " with wallpaper colors" else ""}")
            add("Blocked lookups shown: ${state.recentLookups.size}")
            add("Lock activity: ${runtime.integrity.takeLast(RECENT_EVENTS).joinToString(", ") { it.kind.name.lowercase() }.ifEmpty { "none" }}")
        }
        return lines.joinToString("\n")
    }

    private fun blocker(health: HealthState): String = when {
        !health.engineReady -> "off"
        !health.engineRunning -> "stopped"
        else -> "on"
    }

    private fun on(value: Boolean): String = if (value) "on" else "off"

    private fun yes(value: Boolean): String = if (value) "yes" else "no"
}
