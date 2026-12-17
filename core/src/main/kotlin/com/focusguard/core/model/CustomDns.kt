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
    val isSet: Boolean get() = servers.isNotEmpty() || dotHost != null

    val encrypted: Boolean get() = dotHost != null

    val addresses: List<InetAddress> get() = servers.mapNotNull(IpLiteral::parse)
}

sealed interface DotHostInput {
    data class Valid(val host: String) : DotHostInput

    data class Invalid(val message: String) : DotHostInput

    companion object {
        private val label = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$")

        fun parse(text: String): DotHostInput {
            var host = text.trim().lowercase().removePrefix("tls://").trimEnd('/')
            if (host.endsWith(":853")) host = host.removeSuffix(":853")
            host = host.trimEnd('.')
            if (host.isEmpty()) return Invalid("Enter the server's name, like dns.example.com.")
            if (IpLiteral.parse(host) != null) return Invalid("Enter the server's name here, like dns.example.com. Its IP addresses go in the field below.")
            if (':' in host) return Invalid("Encrypted DNS always uses port 853. Enter just the name, like dns.example.com.")
            val labels = host.split('.')
            val valid = host.length <= MAX_HOST && labels.size >= 2 && labels.all(label::matches) && labels.last().any(Char::isLetter)
            if (!valid) return Invalid("\"$host\" isn't a server name. Use a name like dns.example.com.")
            if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local")) return Invalid("$host only works inside this phone or network, so it can't be used here.")
            return Valid(host)
        }

        const val MAX_HOST = 253
    }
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
                chosen.putIfAbsent(address, IpLiteral.unbracket(entry.trim()).lowercase())
            }
            return Valid(chosen.values.toList())
        }

        fun problem(address: InetAddress): String? = when {
            address.isAnyLocalAddress -> "${address.text()} isn't a server address."
            address.isLoopbackAddress -> "${address.text()} is this phone's own address."
            address.isMulticastAddress -> "${address.text()} is a multicast address."
            address.isLinkLocalAddress -> "${address.text()} is a link-local address, which can't be used here."
            address in Tunnel.ownAddresses -> "${address.text()} is FocusGuard's own address."
            address is Inet4Address && address.address.all { it == BROADCAST } -> "${address.text()} is the broadcast address."
            else -> null
        }

        private fun InetAddress.text(): String = hostAddress ?: toString()

        private const val BROADCAST = 0xFF.toByte()
    }
}
