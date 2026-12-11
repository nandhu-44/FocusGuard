package com.focusguard.core.net

class DomainMatcher<T>(suffixRules: Map<String, T>, exactRules: Map<String, T> = emptyMap()) {
    private val suffix: Map<String, T> = suffixRules.mapKeys { Hosts.canonical(it.key) }.filterKeys { it.isNotEmpty() }
    private val exact: Map<String, T> = exactRules.mapKeys { Hosts.canonical(it.key) }.filterKeys { it.isNotEmpty() }

    val isEmpty: Boolean get() = suffix.isEmpty() && exact.isEmpty()

    fun match(name: String): T? {
        val host = Hosts.canonical(name)
        if (host.isEmpty()) return null
        exact[host]?.let { return it }
        var candidate = host
        while (true) {
            suffix[candidate]?.let { return it }
            val dot = candidate.indexOf('.')
            if (dot < 0) return null
            candidate = candidate.substring(dot + 1)
        }
    }

    fun matches(name: String): Boolean = match(name) != null
}
