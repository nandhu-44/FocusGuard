package com.focusguard.core.net

import java.net.InetAddress

object IpProto {
    const val ICMP = 1
    const val TCP = 6
    const val UDP = 17
    const val ICMPV6 = 58
}

internal fun ByteArray.u8(i: Int): Int = this[i].toInt() and 0xFF

internal fun ByteArray.u16(i: Int): Int = (u8(i) shl 8) or u8(i + 1)

internal fun ByteArray.u32(i: Int): Long = (u16(i).toLong() shl 16) or u16(i + 2).toLong()

internal fun ByteArray.put16(i: Int, value: Int) {
    this[i] = (value ushr 8).toByte()
    this[i + 1] = value.toByte()
}

internal fun ByteArray.put32(i: Int, value: Long) {
    put16(i, (value ushr 16).toInt() and 0xFFFF)
    put16(i + 2, value.toInt() and 0xFFFF)
}

object Checksum {
    fun sum(data: ByteArray, offset: Int, length: Int, initial: Long = 0): Long {
        var total = initial
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            total += data.u16(i)
            i += 2
        }
        if (i < end) total += data.u8(i) shl 8
        return total
    }

    fun fold(sum: Long): Int {
        var total = sum
        while (total ushr 16 != 0L) total = (total and 0xFFFF) + (total ushr 16)
        return (total.inv() and 0xFFFF).toInt()
    }

    fun pseudoHeader(src: ByteArray, dst: ByteArray, protocol: Int, length: Int): Long =
        sum(src, 0, src.size) + sum(dst, 0, dst.size) + protocol + (length ushr 16) + (length and 0xFFFF)
}

class IpPacket private constructor(
    val bytes: ByteArray,
    val length: Int,
    val version: Int,
    val protocol: Int,
    val payloadOffset: Int,
    val src: ByteArray,
    val dst: ByteArray,
) {
    val payloadLength: Int get() = length - payloadOffset

    fun dstAddress(): InetAddress = InetAddress.getByAddress(dst)

    companion object {
        private const val MAX_EXTENSION_HEADERS = 8

        fun parse(bytes: ByteArray, length: Int): IpPacket? {
            if (length < 1 || length > bytes.size) return null
            return when (bytes.u8(0) ushr 4) {
                4 -> parse4(bytes, length)
                6 -> parse6(bytes, length)
                else -> null
            }
        }

        private fun parse4(b: ByteArray, length: Int): IpPacket? {
            if (length < 20) return null
            val headerLength = (b.u8(0) and 0x0F) * 4
            val total = b.u16(2)
            if (headerLength < 20 || total < headerLength || total > length) return null
            if (b.u16(6) and 0x3FFF != 0) return null
            return IpPacket(b, total, 4, b.u8(9), headerLength, b.copyOfRange(12, 16), b.copyOfRange(16, 20))
        }

        private fun parse6(b: ByteArray, length: Int): IpPacket? {
            if (length < 40) return null
            val total = 40 + b.u16(4)
            if (total > length) return null
            var next = b.u8(6)
            var offset = 40
            var headers = 0
            while (next == 0 || next == 43 || next == 60) {
                if (++headers > MAX_EXTENSION_HEADERS || offset + 8 > total) return null
                val headerLength = (b.u8(offset + 1) + 1) * 8
                next = b.u8(offset)
                offset += headerLength
                if (offset > total) return null
            }
            if (next == 44) return null
            return IpPacket(b, total, 6, next, offset, b.copyOfRange(8, 24), b.copyOfRange(24, 40))
        }
    }
}

class UdpDatagram private constructor(val srcPort: Int, val dstPort: Int, val payloadOffset: Int, val payloadLength: Int) {
    companion object {
        fun parse(ip: IpPacket): UdpDatagram? {
            if (ip.protocol != IpProto.UDP || ip.payloadLength < 8) return null
            val o = ip.payloadOffset
            val length = ip.bytes.u16(o + 4)
            if (length < 8 || length > ip.payloadLength) return null
            return UdpDatagram(ip.bytes.u16(o), ip.bytes.u16(o + 2), o + 8, length - 8)
        }
    }
}

class TcpSegment private constructor(
    val srcPort: Int,
    val dstPort: Int,
    val sequence: Long,
    val acknowledgement: Long,
    val flags: Int,
    val dataLength: Int,
) {
    fun has(flag: Int): Boolean = flags and flag != 0

    companion object {
        const val FIN = 0x01
        const val SYN = 0x02
        const val RST = 0x04
        const val ACK = 0x10

        fun parse(ip: IpPacket): TcpSegment? {
            if (ip.protocol != IpProto.TCP || ip.payloadLength < 20) return null
            val b = ip.bytes
            val o = ip.payloadOffset
            val dataOffset = (b.u8(o + 12) ushr 4) * 4
            if (dataOffset < 20 || dataOffset > ip.payloadLength) return null
            return TcpSegment(b.u16(o), b.u16(o + 2), b.u32(o + 4), b.u32(o + 8), b.u8(o + 13), ip.payloadLength - dataOffset)
        }
    }
}

object Packets {
    private const val HOP_LIMIT = 64
    private const val MAX_V6_QUOTE = 512

    fun headerLength(version: Int): Int = if (version == 4) 20 else 40

    fun udp(version: Int, src: ByteArray, dst: ByteArray, srcPort: Int, dstPort: Int, payload: ByteArray): ByteArray {
        val h = headerLength(version)
        val udpLength = 8 + payload.size
        val out = ByteArray(h + udpLength)
        writeIpHeader(out, version, IpProto.UDP, src, dst, udpLength)
        out.put16(h, srcPort)
        out.put16(h + 2, dstPort)
        out.put16(h + 4, udpLength)
        payload.copyInto(out, h + 8)
        val checksum = Checksum.fold(Checksum.sum(out, h, udpLength, Checksum.pseudoHeader(src, dst, IpProto.UDP, udpLength)))
        out.put16(h + 6, if (checksum == 0) 0xFFFF else checksum)
        return out
    }

    fun tcpReset(ip: IpPacket, tcp: TcpSegment): ByteArray? {
        if (tcp.has(TcpSegment.RST)) return null
        val h = headerLength(ip.version)
        val out = ByteArray(h + 20)
        writeIpHeader(out, ip.version, IpProto.TCP, ip.dst, ip.src, 20)
        out.put16(h, tcp.dstPort)
        out.put16(h + 2, tcp.srcPort)
        if (tcp.has(TcpSegment.ACK)) {
            out.put32(h + 4, tcp.acknowledgement)
            out[h + 13] = TcpSegment.RST.toByte()
        } else {
            val consumed = tcp.dataLength + (if (tcp.has(TcpSegment.SYN)) 1 else 0) + (if (tcp.has(TcpSegment.FIN)) 1 else 0)
            out.put32(h + 8, (tcp.sequence + consumed) and 0xFFFFFFFFL)
            out[h + 13] = (TcpSegment.RST or TcpSegment.ACK).toByte()
        }
        out[h + 12] = 0x50
        out.put16(h + 16, Checksum.fold(Checksum.sum(out, h, 20, Checksum.pseudoHeader(ip.dst, ip.src, IpProto.TCP, 20))))
        return out
    }

    fun portUnreachable(ip: IpPacket): ByteArray {
        val v4 = ip.version == 4
        val quote = if (v4) minOf(ip.length, ip.payloadOffset + 8) else minOf(ip.length, MAX_V6_QUOTE)
        val protocol = if (v4) IpProto.ICMP else IpProto.ICMPV6
        val h = headerLength(ip.version)
        val icmpLength = 8 + quote
        val out = ByteArray(h + icmpLength)
        writeIpHeader(out, ip.version, protocol, ip.dst, ip.src, icmpLength)
        out[h] = (if (v4) 3 else 1).toByte()
        out[h + 1] = (if (v4) 3 else 4).toByte()
        ip.bytes.copyInto(out, h + 8, 0, quote)
        val initial = if (v4) 0L else Checksum.pseudoHeader(ip.dst, ip.src, protocol, icmpLength)
        out.put16(h + 2, Checksum.fold(Checksum.sum(out, h, icmpLength, initial)))
        return out
    }

    fun echoReply(ip: IpPacket): ByteArray? {
        val v4 = ip.version == 4
        val protocol = if (v4) IpProto.ICMP else IpProto.ICMPV6
        if (ip.protocol != protocol || ip.payloadLength < 8) return null
        if (ip.bytes.u8(ip.payloadOffset) != (if (v4) 8 else 128) || ip.bytes.u8(ip.payloadOffset + 1) != 0) return null
        val h = headerLength(ip.version)
        val icmpLength = ip.payloadLength
        val out = ByteArray(h + icmpLength)
        writeIpHeader(out, ip.version, protocol, ip.dst, ip.src, icmpLength)
        ip.bytes.copyInto(out, h, ip.payloadOffset, ip.payloadOffset + icmpLength)
        out[h] = (if (v4) 0 else 129).toByte()
        out.put16(h + 2, 0)
        val initial = if (v4) 0L else Checksum.pseudoHeader(ip.dst, ip.src, protocol, icmpLength)
        out.put16(h + 2, Checksum.fold(Checksum.sum(out, h, icmpLength, initial)))
        return out
    }

    private fun writeIpHeader(out: ByteArray, version: Int, protocol: Int, src: ByteArray, dst: ByteArray, payloadLength: Int) {
        if (version == 4) {
            out[0] = 0x45
            out.put16(2, 20 + payloadLength)
            out.put16(6, 0x4000)
            out[8] = HOP_LIMIT.toByte()
            out[9] = protocol.toByte()
            src.copyInto(out, 12)
            dst.copyInto(out, 16)
            out.put16(10, Checksum.fold(Checksum.sum(out, 0, 20)))
        } else {
            out[0] = 0x60
            out.put16(4, payloadLength)
            out[6] = protocol.toByte()
            out[7] = HOP_LIMIT.toByte()
            src.copyInto(out, 8)
            dst.copyInto(out, 24)
        }
    }
}
