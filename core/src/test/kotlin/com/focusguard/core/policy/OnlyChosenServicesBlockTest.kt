package com.focusguard.core.policy

import com.focusguard.core.catalog.ServiceCatalog
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.FocusPrefs
import com.focusguard.core.model.FocusSession
import java.time.ZoneId
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

class OnlyChosenServicesBlockTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = 1_796_600_000_000L
    private val ids = ServiceCatalog.services.map { it.id }
    private val shared = ServiceCatalog.sharedSuffixes.keys + ServiceCatalog.sharedExact.keys

    private fun isShared(host: String) = shared.any { host == it || host.endsWith(".$it") }

    @Test fun aServiceIsBlockedOnlyWhenAListThatIsOnIncludesIt() {
        val random = Random(20261214)
        val problems = ArrayList<String>()
        repeat(400) { round ->
            val lists = (0 until random.nextInt(1, 5)).map { i ->
                Blocklist("l$i", "List $i", services = ids.shuffled(random).take(random.nextInt(1, 4)).toSet(), enabled = random.nextBoolean())
            }
            val config = Config(blocklists = lists)
            val withSession = random.nextBoolean()
            val session = if (withSession) FocusSession.start("s$round", now - 60_000, 30, FocusPrefs().sessionLists(config), null, "") else null
            val domains = DomainPolicy.compile(config, emptySet(), zone, session)
            val apps = CompiledPolicy.compile(config, emptySet(), zone, session)
            val chosen = lists.filter { it.enabled }.flatMapTo(HashSet()) { it.services }
            for (host in ServiceCatalog.sharedSuffixes.keys + ServiceCatalog.sharedExact.keys) {
                val owners = ServiceCatalog.sharedOwners(host).orEmpty()
                val blocked = domains.decide(host, now) is DnsVerdict.Block
                val want = owners.all { it in chosen }
                if (blocked != want) problems += "round $round session=$withSession: shared $host owned by $owners blocked=$blocked, wanted $want; chosen=$chosen"
            }
            for (service in ServiceCatalog.services) {
                val want = service.id in chosen
                for (domain in service.domains + service.exactHosts) {
                    if (isShared(domain) || DnsSafety.isEssential(domain) || DnsSafety.isBootstrap(domain)) continue
                    val blocked = domains.decide(domain, now) is DnsVerdict.Block
                    if (blocked != want) problems += "round $round session=$withSession: $domain of ${service.id} blocked=$blocked, wanted $want; lists=${lists.map { "${it.id}${if (it.enabled) "" else "(paused)"}=${it.services}" }}"
                }
                for (pkg in service.packages) {
                    val blocked = apps.decide(pkg, now) is Verdict.Block
                    if (blocked != want) problems += "round $round session=$withSession: app $pkg of ${service.id} blocked=$blocked, wanted $want"
                }
            }
        }
        assertTrue(problems.isEmpty(), problems.take(8).joinToString("\n") + "\n(${problems.size} problems)")
    }
}
