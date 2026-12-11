package com.focusguard.core.policy

import com.focusguard.core.catalog.DomainRules
import com.focusguard.core.catalog.ServiceCatalog
import com.focusguard.core.model.Activation
import com.focusguard.core.model.AlwaysOn
import com.focusguard.core.model.AnyOf
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.DayUsage
import com.focusguard.core.model.Except
import com.focusguard.core.model.FocusSession
import com.focusguard.core.model.OffSchedule
import com.focusguard.core.model.OnSchedule
import com.focusguard.core.model.Timing
import com.focusguard.core.model.Timings
import com.focusguard.core.model.Window
import com.focusguard.core.net.Hosts
import java.time.ZoneId

data class DomainList(
    val listId: String,
    val listName: String,
    val timing: Timing,
    val services: Set<String>,
    val domains: Set<String>,
    val rules: DomainRules,
)

sealed interface DnsVerdict {
    data class Allow(val clampTtl: Boolean) : DnsVerdict

    data class Block(val listName: String?) : DnsVerdict
}

class DomainPolicy(
    val lists: List<DomainList>,
    private val servicesOnPhone: Set<String>,
    val zone: ZoneId,
    private val family: Boolean = false,
) {
    val isEmpty: Boolean get() = lists.isEmpty()

    fun decide(name: String, now: Long): DnsVerdict {
        val host = Hosts.canonical(name)
        if (host.isEmpty() || DnsSafety.isEssential(host)) return DnsVerdict.Allow(clampTtl = false)
        val active = activeLists(now)
        if ((family || active.isNotEmpty()) && DnsSafety.isBootstrap(host)) return DnsVerdict.Block(null)
        val owners = ServiceCatalog.sharedOwners(host)
        if (active.isNotEmpty()) {
            active.firstOrNull { it.rules.blocks(host) }?.let { return DnsVerdict.Block(it.listName) }
            if (owners != null) sharedBlocker(owners, active)?.let { return DnsVerdict.Block(it.listName) }
        }
        val scheduled = lists.any {
            it.timing != AlwaysOn && (it.rules.blocks(host) || (owners != null && it.services.any(owners::contains)))
        }
        return DnsVerdict.Allow(clampTtl = scheduled)
    }

    fun activeLists(now: Long): List<DomainList> = lists.filter { it.timing.isActiveAt(now, zone) }

    fun isActive(now: Long): Boolean = lists.any { it.timing.isActiveAt(now, zone) }

    fun activeUntil(now: Long): Long? = Timings.activeUntil(lists.map { it.timing }, now, zone)

    fun nextChangeAt(now: Long): Long? = Timings.nextChange(lists.map { it.timing }, now, zone)

    private fun sharedBlocker(owners: Set<String>, active: List<DomainList>): DomainList? {
        val blocked = active.flatMapTo(HashSet()) { it.services }
        if (owners.none(blocked::contains)) return null
        if (owners.any { it !in blocked && stillUsable(it, active) }) return null
        return active.first { list -> list.services.any(owners::contains) }
    }

    private fun stillUsable(id: String, active: List<DomainList>): Boolean {
        if (id in servicesOnPhone) return true
        val service = ServiceCatalog.byId(id) ?: return false
        return (service.domains + service.exactHosts).any { host -> active.none { it.rules.blocks(host) } }
    }

    companion object {
        val EMPTY = DomainPolicy(emptyList(), emptySet(), ZoneId.of("UTC"))

        fun compile(
            config: Config,
            installedPackages: Set<String>,
            zone: ZoneId,
            session: FocusSession? = null,
            spent: Set<String> = emptySet(),
            spentDay: Long? = null,
            breaks: Map<String, Window> = emptyMap(),
        ): DomainPolicy {
            val lists = ArrayList<DomainList>()
            for (list in config.blocklists) {
                val rules = ServiceCatalog.domainRules(list.services, list.domains)
                if (rules.isEmpty) continue
                if (list.enabled) {
                    val base = timing(list, zone, spent, spentDay)
                    val timing = breaks[list.id]?.let { Except(base, it) } ?: base
                    lists += DomainList(list.id, list.name, timing, list.services, list.domains, rules)
                }
                if (session != null && list.id in session.listIds) {
                    lists += DomainList(list.id, list.name, session.window, list.services, list.domains, rules)
                }
            }
            val kept = installedPackages + config.alwaysAllowed
            val onPhone = ServiceCatalog.services.filter { service -> service.packages.any(kept::contains) }.mapTo(HashSet()) { it.id }
            return DomainPolicy(lists, onPhone, zone, family = config.dnsProvider.filters)
        }

        private fun timing(list: Blocklist, zone: ZoneId, spent: Set<String>, spentDay: Long?): Timing = when (val activation = list.activation) {
            Activation.Always -> AlwaysOn
            is Activation.Scheduled -> OnSchedule(activation.schedule)
            is Activation.Limited -> AnyOf(
                listOfNotNull(
                    activation.limit.hours?.let(::OffSchedule),
                    spentDay?.takeIf { list.id in spent }?.let { Window.day(it, zone) },
                ),
            )
        }
    }
}

object Limits {
    fun spent(config: Config, today: DayUsage, visiting: Set<String>): Set<String> =
        config.blocklists.filter { it.enabled }.mapNotNullTo(HashSet()) { list ->
            val limit = (list.activation as? Activation.Limited)?.limit ?: return@mapNotNullTo null
            val packages = list.packages
            val timeSpent = limit.budgetMs?.let { today.usedMs(packages) >= it } == true
            val opensSpent = limit.opensPerDay?.let { today.opensOf(packages) >= it } == true && visiting.none(packages::contains)
            list.id.takeIf { timeSpent || opensSpent }
        }
}
