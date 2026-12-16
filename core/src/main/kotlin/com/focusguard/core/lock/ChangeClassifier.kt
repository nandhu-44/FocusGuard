package com.focusguard.core.lock

import com.focusguard.core.catalog.ServiceCatalog
import com.focusguard.core.model.Activation
import com.focusguard.core.model.AppBlocking
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.DailyLimit

object ChangeClassifier {
    fun loosening(before: Config, after: Config, lockedLists: Set<String>, anyLock: Boolean, protectedLock: Boolean = false, engineReady: Boolean = true): List<String> {
        val reasons = ArrayList<String>()
        for (id in lockedLists) {
            val old = before.blocklist(id) ?: continue
            val new = after.blocklist(id)
            if (new == null) {
                reasons += "deletes \"${old.name}\""
                continue
            }
            if (old.enabled && !new.enabled) reasons += "pauses \"${old.name}\""
            val removed = removedTargets(old, new)
            if (removed.isNotEmpty()) reasons += "removes ${removed.joinToString(", ")} from \"${old.name}\""
            if (weaker(old.activation, new.activation)) reasons += "makes \"${old.name}\" block less"
        }
        if (anyLock) {
            if (!before.alwaysAllowed.containsAll(after.alwaysAllowed)) reasons += "adds apps that are never blocked"
            val lockedSites = lockedLists.any { before.blocklist(it)?.hasWebsiteRules == true }
            if (before.webBlocking && !after.webBlocking && (lockedSites || before.customDns.isSet)) reasons += "turns website blocking off"
            if (before.customDns.isSet && after.customDns != before.customDns) reasons += "changes your custom DNS"
            if (before.hideNotifications && !after.hideNotifications) reasons += "stops hiding notifications from blocked apps"
        }
        if (before.appBlocking != after.appBlocking) {
            if (protectedLock && after.appBlocking == AppBlocking.USAGE_ACCESS) {
                reasons += "switches app blocking to Usage access, which can't protect FocusGuard's settings"
            } else if (anyLock && !engineReady) {
                reasons += "switches app blocking to ${engineName(after.appBlocking)} before it's set up, which stops blocking apps"
            }
        }
        return reasons
    }

    private fun engineName(engine: AppBlocking): String = when (engine) {
        AppBlocking.ACCESSIBILITY -> "Accessibility"
        AppBlocking.USAGE_ACCESS -> "Usage access"
    }

    fun weaker(before: Activation, after: Activation): Boolean = when {
        after == Activation.Always -> false
        before == Activation.Always -> true
        before is Activation.Scheduled && after is Activation.Scheduled -> !after.schedule.covers(before.schedule)
        before is Activation.Limited && after is Activation.Limited -> looser(before.limit, after.limit)
        else -> true
    }

    fun looser(before: DailyLimit, after: DailyLimit): Boolean {
        val budget = before.budgetMs?.let { old -> after.budgetMs.let { it == null || it > old } } == true
        val opens = before.opensPerDay?.let { old -> after.opensPerDay.let { it == null || it > old } } == true
        val hours = before.hours?.let { old -> after.hours.let { it == null || !old.covers(it) } } == true
        return budget || opens || hours
    }

    private fun removedTargets(old: Blocklist, new: Blocklist): List<String> = buildList {
        (old.services - new.services).forEach { add(ServiceCatalog.byId(it)?.name ?: it) }
        if (!new.apps.containsAll(old.apps)) add("apps")
        (old.domains - new.domains).forEach(::add)
    }
}
