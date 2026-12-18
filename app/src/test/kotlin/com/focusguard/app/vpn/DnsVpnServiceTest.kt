package com.focusguard.app.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.system.OsConstants
import androidx.test.core.app.ApplicationProvider
import com.focusguard.core.net.Poll
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.net.InetAddress
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DnsVpnServiceTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun theUpstreamIsKnownBeforeAnyNetworkCallbackArrives() {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val network = assertNotNull(connectivity.activeNetwork)
        val resolver = InetAddress.getByName("192.0.2.53")
        shadowOf(connectivity).setLinkProperties(network, LinkProperties().apply { setDnsServers(listOf(resolver)) })
        val service = Robolectric.buildService(DnsVpnService::class.java).create().get()
        val upstream = service.currentUpstream
        assertEquals(network, upstream.network)
        assertEquals(listOf(resolver), upstream.servers)
        service.onDestroy()
    }

    private val custom = listOf(InetAddress.getByName("192.0.2.10"), InetAddress.getByName("2001:db8::10"))

    @Test fun customDnsTakesOverTheUpstreamAndHandsItBack() {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val network = assertNotNull(connectivity.activeNetwork)
        val resolver = InetAddress.getByName("192.0.2.53")
        shadowOf(connectivity).setLinkProperties(network, LinkProperties().apply { setDnsServers(listOf(resolver)) })
        val service = Robolectric.buildService(DnsVpnService::class.java).create().get()
        service.useCustom(custom)
        assertEquals(custom, service.currentUpstream.servers)
        assertEquals(network, service.currentUpstream.network)
        service.useCustom(emptyList())
        assertEquals(listOf(resolver), service.currentUpstream.servers)
        service.onDestroy()
    }

    @Test fun encryptedDnsSendsEveryLookupOverTlsUntilItIsTurnedOff() {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val network = assertNotNull(connectivity.activeNetwork)
        val resolver = InetAddress.getByName("192.0.2.53")
        shadowOf(connectivity).setLinkProperties(network, LinkProperties().apply { setDnsServers(listOf(resolver)) })
        val service = Robolectric.buildService(DnsVpnService::class.java).create().get()
        service.useCustom(emptyList(), "dns.example.com")
        val named = assertNotNull(service.currentUpstream.dot)
        assertEquals(DotTarget("dns.example.com", emptyList(), network), named)
        assertTrue(service.currentUpstream.servers.isEmpty(), "nothing goes out as plain DNS")
        service.useCustom(custom, "dns.example.com")
        assertEquals(custom, assertNotNull(service.currentUpstream.dot).addresses)
        service.useCustom(emptyList(), null)
        assertNull(service.currentUpstream.dot)
        assertEquals(listOf(resolver), service.currentUpstream.servers)
        service.onDestroy()
    }

    @Test fun aNewEncryptedServerStartsWithoutTheOldOnesWarning() {
        val service = Robolectric.buildService(DnsVpnService::class.java).create().get()
        val controller = (context.applicationContext as com.focusguard.app.FocusGuardApp).graph.vpnController
        service.useCustom(emptyList(), "a.example.com")
        controller.onEncryptedDns(reachable = false)
        service.useCustom(emptyList(), "b.example.com")
        controller.onEncryptedDns(reachable = false)
        service.useCustom(listOf(InetAddress.getByName("192.0.2.10")), "b.example.com")
        assertFalse(controller.status.value.encryptedDnsFailing, "changing the server clears the warning until the new one is tried")
        service.onDestroy()
    }

    @Test fun lookupsSentToHardcodedResolversGoToCustomDnsToo() {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val network = assertNotNull(connectivity.activeNetwork)
        val resolver = InetAddress.getByName("192.0.2.53")
        val google = InetAddress.getByName("8.8.8.8")
        shadowOf(connectivity).setLinkProperties(network, LinkProperties().apply { setDnsServers(listOf(resolver)) })
        val service = Robolectric.buildService(DnsVpnService::class.java).create().get()
        assertEquals(listOf(google), service.currentUpstream.serversFor(google))
        assertEquals(listOf(resolver), service.currentUpstream.serversFor(null))
        service.useCustom(custom)
        assertEquals(custom, service.currentUpstream.serversFor(google))
        assertEquals(custom, service.currentUpstream.serversFor(null))
        service.useCustom(emptyList())
        assertEquals(listOf(google), service.currentUpstream.serversFor(google))
        service.onDestroy()
    }

    @Test fun aColdStartWaitsForTheConfigInsteadOfStopping() {
        val controller = Robolectric.buildService(DnsVpnService::class.java).create()
        val service = controller.get()
        service.apply(Desired.Loading)
        assertFalse(shadowOf(service).isStoppedBySelf)
        service.apply(Desired.Stop)
        assertTrue(shadowOf(service).isStoppedBySelf)
        service.onDestroy()
    }

    @Test fun pollBitsMatchAndroid() {
        assertEquals(OsConstants.POLLIN, Poll.IN)
        assertEquals(OsConstants.POLLERR, Poll.ERR)
        assertEquals(OsConstants.POLLHUP, Poll.HUP)
        assertEquals(OsConstants.POLLNVAL, Poll.NVAL)
    }
}
