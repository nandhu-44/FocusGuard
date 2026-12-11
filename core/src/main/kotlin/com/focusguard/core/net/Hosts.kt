package com.focusguard.core.net

import java.net.IDN

object Hosts {
    private val scheme = Regex("^[a-z][a-z0-9+.-]*://")
    private val port = Regex(":\\d+$")
    private val label = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$")

    fun extract(text: String): String? {
        var s = text.trim().lowercase()
        if (s.isEmpty() || s.any { it.isWhitespace() }) return null
        s = s.replace(scheme, "")
        s = s.substringBefore('/').substringBefore('?').substringBefore('#')
        s = s.substringAfterLast('@')
        s = s.replace(port, "")
        if (s.endsWith("..")) return null
        s = s.removeSuffix(".")
        val ascii = toAscii(s) ?: return null
        return ascii.takeIf { isValid(it) }
    }

    fun normalize(input: String): String? {
        val host = extract(input) ?: return null
        val bare = host.removePrefix("www.")
        return if (bare != host && isValid(bare)) bare else host
    }

    fun isValid(host: String): Boolean {
        if (host.length > 253) return false
        val labels = host.split('.')
        if (labels.size < 2) return false
        if (!labels.all { label.matches(it) }) return false
        val tld = labels.last()
        return tld.length >= 2 && !tld.all { it.isDigit() }
    }

    fun canonical(name: String): String {
        val s = name.trim().trimEnd('.').lowercase()
        return toAscii(s) ?: s
    }

    private fun toAscii(s: String): String? =
        if (s.all { it.code < 128 }) s
        else runCatching { IDN.toASCII(s, IDN.USE_STD3_ASCII_RULES).lowercase() }.getOrNull()
}
