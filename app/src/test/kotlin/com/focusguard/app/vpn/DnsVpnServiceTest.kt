package com.focusguard.app.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.system.OsConstants
import androidx.test.core.app.ApplicationProvider
import com.focusguard.core.net.DnsProvider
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

    @Test fun aFamilyFilterTakesOverTheUpstreamAndHandsItBack() {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val network = assertNotNull(connectivity.activeNetwork)
        val resolver = InetAddress.getByName("192.0.2.53")
        shadowOf(connectivity).setLinkProperties(network, LinkProperties().apply { setDnsServers(listOf(resolver)) })
        val service = Robolectric.buildService(DnsVpnService::class.java).create().get()
        service.useProvider(DnsProvider.CLOUDFLARE_FAMILY)
        assertEquals(DnsProvider.CLOUDFLARE_FAMILY.addresses, service.currentUpstream.servers)
        assertEquals(network, service.currentUpstream.network)
        service.useProvider(DnsProvider.NETWORK)
        assertEquals(listOf(resolver), service.currentUpstream.servers)
        service.onDestroy()
    }

    @Test fun lookupsSentToHardcodedResolversGoToTheFamilyFilterToo() {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val network = assertNotNull(connectivity.activeNetwork)
        val resolver = InetAddress.getByName("192.0.2.53")
        val google = InetAddress.getByName("8.8.8.8")
        shadowOf(connectivity).setLinkProperties(network, LinkProperties().apply { setDnsServers(listOf(resolver)) })
        val service = Robolectric.buildService(DnsVpnService::class.java).create().get()
        assertEquals(listOf(google), service.currentUpstream.serversFor(google))
        assertEquals(listOf(resolver), service.currentUpstream.serversFor(null))
        service.useProvider(DnsProvider.ADGUARD_FAMILY)
        assertEquals(DnsProvider.ADGUARD_FAMILY.addresses, service.currentUpstream.serversFor(google))
        assertEquals(DnsProvider.ADGUARD_FAMILY.addresses, service.currentUpstream.serversFor(null))
        service.useProvider(DnsProvider.NETWORK)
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
