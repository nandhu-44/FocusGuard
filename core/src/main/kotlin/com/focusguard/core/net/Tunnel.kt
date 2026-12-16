package com.focusguard.core.net

import java.net.InetAddress

object Tunnel {
    const val ADDRESS4 = "10.215.173.1"
    const val DNS4 = "10.215.173.2"
    const val ADDRESS6 = "fdfc:9a3e:ff00::1"
    const val DNS6 = "fdfc:9a3e:ff00::2"
    const val MTU = 1500
    const val MAX_PENDING = 256

    val PUBLIC_RESOLVERS_V4: List<String> = listOf(
        "8.8.8.8", "8.8.4.4",
        "1.1.1.1", "1.0.0.1", "1.1.1.2", "1.0.0.2", "1.1.1.3", "1.0.0.3",
        "9.9.9.9", "149.112.112.112", "9.9.9.10", "149.112.112.10", "9.9.9.11", "149.112.112.11",
        "208.67.222.222", "208.67.220.220", "208.67.222.123", "208.67.220.123",
        "94.140.14.14", "94.140.15.15", "94.140.14.140", "94.140.14.141", "94.140.14.15", "94.140.15.16",
        "185.228.168.9", "185.228.169.9", "185.228.168.168", "185.228.169.168",
        "76.76.2.0", "76.76.10.0", "76.76.19.19", "194.242.2.2", "45.90.28.0", "45.90.30.0",
        "223.5.5.5", "223.6.6.6", "119.29.29.29",
    )

    val PUBLIC_RESOLVERS_V6: List<String> = listOf(
        "2001:4860:4860::8888", "2001:4860:4860::8844",
        "2606:4700:4700::1111", "2606:4700:4700::1001", "2606:4700:4700::1112", "2606:4700:4700::1002",
        "2606:4700:4700::1113", "2606:4700:4700::1003",
        "2620:fe::fe", "2620:fe::9", "2620:fe::10", "2620:fe::11",
        "2620:119:35::35", "2620:119:53::53",
        "2a10:50c0::ad1:ff", "2a10:50c0::ad2:ff", "2a10:50c0::bad1:ff", "2a10:50c0::bad2:ff",
        "2a0d:2a00:1::", "2a0d:2a00:2::",
    )

    val dnsServers: Set<InetAddress> by lazy { setOf(literal(DNS4), literal(DNS6)) }

    val ownAddresses: Set<InetAddress> by lazy { setOf(literal(ADDRESS4), literal(ADDRESS6), literal(DNS4), literal(DNS6)) }

    val publicResolvers: Set<InetAddress> by lazy { (PUBLIC_RESOLVERS_V4 + PUBLIC_RESOLVERS_V6).mapTo(LinkedHashSet(), ::literal) }

    fun literal(address: String): InetAddress {
        require(address.isNotEmpty() && address.all { it.isDigit() || it in "abcdefABCDEF:." }) { "not an IP literal: $address" }
        return InetAddress.getByName(address)
    }
}
