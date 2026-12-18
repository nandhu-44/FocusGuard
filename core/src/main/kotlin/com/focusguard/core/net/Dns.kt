package com.focusguard.core.net

class DnsQuery(
    val id: Int,
    val flags: Int,
    val name: String,
    val type: Int,
    val questionEnd: Int,
    val message: ByteArray,
)

sealed interface DnsParse {
    class Query(val query: DnsQuery) : DnsParse

    class Reject(val response: ByteArray) : DnsParse

    data object Ignore : DnsParse
}

object Dns {
    const val TYPE_A = 1
    const val TYPE_SOA = 6
    const val TYPE_AAAA = 28
    const val TYPE_OPT = 41
    const val RCODE_FORMERR = 1
    const val RCODE_SERVFAIL = 2
    const val RCODE_NXDOMAIN = 3
    const val RCODE_NOTIMP = 4
    const val NEGATIVE_TTL = 5
    const val MAX_SCHEDULED_TTL = 120

    private const val HEADER = 12
    private const val SOA_RECORD = 36
    private const val FLAG_QR = 0x8000
    private const val FLAG_RD = 0x0100
    private const val FLAG_RA = 0x0080
    private const val FLAG_TC = 0x0200
    private const val OPCODE_MASK = 0x7800
    private const val MAX_LABEL = 63
    private const val MAX_NAME = 255

    fun parseQuery(bytes: ByteArray, offset: Int, length: Int): DnsParse {
        if (length < HEADER || offset < 0 || offset + length > bytes.size) return DnsParse.Ignore
        val m = bytes.copyOfRange(offset, offset + length)
        val id = m.u16(0)
        val flags = m.u16(2)
        if (flags and FLAG_QR != 0) return DnsParse.Ignore
        if (flags and OPCODE_MASK != 0) return DnsParse.Reject(header(id, flags, RCODE_NOTIMP))
        if (m.u16(4) != 1) return DnsParse.Reject(header(id, flags, RCODE_FORMERR))
        val (name, end) = readQueryName(m, HEADER) ?: return DnsParse.Reject(header(id, flags, RCODE_FORMERR))
        if (end + 4 > m.size) return DnsParse.Reject(header(id, flags, RCODE_FORMERR))
        return DnsParse.Query(DnsQuery(id, flags, name, m.u16(end), end + 4, m))
    }

    fun blocked(query: DnsQuery): ByteArray {
        val questionLength = query.questionEnd - HEADER
        val out = responseHeader(query, RCODE_NXDOMAIN, HEADER + questionLength + SOA_RECORD)
        out.put16(8, 1)
        var o = HEADER + questionLength
        out.put16(o, 0xC00C)
        out.put16(o + 2, TYPE_SOA)
        out.put16(o + 4, 1)
        out.put32(o + 6, NEGATIVE_TTL.toLong())
        out.put16(o + 10, 24)
        o += 12
        out.put16(o, 0xC00C)
        out.put16(o + 2, 0xC00C)
        out.put32(o + 4, 1)
        out.put32(o + 8, 3600)
        out.put32(o + 12, 600)
        out.put32(o + 16, 86400)
        out.put32(o + 20, NEGATIVE_TTL.toLong())
        return out
    }

    fun failure(query: DnsQuery, rcode: Int = RCODE_SERVFAIL): ByteArray =
        responseHeader(query, rcode, query.questionEnd)

    fun truncated(query: DnsQuery): ByteArray {
        val out = responseHeader(query, 0, query.questionEnd)
        out.put16(2, out.u16(2) or FLAG_TC)
        return out
    }

    fun isReplyTo(query: DnsQuery, reply: ByteArray, length: Int): Boolean {
        if (length < query.questionEnd || length > reply.size) return false
        if (reply.u16(0) != query.id || reply.u16(2) and FLAG_QR == 0 || reply.u16(4) != 1) return false
        val nameEnd = query.questionEnd - 4
        for (i in HEADER until nameEnd) {
            if (lower(reply.u8(i)) != lower(query.message.u8(i))) return false
        }
        for (i in nameEnd until query.questionEnd) {
            if (reply[i] != query.message[i]) return false
        }
        return true
    }

    fun clampTtls(message: ByteArray, length: Int, maxTtl: Int): Boolean {
        if (length < HEADER || length > message.size) return false
        val questions = message.u16(4)
        val records = message.u16(6) + message.u16(8) + message.u16(10)
        var i = HEADER
        repeat(questions) {
            i = skipName(message, i, length) ?: return false
            i += 4
            if (i > length) return false
        }
        repeat(records) {
            i = skipName(message, i, length) ?: return false
            if (i + 10 > length) return false
            if (message.u16(i) != TYPE_OPT && message.u32(i + 4) > maxTtl) message.put32(i + 4, maxTtl.toLong())
            i += 10 + message.u16(i + 8)
            if (i > length) return false
        }
        return true
    }

    private fun responseHeader(query: DnsQuery, rcode: Int, size: Int): ByteArray {
        val out = ByteArray(size)
        out.put16(0, query.id)
        out.put16(2, FLAG_QR or (query.flags and FLAG_RD) or FLAG_RA or rcode)
        out.put16(4, 1)
        query.message.copyInto(out, HEADER, HEADER, query.questionEnd)
        return out
    }

    private fun header(id: Int, flags: Int, rcode: Int): ByteArray {
        val out = ByteArray(HEADER)
        out.put16(0, id)
        out.put16(2, FLAG_QR or (flags and (OPCODE_MASK or FLAG_RD)) or FLAG_RA or rcode)
        return out
    }

    private fun readQueryName(m: ByteArray, start: Int): Pair<String, Int>? {
        val name = StringBuilder()
        var i = start
        var wire = 1
        while (true) {
            if (i >= m.size) return null
            val length = m.u8(i)
            if (length == 0) return name.toString() to i + 1
            if (length > MAX_LABEL || i + 1 + length > m.size) return null
            wire += length + 1
            if (wire > MAX_NAME) return null
            if (name.isNotEmpty()) name.append('.')
            for (k in i + 1..i + length) {
                val c = m.u8(k)
                if (c <= 0x20 || c >= 0x7F || c == '.'.code) return null
                name.append(lower(c).toChar())
            }
            i += length + 1
        }
    }

    private fun skipName(m: ByteArray, start: Int, length: Int): Int? {
        var i = start
        while (true) {
            if (i >= length) return null
            val label = m.u8(i)
            when {
                label == 0 -> return i + 1
                label and 0xC0 == 0xC0 -> return if (i + 2 <= length) i + 2 else null
                label and 0xC0 != 0 -> return null
                else -> i += label + 1
            }
        }
    }

    private fun lower(c: Int): Int = if (c in 'A'.code..'Z'.code) c + 32 else c
}
