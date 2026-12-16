package com.focusguard.core.model

import com.focusguard.core.net.IpLiteral
import com.focusguard.core.net.Tunnel
import kotlinx.serialization.Serializable
import java.net.Inet4Address
import java.net.InetAddress

@Serializable
data class CustomDns(
    val servers: List<String> = emptyList(),
    val dotHost: String? = null,
) {
    val isSet: Boolean get() = servers.isNotEmpty()

    val addresses: List<InetAddress> get() = servers.mapNotNull(IpLiteral::parse)
}

sealed interface CustomDnsInput {
    data class Valid(val servers: List<String>) : CustomDnsInput

    data class Invalid(val message: String) : CustomDnsInput

    companion object {
        const val MAX_SERVERS = 4

        fun parse(text: String): CustomDnsInput {
            val entries = text.split(',', ' ', '\n', ';', '\t').map { it.trim() }.filter { it.isNotEmpty() }
            if (entries.size > MAX_SERVERS) return Invalid("Use up to $MAX_SERVERS addresses.")
            val chosen = LinkedHashMap<InetAddress, String>()
            for (entry in entries) {
                val address = IpLiteral.parse(entry)
                    ?: return Invalid(if (entry.any { it.isLetter() && it.lowercaseChar() !in 'a'..'f' }) "Enter the server's IP address, like 192.168.1.2, not its name." else "\"$entry\" isn't an IP address.")
                problem(address)?.let { return Invalid(it) }
                chosen.putIfAbsent(address, entry.removePrefix("[").removeSuffix("]").lowercase())
            }
            return Valid(chosen.values.toList())
        }

        fun problem(address: InetAddress): String? = when {
            address.isAnyLocalAddress -> "${address.text()} isn't a server address."
            address.isLoopbackAddress -> "${address.text()} is this phone's own address."
            address.isMulticastAddress -> "${address.text()} is a multicast address."
            address.isLinkLocalAddress -> "${address.text()} is a link-local address, which can't be used here."
            address in Tunnel.dnsServers -> "${address.text()} is FocusGuard's own address."
            address is Inet4Address && address.address.all { it == BROADCAST } -> "${address.text()} is the broadcast address."
            else -> null
        }

        private fun InetAddress.text(): String = hostAddress ?: toString()

        private const val BROADCAST = 0xFF.toByte()
    }
}
