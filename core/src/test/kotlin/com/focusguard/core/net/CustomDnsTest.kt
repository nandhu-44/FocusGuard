package com.focusguard.core.net

import com.focusguard.core.model.Config
import com.focusguard.core.model.ConfigMigrations
import com.focusguard.core.model.CustomDns
import com.focusguard.core.model.CustomDnsInput
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CustomDnsTest {
    private val home = IpLiteral.parse("192.168.1.1")!!
    private val isp = listOf("203.0.113.1", "203.0.113.2", "203.0.113.3", "203.0.113.4").map { IpLiteral.parse(it)!! }
    private val custom = listOf("9.9.9.9", "2620:fe::fe").map { IpLiteral.parse(it)!! }
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

    @Test fun literalsParseWithoutEverLookingAnythingUp() {
        assertEquals(InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 1)), IpLiteral.parse(" 192.168.1.1 "))
        assertIs<Inet6Address>(IpLiteral.parse("2606:4700:4700::1111"))
        assertIs<Inet6Address>(IpLiteral.parse("[2001:db8::53]"))
        listOf("[1.1.1.1", "1.1.1.1]", "[2001:db8::53", "[[2001:db8::53]]").forEach { assertEquals(null, IpLiteral.parse(it), it) }
        assertIs<Inet6Address>(IpLiteral.parse("::1"))
        assertIs<Inet4Address>(IpLiteral.parse("::ffff:10.0.0.1"))
        assertEquals(IpLiteral.parse("2001:db8:0:0:0:0:0:1"), IpLiteral.parse("2001:DB8::1"))
        listOf(
            "", "999.1.1.1", "1.2.3", "1.2.3.4.5", "01.2.3.4", "one.one.one.one", "dns.quad9.net", "localhost", "abc.de", "1:2:3:4:5:6:7:8:9",
            "1::2::3", "12345::1", ":1", "1:", "1.2.3.4::", "fe80::1%wlan0", "g::1", "1.2.3.4:53",
        ).forEach { assertNull(IpLiteral.parse(it), it) }
    }

    @Test fun inputAcceptsUpToFourAddressesAndTidiesThem() {
        val result = CustomDnsInput.parse("  192.168.1.2, [2001:DB8::53]\n9.9.9.9 192.168.1.2 ")
        assertEquals(CustomDnsInput.Valid(listOf("192.168.1.2", "2001:db8::53", "9.9.9.9")), result)
        assertEquals(CustomDnsInput.Valid(emptyList()), CustomDnsInput.parse("   "))
        assertIs<CustomDnsInput.Invalid>(CustomDnsInput.parse("1.1.1.1 1.0.0.1 9.9.9.9 8.8.8.8 4.4.4.4"))
    }

    @Test fun namesAndAddressesThatCannotBeServersAreRefused() {
        val name = CustomDnsInput.parse("one.one.one.one")
        assertIs<CustomDnsInput.Invalid>(name)
        assertTrue(name.message.contains("IP address"))
        listOf("0.0.0.0", "::", "127.0.0.1", "::1", "224.0.0.251", "ff02::fb", "169.254.1.1", "fe80::1", "255.255.255.255", Tunnel.DNS4, Tunnel.DNS6, Tunnel.ADDRESS4, Tunnel.ADDRESS6)
            .forEach { assertIs<CustomDnsInput.Invalid>(CustomDnsInput.parse(it), it) }
        assertIs<CustomDnsInput.Valid>(CustomDnsInput.parse("10.0.0.53"))
    }

    @Test fun customDnsIsUsedIpv4FirstExceptOnIpv6OnlyNetworks() {
        assertEquals(custom, Upstreams.choose(custom, listOf(home)))
        assertEquals(custom, Upstreams.choose(custom, null))
        val v6Only = listOf(IpLiteral.parse("2001:db8::1")!!) + Tunnel.dnsServers.filterIsInstance<Inet4Address>()
        assertTrue(Upstreams.choose(custom, v6Only).first() is Inet6Address)
    }

    @Test fun withoutCustomDnsTheNetworksOwnServersAreUsedAndNothingElse() {
        assertEquals(isp.take(Upstreams.MAX_NETWORK), Upstreams.choose(emptyList(), isp + Tunnel.dnsServers))
        assertEquals(listOf(home), Upstreams.choose(emptyList(), Tunnel.dnsServers.toList() + home))
        assertEquals(emptyList(), Upstreams.choose(emptyList(), emptyList()))
        assertEquals(emptyList(), Upstreams.choose(emptyList(), null))
    }

    @Test fun aWiFiLoginPageUsesTheNetworksDnsUntilItClears() {
        assertEquals(listOf(home), Upstreams.choose(custom, listOf(home), captive = true))
        assertFalse(Upstreams.forced(custom, captive = true))
        assertEquals(custom, Upstreams.choose(custom, listOf(home), captive = false))
        assertTrue(Upstreams.forced(custom, captive = false))
        assertFalse(Upstreams.forced(emptyList(), captive = false))
    }

    @Test fun lookupsSentToAnyResolverGoToCustomDnsEvenWhenItIsAStrictModeResolver() {
        val strictRouted = IpLiteral.parse("1.1.1.1")!!
        assertTrue(strictRouted in Tunnel.publicResolvers)
        val ownChoice = listOf(strictRouted)
        assertEquals(ownChoice, Upstreams.forQuery(strictRouted, ownChoice, forced = Upstreams.forced(ownChoice, captive = false)))
        assertEquals(ownChoice, Upstreams.forQuery(IpLiteral.parse("8.8.8.8"), ownChoice, forced = true))
        assertEquals(listOf(strictRouted), Upstreams.forQuery(strictRouted, isp, forced = false))
        assertEquals(isp, Upstreams.forQuery(null, isp, forced = false))
    }

    @Test fun anEmptyUpstreamIsRecheckedAtMostEveryTwoSeconds() {
        val guard = EmptyUpstreamGuard()
        assertTrue(guard.due(10_000))
        assertFalse(guard.due(10_500))
        assertFalse(guard.due(11_999))
        assertTrue(guard.due(12_000))
        assertTrue(guard.due(5_000))
    }

    private fun legacy(provider: String, locked: Boolean = false): JsonObject = json.parseToJsonElement(
        """{"schemaVersion":1,"onboardingDone":true,"webBlocking":true,"strictDns":$locked,"dnsProvider":"$provider",""" +
            """"blocklists":[{"id":"a","name":"A","services":["instagram"]}]}""",
    ).jsonObject

    @Test fun everyFamilyPresetMigratesToTheSameServersAsCustomDns() {
        val expected = mapOf(
            "CLOUDFLARE_FAMILY" to listOf("1.1.1.3", "1.0.0.3", "2606:4700:4700::1113", "2606:4700:4700::1003"),
            "CLEANBROWSING_FAMILY" to listOf("185.228.168.168", "185.228.169.168", "2a0d:2a00:1::", "2a0d:2a00:2::"),
            "ADGUARD_FAMILY" to listOf("94.140.14.15", "94.140.15.16", "2a10:50c0::bad1:ff", "2a10:50c0::bad2:ff"),
        )
        expected.forEach { (provider, servers) ->
            listOf(false, true).forEach { locked ->
                val config = json.decodeFromJsonElement(Config.serializer(), ConfigMigrations.migrate(legacy(provider, locked)))
                assertEquals(CustomDns(servers), config.customDns, provider)
                assertTrue(config.dnsNotice)
                assertEquals(Config.CURRENT_SCHEMA, config.schemaVersion)
                assertEquals(locked, config.strictDns)
                assertEquals(setOf("instagram"), config.blocklists.single().services)
                assertTrue(config.customDns.addresses.size == servers.size, "every migrated address parses")
            }
        }
    }

    @Test fun noPresetMigratesToNoCustomDnsAndNoNotice() {
        listOf("NETWORK", "SOMETHING_ELSE").forEach { provider ->
            val config = json.decodeFromJsonElement(Config.serializer(), ConfigMigrations.migrate(legacy(provider)))
            assertFalse(config.customDns.isSet, provider)
            assertFalse(config.dnsNotice)
        }
    }

    @Test fun migrationRunsOnceAndLeavesNewConfigsAlone() {
        val once = ConfigMigrations.migrate(legacy("ADGUARD_FAMILY"))
        assertEquals(once, ConfigMigrations.migrate(once))
        val current = json.encodeToJsonElement(Config.serializer(), Config(customDns = CustomDns(listOf("10.0.0.53")))).jsonObject
        assertEquals(current, ConfigMigrations.migrate(current))
        assertFalse("dnsProvider" in once)
    }
}
