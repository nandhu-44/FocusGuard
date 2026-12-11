package com.focusguard.core.net

import kotlinx.serialization.Serializable
import java.net.InetAddress

@Serializable
enum class DnsProvider(val title: String, val summary: String, val servers: List<String>) {
    NETWORK("Your network's DNS", "No extra filtering. Only your lists are blocked.", emptyList()),
    CLOUDFLARE_FAMILY(
        "Cloudflare for Families",
        "Also blocks adult sites and malware.",
        listOf("1.1.1.3", "1.0.0.3", "2606:4700:4700::1113", "2606:4700:4700::1003"),
    ),
    CLEANBROWSING_FAMILY(
        "CleanBrowsing Family",
        "Also blocks adult sites, and turns on SafeSearch and YouTube Restricted Mode.",
        listOf("185.228.168.168", "185.228.169.168", "2a0d:2a00:1::", "2a0d:2a00:2::"),
    ),
    ADGUARD_FAMILY(
        "AdGuard Family",
        "Also blocks adult sites, ads and trackers, and turns on SafeSearch.",
        listOf("94.140.14.15", "94.140.15.16", "2a10:50c0::bad1:ff", "2a10:50c0::bad2:ff"),
    ),
    ;

    val filters: Boolean get() = this != NETWORK

    val addresses: List<InetAddress> by lazy { servers.map(Tunnel::literal) }
}
