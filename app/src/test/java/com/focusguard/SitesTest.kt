package com.focusguard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SitesTest {
    private val blocked = setOf("reddit.com", "x.com", "youtu.be")

    @Test fun extractsHostFromAddressBarForms() {
        assertEquals("reddit.com", Sites.extractHost("reddit.com"))
        assertEquals("www.reddit.com", Sites.extractHost("https://www.reddit.com/r/funny?sort=top#c"))
        assertEquals("m.youtube.com", Sites.extractHost("  M.YouTube.com/watch?v=abc "))
        assertEquals("reddit.com", Sites.extractHost("reddit.com:443/path"))
        assertEquals("reddit.com", Sites.extractHost("http://user:pw@reddit.com/"))
        assertEquals("example.co.uk", Sites.extractHost("example.co.uk."))
    }
    @Test fun notAWebAddress() {
        listOf("", "   ", "reddit", "how to cook rice", "Search or type web address", "localhost", "192.168.1.1", "10.0.0.1:8080/x",
            "-bad.com", "bad-.com", "a..b.com", ".com", "reddit.c").forEach { assertNull(Sites.extractHost(it), "'$it'") }
    }
    @Test fun normalizeDropsWwwOnly() {
        assertEquals("reddit.com", Sites.normalize("https://www.reddit.com/r/x"))
        assertEquals("old.reddit.com", Sites.normalize("old.reddit.com"))
        assertNull(Sites.normalize("not a site"))
    }
    @Test fun matchesExactAndSubdomains() {
        assertEquals("reddit.com", Sites.check("reddit.com", blocked))
        assertEquals("reddit.com", Sites.check("https://old.reddit.com/r/x", blocked))
        assertEquals("reddit.com", Sites.check("WWW.REDDIT.COM", blocked))
        assertEquals("youtu.be", Sites.check("youtu.be/abc", blocked))
    }
    @Test fun noFalsePositives() {
        assertNull(Sites.check("notreddit.com", blocked)); assertNull(Sites.check("box.com", blocked))
        assertNull(Sites.check("reddit.com.evil.org", blocked)); assertNull(Sites.check("reddit.org", blocked))
        assertNull(Sites.check("reddit funny cats", blocked)); assertNull(Sites.check("reddit", blocked))
        assertNull(Sites.check("example.com", emptySet()))
    }
    @Test fun presetsAreValidAndUnique() {
        val all = Sites.PRESETS.flatMap { it.domains }
        assertEquals(all.size, all.toSet().size)
        all.forEach { assertEquals(it, Sites.normalize(it), it) }
        assertTrue(Sites.PRESETS.size >= 3 && all.containsAll(listOf("youtube.com", "instagram.com", "reddit.com", "tiktok.com")))
    }
    @Test fun browserAddressBarIds() {
        assertTrue("com.android.chrome:id/url_bar" in Browsers.urlBarIds("com.android.chrome"))
        assertTrue("org.mozilla.firefox:id/mozac_browser_toolbar_url_view" in Browsers.urlBarIds("org.mozilla.firefox"))
        assertTrue("com.sec.android.app.sbrowser:id/location_bar_edit_text" in Browsers.urlBarIds("com.sec.android.app.sbrowser"))
        listOf("com.android.chrome", "org.mozilla.firefox", "com.sec.android.app.sbrowser", "com.microsoft.emmx", "com.brave.browser")
            .forEach { assertTrue(it in Browsers.PACKAGES, it) }
    }
}
