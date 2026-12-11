package com.focusguard.core.net

import com.focusguard.core.net.Fixtures.hex
import java.net.InetAddress
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PacketsTest {
    private fun parse(text: String): IpPacket = hex(text).let { assertNotNull(IpPacket.parse(it, it.size)) }

    @Test fun parsesAnIpv4DnsQuery() {
        val ip = parse(Fixtures.IPV4_QUERY)
        assertEquals(4, ip.version)
        assertEquals(IpProto.UDP, ip.protocol)
        assertEquals(InetAddress.getByName("10.215.173.2"), ip.dstAddress())
        val udp = assertNotNull(UdpDatagram.parse(ip))
        assertEquals(40000, udp.srcPort)
        assertEquals(53, udp.dstPort)
        assertContentEquals(hex(Fixtures.QUERY_DNS), ip.bytes.copyOfRange(udp.payloadOffset, udp.payloadOffset + udp.payloadLength))
        assertTrue(Fixtures.ipv4Valid(ip.bytes) && Fixtures.transportValid(ip))
    }

    @Test fun parsesAnIpv6DnsQuery() {
        val ip = parse(Fixtures.IPV6_QUERY)
        assertEquals(6, ip.version)
        assertEquals(40, ip.payloadOffset)
        assertEquals(InetAddress.getByName(Tunnel.DNS6), ip.dstAddress())
        assertEquals(41000, assertNotNull(UdpDatagram.parse(ip)).srcPort)
        assertTrue(Fixtures.transportValid(ip))
    }

    @Test fun buildsUdpExactlyLikeAnIndependentEncoder() {
        val ip = parse(Fixtures.IPV4_QUERY)
        val built = Packets.udp(4, ip.src, ip.dst, 40000, 53, hex(Fixtures.QUERY_DNS))
        assertContentEquals(ip.bytes.copyOfRange(20, ip.length), built.copyOfRange(20, built.size))
        assertTrue(Fixtures.ipv4Valid(built))
        val v6 = parse(Fixtures.IPV6_QUERY)
        val udp = assertNotNull(UdpDatagram.parse(v6))
        val built6 = Packets.udp(6, v6.src, v6.dst, 41000, 53, v6.bytes.copyOfRange(udp.payloadOffset, udp.payloadOffset + udp.payloadLength))
        assertContentEquals(v6.bytes.copyOf(v6.length), built6)
    }

    @Test fun resetsATcpSynWithAckOfSeqPlusOne() {
        val ip = parse(Fixtures.IPV4_SYN)
        val rstBytes = assertNotNull(Packets.tcpReset(ip, assertNotNull(TcpSegment.parse(ip))))
        val rst = assertNotNull(IpPacket.parse(rstBytes, rstBytes.size))
        val tcp = assertNotNull(TcpSegment.parse(rst))
        assertEquals(853, tcp.srcPort)
        assertEquals(40005, tcp.dstPort)
        assertEquals(0L, tcp.sequence)
        assertEquals(1001L, tcp.acknowledgement)
        assertEquals(TcpSegment.RST or TcpSegment.ACK, tcp.flags)
        assertContentEquals(ip.dst, rst.src)
        assertTrue(Fixtures.ipv4Valid(rst.bytes) && Fixtures.transportValid(rst))
    }

    @Test fun resetAcknowledgementWrapsAroundAndAckedSegmentsGetTheirAckAsSequence() {
        val ip = parse(Fixtures.IPV4_SYN_RESOLVER)
        val rst = assertNotNull(TcpSegment.parse(assertNotNull(IpPacket.parse(Packets.tcpReset(ip, assertNotNull(TcpSegment.parse(ip)))!!, 40))))
        assertEquals(0L, rst.acknowledgement)
        val acked = ip.bytes.copyOf(ip.length).also { it[33] = TcpSegment.ACK.toByte(); it[28] = 0x12; it[29] = 0x34; it[30] = 0x56; it[31] = 0x78 }
        val ackedIp = assertNotNull(IpPacket.parse(acked, acked.size))
        val reply = assertNotNull(TcpSegment.parse(assertNotNull(IpPacket.parse(Packets.tcpReset(ackedIp, assertNotNull(TcpSegment.parse(ackedIp)))!!, 40))))
        assertEquals(0x12345678L, reply.sequence)
        assertEquals(TcpSegment.RST, reply.flags)
    }

    @Test fun neverAnswersAResetWithAReset() {
        val bytes = hex(Fixtures.IPV4_SYN).also { it[33] = TcpSegment.RST.toByte() }
        val ip = assertNotNull(IpPacket.parse(bytes, bytes.size))
        assertNull(Packets.tcpReset(ip, assertNotNull(TcpSegment.parse(ip))))
    }

    @Test fun portUnreachableQuotesTheOriginalHeader() {
        val ip = parse(Fixtures.IPV4_QUIC)
        val reply = Packets.portUnreachable(ip)
        val icmp = assertNotNull(IpPacket.parse(reply, reply.size))
        assertEquals(IpProto.ICMP, icmp.protocol)
        assertEquals(3, reply[20].toInt())
        assertEquals(3, reply[21].toInt())
        assertContentEquals(ip.bytes.copyOfRange(0, 28), reply.copyOfRange(28, 56))
        assertContentEquals(ip.dst, icmp.src)
        assertTrue(Fixtures.ipv4Valid(reply) && Fixtures.transportValid(icmp))

        val v6 = hex(Fixtures.IPV6_QUERY).also { it[42] = 0x01; it[43] = 0xBB.toByte() }
        val v6Reply = Packets.portUnreachable(assertNotNull(IpPacket.parse(v6, v6.size)))
        val parsed = assertNotNull(IpPacket.parse(v6Reply, v6Reply.size))
        assertEquals(IpProto.ICMPV6, parsed.protocol)
        assertEquals(1, v6Reply[40].toInt())
        assertEquals(4, v6Reply[41].toInt())
        assertTrue(Fixtures.transportValid(parsed))
    }

    @Test fun echoReplyMirrorsTheRequest() {
        val ip = parse(Fixtures.IPV4_ECHO)
        val reply = assertNotNull(Packets.echoReply(ip))
        val parsed = assertNotNull(IpPacket.parse(reply, reply.size))
        assertEquals(0, reply[20].toInt())
        assertContentEquals(ip.bytes.copyOfRange(24, ip.length), reply.copyOfRange(24, reply.size))
        assertContentEquals(ip.dst, parsed.src)
        assertTrue(Fixtures.transportValid(parsed))
        assertNull(Packets.echoReply(parse(Fixtures.IPV4_QUERY)))
        val v6 = Packets.udp(6, Tunnel.literal(Tunnel.ADDRESS6).address, Tunnel.literal("2001:4860:4860::8888").address, 1, 2, ByteArray(8))
        val echo6 = v6.copyOf().also { it[6] = IpProto.ICMPV6.toByte(); it[40] = 128.toByte(); it[41] = 0 }
        val reply6 = assertNotNull(Packets.echoReply(assertNotNull(IpPacket.parse(echo6, echo6.size))))
        assertEquals(129, reply6[40].toInt() and 0xFF)
        assertTrue(Fixtures.transportValid(assertNotNull(IpPacket.parse(reply6, reply6.size))))
    }

    @Test fun rejectsMalformedAndFragmentedPackets() {
        val good = hex(Fixtures.IPV4_QUERY)
        assertNull(IpPacket.parse(good, 19))
        assertNull(IpPacket.parse(good, good.size + 1))
        assertNull(IpPacket.parse(good.copyOf().also { it[0] = 0x44 }, good.size))
        assertNull(IpPacket.parse(good.copyOf().also { it[0] = 0x55 }, good.size))
        assertNull(IpPacket.parse(good.copyOf().also { it[6] = 0x20 }, good.size))
        assertNull(IpPacket.parse(good.copyOf().also { it[7] = 0x01; it[6] = 0 }, good.size))
        assertNull(IpPacket.parse(good.copyOf().also { it[3] = 0x10 }, good.size))
        val badUdp = good.copyOf().also { it[24] = 0x7F }
        assertNull(UdpDatagram.parse(assertNotNull(IpPacket.parse(badUdp, badUdp.size))))
        assertNull(TcpSegment.parse(assertNotNull(IpPacket.parse(good, good.size))))
        val v6 = hex(Fixtures.IPV6_QUERY)
        assertNull(IpPacket.parse(v6, 39))
        assertNull(IpPacket.parse(v6.copyOf().also { it[6] = 44 }, v6.size))
    }

    @Test fun walksIpv6ExtensionHeaders() {
        val v6 = hex(Fixtures.IPV6_QUERY)
        val udp = v6.copyOfRange(40, v6.size)
        val hopByHop = byteArrayOf(IpProto.UDP.toByte(), 0, 1, 4, 0, 0, 0, 0)
        val payloadLength = hopByHop.size + udp.size
        val withHeader = v6.copyOfRange(0, 40).also { it[4] = (payloadLength ushr 8).toByte(); it[5] = payloadLength.toByte(); it[6] = 0 } + hopByHop + udp
        val ip = assertNotNull(IpPacket.parse(withHeader, withHeader.size))
        assertEquals(IpProto.UDP, ip.protocol)
        assertEquals(48, ip.payloadOffset)
        assertEquals(41000, assertNotNull(UdpDatagram.parse(ip)).srcPort)
        val looping = withHeader.copyOf().also { it[40] = 0 }
        assertNull(IpPacket.parse(looping, looping.size))
    }

    @Test fun randomBytesNeverThrow() {
        val random = Random(7)
        val seeds = listOf(Fixtures.IPV4_QUERY, Fixtures.IPV6_QUERY, Fixtures.IPV4_SYN, Fixtures.IPV4_ECHO).map(::hex)
        repeat(20_000) { i ->
            val bytes = if (i % 2 == 0) random.nextBytes(random.nextInt(0, 120))
            else seeds[i % seeds.size].copyOf().also { b -> repeat(3) { b[random.nextInt(b.size)] = random.nextInt().toByte() } }
            val ip = IpPacket.parse(bytes, bytes.size) ?: return@repeat
            UdpDatagram.parse(ip)
            TcpSegment.parse(ip)?.let { Packets.tcpReset(ip, it) }
            Packets.echoReply(ip)
            Packets.portUnreachable(ip)
        }
    }
}
