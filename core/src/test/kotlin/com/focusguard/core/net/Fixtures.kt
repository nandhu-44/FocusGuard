package com.focusguard.core.net

object Fixtures {
    const val QUERY_DNS = "1234010000010000000000010377777709696e7374616772616d03636f6d000001000100002904d0000000000000"
    const val IPV4_QUERY = "4500004a1c4640004011aeab0ad7ad010ad7ad029c4000350036364f" + QUERY_DNS
    const val IPV6_QUERY = "6000000000321140fdfc9a3eff0000000000000000000001fdfc9a3eff0000000000000000000002" +
        "a02800350032a2a643210100000100000000000109696e7374616772616d03636f6d00001c000100002904d0000000000000"
    const val IPV4_ALLOWED = "450000441c4640004011aeb10ad7ad010ad7ad029c41003500301bb6" +
        "004201000001000000000001076578616d706c65036f7267000001000100002904d0000000000000"
    const val IPV4_STRICT = "450000431c4640004011567c0ad7ad01080808089c420035002f14fd" +
        "7777010000010000000000010672656464697403636f6d000001000100002904d0000000000000"
    const val IPV4_STRICT_ALLOWED = "450000441c464000401164890ad7ad01010101019c4300350030d18b" +
        "004201000001000000000001076578616d706c65036f7267000001000100002904d0000000000000"
    const val IPV4_QUIC = "450000291c464000401164a40ad7ad01010101019c4401bb0015669dc0717569632d696e697469616c"
    const val IPV4_SYN = "45000028000140004006cb1d0ad7ad010ad7ad029c450355000003e8000000005002ffff9cae0000"
    const val IPV4_SYN_RESOLVER = "4500002800014000400680f50ad7ad01010101019c4601bbffffffff000000005002ffff58070000"
    const val IPV4_ECHO = "4500002400074000400172ea0ad7ad0108080808080065d0009900016162636465666768"
    const val RESPONSE = "beef8180000100020000000103777777076578616d706c6503636f6d0000010001c00c0005000100000e10" +
        "00120465646765076578616d706c65036e657400c02d000100010001518000045db8d82200002904d0000000000000"

    fun hex(text: String): ByteArray = ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    fun ByteArray.hex(): String = joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    fun query(id: Int, name: String, type: Int = Dns.TYPE_A, flags: Int = 0x0100, questions: Int = 1): ByteArray {
        val labels = name.split('.').filter { it.isNotEmpty() }
        val qname = labels.flatMap { listOf(it.length.toByte()) + it.encodeToByteArray().toList() } + 0.toByte()
        val header = byteArrayOf(
            (id ushr 8).toByte(), id.toByte(), (flags ushr 8).toByte(), flags.toByte(),
            0, questions.toByte(), 0, 0, 0, 0, 0, 0,
        )
        return header + qname.toByteArray() + byteArrayOf((type ushr 8).toByte(), type.toByte(), 0, 1)
    }

    fun answer(query: ByteArray, ttl: Long, address: ByteArray): ByteArray {
        val out = query.copyOf()
        out[2] = (out[2].toInt() or 0x80).toByte()
        out[3] = 0x80.toByte()
        out[7] = 1
        val record = byteArrayOf(0xC0.toByte(), 0x0C, 0, 1, 0, 1) +
            byteArrayOf((ttl ushr 24).toByte(), (ttl ushr 16).toByte(), (ttl ushr 8).toByte(), ttl.toByte()) +
            byteArrayOf(0, address.size.toByte()) + address
        return out + record
    }

    fun ipv4Valid(packet: ByteArray): Boolean = Checksum.fold(Checksum.sum(packet, 0, 20)) == 0

    fun transportValid(ip: IpPacket): Boolean {
        val pseudo = if (ip.protocol == IpProto.ICMP) 0L else Checksum.pseudoHeader(ip.src, ip.dst, ip.protocol, ip.payloadLength)
        return Checksum.fold(Checksum.sum(ip.bytes, ip.payloadOffset, ip.payloadLength, pseudo)) == 0
    }
}
