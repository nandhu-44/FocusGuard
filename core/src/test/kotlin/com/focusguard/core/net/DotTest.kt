package com.focusguard.core.net

import com.focusguard.core.lock.ChangeClassifier
import com.focusguard.core.model.Config
import com.focusguard.core.model.CustomDns
import com.focusguard.core.model.DotHostInput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DotTest {
    @Test fun framesCarryTheMessageLengthFirst() {
        val query = Fixtures.query(0x1234, "example.com")
        val framed = Dot.frame(query)
        assertEquals(query.size + 2, framed.size)
        assertEquals(query.size, ((framed[0].toInt() and 0xFF) shl 8) or (framed[1].toInt() and 0xFF))
        assertTrue(framed.copyOfRange(2, framed.size).contentEquals(query))
    }

    @Test fun idsAreReadAndRewrittenWithoutTouchingTheRest() {
        val query = Fixtures.query(0xBEEF, "example.com")
        assertEquals(0xBEEF, Dot.idOf(query))
        val moved = Dot.withId(query, 7)
        assertEquals(7, Dot.idOf(moved))
        assertTrue(moved.copyOfRange(2, moved.size).contentEquals(query.copyOfRange(2, query.size)))
        assertEquals(0xBEEF, Dot.idOf(query))
        assertNull(Dot.idOf(ByteArray(5)))
    }

    @Test fun pendingQueriesGetUniqueWireIdsAndExpireOnTime() {
        val pending = DotPending<String>(capacity = 3)
        val a = pending.add("a", 0x1111, deadline = 100)!!
        val b = pending.add("b", 0x1111, deadline = 200)!!
        assertTrue(a != b, "two queries with the same original id still get different wire ids")
        assertEquals(100L, pending.nextDeadline())
        assertEquals(listOf("a"), pending.expire(150).map { it.item })
        assertEquals(0x1111, pending.take(b)!!.originalId)
        assertNull(pending.take(b))
        assertTrue(pending.isEmpty())
        repeat(3) { pending.add("x$it", it, 1_000) }
        assertNull(pending.add("full", 9, 1_000), "a full queue refuses instead of growing")
        assertEquals(3, pending.drain().size)
        assertTrue(pending.isEmpty())
    }

    @Test fun failedConnectionsBackOffUpToHalfAMinute() {
        val backoff = DotBackoff()
        assertTrue(backoff.ready(0))
        backoff.failed(0)
        assertTrue(backoff.failing)
        assertFalse(backoff.ready(500))
        assertTrue(backoff.ready(1_000))
        repeat(10) { backoff.failed(1_000) }
        assertFalse(backoff.ready(1_000 + 29_999))
        assertTrue(backoff.ready(1_000 + 30_000))
        backoff.succeeded()
        assertFalse(backoff.failing)
        assertTrue(backoff.ready(0))
    }

    @Test fun serverNamesAreCheckedAndTidied() {
        assertEquals(DotHostInput.Valid("dns.example.com"), DotHostInput.parse("  DNS.Example.com. "))
        assertEquals(DotHostInput.Valid("dns.example.com"), DotHostInput.parse("tls://dns.example.com:853"))
        assertEquals(DotHostInput.Valid("abc-123.dns.example.net"), DotHostInput.parse("abc-123.dns.example.net"))
        listOf("", "192.168.1.2", "2001:db8::53", "dns.example.com:443", "localhost", "printer.local", "nodots", "bad_name.example.com", "-x.example.com", "example.123")
            .forEach { assertIs<DotHostInput.Invalid>(DotHostInput.parse(it), it) }
        assertTrue(assertIs<DotHostInput.Invalid>(DotHostInput.parse("192.168.1.2")).message.contains("field below"))
    }

    @Test fun anEncryptedServerAloneCountsAsCustomDnsAndChangingItDuringALockIsLoosening() {
        val encrypted = CustomDns(dotHost = "dns.example.com")
        assertTrue(encrypted.isSet)
        assertTrue(encrypted.encrypted)
        assertFalse(CustomDns(listOf("10.0.0.53")).encrypted)
        val before = Config(customDns = encrypted)
        assertEquals(listOf("changes your custom DNS"), ChangeClassifier.loosening(before, before.copy(customDns = CustomDns()), emptySet(), anyLock = true))
        assertTrue(ChangeClassifier.loosening(Config(), before, emptySet(), anyLock = true).isEmpty(), "turning encrypted DNS on is never loosening")
    }
}
