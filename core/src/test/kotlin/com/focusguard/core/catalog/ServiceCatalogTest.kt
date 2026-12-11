package com.focusguard.core.catalog

import com.focusguard.core.net.Hosts
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ServiceCatalogTest {
    private val all = ServiceCatalog.services

    @Test fun idsArePackagesAreUnique() {
        assertEquals(all.size, all.map { it.id }.toSet().size)
        val packages = all.flatMap { it.packages }
        assertEquals(packages.size, packages.toSet().size, "a package may belong to only one service")
    }

    @Test fun everyDomainIsAValidCanonicalHost() {
        val domains = all.flatMap { it.domains + it.exactHosts } + ServiceCatalog.sharedSuffixes.keys + ServiceCatalog.sharedExact.keys
        domains.forEach { assertTrue(Hosts.isValid(it) && Hosts.canonical(it) == it, it) }
    }

    @Test fun noDomainIsOwnedTwice() {
        val owned = all.flatMap { s -> (s.domains + s.exactHosts).map { it to s.id } }
        val dupes = owned.groupBy({ it.first }, { it.second }).filterValues { it.size > 1 }
        assertTrue(dupes.isEmpty(), "domains listed in more than one service must be shared instead: $dupes")
        val shared = ServiceCatalog.sharedSuffixes.keys + ServiceCatalog.sharedExact.keys
        assertTrue(owned.none { it.first in shared })
    }

    @Test fun sharedOwnersAreRealServices() {
        (ServiceCatalog.sharedSuffixes.values + ServiceCatalog.sharedExact.values).flatten()
            .forEach { assertNotNull(ServiceCatalog.byId(it), it) }
    }

    @Test fun lookups() {
        assertEquals("instagram", ServiceCatalog.forPackage("com.instagram.android")?.id)
        assertNull(ServiceCatalog.forPackage("com.example.notes"))
        assertEquals(setOf("com.instagram.android", "com.instagram.lite", "com.snapchat.android"),
            ServiceCatalog.packagesFor(listOf("instagram", "snapchat", "missing")))
        assertTrue(ServiceCatalog.popular().isNotEmpty())
        assertEquals(ServiceCategory.entries.toSet(), ServiceCatalog.byCategory().keys)
    }

    @Test fun blockingInstagramCutsInstagramOnly() {
        val r = ServiceCatalog.domainRules(setOf("instagram"))
        assertTrue(r.blocks("instagram.com"))
        assertTrue(r.blocks("i.instagram.com"))
        assertTrue(r.blocks("scontent-bom1-1.cdninstagram.com"))
        assertFalse(r.blocks("whatsapp.net"))
        assertFalse(r.blocks("facebook.com"))
        assertFalse(r.blocks("static.xx.fbcdn.net"))
    }

    @Test fun perListRulesNeverIncludeSharedCdns() {
        val meta = ServiceCatalog.domainRules(setOf("facebook", "instagram", "messenger", "threads"))
        assertFalse(meta.blocks("video.fbcdn.net"))
        assertEquals(setOf("facebook", "instagram", "messenger", "threads"), ServiceCatalog.sharedOwners("video.xx.fbcdn.net"))
        assertEquals(setOf("youtube", "youtube_music", "youtube_kids"), ServiceCatalog.sharedOwners("youtubei.googleapis.com"))
        assertNull(ServiceCatalog.sharedOwners("x.youtubei.googleapis.com"))
        assertNull(ServiceCatalog.sharedOwners("googleapis.com"))
        assertNull(ServiceCatalog.sharedOwners(""))
    }

    @Test fun explicitSitesRemoveCarveOutsAtOrBelowThem() {
        assertFalse(ServiceCatalog.domainRules(setOf("youtube")).blocks("music.youtube.com"))
        assertTrue(ServiceCatalog.domainRules(setOf("youtube"), setOf("music.youtube.com")).blocks("music.youtube.com"))
        assertTrue(ServiceCatalog.domainRules(setOf("youtube"), setOf("YouTube.com")).blocks("music.youtube.com"))
        assertTrue(ServiceCatalog.domainRules(setOf("youtube"), setOf("x.music.youtube.com")).blocks("x.music.youtube.com"))
        assertFalse(ServiceCatalog.domainRules(setOf("youtube"), setOf("x.music.youtube.com")).blocks("music.youtube.com"))
        assertTrue(ServiceCatalog.domainRules(emptySet(), setOf("example.com")).blocks("a.b.example.com"))
        assertTrue(ServiceCatalog.domainRules(emptySet(), setOf(" ")).isEmpty)
    }

    @Test fun amazonBlocksTheStorefrontButNotAwsPrimeVideoOrKindle() {
        val r = ServiceCatalog.domainRules(setOf("amazon"))
        listOf("www.amazon.in", "amazon.com", "m.amazon.co.uk", "amzn.to", "a.co").forEach { assertTrue(r.blocks(it), it) }
        listOf("s3.amazonaws.com", "www.primevideo.com", "atv-ps.amazon.com", "read.amazon.com", "m.media-amazon.com", "api.amazon.com")
            .forEach { assertFalse(r.blocks(it), it) }
    }

    @Test fun catalogCoversTheKnownAppHosts() {
        val tiktok = ServiceCatalog.domainRules(setOf("tiktok"))
        listOf("byteoversea.com", "ibytedtos.com", "ttwstatic.com", "tiktokw.us", "tiktokcdn-eu.com", "tiktokv.eu").forEach { assertTrue(tiktok.blocks("x.$it"), it) }
        val snap = ServiceCatalog.domainRules(setOf("snapchat"))
        listOf("snap.com", "app.sc-gw.com", "x.sc-prod.net", "feelinsonice-hrd.appspot.com").forEach { assertTrue(snap.blocks(it), it) }
        assertFalse(snap.blocks("other.appspot.com"))
        assertTrue(ServiceCatalog.domainRules(setOf("instagram")).blocks("scontent.igcdn.com"))
    }

    @Test fun gamesAreAppOnlyExceptRoblox() {
        val games = ServiceCatalog.byCategory().getValue(ServiceCategory.GAMES)
        assertEquals(listOf("roblox"), games.filterNot { it.appOnly }.map { it.id })
        assertFalse(ServiceCatalog.byId("amazon")!!.appOnly)
    }

    @Test fun blockingYoutubeLeavesGoogleAndYoutubeMusicAlone() {
        val r = ServiceCatalog.domainRules(setOf("youtube"))
        assertTrue(r.blocks("www.youtube.com"))
        assertTrue(r.blocks("m.youtube.com"))
        assertTrue(r.blocks("youtu.be"))
        assertTrue(r.blocks("youtube.googleapis.com"))
        assertFalse(r.blocks("music.youtube.com"))
        assertFalse(r.blocks("docs.google.com"))
        assertFalse(r.blocks("www.googleapis.com"))
        assertFalse(r.blocks("classroom.google.com"))
        assertFalse(r.blocks("googlevideo.com"))
        assertFalse(r.blocks("youtubei.googleapis.com"))
    }

    @Test fun labelBoundariesAndEmptyRules() {
        val r = ServiceCatalog.domainRules(setOf("x"))
        assertTrue(r.blocks("x.com"))
        assertTrue(r.blocks("pbs.twimg.com"))
        assertFalse(r.blocks("box.com"))
        assertFalse(r.blocks(""))
        assertTrue(DomainRules.EMPTY.isEmpty)
        assertFalse(DomainRules.EMPTY.blocks("x.com"))
        assertTrue(ServiceCatalog.domainRules(setOf("bgmi")).isEmpty)
    }
}
