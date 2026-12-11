package com.focusguard.app.data

import com.focusguard.core.lock.LockMachine
import com.focusguard.core.model.Config
import com.focusguard.core.model.RuntimeState
import com.focusguard.core.policy.CompiledPolicy
import com.focusguard.core.policy.DomainPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.ZoneId

data class DomainState(
    val config: Config,
    val policy: DomainPolicy,
    val lockStrict: Boolean = false,
    val lockedWebsites: Boolean = false,
)

data class SpentLists(val day: Long? = null, val ids: Set<String> = emptySet())

private data class SystemApps(val essentials: Set<String>, val pickers: Set<String>, val launchable: Set<String>)

class PolicyRepository(
    config: Flow<Config>,
    essentials: Flow<Set<String>>,
    pickers: Flow<Set<String>>,
    installedCatalogPackages: Flow<Set<String>>,
    launchable: Flow<Set<String>>,
    runtime: Flow<RuntimeState>,
    spent: Flow<SpentLists>,
    scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val zone = MutableStateFlow(ZoneId.systemDefault())

    private val system = combine(essentials, pickers, launchable) { e, p, l -> SystemApps(e, p, l) }

    val policy: StateFlow<CompiledPolicy> =
        combine(config, system, zone, runtime) { c, apps, z, r ->
            CompiledPolicy.compile(c, apps.essentials, z, r.session, apps.launchable, apps.pickers, LockMachine.breakWindows(r, now()))
        }.stateIn(scope, SharingStarted.Eagerly, CompiledPolicy.EMPTY)

    val domain: StateFlow<DomainState?> =
        combine(config, installedCatalogPackages, zone, runtime, spent) { c, installed, z, r, sp ->
            val at = now()
            DomainState(
                config = c,
                policy = DomainPolicy.compile(c, installed, z, r.session, sp.ids, sp.day, LockMachine.breakWindows(r, at)),
                lockStrict = LockMachine.strictDns(r, at),
                lockedWebsites = LockMachine.lockedLists(r, at).any { c.blocklist(it)?.hasWebsiteRules == true } ||
                    (c.dnsProvider.filters && LockMachine.active(r, at).isNotEmpty()),
            )
        }.stateIn(scope, SharingStarted.Eagerly, null)

    fun refreshZone() {
        zone.value = ZoneId.systemDefault()
    }
}
