package com.focusguard.core.net

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HostsTest {
    @Test fun extractsHostFromAddressForms() {
        assertEquals("reddit.com", Hosts.extract("reddit.com"))
        assertEquals("www.reddit.com", Hosts.extract("https://www.reddit.com/r/funny?sort=top#c"))
        assertEquals("m.youtube.com", Hosts.extract("  M.YouTube.com/watch?v=abc "))
        assertEquals("reddit.com", Hosts.extract("reddit.com:443/path"))
        assertEquals("reddit.com", Hosts.extract("http://user:pw@reddit.com/"))
        assertEquals("example.co.uk", Hosts.extract("example.co.uk."))
    }

    @Test fun rejectsThingsThatAreNotWebsites() {
        listOf(
            "", "   ", "reddit", "how to cook rice", "Search or type web address", "localhost",
            "192.168.1.1", "10.0.0.1:8080/x", "-bad.com", "bad-.com", "a..b.com", ".com", "reddit.c",
        ).forEach { assertNull(Hosts.extract(it), "'$it'") }
    }

    @Test fun normalizeDropsLeadingWwwOnly() {
        assertEquals("reddit.com", Hosts.normalize("https://www.reddit.com/r/x"))
        assertEquals("old.reddit.com", Hosts.normalize("old.reddit.com"))
        assertNull(Hosts.normalize("not a site"))
    }

    @Test fun unicodeDomainsBecomePunycode() =
        assertEquals("xn--bcher-kva.de", Hosts.normalize("bücher.de"))

    @Test fun labelLengthLimits() {
        assertTrue(Hosts.isValid("a".repeat(63) + ".com"))
        assertFalse(Hosts.isValid("a".repeat(64) + ".com"))
        assertFalse(Hosts.isValid(("a".repeat(60) + ".").repeat(5) + "com"))
    }

    @Test fun canonicalForm() = assertEquals("instagram.com", Hosts.canonical(" Instagram.COM. "))
}
