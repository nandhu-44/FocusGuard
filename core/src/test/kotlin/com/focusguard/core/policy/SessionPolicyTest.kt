package com.focusguard.core.policy

import com.focusguard.core.model.Activation
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.FocusSession
import com.focusguard.core.model.TimeRange
import com.focusguard.core.model.WeeklySchedule
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionPolicyTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(h: Int, m: Int = 0) = ZonedDateTime.of(LocalDateTime.of(2026, 12, 7, h, m), zone).toInstant().toEpochMilli()
    private val essentials = Essentials.build("com.focusguard.app", setOf("com.launcher", "com.keyboard"))
    private val paused = Blocklist("p", "Games", apps = setOf("com.game"), enabled = false)
    private val evenings = Blocklist(
        "e", "Evenings", apps = setOf("com.video"),
        activation = Activation.Scheduled(WeeklySchedule(ranges = listOf(TimeRange(18 * 60, 21 * 60)))),
    )
    private val config = Config(blocklists = listOf(paused, evenings), alwaysAllowed = setOf("com.bank"))
    private val launchable = setOf("com.game", "com.video", "com.notes", "com.chat", "com.bank", "com.android.vending", "com.android.settings")

    private fun session(listIds: Set<String> = emptySet(), allowed: Set<String>? = null) =
        FocusSession("f1", at(17), at(18), listIds, allowed)

    private fun policy(s: FocusSession?) = CompiledPolicy.compile(config, essentials, zone, s, launchable)

    @Test fun aSessionBlocksItsListsEvenWhenTheyArePaused() {
        val p = policy(session(setOf("p")))
        val v = p.decide("com.game", at(17, 30))
        assertIs<Verdict.Block>(v)
        assertEquals(BlockReason("f1", CompiledPolicy.FOCUS_NAME, BlockKind.FOCUS), v.reason)
        assertEquals(at(18), v.until)
        assertEquals(at(18), p.nextChangeAt("com.game", at(17, 30)))
        assertEquals(Verdict.Allow, p.decide("com.game", at(18)))
        assertIs<Verdict.Block>(p.decide("com.game", at(16, 59)), "a clock moved back keeps the session on")
        assertEquals(at(18), p.nextChangeAt("com.game", at(16)))
        assertEquals(Verdict.Allow, p.decide("com.notes", at(17, 30)))
        assertEquals(Verdict.Allow, policy(null).decide("com.game", at(17, 30)))
    }

    @Test fun aSessionThatRunsIntoAScheduleReportsTheWholeBlock() {
        val p = policy(session(setOf("e")))
        val v = p.decide("com.video", at(17, 30))
        assertIs<Verdict.Block>(v)
        assertEquals(at(21), v.until)
    }

    @Test fun allowOnlyBlocksEveryOtherLaunchableApp() {
        val p = policy(session(allowed = setOf("com.notes")))
        val v = p.decide("com.chat", at(17, 30))
        assertIs<Verdict.Block>(v)
        assertEquals(BlockKind.FOCUS_ONLY, v.reason.kind)
        assertEquals(at(18), v.until)
        listOf("com.notes", "com.bank", "com.android.vending", "com.android.settings", "com.launcher", "com.keyboard", "com.focusguard.app", "com.service.only")
            .forEach { assertEquals(Verdict.Allow, p.decide(it, at(17, 30)), it) }
        assertEquals(Verdict.Allow, p.decide("com.chat", at(18)))
        assertEquals(setOf("com.chat", "com.game", "com.video"), p.blockedNow(at(17, 30)))
        assertEquals(setOf("com.video"), p.blockedNow(at(18, 30)))
        assertFalse(p.isEmpty)
    }

    @Test fun pickerAppsFoundOnThePhoneStayUsableInAllowOnly() {
        val files = "com.sec.android.app.myfiles"
        val p = CompiledPolicy.compile(config, essentials, zone, session(allowed = setOf("com.notes")), launchable + files, setOf(files))
        assertEquals(Verdict.Allow, p.decide(files, at(17, 30)))
        val withoutHelpers = CompiledPolicy.compile(config, essentials, zone, session(allowed = setOf("com.notes")), launchable + files)
        assertIs<Verdict.Block>(withoutHelpers.decide(files, at(17, 30)))
        val listed = CompiledPolicy.compile(
            config.copy(blocklists = listOf(Blocklist("a", "Always", apps = setOf(files)))), essentials, zone, session(allowed = emptySet()), launchable + files, setOf(files),
        )
        assertEquals(BlockKind.LIST, (listed.decide(files, at(17, 30)) as Verdict.Block).reason.kind)
        assertTrue(p.countsOpens("com.game").not())
    }

    @Test fun theLongestReasonExplainsTheBlock() {
        val withAlways = CompiledPolicy.compile(
            config.copy(blocklists = config.blocklists + Blocklist("a", "Always", apps = setOf("com.chat"))),
            essentials, zone, session(allowed = emptySet()), launchable,
        )
        val v = withAlways.decide("com.chat", at(17, 30))
        assertIs<Verdict.Block>(v)
        assertEquals(BlockKind.LIST, v.reason.kind)
        assertNull(v.until)
        assertTrue(CompiledPolicy.compile(Config(), essentials, zone).isEmpty)
        assertFalse(CompiledPolicy.compile(Config(), essentials, zone, session(allowed = emptySet()), launchable).isEmpty)
    }
}
