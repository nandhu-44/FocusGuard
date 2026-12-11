package com.focusguard.core.net

import com.focusguard.core.net.Fixtures.hex
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DnsTest {
    private fun parse(bytes: ByteArray): DnsParse = Dns.parseQuery(bytes, 0, bytes.size)

    private fun query(bytes: ByteArray): DnsQuery = assertIs<DnsParse.Query>(parse(bytes)).query

    private fun rcode(reply: ByteArray): Int = reply[3].toInt() and 0x0F

    @Test fun parsesARealQuery() {
        val q = query(hex(Fixtures.QUERY_DNS))
        assertEquals(0x1234, q.id)
        assertEquals("www.instagram.com", q.name)
        assertEquals(Dns.TYPE_A, q.type)
        assertEquals(35, q.questionEnd)
    }

    @Test fun lowercasesNamesAndReadsAtAnOffset() {
        val bytes = byteArrayOf(9, 9) + Fixtures.query(7, "WWW.YouTube.COM", Dns.TYPE_AAAA)
        val q = assertIs<DnsParse.Query>(Dns.parseQuery(bytes, 2, bytes.size - 2)).query
        assertEquals("www.youtube.com", q.name)
        assertEquals(Dns.TYPE_AAAA, q.type)
    }

    @Test fun rootQueriesHaveAnEmptyName() {
        assertEquals("", query(Fixtures.query(1, "", 2)).name)
    }

    @Test fun blockedAnswerIsNxdomainWithAFiveSecondSoa() {
        val q = query(hex(Fixtures.QUERY_DNS))
        val reply = Dns.blocked(q)
        assertEquals(0x12, reply[0].toInt())
        assertEquals(0x34, reply[1].toInt())
        assertEquals(0x81, reply[2].toInt() and 0xFF)
        assertEquals(0x80, reply[3].toInt() and 0xF0)
        assertEquals(Dns.RCODE_NXDOMAIN, rcode(reply))
        assertContentEquals(byteArrayOf(0, 1, 0, 0, 0, 1, 0, 0), reply.copyOfRange(4, 12))
        assertContentEquals(q.message.copyOfRange(12, 35), reply.copyOfRange(12, 35))
        assertContentEquals(byteArrayOf(0xC0.toByte(), 0x0C, 0, Dns.TYPE_SOA.toByte(), 0, 1, 0, 0, 0, 5, 0, 24), reply.copyOfRange(35, 47))
        assertContentEquals(byteArrayOf(0, 0, 0, 5), reply.copyOfRange(reply.size - 4, reply.size))
        assertTrue(Dns.clampTtls(reply.copyOf(), reply.size, 120))
    }

    @Test fun failureEchoesTheQuestion() {
        val q = query(Fixtures.query(99, "example.org"))
        val reply = Dns.failure(q)
        assertEquals(Dns.RCODE_SERVFAIL, rcode(reply))
        assertEquals(q.questionEnd, reply.size)
        assertTrue(Dns.isReplyTo(q, reply, reply.size))
    }

    @Test fun rejectsQueriesItCannotJudge() {
        val update = assertIs<DnsParse.Reject>(parse(Fixtures.query(5, "a.com", flags = 0x2800))).response
        assertEquals(Dns.RCODE_NOTIMP, rcode(update))
        assertEquals(0x28, update[2].toInt() and 0x78)
        assertEquals(Dns.RCODE_FORMERR, rcode(assertIs<DnsParse.Reject>(parse(Fixtures.query(5, "a.com", questions = 2))).response))
        val pointer = Fixtures.query(5, "a.com").copyOfRange(0, 12) + byteArrayOf(0xC0.toByte(), 0x0C, 0, 1, 0, 1)
        assertIs<DnsParse.Reject>(parse(pointer))
        val dotInLabel = Fixtures.query(5, "instagram.com").also { it[12] = 13; it[22] = '.'.code.toByte() }
        assertIs<DnsParse.Reject>(parse(dotInLabel))
        val control = Fixtures.query(5, "a.com").also { it[13] = 0x07 }
        assertIs<DnsParse.Reject>(parse(control))
        val longName = Fixtures.query(5, List(5) { "a".repeat(60) }.joinToString("."))
        assertIs<DnsParse.Reject>(parse(longName))
        val longLabel = Fixtures.query(5, "a.com").also { it[12] = 64 }
        assertIs<DnsParse.Reject>(parse(longLabel))
        assertIs<DnsParse.Reject>(parse(Fixtures.query(5, "a.com").copyOfRange(0, 18)))
        assertIs<DnsParse.Reject>(parse(Fixtures.query(5, "a.com").copyOfRange(0, 19)))
    }

    @Test fun ignoresResponsesAndRunts() {
        assertEquals(DnsParse.Ignore, parse(hex(Fixtures.RESPONSE)))
        assertEquals(DnsParse.Ignore, parse(ByteArray(11)))
        assertEquals(DnsParse.Ignore, Dns.parseQuery(ByteArray(20), 10, 20))
    }

    @Test fun matchesRepliesToTheirQuery() {
        val q = query(Fixtures.query(0xBEEF, "www.example.com"))
        val response = hex(Fixtures.RESPONSE)
        assertTrue(Dns.isReplyTo(q, response, response.size))
        assertTrue(Dns.isReplyTo(q, response.copyOf().also { it[13] = 'W'.code.toByte() }, response.size))
        assertFalse(Dns.isReplyTo(q, response.copyOf().also { it[1] = 0 }, response.size))
        assertFalse(Dns.isReplyTo(q, response.copyOf().also { it[2] = 0x01 }, response.size))
        assertFalse(Dns.isReplyTo(q, response.copyOf().also { it[14] = 'x'.code.toByte() }, response.size))
        assertFalse(Dns.isReplyTo(q, response, 20))
        assertFalse(Dns.isReplyTo(q, response, response.size + 1))
    }

    @Test fun repliesMustEchoTheExactTypeAndClass() {
        val https = Fixtures.query(0xBEEF, "www.example.com", type = 65)
        val q = query(https)
        val typeEnd = q.questionEnd - 4
        val reply = Fixtures.answer(https, 60, byteArrayOf(1, 2, 3, 4))
        assertTrue(Dns.isReplyTo(q, reply, reply.size))
        assertFalse(Dns.isReplyTo(q, reply.copyOf().also { it[typeEnd + 1] = 97 }, reply.size))
        val classA = https.copyOf().also { it[typeEnd + 3] = 65 }
        val classQuery = query(classA)
        val classReply = Fixtures.answer(classA, 60, byteArrayOf(1, 2, 3, 4))
        assertTrue(Dns.isReplyTo(classQuery, classReply, classReply.size))
        assertFalse(Dns.isReplyTo(classQuery, classReply.copyOf().also { it[typeEnd + 3] = 97 }, classReply.size))
        assertTrue(Dns.isReplyTo(q, reply.copyOf().also { it[13] = 'W'.code.toByte() }, reply.size))
    }

    @Test fun clampsTtlsThroughCompressedRecordsButNotEdns() {
        val response = hex(Fixtures.RESPONSE).also { it[it.size - 4] = 0x40 }
        assertTrue(Dns.clampTtls(response, response.size, 120))
        assertEquals(120L, response.u32(39))
        assertEquals(120L, response.u32(69))
        assertEquals(0x40, response[response.size - 4].toInt())
        val short = hex(Fixtures.RESPONSE)
        assertTrue(Dns.clampTtls(short, short.size, 100_000))
        assertEquals(3600L, short.u32(39))
    }

    @Test fun clampingRejectsTruncatedMessagesWithoutThrowing() {
        val response = hex(Fixtures.RESPONSE)
        listOf(5, 12, 20, 33, 40, 60, response.size - 3).forEach { assertFalse(Dns.clampTtls(response.copyOf(), it, 120), "length $it") }
        assertFalse(Dns.clampTtls(response, response.size + 1, 120))
        val badLabel = response.copyOf().also { it[12] = 0x80.toByte() }
        assertFalse(Dns.clampTtls(badLabel, badLabel.size, 120))
    }

    @Test fun randomMessagesNeverThrow() {
        val random = Random(11)
        val seeds = listOf(hex(Fixtures.QUERY_DNS), hex(Fixtures.RESPONSE))
        repeat(20_000) { i ->
            val bytes = if (i % 2 == 0) random.nextBytes(random.nextInt(0, 80))
            else seeds[i % 2].copyOf().also { b -> repeat(2) { b[random.nextInt(b.size)] = random.nextInt().toByte() } }
            val parsed = parse(bytes)
            if (parsed is DnsParse.Query) {
                Dns.blocked(parsed.query)
                Dns.isReplyTo(parsed.query, bytes, bytes.size)
            }
            Dns.clampTtls(bytes, bytes.size, 120)
        }
    }
}
