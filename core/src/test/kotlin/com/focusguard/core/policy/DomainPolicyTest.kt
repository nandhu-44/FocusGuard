package com.focusguard.core.policy

import com.focusguard.core.model.Activation
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.DailyLimit
import com.focusguard.core.model.DayUsage
import com.focusguard.core.model.FocusSession
import com.focusguard.core.model.TimeRange
import com.focusguard.core.model.WeeklySchedule
import com.focusguard.core.model.CustomDns
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DomainPolicyTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(h: Int, m: Int = 0) = ZonedDateTime.of(LocalDateTime.of(2026, 12, 7, h, m), zone).toInstant().toEpochMilli()
    private val work = Activation.Scheduled(WeeklySchedule(ranges = listOf(TimeRange(9 * 60, 17 * 60))))
    private val youtubeMusic = "com.google.android.apps.youtube.music"

    private fun policy(vararg lists: Blocklist, installed: Set<String> = emptySet(), allowed: Set<String> = emptySet()) =
        DomainPolicy.compile(Config(blocklists = lists.toList(), alwaysAllowed = allowed), installed, zone)

    private fun DomainPolicy.blocks(name: String, time: Long = at(12)) = decide(name, time) is DnsVerdict.Block

    @Test fun serviceDomainsAndCustomSitesAreBlockedWithTheirListName() {
        val p = policy(Blocklist("d", "Distractions", services = setOf("instagram"), domains = setOf("example.net")))
        assertEquals(DnsVerdict.Block("Distractions"), p.decide("i.instagram.com", at(12)))
        assertTrue(p.blocks("cdn.example.net"))
        assertTrue(p.blocks("example.net."))
        assertEquals(DnsVerdict.Allow(clampTtl = false), p.decide("example.org", at(12)))
        assertFalse(p.blocks("notexample.net"))
    }

    @Test fun blockingYoutubeAloneKeepsItsSisterSitesPlaying() {
        val p = policy(Blocklist("d", "Distractions", services = setOf("youtube")))
        assertTrue(p.blocks("www.youtube.com"))
        listOf("music.youtube.com", "www.youtubekids.com", "rr3---sn-ab5l6nzr.googlevideo.com", "i.ytimg.com", "youtubei.googleapis.com")
            .forEach { assertFalse(p.blocks(it), it) }
        assertFalse(p.blocks("docs.google.com"))
    }

    @Test fun youtubeCdnIsCutOnceEverySisterIsBlocked() {
        val p = policy(Blocklist("d", "Distractions", services = setOf("youtube", "youtube_music", "youtube_kids")))
        listOf("www.youtube.com", "music.youtube.com", "rr3---sn-ab5l6nzr.googlevideo.com", "i.ytimg.com", "youtubei.googleapis.com")
            .forEach { assertEquals(DnsVerdict.Block("Distractions"), p.decide(it, at(12)), it) }
    }

    @Test fun anInstalledSisterAppKeepsTheCdnOpenEvenWhenItsSiteIsBlocked() {
        val sites = Blocklist("d", "Distractions", services = setOf("youtube"), domains = setOf("youtube.com", "youtubekids.com"))
        assertTrue(policy(sites).blocks("music.youtube.com"))
        assertTrue(policy(sites).blocks("rr3---sn-ab5l6nzr.googlevideo.com"))
        val p = policy(sites, installed = setOf(youtubeMusic))
        assertFalse(p.blocks("rr3---sn-ab5l6nzr.googlevideo.com"))
        assertFalse(p.blocks("youtubei.googleapis.com"))
        assertFalse(policy(sites, allowed = setOf(youtubeMusic)).blocks("i.ytimg.com"))
    }

    @Test fun sharedCdnFollowsTheUnionOfActiveLists() {
        val p = policy(
            Blocklist("d", "Distractions", services = setOf("youtube", "youtube_kids")),
            Blocklist("w", "Work", services = setOf("youtube_music"), activation = work),
            installed = setOf(youtubeMusic),
        )
        assertTrue(p.blocks("i.ytimg.com", at(10)))
        assertEquals(DnsVerdict.Allow(clampTtl = true), p.decide("i.ytimg.com", at(18)))
        assertFalse(p.blocks("music.youtube.com", at(18)))
        assertTrue(p.blocks("music.youtube.com", at(10)))
    }

    @Test fun metaCdnNeedsEveryMetaServiceBlocked() {
        val instagram = policy(Blocklist("d", "Distractions", services = setOf("instagram")))
        assertFalse(instagram.blocks("scontent.xx.fbcdn.net"))
        assertFalse(instagram.blocks("connect.facebook.net"))
        val facebook = policy(Blocklist("d", "Distractions", services = setOf("facebook", "messenger")))
        assertTrue(facebook.blocks("connect.facebook.net"))
        assertFalse(facebook.blocks("scontent.xx.fbcdn.net"))
        val meta = policy(Blocklist("d", "Distractions", services = setOf("facebook", "instagram", "messenger", "threads")))
        assertTrue(meta.blocks("scontent.xx.fbcdn.net"))
        assertTrue(meta.blocks("connect.facebook.net"))
    }

    @Test fun explicitSitesBeatServiceCarveOuts() {
        val p = policy(Blocklist("d", "Distractions", services = setOf("youtube"), domains = setOf("music.youtube.com")))
        assertTrue(p.blocks("music.youtube.com"))
        val parent = policy(Blocklist("d", "Distractions", services = setOf("youtube"), domains = setOf("youtube.com")))
        assertTrue(parent.blocks("music.youtube.com"))
    }

    @Test fun essentialHostsSurviveEvenAGoogleBlock() {
        val p = policy(Blocklist("d", "No Google", domains = setOf("google.com", "gstatic.com", "android.com")))
        assertTrue(p.blocks("www.google.com"))
        listOf("mtalk.google.com", "alt3-mtalk.google.com", "accounts.google.com", "connectivitycheck.gstatic.com", "time.android.com")
            .forEach { assertEquals(DnsVerdict.Allow(clampTtl = false), p.decide(it, at(12)), it) }
    }

    @Test fun encryptedDnsBootstrapIsBlockedWhileAnyListIsActive() {
        val p = policy(Blocklist("d", "Distractions", services = setOf("instagram")))
        listOf("dns.google", "chrome.cloudflare-dns.com", "abc.dns.nextdns.io", "use-application-dns.net", "family.adguard-dns.com")
            .forEach { assertEquals(DnsVerdict.Block(null), p.decide(it, at(12)), it) }
        assertFalse(p.blocks("google.com"))
        assertFalse(p.blocks(""))
    }

    @Test fun aFamilyFilterAloneStillKeepsBrowsersOffTheirOwnEncryptedDns() {
        val family = DomainPolicy.compile(Config(customDns = CustomDns(listOf("10.0.0.53"))), emptySet(), zone)
        listOf("use-application-dns.net", "mozilla.cloudflare-dns.com", "dns.google", "family.adguard-dns.com")
            .forEach { assertEquals(DnsVerdict.Block(null), family.decide(it, at(12)), it) }
        assertEquals(DnsVerdict.Allow(clampTtl = false), family.decide("example.com", at(12)))
        assertEquals(DnsVerdict.Allow(clampTtl = false), family.decide("connectivitycheck.gstatic.com", at(12)))
        val waiting = DomainPolicy.compile(Config(blocklists = listOf(Blocklist("w", "Work", services = setOf("reddit"), activation = work)), customDns = CustomDns(listOf("10.0.0.53"))), emptySet(), zone)
        assertTrue(waiting.blocks("use-application-dns.net", at(20)))
        assertFalse(waiting.blocks("reddit.com", at(20)))
        assertFalse(DomainPolicy.compile(Config(), emptySet(), zone).blocks("use-application-dns.net"))
    }

    @Test fun nothingIsBlockedWhileNoListIsActive() {
        assertEquals(DnsVerdict.Allow(clampTtl = false), DomainPolicy.EMPTY.decide("dns.google", at(12)))
        val p = policy(Blocklist("w", "Work", services = setOf("reddit"), activation = work))
        assertFalse(p.blocks("dns.google", at(20)))
        assertTrue(p.blocks("dns.google", at(10)))
    }

    @Test fun scheduledRulesBlockInsideTheirHoursAndShortenCachingOutside() {
        val p = policy(Blocklist("w", "Work", services = setOf("reddit"), activation = work))
        assertTrue(p.blocks("www.reddit.com", at(9)))
        assertEquals(DnsVerdict.Allow(clampTtl = true), p.decide("www.reddit.com", at(17)))
        assertEquals(DnsVerdict.Allow(clampTtl = false), p.decide("example.org", at(17)))
    }

    @Test fun onlyEnabledListsWithWebsitesCount() {
        val p = policy(
            Blocklist("g", "Games", services = setOf("bgmi"), apps = setOf("com.game")),
            Blocklist("off", "Off", services = setOf("reddit"), enabled = false),
        )
        assertTrue(p.isEmpty)
        assertFalse(p.isActive(at(12)))
        assertNull(p.nextChangeAt(at(12)))
        assertTrue(DomainPolicy.EMPTY.isEmpty)
    }

    @Test fun activityAndEdgesForTheVpn() {
        val evening = Activation.Scheduled(WeeklySchedule(ranges = listOf(TimeRange(16 * 60, 20 * 60))))
        val p = policy(
            Blocklist("w", "Work", services = setOf("reddit"), activation = work),
            Blocklist("e", "Evening", domains = setOf("example.net"), activation = evening),
        )
        assertFalse(p.isActive(at(8)))
        assertEquals(at(9), p.nextChangeAt(at(8)))
        assertTrue(p.isActive(at(10)))
        assertEquals(at(16), p.nextChangeAt(at(10)))
        assertEquals(at(20), p.activeUntil(at(10)))
        assertEquals(listOf("w", "e"), p.activeLists(at(16, 30)).map { it.listId })
        val always = policy(Blocklist("d", "Distractions", services = setOf("instagram")))
        assertTrue(always.isActive(at(3)))
        assertNull(always.activeUntil(at(3)))
        assertNull(always.nextChangeAt(at(3)))
        assertIs<DnsVerdict.Block>(always.decide("instagram.com", at(3)))
    }

    @Test fun aFocusSessionBlocksItsListsSitesOnlyDuringTheSession() {
        val paused = Blocklist("p", "Paused", domains = setOf("example.net"), enabled = false)
        val config = Config(blocklists = listOf(paused))
        val session = FocusSession("f", at(12), at(13), listIds = setOf("p"))
        val p = DomainPolicy.compile(config, emptySet(), zone, session)
        assertEquals(DnsVerdict.Block("Paused"), p.decide("www.example.net", at(12, 30)))
        assertFalse(p.blocks("www.example.net", at(13)))
        assertEquals(at(13), p.activeUntil(at(12, 30)))
        assertEquals(at(13), p.nextChangeAt(at(12, 30)))
        assertTrue(DomainPolicy.compile(config, emptySet(), zone).isEmpty)
    }

    @Test fun aLimitedListBlocksItsSitesOnceSpentUntilMidnight() {
        val today = LocalDate.of(2026, 12, 7).toEpochDay()
        val social = Blocklist("s", "Social", services = setOf("reddit"), activation = Activation.Limited(DailyLimit(minutes = 30)))
        val config = Config(blocklists = listOf(social))
        val fresh = DomainPolicy.compile(config, emptySet(), zone)
        assertFalse(fresh.isActive(at(12)))
        assertEquals(DnsVerdict.Allow(clampTtl = true), fresh.decide("www.reddit.com", at(12)))
        val spent = DomainPolicy.compile(config, emptySet(), zone, spent = setOf("s"), spentDay = today)
        assertEquals(DnsVerdict.Block("Social"), spent.decide("www.reddit.com", at(12)))
        assertEquals(at(0) + 24 * 3_600_000L, spent.nextChangeAt(at(12)))
        assertFalse(spent.blocks("www.reddit.com", at(0) + 24 * 3_600_000L))
        val hours = social.copy(activation = Activation.Limited(DailyLimit(hours = WeeklySchedule(ranges = listOf(TimeRange(18 * 60, 21 * 60))))))
        val outside = DomainPolicy.compile(Config(blocklists = listOf(hours)), emptySet(), zone)
        assertTrue(outside.blocks("www.reddit.com", at(12)))
        assertFalse(outside.blocks("www.reddit.com", at(19)))
    }

    @Test fun spentListsComeFromTodaysUsage() {
        val today = LocalDate.of(2026, 12, 7).toEpochDay()
        val time = Blocklist("t", "Time", services = setOf("reddit"), activation = Activation.Limited(DailyLimit(minutes = 30)))
        val opens = Blocklist("o", "Opens", services = setOf("instagram"), activation = Activation.Limited(DailyLimit(opens = 2)))
        val config = Config(blocklists = listOf(time, opens, Blocklist("a", "Always", services = setOf("x"))))
        val usage = DayUsage(today, mapOf("com.reddit.frontpage" to 30 * 60_000L), mapOf("com.instagram.android" to 2))
        assertEquals(setOf("t", "o"), Limits.spent(config, usage, visiting = emptySet()))
        assertEquals(setOf("t"), Limits.spent(config, usage, visiting = setOf("com.whatsapp", "com.instagram.android")))
        assertEquals(emptySet(), Limits.spent(config, DayUsage(today), visiting = emptySet()))
        assertEquals(emptySet(), Limits.spent(config.copy(blocklists = listOf(time.copy(enabled = false))), usage, emptySet()))
    }
}
