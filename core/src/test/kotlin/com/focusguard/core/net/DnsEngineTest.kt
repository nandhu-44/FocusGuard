package com.focusguard.core.net

import com.focusguard.core.model.Activation
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.TimeRange
import com.focusguard.core.model.WeeklySchedule
import com.focusguard.core.net.Fixtures.hex
import com.focusguard.core.policy.DomainPolicy
import java.net.InetAddress
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DnsEngineTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(h: Int) = ZonedDateTime.of(LocalDateTime.of(2026, 12, 7, h, 0), zone).toInstant().toEpochMilli()

    private val config = Config(
        blocklists = listOf(
            Blocklist("d", "Distractions", services = setOf("instagram"), domains = setOf("example.net")),
            Blocklist("w", "Work", services = setOf("reddit"), activation = Activation.Scheduled(WeeklySchedule(ranges = listOf(TimeRange(9 * 60, 17 * 60))))),
        ),
    )
    private val policy = DomainPolicy.compile(config, emptySet(), zone)
    private val blocked = mutableListOf<BlockedLookup>()
    private var online = true

    private fun engine(strict: Boolean) = DnsEngine(
        Tunnel.dnsServers,
        if (strict) Tunnel.publicResolvers else emptySet(),
        { policy },
        { online },
        { blocked += it },
    )

    private fun send(engine: DnsEngine, packet: String, time: Long = at(12)): TunAction = hex(packet).let { engine.onTunPacket(it, it.size, time) }

    private fun reply(action: TunAction): IpPacket {
        val bytes = assertIs<TunAction.Reply>(action).packet
        return assertNotNull(IpPacket.parse(bytes, bytes.size)).also { assertTrue(Fixtures.transportValid(it)) }
    }

    private fun dnsPayload(ip: IpPacket): ByteArray {
        val udp = assertNotNull(UdpDatagram.parse(ip))
        assertEquals(53, udp.srcPort)
        return ip.bytes.copyOfRange(udp.payloadOffset, udp.payloadOffset + udp.payloadLength)
    }

    @Test fun blockedLookupGetsAnInstantNxdomainFromTheTunnelAddress() {
        val ip = reply(send(engine(false), Fixtures.IPV4_QUERY))
        assertEquals(InetAddress.getByName(Tunnel.DNS4), InetAddress.getByAddress(ip.src))
        assertEquals(40000, assertNotNull(UdpDatagram.parse(ip)).dstPort)
        val dns = dnsPayload(ip)
        assertEquals(Dns.RCODE_NXDOMAIN, dns[3].toInt() and 0x0F)
        assertTrue(Fixtures.ipv4Valid(ip.bytes))
        assertEquals(listOf(BlockedLookup(at(12), "www.instagram.com", "Distractions")), blocked)
    }

    @Test fun blocksOverIpv6Too() {
        val ip = reply(send(engine(false), Fixtures.IPV6_QUERY))
        assertEquals(6, ip.version)
        assertEquals(Dns.RCODE_NXDOMAIN, dnsPayload(ip)[3].toInt() and 0x0F)
    }

    @Test fun allowedLookupIsForwardedAndTheReplyComesBackFromTheTunnelAddress() {
        val engine = engine(false)
        val context = assertIs<TunAction.Forward>(send(engine, Fixtures.IPV4_ALLOWED)).context
        assertNull(context.upstream)
        assertFalse(context.clampTtl)
        assertEquals("example.org", context.query.name)
        val answer = Fixtures.answer(context.query.message, 3600, byteArrayOf(93, 184.toByte(), 216.toByte(), 34))
        val ip = assertNotNull(engine.onUpstreamReply(context, answer, answer.size)).let { assertNotNull(IpPacket.parse(it, it.size)) }
        assertEquals(40001, assertNotNull(UdpDatagram.parse(ip)).dstPort)
        assertEquals(InetAddress.getByName(Tunnel.DNS4), InetAddress.getByAddress(ip.src))
        assertContentEquals(answer, dnsPayload(ip))
        assertNull(engine.onUpstreamReply(context, answer.copyOf().also { it[1] = 0 }, answer.size))
        val failed = engine.onUpstreamFailed(context)
        assertEquals(Dns.RCODE_SERVFAIL, dnsPayload(assertNotNull(IpPacket.parse(failed, failed.size)))[3].toInt() and 0x0F)
        assertTrue(blocked.isEmpty())
    }

    @Test fun aReplyTooBigForTheTunnelComesBackTruncatedSoTheAppRetriesOverTcp() {
        val engine = engine(false)
        val context = assertIs<TunAction.Forward>(send(engine, Fixtures.IPV4_ALLOWED)).context
        val big = Fixtures.answer(context.query.message, 60, ByteArray(2_000) { 7 })
        val packet = assertNotNull(engine.onUpstreamReply(context, big, big.size))
        assertTrue(packet.size <= Tunnel.MTU, "never larger than the tunnel can carry")
        val payload = dnsPayload(assertNotNull(IpPacket.parse(packet, packet.size)))
        assertTrue(payload[2].toInt() and 0x02 != 0, "the truncated bit is set")
        assertEquals(context.query.questionEnd, payload.size, "header and question only")
        assertTrue(Dns.isReplyTo(context.query, payload, payload.size))
        val fits = Fixtures.answer(context.query.message, 60, ByteArray(1_400 - 28 - context.query.message.size - 16) { 7 })
        val whole = assertNotNull(engine.onUpstreamReply(context, fits, fits.size))
        assertEquals(fits.size, dnsPayload(assertNotNull(IpPacket.parse(whole, whole.size))).size, "replies that fit are untouched")
    }

    @Test fun tunnelAddressesAreParsedWithoutAnyLookup() {
        assertEquals(InetAddress.getByAddress(byteArrayOf(10, 215.toByte(), 173.toByte(), 1)), Tunnel.literal(Tunnel.ADDRESS4))
        kotlin.test.assertFailsWith<IllegalArgumentException> { Tunnel.literal("dns.example.com") }
    }

    @Test fun scheduledDomainsAreBlockedOnlyInsideTheScheduleAndCachedBrieflyOutsideIt() {
        val query = Fixtures.query(9, "www.reddit.com")
        val packet = Packets.udp(4, Tunnel.literal(Tunnel.ADDRESS4).address, Tunnel.literal(Tunnel.DNS4).address, 5000, 53, query)
        val engine = engine(false)
        assertIs<TunAction.Reply>(engine.onTunPacket(packet, packet.size, at(10)))
        val context = assertIs<TunAction.Forward>(engine.onTunPacket(packet, packet.size, at(18))).context
        assertTrue(context.clampTtl)
        val answer = Fixtures.answer(context.query.message, 86_400, byteArrayOf(1, 2, 3, 4))
        val forwarded = dnsPayload(assertNotNull(engine.onUpstreamReply(context, answer, answer.size)).let { assertNotNull(IpPacket.parse(it, it.size)) })
        assertEquals(Dns.MAX_SCHEDULED_TTL.toLong(), forwarded.u32(forwarded.size - 10))
    }

    @Test fun strictModeAnswersFromTheResolverTheAppAsked() {
        val engine = engine(true)
        val ip = reply(send(engine, Fixtures.IPV4_STRICT, at(10)))
        assertEquals(InetAddress.getByName("8.8.8.8"), InetAddress.getByAddress(ip.src))
        assertEquals(Dns.RCODE_NXDOMAIN, dnsPayload(ip)[3].toInt() and 0x0F)
        val context = assertIs<TunAction.Forward>(send(engine, Fixtures.IPV4_STRICT_ALLOWED)).context
        assertEquals(InetAddress.getByName("1.1.1.1"), context.upstream)
        val answer = Fixtures.answer(context.query.message, 60, byteArrayOf(1, 1, 1, 1))
        val back = assertNotNull(engine.onUpstreamReply(context, answer, answer.size)).let { assertNotNull(IpPacket.parse(it, it.size)) }
        assertEquals(InetAddress.getByName("1.1.1.1"), InetAddress.getByAddress(back.src))
    }

    @Test fun strictModeRefusesEncryptedDnsToPublicResolvers() {
        val engine = engine(true)
        val unreachable = reply(send(engine, Fixtures.IPV4_QUIC))
        assertEquals(IpProto.ICMP, unreachable.protocol)
        val rst = reply(send(engine, Fixtures.IPV4_SYN_RESOLVER))
        assertEquals(TcpSegment.RST or TcpSegment.ACK, assertNotNull(TcpSegment.parse(rst)).flags)
        assertEquals(IpProto.ICMP, reply(send(engine, Fixtures.IPV4_ECHO)).protocol)
        online = false
        assertEquals(TunAction.Drop, send(engine, Fixtures.IPV4_ECHO))
    }

    @Test fun withoutStrictModeResolverTrafficIsNotOurs() {
        val engine = engine(false)
        listOf(Fixtures.IPV4_STRICT, Fixtures.IPV4_QUIC, Fixtures.IPV4_SYN_RESOLVER, Fixtures.IPV4_ECHO)
            .forEach { assertEquals(TunAction.Drop, send(engine, it)) }
    }

    @Test fun tcpToTheTunnelResolverIsResetSoTheSystemFallsBackToUdp() {
        val rst = reply(send(engine(false), Fixtures.IPV4_SYN))
        assertEquals(1001L, assertNotNull(TcpSegment.parse(rst)).acknowledgement)
    }

    @Test fun encryptedDnsBootstrapNamesAreBlockedWhileListsAreActive() {
        listOf("dns.google", "mozilla.cloudflare-dns.com", "use-application-dns.net").forEach { name ->
            val packet = Packets.udp(4, Tunnel.literal(Tunnel.ADDRESS4).address, Tunnel.literal(Tunnel.DNS4).address, 5001, 53, Fixtures.query(3, name))
            reply(engine(false).onTunPacket(packet, packet.size, at(12)))
        }
        assertEquals(listOf(null, null, null), blocked.map { it.listName })
    }

    @Test fun malformedQueriesGetAnErrorAndJunkIsDropped() {
        val bad = Fixtures.query(4, "a.com", questions = 2)
        val packet = Packets.udp(4, Tunnel.literal(Tunnel.ADDRESS4).address, Tunnel.literal(Tunnel.DNS4).address, 5002, 53, bad)
        assertEquals(Dns.RCODE_FORMERR, dnsPayload(reply(engine(false).onTunPacket(packet, packet.size, at(12))))[3].toInt() and 0x0F)
        val response = Packets.udp(4, Tunnel.literal(Tunnel.ADDRESS4).address, Tunnel.literal(Tunnel.DNS4).address, 5003, 53, hex(Fixtures.RESPONSE))
        assertEquals(TunAction.Drop, engine(false).onTunPacket(response, response.size, at(12)))
        val elsewhere = Packets.udp(4, Tunnel.literal(Tunnel.ADDRESS4).address, Tunnel.literal("192.0.2.9").address, 5004, 53, Fixtures.query(1, "a.com"))
        assertEquals(TunAction.Drop, engine(true).onTunPacket(elsewhere, elsewhere.size, at(12)))
        assertEquals(TunAction.Drop, engine(false).onTunPacket(ByteArray(3), 3, at(12)))
    }

    @Test fun randomPacketsNeverThrow() {
        val random = Random(3)
        val engine = engine(true)
        val seeds = listOf(Fixtures.IPV4_QUERY, Fixtures.IPV6_QUERY, Fixtures.IPV4_STRICT, Fixtures.IPV4_SYN, Fixtures.IPV4_ECHO, Fixtures.IPV4_QUIC).map(::hex)
        repeat(20_000) { i ->
            val bytes = seeds[i % seeds.size].copyOf().also { b -> repeat(1 + i % 3) { b[random.nextInt(b.size)] = random.nextInt().toByte() } }
            val action = engine.onTunPacket(bytes, bytes.size, at(12))
            if (action is TunAction.Forward) engine.onUpstreamReply(action.context, bytes, bytes.size)
        }
    }
}
