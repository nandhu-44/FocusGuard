package com.focusguard.core.net

import java.net.Inet4Address
import java.net.Inet6Address
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DnsProviderTest {
    private val home = Tunnel.literal("192.168.1.1")
    private val isp = listOf("203.0.113.1", "203.0.113.2", "203.0.113.3", "203.0.113.4").map(Tunnel::literal)

    @Test fun aFamilyFilterSendsLookupsToItsOwnServersIpv4First() {
        DnsProvider.entries.filter { it.filters }.forEach { provider ->
            val chosen = Upstreams.choose(provider, listOf(home))
            assertEquals(provider.servers.map(Tunnel::literal), chosen)
            assertTrue(chosen.first() is Inet4Address, "${provider.name} starts with IPv4")
            assertEquals(chosen, Upstreams.choose(provider, null))
        }
    }

    @Test fun onAnIpv6OnlyNetworkAFamilyFilterTriesIpv6First() {
        val v6Only = listOf(Tunnel.literal("2001:db8::1"), Tunnel.literal("2001:db8::2"))
        DnsProvider.entries.filter { it.filters }.forEach { provider ->
            val chosen = Upstreams.choose(provider, v6Only + Tunnel.dnsServers.filterIsInstance<Inet4Address>())
            assertEquals(provider.addresses.toSet(), chosen.toSet(), provider.name)
            assertTrue(chosen.take(2).all { it is Inet6Address }, provider.name)
            assertTrue(chosen.drop(2).all { it is Inet4Address }, provider.name)
        }
        val mixed = listOf(home, Tunnel.literal("2001:db8::1"))
        assertTrue(Upstreams.choose(DnsProvider.CLOUDFLARE_FAMILY, mixed).first() is Inet4Address)
        assertTrue(Upstreams.choose(DnsProvider.CLOUDFLARE_FAMILY, emptyList()).first() is Inet4Address)
    }

    @Test fun withoutAFilterTheNetworksOwnDnsIsUsed() {
        assertFalse(DnsProvider.NETWORK.filters)
        assertEquals(isp.take(Upstreams.MAX_NETWORK), Upstreams.choose(DnsProvider.NETWORK, isp + Tunnel.dnsServers))
        assertEquals(listOf(home), Upstreams.choose(DnsProvider.NETWORK, Tunnel.dnsServers.toList() + home))
        assertEquals(Upstreams.FALLBACK, Upstreams.choose(DnsProvider.NETWORK, emptyList()))
        assertEquals(emptyList(), Upstreams.choose(DnsProvider.NETWORK, null))
    }

    @Test fun aFamilyFilterAnswersLookupsSentToHardcodedResolvers() {
        val google = Tunnel.literal("8.8.8.8")
        val family = DnsProvider.CLOUDFLARE_FAMILY.addresses
        assertEquals(family, Upstreams.forQuery(google, family, forced = true))
        assertEquals(family, Upstreams.forQuery(null, family, forced = true))
        assertEquals(listOf(google), Upstreams.forQuery(google, isp, forced = false))
        assertEquals(isp, Upstreams.forQuery(null, isp, forced = false))
    }

    @Test fun strictModeCoversEveryFamilyResolverToo() {
        DnsProvider.entries.flatMap { it.servers }.forEach { assertTrue(Tunnel.literal(it) in Tunnel.publicResolvers, it) }
    }
}
