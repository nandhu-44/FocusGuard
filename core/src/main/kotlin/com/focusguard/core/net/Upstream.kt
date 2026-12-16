package com.focusguard.core.net

import java.net.Inet6Address
import java.net.InetAddress

class UpstreamAttempts(private val servers: List<InetAddress>, startedAt: Long) {
    private var sent = 0
    private var nextAt = startedAt

    val deadline: Long = startedAt + TIMEOUT_MS

    fun due(now: Long): InetAddress? {
        if (sent >= servers.size || now >= deadline || now < nextAt) return null
        nextAt = now + RETRY_MS
        return servers[sent++]
    }

    fun sendFailed(now: Long) {
        nextAt = now
    }

    fun nextWakeAt(): Long = if (sent < servers.size) minOf(nextAt, deadline) else deadline

    fun isExpired(now: Long): Boolean = now >= deadline || servers.isEmpty()

    fun hasMoreServers(): Boolean = sent < servers.size

    fun accepts(address: InetAddress): Boolean = servers.take(sent).any { it == address }

    companion object {
        const val RETRY_MS = 1500L
        const val TIMEOUT_MS = 5000L
    }
}

class RecentLookups(private val capacity: Int = 100, private val mergeWindowMs: Long = 10_000) {
    private val items = ArrayDeque<BlockedLookup>()

    @Synchronized
    fun add(item: BlockedLookup): Boolean {
        val last = items.firstOrNull()
        if (last != null && last.host == item.host && item.at - last.at in 0..mergeWindowMs) {
            items[0] = item
            return false
        }
        items.addFirst(item)
        while (items.size > capacity) items.removeLast()
        return true
    }

    @Synchronized
    fun snapshot(): List<BlockedLookup> = items.toList()

    @Synchronized
    fun clear() = items.clear()
}

enum class SocketEvent { IDLE, READABLE, BROKEN }

object Poll {
    const val IN = 0x0001
    const val ERR = 0x0008
    const val HUP = 0x0010
    const val NVAL = 0x0020
    private const val FAULT = ERR or HUP or NVAL

    fun upstream(revents: Int): SocketEvent = when {
        revents and IN != 0 -> SocketEvent.READABLE
        revents and FAULT != 0 -> SocketEvent.BROKEN
        else -> SocketEvent.IDLE
    }

    fun broken(revents: Int): Boolean = revents and FAULT != 0
}

object Upstreams {
    const val MAX_NETWORK = 3

    fun choose(custom: List<InetAddress>, network: List<InetAddress>?, captive: Boolean = false): List<InetAddress> {
        val own = network?.filterNot { it in Tunnel.dnsServers }
        return when {
            captive || custom.isEmpty() -> own?.take(MAX_NETWORK).orEmpty()
            !own.isNullOrEmpty() && own.all { it is Inet6Address } -> custom.sortedBy { it !is Inet6Address }
            else -> custom
        }
    }

    fun forced(custom: List<InetAddress>, captive: Boolean): Boolean = custom.isNotEmpty() && !captive

    fun forQuery(resolver: InetAddress?, servers: List<InetAddress>, forced: Boolean): List<InetAddress> =
        if (resolver == null || forced) servers else listOf(resolver)
}

class EmptyUpstreamGuard(private val intervalMs: Long = INTERVAL_MS) {
    private var last = Long.MIN_VALUE

    fun due(now: Long): Boolean {
        if (last != Long.MIN_VALUE && now - last in 0 until intervalMs) return false
        last = now
        return true
    }

    companion object {
        const val INTERVAL_MS = 2_000L
    }
}
