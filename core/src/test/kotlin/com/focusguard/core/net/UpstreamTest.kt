package com.focusguard.core.net

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpstreamTest {
    private val a = Tunnel.literal("192.168.1.1")
    private val b = Tunnel.literal("2001:db8::53")

    @Test fun triesTheNextServerAfterARetryDelayAndGivesUpAtTheDeadline() {
        val attempts = UpstreamAttempts(listOf(a, b), 1000)
        assertEquals(a, attempts.due(1000))
        assertNull(attempts.due(1000))
        assertTrue(attempts.accepts(a))
        assertFalse(attempts.accepts(b))
        assertEquals(1000 + UpstreamAttempts.RETRY_MS, attempts.nextWakeAt())
        assertNull(attempts.due(2000))
        assertEquals(b, attempts.due(1000 + UpstreamAttempts.RETRY_MS))
        assertTrue(attempts.accepts(b))
        assertFalse(attempts.hasMoreServers())
        assertEquals(attempts.deadline, attempts.nextWakeAt())
        assertFalse(attempts.isExpired(5999))
        assertTrue(attempts.isExpired(1000 + UpstreamAttempts.TIMEOUT_MS))
    }

    @Test fun aFailedSendMakesTheNextServerDueAtOnce() {
        val attempts = UpstreamAttempts(listOf(a, b), 0)
        assertEquals(a, attempts.due(0))
        attempts.sendFailed(10)
        assertEquals(b, attempts.due(10))
        assertFalse(attempts.hasMoreServers())
        assertNull(attempts.due(UpstreamAttempts.RETRY_MS * 2))
        assertTrue(UpstreamAttempts(emptyList(), 0).isExpired(0))
        assertNull(UpstreamAttempts(listOf(a), 0).due(UpstreamAttempts.TIMEOUT_MS))
    }

    @Test fun anUpstreamSocketReportingOnlyAnErrorIsBroken() {
        assertEquals(SocketEvent.IDLE, Poll.upstream(0))
        assertEquals(SocketEvent.IDLE, Poll.upstream(0x0004))
        assertEquals(SocketEvent.READABLE, Poll.upstream(Poll.IN))
        assertEquals(SocketEvent.READABLE, Poll.upstream(Poll.IN or Poll.ERR))
        assertEquals(SocketEvent.BROKEN, Poll.upstream(Poll.ERR))
        assertEquals(SocketEvent.BROKEN, Poll.upstream(Poll.HUP))
        assertEquals(SocketEvent.BROKEN, Poll.upstream(Poll.NVAL or 0x0004))
        assertTrue(Poll.broken(Poll.IN or Poll.HUP))
        assertFalse(Poll.broken(Poll.IN))
    }

    @Test fun recentLookupsKeepTheNewestFirstAndMergeRepeats() {
        val recent = RecentLookups(capacity = 3, mergeWindowMs = 1000)
        assertTrue(recent.add(BlockedLookup(0, "a.com", "L")))
        assertFalse(recent.add(BlockedLookup(500, "a.com", "L")))
        assertEquals(listOf(BlockedLookup(500, "a.com", "L")), recent.snapshot())
        assertTrue(recent.add(BlockedLookup(2000, "a.com", "L")))
        listOf("b.com", "c.com", "d.com").forEachIndexed { i, host -> recent.add(BlockedLookup(3000L + i, host, null)) }
        assertEquals(listOf("d.com", "c.com", "b.com"), recent.snapshot().map { it.host })
        recent.clear()
        assertTrue(recent.snapshot().isEmpty())
    }

    @Test fun tunnelAddressesAreLiterals() {
        assertEquals(2, Tunnel.dnsServers.size)
        assertTrue(Tunnel.publicResolvers.size == Tunnel.PUBLIC_RESOLVERS_V4.size + Tunnel.PUBLIC_RESOLVERS_V6.size)
        assertTrue(runCatching { Tunnel.literal("dns.google") }.isFailure)
        assertTrue(runCatching { Tunnel.literal("") }.isFailure)
    }
}
