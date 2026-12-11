package com.focusguard.core.policy

import com.focusguard.core.net.DomainMatcher

object DnsSafety {
    val ESSENTIAL_HOSTS: Set<String> = setOf(
        "connectivitycheck.gstatic.com", "connectivitycheck.android.com", "clients3.google.com",
        "time.android.com", "time.google.com",
        "accounts.google.com", "android.clients.google.com",
        "mtalk.google.com", "mtalk4.google.com",
    ) + (1..8).map { "alt$it-mtalk.google.com" }

    val BOOTSTRAP_DOMAINS: Set<String> = setOf(
        "use-application-dns.net",
        "dns.google", "dns.google.com", "dns64.dns.google", "8888.google",
        "cloudflare-dns.com", "one.one.one.one", "cloudflare-gateway.com",
        "dns.quad9.net", "dns9.quad9.net", "dns10.quad9.net", "dns11.quad9.net", "dns12.quad9.net",
        "doh.opendns.com", "doh.familyshield.opendns.com",
        "dns.adguard.com", "dns-family.adguard.com", "dns-unfiltered.adguard.com", "adguard-dns.com",
        "dns.nextdns.io", "doh.cleanbrowsing.org", "dns.controld.com", "freedns.controld.com",
        "doh.mullvad.net", "dns.mullvad.net", "doh.dns.sb", "dns0.eu", "canadianshield.cira.ca",
        "dns.alidns.com", "doh.pub", "doh.360.cn", "doh.libredns.gr", "dns.switch.ch", "doh.applied-privacy.net",
        "dns.digitale-gesellschaft.ch", "doh.ffmuc.net", "odvr.nic.cz", "ordns.he.net", "doh.xfinity.com",
    )

    private val essential = DomainMatcher(emptyMap(), ESSENTIAL_HOSTS.associateWith { true })
    private val bootstrap = DomainMatcher(BOOTSTRAP_DOMAINS.associateWith { true })

    fun isEssential(name: String): Boolean = essential.matches(name)

    fun isBootstrap(name: String): Boolean = bootstrap.matches(name)
}
