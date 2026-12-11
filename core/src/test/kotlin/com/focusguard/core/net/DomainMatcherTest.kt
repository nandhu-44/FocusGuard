package com.focusguard.core.net

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DomainMatcherTest {
    private val matcher = DomainMatcher(
        suffixRules = mapOf("reddit.com" to "reddit", "x.com" to "x", "youtu.be" to "yt", "cdn.example.org" to "cdn"),
        exactRules = mapOf("youtubei.googleapis.com" to "yt-api"),
    )

    @Test fun matchesDomainAndSubdomains() {
        assertEquals("reddit", matcher.match("reddit.com"))
        assertEquals("reddit", matcher.match("old.reddit.com"))
        assertEquals("reddit", matcher.match("a.b.c.reddit.com"))
        assertEquals("yt", matcher.match("youtu.be"))
    }

    @Test fun respectsLabelBoundaries() {
        assertNull(matcher.match("box.com"))
        assertNull(matcher.match("notreddit.com"))
        assertNull(matcher.match("reddit.com.evil.org"))
        assertNull(matcher.match("reddit.org"))
        assertNull(matcher.match("example.org"))
    }

    @Test fun exactRulesDoNotCoverSubdomainsOrSiblings() {
        assertEquals("yt-api", matcher.match("youtubei.googleapis.com"))
        assertNull(matcher.match("www.googleapis.com"))
        assertNull(matcher.match("x.youtubei.googleapis.com"))
    }

    @Test fun caseAndTrailingDotDoNotMatter() {
        assertEquals("reddit", matcher.match("WWW.REDDIT.COM."))
        assertTrue(matcher.matches("Cdn.Example.Org"))
    }

    @Test fun mostSpecificSuffixWins() {
        val m = DomainMatcher(mapOf("example.org" to "parent", "cdn.example.org" to "child"))
        assertEquals("child", m.match("img.cdn.example.org"))
        assertEquals("parent", m.match("www.example.org"))
    }

    @Test fun emptyInputsAndEmptyMatcher() {
        assertNull(matcher.match(""))
        assertNull(matcher.match("."))
        val empty = DomainMatcher<String>(emptyMap())
        assertTrue(empty.isEmpty)
        assertFalse(empty.matches("reddit.com"))
    }
}
