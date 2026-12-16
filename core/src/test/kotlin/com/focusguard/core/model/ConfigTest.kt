package com.focusguard.core.model

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConfigTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

    @Test fun defaultsAreSafe() {
        val config = Config()
        assertEquals(Config.CURRENT_SCHEMA, config.schemaVersion)
        assertFalse(config.onboardingDone)
        assertNull(config.goal)
        assertEquals(ThemeMode.DARK, config.themeMode)
        assertTrue(config.blocklists.isEmpty())
        assertTrue(config.alwaysAllowed.isEmpty())
        assertTrue(config.webBlocking)
        assertFalse(config.strictDns)
        assertFalse(config.hasWebsiteRules)
    }

    @Test fun websiteRulesComeFromSitesOrServicesWithWebsites() {
        assertFalse(Blocklist("a", "Apps", apps = setOf("com.game")).hasWebsiteRules)
        assertFalse(Blocklist("g", "Games", services = setOf("bgmi", "freefire")).hasWebsiteRules)
        assertTrue(Blocklist("r", "Roblox", services = setOf("roblox")).hasWebsiteRules)
        assertTrue(Blocklist("s", "Sites", domains = setOf("example.com")).hasWebsiteRules)
        assertTrue(Config(blocklists = listOf(Blocklist("i", "I", services = setOf("instagram")))).hasWebsiteRules)
        assertFalse(Config(blocklists = listOf(Blocklist("i", "I", services = setOf("instagram"), enabled = false))).hasWebsiteRules)
    }

    @Test fun storedFieldNamesStayStable() {
        val list = Blocklist("b1", "Study", apps = setOf("com.game"), activation = Activation.Scheduled(
            WeeklySchedule(WeeklySchedule.WEEKDAYS, listOf(TimeRange(540, 1020))),
        ))
        val text = json.encodeToString(Config.serializer(), Config(onboardingDone = true, goal = Goal.GUARDIAN, blocklists = listOf(list)))
        assertEquals(
            """{"schemaVersion":2,"onboardingDone":true,"goal":"GUARDIAN","themeMode":"DARK","blocklists":[{"id":"b1","name":"Study",""" +
                """"apps":["com.game"],"services":[],"domains":[],"activation":{"type":"schedule","schedule":{"days":31,""" +
                """"ranges":[{"startMinute":540,"endMinute":1020}]}},"enabled":true,"note":""}],"alwaysAllowed":[],"webBlocking":true,"strictDns":false,""" +
                """"focus":{"minutes":45,"allowOnly":false,"listIds":null,"allowedApps":[],"locked":false,"presets":[]},"dynamicColor":false,"hideNotifications":false,""" +
                """"appBlocking":"ACCESSIBILITY","customDns":{"servers":[],"dotHost":null},"dnsNotice":false}""",
            text,
        )
    }

    @Test fun limitsSerializeWithStableNames() {
        val limited = Blocklist("l", "Social", services = setOf("instagram"), activation = Activation.Limited(
            DailyLimit(minutes = 30, opens = 5, hours = WeeklySchedule(WeeklySchedule.ALL_DAYS, listOf(TimeRange(18 * 60, 21 * 60)))),
        ))
        val text = json.encodeToString(Blocklist.serializer(), limited)
        assertTrue(text.contains(""""activation":{"type":"limit","limit":{"minutes":30,"opens":5,"hours":{"days":127,"ranges":[{"startMinute":1080,"endMinute":1260}]}}}"""), text)
        assertEquals(limited, json.decodeFromString(Blocklist.serializer(), text))
        val old = """{"schemaVersion":1,"onboardingDone":true,"blocklists":[{"id":"a","name":"A","activation":{"type":"always"}}]}"""
        val config = json.decodeFromString(Config.serializer(), old)
        assertEquals(FocusPrefs(), config.focus)
        assertEquals(Activation.Always, config.blocklists.single().activation)
    }

    @Test fun dailyLimitsNeedSomethingToCount() {
        assertFalse(DailyLimit().isValid)
        assertFalse(DailyLimit(minutes = 0, opens = 0).isValid)
        assertTrue(DailyLimit(minutes = 30).isValid)
        assertEquals(30 * 60_000L, DailyLimit(minutes = 30).budgetMs)
        assertTrue(DailyLimit(opens = 3).isValid)
        assertNull(DailyLimit(opens = -1).opensPerDay)
        assertTrue(DailyLimit(hours = WeeklySchedule(ranges = listOf(TimeRange(60, 120)))).isValid)
        assertFalse(DailyLimit(minutes = 30, hours = WeeklySchedule(days = 0, ranges = listOf(TimeRange(60, 120)))).isValid)
        assertFalse(DailyLimit(hours = WeeklySchedule(ranges = emptyList())).isValid)
    }

    @Test fun roundTripAndForwardCompatibility() {
        val original = Config(
            onboardingDone = true, goal = Goal.EXAM_LOCK_IN, themeMode = ThemeMode.SYSTEM,
            blocklists = listOf(Blocklist("a", "A", services = setOf("instagram")), Blocklist("b", "B", activation = Activation.Always)),
            alwaysAllowed = setOf("com.bank"),
        )
        assertEquals(original, json.decodeFromString(Config.serializer(), json.encodeToString(Config.serializer(), original)))
        val newer = """{"schemaVersion":7,"onboardingDone":true,"goal":"DAILY_GUARD","themeMode":"NEON","extra":[1,2]}"""
        assertEquals(Config(7, true, Goal.DAILY_GUARD, ThemeMode.DARK), json.decodeFromString(Config.serializer(), newer))
    }

    @Test fun upsertAndRemoveBlocklists() {
        val a = Blocklist("a", "A")
        val config = Config().upsert(a).upsert(Blocklist("b", "B")).upsert(a.copy(name = "A2"))
        assertEquals(listOf("A2", "B"), config.blocklists.map { it.name })
        assertEquals("B", config.blocklist("b")?.name)
        assertEquals(listOf("b"), config.remove("a").blocklists.map { it.id })
        assertTrue(Blocklist("e", "Empty").isEmpty)
        assertFalse(a.copy(domains = setOf("x.com")).isEmpty)
    }

    @Test fun onboardingCreatesTheDistractionsListOnce() {
        var n = 0
        val ids = { "id${++n}" }
        val done = Config().completeOnboarding(Goal.EXAM_LOCK_IN, setOf("instagram", "youtube"), ids)
        assertTrue(done.onboardingDone)
        assertEquals(Goal.EXAM_LOCK_IN, done.goal)
        assertEquals(listOf(Blocklist("id1", Config.DEFAULT_LIST_NAME, services = setOf("instagram", "youtube"))), done.blocklists)
        val again = done.completeOnboarding(Goal.DAILY_GUARD, setOf("tiktok"), ids)
        assertEquals(1, again.blocklists.size)
        assertEquals(Goal.DAILY_GUARD, again.goal)
        assertTrue(Config().completeOnboarding(Goal.GUARDIAN, emptySet(), ids).blocklists.isEmpty())
    }

    @Test fun saveAssignsIdsAndTogglesEnabled() {
        val saved = Config().save(Blocklist("", "New", apps = setOf("com.game")), { "fresh" })
        assertEquals("fresh", saved.blocklists.single().id)
        val kept = saved.save(saved.blocklists.single().copy(name = "Renamed"), { "unused" })
        assertEquals(listOf("fresh" to "Renamed"), kept.blocklists.map { it.id to it.name })
        assertFalse(kept.setEnabled("fresh", false).blocklists.single().enabled)
        assertEquals(kept, kept.setEnabled("missing", false))
    }

    @Test fun timeRangeLengths() {
        assertEquals(60, TimeRange(600, 660).lengthMinutes)
        assertEquals(180, TimeRange(1320, 60).lengthMinutes)
        assertEquals(1440, TimeRange(0, 0).lengthMinutes)
    }

    @Test fun notesAreTidiedAndCapped() {
        val list = Blocklist("a", "A").withNote("  Finish\n the   essay  ")
        assertEquals("Finish the essay", list.note)
        assertEquals(Blocklist.MAX_NOTE, Blocklist("a", "A").withNote("x".repeat(500)).note.length)
    }

    @Test fun olderConfigsWithoutTheNewFieldsStillLoad() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val old = """{"schemaVersion":1,"blocklists":[{"id":"a","name":"A","apps":["com.a"]}],"focus":{"minutes":30}}"""
        val config = json.decodeFromString(Config.serializer(), old)
        assertEquals(AppBlocking.ACCESSIBILITY, config.appBlocking)
        assertEquals("", config.blocklists.single().note)
        assertTrue(config.focus.presets.isEmpty())
    }
}
