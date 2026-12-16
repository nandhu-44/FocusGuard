package com.focusguard.core.net

import java.net.InetAddress

object IpLiteral {
    private val v4 = Regex("^(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}$")

    fun parse(text: String): InetAddress? {
        val t = unbracket(text.trim())
        if ('[' in t || ']' in t) return null
        if (t.isEmpty() || t.length > MAX_LENGTH) return null
        if (v4.matches(t)) return InetAddress.getByAddress(t.split('.').map { it.toInt().toByte() }.toByteArray())
        if (':' !in t) return null
        return parse6(t)?.let(InetAddress::getByAddress)
    }

    fun unbracket(text: String): String = if (text.startsWith("[") && text.endsWith("]")) text.substring(1, text.length - 1) else text

    private fun parse6(text: String): ByteArray? {
        if (text.any { !(it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.') }) return null
        val parts = text.split("::")
        if (parts.size > 2) return null
        if (parts.size == 2 && '.' in parts[0]) return null
        val left = words(parts[0]) ?: return null
        val right = if (parts.size == 2) words(parts[1]) ?: return null else emptyList()
        val total = left.size + right.size
        val all = if (parts.size == 2) {
            if (total > 7) return null
            left + List(8 - total) { 0 } + right
        } else {
            if (total != 8) return null
            left
        }
        return ByteArray(16).also { bytes ->
            all.forEachIndexed { i, word ->
                bytes[2 * i] = (word shr 8).toByte()
                bytes[2 * i + 1] = word.toByte()
            }
        }
    }

    private fun words(section: String): List<Int>? {
        if (section.isEmpty()) return emptyList()
        val groups = section.split(':')
        val out = ArrayList<Int>(8)
        groups.forEachIndexed { i, group ->
            when {
                group.isEmpty() -> return null
                '.' in group -> {
                    if (i != groups.lastIndex || !v4.matches(group)) return null
                    val o = group.split('.').map(String::toInt)
                    out += (o[0] shl 8) or o[1]
                    out += (o[2] shl 8) or o[3]
                }
                group.length > 4 -> return null
                else -> out += group.toInt(16)
            }
        }
        return out
    }

    private const val MAX_LENGTH = 45
}
