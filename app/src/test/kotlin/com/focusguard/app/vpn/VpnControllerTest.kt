package com.focusguard.app.vpn

import com.focusguard.core.model.CustomDns
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import androidx.test.core.app.ApplicationProvider
import com.focusguard.app.data.ConfigStore
import com.focusguard.app.data.DomainState
import com.focusguard.core.model.Activation
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.TimeRange
import com.focusguard.core.model.WeeklySchedule
import com.focusguard.core.net.BlockedLookup
import com.focusguard.core.policy.DnsVerdict
import com.focusguard.core.policy.DomainPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config as RobolectricConfig
import org.robolectric.shadows.ShadowVpnService
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@RobolectricConfig(sdk = [35])
class VpnControllerTest {
    @get:Rule val tmp = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val zone = ZoneId.systemDefault()
    private val domain = MutableStateFlow<DomainState?>(null)
    private val controller by lazy {
        VpnController(context, domain, ConfigStore(ConfigStore.createStore(tmp.root.resolve("c.json"), scope)), scope)
    }
    private val instagram = Blocklist("d", "Distractions", services = setOf("instagram"))

    @Before fun grantConsent() {
        ShadowVpnService.setPrepareResult(null)
    }

    @After fun tearDown() {
        scope.cancel()
        ShadowVpnService.reset()
    }

    private fun load(config: Config) {
        domain.value = DomainState(config, DomainPolicy.compile(config, emptySet(), zone))
        controller.sync()
    }

    private fun startedService(): Intent? = shadowOf(context as android.app.Application).nextStartedService

    private fun privateDns(host: String) {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val properties = LinkProperties()
        LinkProperties::class.java.getMethod("setPrivateDnsServerName", String::class.java).invoke(properties, host)
        shadowOf(connectivity).setLinkProperties(connectivity.activeNetwork, properties)
    }

    @Test fun nothingIsDecidedBeforeTheConfigLoads() {
        controller.sync()
        assertEquals(WebState.NO_RULES, controller.status.value.state)
        assertEquals(Desired.Loading, controller.desired.value)
    }

    @Test fun listsWithoutWebsitesNeverStartTheVpn() {
        load(Config(blocklists = listOf(Blocklist("g", "Games", services = setOf("bgmi")))))
        assertEquals(WebState.NO_RULES, controller.status.value.state)
        assertEquals(Desired.Stop, controller.desired.value)
        assertNull(startedService())
    }

    @Test fun activeWebsiteRulesStartTheTunnel() {
        load(Config(blocklists = listOf(instagram)))
        assertEquals(Desired.Run(TunnelSpec(strict = false)), controller.desired.value)
        assertEquals(WebState.STARTING, controller.status.value.state)
        assertEquals(DnsVpnService::class.java.name, startedService()?.component?.className)
        controller.onServiceStarted(alwaysOn = false)
        controller.onTunnel(up = true)
        val status = controller.status.value
        assertEquals(WebState.ON, status.state)
        assertEquals(listOf("Distractions"), status.activeLists)
        assertNull(status.until)
        assertTrue(status.consented)
        assertIs<DnsVerdict.Block>(controller.filterPolicy().decide("instagram.com", System.currentTimeMillis()))
    }

    @Test fun strictModeIsPartOfTheTunnelSpec() {
        load(Config(blocklists = listOf(instagram), strictDns = true))
        assertEquals(Desired.Run(TunnelSpec(strict = true)), controller.desired.value)
    }

    @Test fun turningWebsiteBlockingOffStopsTheTunnelAndTheFilter() {
        load(Config(blocklists = listOf(instagram), webBlocking = false))
        assertEquals(WebState.OFF, controller.status.value.state)
        assertEquals(Desired.Stop, controller.desired.value)
        assertTrue(controller.filterPolicy().isEmpty)
    }

    @Test fun missingConsentAsksForPermission() {
        ShadowVpnService.setPrepareResult(Intent("android.net.vpn.PREPARE"))
        load(Config(blocklists = listOf(instagram)))
        assertEquals(WebState.NEEDS_PERMISSION, controller.status.value.state)
        assertEquals(Desired.Stop, controller.desired.value)
    }

    @Test fun scheduledRulesWaitAndSetOneAlarmAtTheNextStart() {
        val now = System.currentTimeMillis()
        val later = java.time.Instant.ofEpochMilli(now).atZone(zone).plusHours(2)
        val start = later.hour * 60 + later.minute
        val schedule = WeeklySchedule(ranges = listOf(TimeRange(start, (start + 30) % (24 * 60))))
        load(Config(blocklists = listOf(instagram.copy(activation = Activation.Scheduled(schedule)))))
        val status = controller.status.value
        assertEquals(WebState.WAITING, status.state)
        assertEquals(Desired.Stop, controller.desired.value)
        val alarm = assertNotNull(shadowOf(context.getSystemService(AlarmManager::class.java)).peekNextScheduledAlarm())
        assertEquals(status.nextStart, alarm.triggerAtMs)
    }

    private val servers = listOf("192.0.2.10", "2001:db8::10")

    @Test fun encryptedDnsAloneRunsTheTunnelAndReportsWhenItCantConnect() {
        load(Config(customDns = CustomDns(dotHost = "dns.example.com")))
        val run = controller.desired.value as Desired.Run
        assertEquals("dns.example.com", run.spec.dotHost)
        assertTrue(controller.status.value.encryptedDns)
        assertTrue(controller.status.value.usesCustomDns)
        assertFalse(controller.status.value.encryptedDnsFailing)
        controller.onEncryptedDns(reachable = false)
        assertTrue(controller.status.value.encryptedDnsFailing)
        controller.onEncryptedDns(reachable = true)
        assertFalse(controller.status.value.encryptedDnsFailing)
    }

    @Test fun aWiFiSignInPageNeverAlsoClaimsEncryptedDnsIsDown() {
        load(Config(customDns = CustomDns(dotHost = "dns.example.com")))
        controller.onEncryptedDns(reachable = false)
        assertTrue(controller.status.value.encryptedDnsFailing)
        controller.onCaptive(true)
        assertFalse(controller.status.value.encryptedDnsFailing, "the sign-in page uses the Wi-Fi's DNS, so there's nothing to warn about")
        controller.onCaptive(false)
        assertTrue(controller.status.value.encryptedDnsFailing)
    }

    @Test fun aWiFiSignInPageIsReportedAndClears() {
        load(Config(customDns = CustomDns(servers)))
        controller.onCaptive(true)
        assertTrue(controller.status.value.captive)
        controller.onCaptive(false)
        assertFalse(controller.status.value.captive)
    }

    @Test fun customDnsRunsTheVpnEvenWithoutLists() {
        load(Config(customDns = CustomDns(servers)))
        assertEquals(Desired.Run(TunnelSpec(strict = false, custom = servers)), controller.desired.value)
        assertEquals(WebState.STARTING, controller.status.value.state)
        assertEquals(2, controller.status.value.customDns)
        controller.onServiceStarted(alwaysOn = false)
        controller.onTunnel(up = true)
        assertEquals(WebState.ON, controller.status.value.state)
        assertNull(controller.status.value.until)
        assertIs<DnsVerdict.Block>(controller.filterPolicy().decide("use-application-dns.net", System.currentTimeMillis()))
        assertIs<DnsVerdict.Allow>(controller.filterPolicy().decide("example.com", System.currentTimeMillis()))
    }

    @Test fun customDnsKeepsRunningWhileScheduledListsWait() {
        val later = java.time.Instant.ofEpochMilli(System.currentTimeMillis()).atZone(zone).plusHours(2)
        val start = later.hour * 60 + later.minute
        val schedule = WeeklySchedule(ranges = listOf(TimeRange(start, (start + 30) % (24 * 60))))
        load(Config(blocklists = listOf(instagram.copy(activation = Activation.Scheduled(schedule))), customDns = CustomDns(servers)))
        assertEquals(WebState.STARTING, controller.status.value.state)
        assertEquals(Desired.Run(TunnelSpec(strict = false, custom = servers)), controller.desired.value)
        assertTrue(controller.status.value.activeLists.isEmpty())
    }

    @Test fun turningWebsiteBlockingOffStopsCustomDnsToo() {
        load(Config(customDns = CustomDns(servers), webBlocking = false))
        assertEquals(WebState.OFF, controller.status.value.state)
        assertEquals(Desired.Stop, controller.desired.value)
    }

    @Test fun anEngineFailureStopsTheTunnelUntilRetried() {
        load(Config(blocklists = listOf(instagram)))
        controller.onServiceStarted(alwaysOn = false)
        controller.onFailed()
        assertEquals(WebState.FAILED, controller.status.value.state)
        assertEquals(Desired.Stop, controller.desired.value)
        assertTrue(controller.filterPolicy().isEmpty)
        controller.retry()
        assertEquals(Desired.Run(TunnelSpec(strict = false)), controller.desired.value)
    }

    @Test fun alwaysOnKeepsTheTunnelEvenWithoutActiveRules() {
        load(Config(blocklists = listOf(instagram), webBlocking = false))
        controller.onServiceStarted(alwaysOn = true)
        assertEquals(Desired.Run(TunnelSpec(strict = false)), controller.desired.value)
        assertTrue(controller.status.value.alwaysOn)
        controller.onServiceStopped()
        assertEquals(Desired.Stop, controller.desired.value)
    }

    @Test fun alwaysOnWithStrictPrivateDnsPassesEveryLookupThrough() {
        privateDns("dns.google")
        load(Config(blocklists = listOf(instagram), strictDns = true, customDns = CustomDns(servers)))
        assertEquals(Desired.Stop, controller.desired.value)
        controller.onServiceStarted(alwaysOn = true)
        controller.onTunnel(up = true)
        assertEquals(WebState.PRIVATE_DNS, controller.status.value.state)
        assertEquals(Desired.Run(TunnelSpec(strict = false)), controller.desired.value)
        assertTrue(controller.filterPolicy().isEmpty)
        assertIs<DnsVerdict.Allow>(controller.filterPolicy().decide("dns.google", System.currentTimeMillis()))
    }

    @Test fun alwaysOnWithWebsiteBlockingOffDropsCustomDnsAndStrictRoutes() {
        load(Config(blocklists = listOf(instagram), strictDns = true, customDns = CustomDns(servers)))
        controller.onServiceStarted(alwaysOn = true)
        controller.onTunnel(up = true)
        assertEquals(Desired.Run(TunnelSpec(strict = true, custom = servers)), controller.desired.value)
        load(Config(blocklists = listOf(instagram), strictDns = true, customDns = CustomDns(servers), webBlocking = false))
        assertEquals(WebState.OFF, controller.status.value.state)
        assertEquals(Desired.Run(TunnelSpec(strict = false)), controller.desired.value)
        assertTrue(controller.filterPolicy().isEmpty)
    }

    @Test fun alwaysOnAddsStrictRoutesOnlyWhileListsBlock() {
        val later = java.time.Instant.ofEpochMilli(System.currentTimeMillis()).atZone(zone).plusHours(2)
        val start = later.hour * 60 + later.minute
        val schedule = WeeklySchedule(ranges = listOf(TimeRange(start, (start + 30) % (24 * 60))))
        load(Config(blocklists = listOf(instagram.copy(activation = Activation.Scheduled(schedule))), strictDns = true))
        controller.onServiceStarted(alwaysOn = true)
        assertEquals(WebState.WAITING, controller.status.value.state)
        assertEquals(Desired.Run(TunnelSpec(strict = false)), controller.desired.value)
        assertFalse(controller.filterPolicy().isEmpty)
    }

    @Test fun aDisconnectFromAndroidsVpnMenuIsRespected() {
        load(Config(blocklists = listOf(instagram)))
        startedService()
        controller.onServiceStarted(alwaysOn = false)
        controller.onTunnel(up = true)
        controller.onRevoked()
        assertEquals(WebState.OFF, controller.status.value.state)
        assertEquals(Desired.Stop, controller.desired.value)
        controller.onServiceStopped()
        assertEquals(Desired.Stop, controller.desired.value)
        assertNull(startedService())
        assertTrue(controller.filterPolicy().isEmpty)
        controller.retry()
        assertEquals(Desired.Run(TunnelSpec(strict = false)), controller.desired.value)
    }

    @Test fun aRevokeUnderAlwaysOnStillReleasesTheTunnel() {
        load(Config(blocklists = listOf(instagram)))
        controller.onServiceStarted(alwaysOn = true)
        controller.onTunnel(up = true)
        controller.onRevoked()
        assertEquals(Desired.Stop, controller.desired.value)
        assertFalse(controller.status.value.alwaysOn)
        assertEquals(WebState.OFF, controller.status.value.state)
    }

    @Test fun consentFollowsAndroidsPrepareAnswer() {
        assertEquals(VpnConsent.Granted, VpnConsent.of(context))
        val ask = Intent("android.net.vpn.PREPARE")
        ShadowVpnService.setPrepareResult(ask)
        assertSame(ask, assertIs<VpnConsent.Needed>(VpnConsent.of(context)).intent)
        assertFalse(controller.hasConsent())
    }

    @Test fun recentLookupsAreKeptNewestFirst() {
        controller.recordBlocked(BlockedLookup(1, "a.com", "L"))
        controller.recordBlocked(BlockedLookup(20_000, "b.com", null))
        assertEquals(listOf("b.com", "a.com"), controller.recentLookups.value.map { it.host })
        controller.clearRecent()
        assertTrue(controller.recentLookups.value.isEmpty())
    }
}
