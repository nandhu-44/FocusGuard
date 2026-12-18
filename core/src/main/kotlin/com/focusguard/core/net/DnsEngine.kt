package com.focusguard.core.net

import com.focusguard.core.policy.DnsVerdict
import com.focusguard.core.policy.DomainPolicy
import java.net.InetAddress

class QueryContext(
    val version: Int,
    val client: ByteArray,
    val clientPort: Int,
    val server: ByteArray,
    val query: DnsQuery,
    val clampTtl: Boolean,
    val upstream: InetAddress?,
)

sealed interface TunAction {
    data object Drop : TunAction

    class Reply(val packet: ByteArray) : TunAction

    class Forward(val context: QueryContext) : TunAction
}

data class BlockedLookup(val at: Long, val host: String, val listName: String?)

class DnsEngine(
    private val dnsServers: Set<InetAddress>,
    private val strictResolvers: Set<InetAddress>,
    private val policy: () -> DomainPolicy,
    private val online: () -> Boolean,
    private val onBlocked: (BlockedLookup) -> Unit,
) {
    fun onTunPacket(bytes: ByteArray, length: Int, now: Long): TunAction {
        val ip = IpPacket.parse(bytes, length) ?: return TunAction.Drop
        val destination = ip.dstAddress()
        val resolver = when (destination) {
            in dnsServers -> null
            in strictResolvers -> destination
            else -> return TunAction.Drop
        }
        return when (ip.protocol) {
            IpProto.UDP -> udp(ip, resolver, now)
            IpProto.TCP -> TcpSegment.parse(ip)?.let { Packets.tcpReset(ip, it) }.reply()
            IpProto.ICMP, IpProto.ICMPV6 -> if (resolver != null && online()) Packets.echoReply(ip).reply() else TunAction.Drop
            else -> TunAction.Drop
        }
    }

    fun onUpstreamReply(context: QueryContext, bytes: ByteArray, length: Int): ByteArray? {
        if (!Dns.isReplyTo(context.query, bytes, length)) return null
        if (headerSize(context) + UDP_HEADER + length > Tunnel.MTU) return answer(context, Dns.truncated(context.query))
        val payload = bytes.copyOf(length)
        if (context.clampTtl) Dns.clampTtls(payload, length, Dns.MAX_SCHEDULED_TTL)
        return answer(context, payload)
    }

    fun onUpstreamFailed(context: QueryContext): ByteArray = answer(context, Dns.failure(context.query))

    private fun udp(ip: IpPacket, resolver: InetAddress?, now: Long): TunAction {
        val udp = UdpDatagram.parse(ip) ?: return TunAction.Drop
        if (udp.dstPort != DNS_PORT) return TunAction.Reply(Packets.portUnreachable(ip))
        return when (val parsed = Dns.parseQuery(ip.bytes, udp.payloadOffset, udp.payloadLength)) {
            DnsParse.Ignore -> TunAction.Drop
            is DnsParse.Reject -> TunAction.Reply(Packets.udp(ip.version, ip.dst, ip.src, DNS_PORT, udp.srcPort, parsed.response))
            is DnsParse.Query -> {
                val query = parsed.query
                when (val verdict = policy().decide(query.name, now)) {
                    is DnsVerdict.Block -> {
                        onBlocked(BlockedLookup(now, query.name, verdict.listName))
                        TunAction.Reply(Packets.udp(ip.version, ip.dst, ip.src, DNS_PORT, udp.srcPort, Dns.blocked(query)))
                    }
                    is DnsVerdict.Allow ->
                        TunAction.Forward(QueryContext(ip.version, ip.src, udp.srcPort, ip.dst, query, verdict.clampTtl, resolver))
                }
            }
        }
    }

    private fun headerSize(context: QueryContext): Int = if (context.version == 6) IPV6_HEADER else IPV4_HEADER

    private fun answer(context: QueryContext, payload: ByteArray): ByteArray =
        Packets.udp(context.version, context.server, context.client, DNS_PORT, context.clientPort, payload)

    private fun ByteArray?.reply(): TunAction = if (this == null) TunAction.Drop else TunAction.Reply(this)

    companion object {
        const val DNS_PORT = 53
        private const val IPV4_HEADER = 20
        private const val IPV6_HEADER = 40
        private const val UDP_HEADER = 8
    }
}
