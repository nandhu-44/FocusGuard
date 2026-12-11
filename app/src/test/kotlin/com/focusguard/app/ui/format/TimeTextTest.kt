package com.focusguard.app.ui.format

import com.focusguard.core.model.TimeRange
import com.focusguard.core.model.WeeklySchedule
import com.focusguard.app.system.AppInfo
import com.focusguard.app.ui.blocks.filterApps
import com.focusguard.app.ui.blocks.isSavable
import com.focusguard.app.ui.blocks.targetsSummary
import com.focusguard.app.ui.block.BlockUi
import com.focusguard.app.ui.block.againPhrase
import com.focusguard.app.ui.block.reasonText
import com.focusguard.app.ui.today.ShieldStatus
import com.focusguard.app.ui.today.TodayUi
import com.focusguard.app.ui.today.plural
import com.focusguard.app.ui.today.status
import com.focusguard.core.model.Activation
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.DailyLimit
import com.focusguard.core.policy.BlockKind
import com.focusguard.app.ui.blocks.summary
import com.focusguard.app.system.HealthState
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TimeTextTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(d: Int, h: Int, m: Int) = ZonedDateTime.of(LocalDateTime.of(2026, 12, d, h, m), zone).toInstant().toEpochMilli()

    @Test fun clockIn24And12Hours() {
        assertEquals("09:05", TimeText.clock(545, true))
        assertEquals("9:05 AM", TimeText.clock(545, false))
        assertEquals("12:00 AM", TimeText.clock(0, false))
        assertEquals("12:30 PM", TimeText.clock(750, false))
        assertEquals("11:59 PM", TimeText.clock(1439, false))
    }

    @Test fun untilSaysTodayTomorrowOrWeekday() {
        assertEquals("17:00", TimeText.until(at(7, 17, 0), at(7, 10, 0), zone, true, Locale.US))
        assertEquals("tomorrow 09:00", TimeText.until(at(8, 9, 0), at(7, 22, 0), zone, true, Locale.US))
        assertEquals("Fri 9:00 AM", TimeText.until(at(11, 9, 0), at(7, 22, 0), zone, false, Locale.US))
        assertEquals("midnight", TimeText.until(at(8, 0, 0), at(7, 22, 0), zone, false, Locale.US))
        assertEquals("Wed 00:00", TimeText.until(at(9, 0, 0), at(7, 22, 0), zone, true, Locale.US))
    }

    @Test fun durationsAndCountdowns() {
        assertEquals("45 min", TimeText.duration(45))
        assertEquals("2 h", TimeText.duration(120))
        assertEquals("1 h 30 min", TimeText.duration(90))
        assertEquals("0 min", TimeText.durationMs(59_000))
        assertEquals("25:00", TimeText.countdown(25 * 60_000L))
        assertEquals("00:01", TimeText.countdown(1))
        assertEquals("00:00", TimeText.countdown(-5))
        assertEquals("1:05:09", TimeText.countdown((3600 + 5 * 60 + 9) * 1000L))
    }

    @Test fun limitSummariesAndValidation() {
        assertEquals("30 min a day · 5 opens", DailyLimit(minutes = 30, opens = 5).summary(true))
        assertEquals("Allowed Every day, 18:00 – 21:00", DailyLimit(hours = WeeklySchedule(ranges = listOf(TimeRange(1080, 1260)))).summary(true))
        assertEquals("1 open", DailyLimit(opens = 1).summary(true))
        assertEquals("Daily limit", DailyLimit().summary(true))
        assertEquals("1 h a day", Activation.Limited(DailyLimit(minutes = 60)).summary(false))
        assertTrue(Blocklist("", "A", apps = setOf("g"), activation = Activation.Limited(DailyLimit(minutes = 30))).isSavable())
        assertFalse(Blocklist("", "A", apps = setOf("g"), activation = Activation.Limited(DailyLimit())).isSavable())
    }

    @Test fun dayAndScheduleLabels() {
        assertEquals("Every day", TimeText.days(WeeklySchedule.ALL_DAYS))
        assertEquals("Weekdays", TimeText.days(WeeklySchedule.WEEKDAYS))
        assertEquals("Weekends", TimeText.days(WeeklySchedule.WEEKENDS))
        assertEquals("No days", TimeText.days(0))
        assertEquals("Mon, Wed", TimeText.days(0b101))
        assertEquals("All day", TimeText.range(TimeRange(0, 0), true))
        assertEquals("Weekdays, 09:00 – 17:00, 22:00 – 07:00",
            TimeText.schedule(WeeklySchedule(WeeklySchedule.WEEKDAYS, listOf(TimeRange(540, 1020), TimeRange(1320, 420))), true))
        assertEquals("S", TimeText.dayLetter(6))
    }

    @Test fun listSummaries() {
        assertEquals("Instagram, TikTok, X (Twitter) +1 · 2 other apps · 1 website",
            Blocklist("a", "A", services = setOf("youtube", "tiktok", "instagram", "x"), apps = setOf("a", "b"), domains = setOf("x.org")).targetsSummary())
        assertEquals("Empty", Blocklist("b", "B").targetsSummary())
        assertEquals("1 app", plural(1, "app"))
        assertEquals("0 blocks", plural(0, "block"))
    }

    @Test fun savableRules() {
        assertFalse(Blocklist("", " ", services = setOf("x")).isSavable())
        assertFalse(Blocklist("", "A").isSavable())
        assertTrue(Blocklist("", "A", apps = setOf("com.game")).isSavable())
        assertFalse(Blocklist("", "A", apps = setOf("g"), activation = Activation.Scheduled(WeeklySchedule(0, listOf(TimeRange(1, 2))))).isSavable())
        assertFalse(Blocklist("", "A", apps = setOf("g"), activation = Activation.Scheduled(WeeklySchedule(ranges = emptyList()))).isSavable())
    }

    @Test fun appFilterHidesEssentialsAndMatchesLabelOrPackage() {
        val apps = listOf(AppInfo("com.game", "Fun Game"), AppInfo("com.android.settings", "Settings"), AppInfo("org.news", "Daily"))
        assertEquals(listOf("com.game", "org.news"), filterApps(apps, setOf("com.android.settings"), "").map { it.pkg })
        assertEquals(listOf("com.game"), filterApps(apps, emptySet(), "fun").map { it.pkg })
        assertEquals(listOf("org.news"), filterApps(apps, emptySet(), "org.").map { it.pkg })
    }

    @Test fun blockReasonAndShieldStatus() {
        assertEquals("Your \"Work\" schedule keeps it closed until 17:00.", BlockUi("p", "App", "Work", BlockKind.SCHEDULE, "17:00").reasonText())
        assertEquals("It is in your \"Distractions\" list, so it stays closed.", BlockUi("p", "App", "Distractions", BlockKind.LIST, null).reasonText())
        assertEquals(
            "You've used today's 30 minutes for \"Social\". It opens again at midnight.",
            BlockUi("p", "App", "Social", BlockKind.TIME_LIMIT, "midnight", 30).reasonText(),
        )
        assertEquals(
            "You've opened \"Social\" apps 5 times today, your daily limit. It opens again tomorrow at 09:00.",
            BlockUi("p", "App", "Social", BlockKind.OPENS_LIMIT, "tomorrow 09:00", 5).reasonText(),
        )
        assertEquals("\"Social\" apps are only allowed at the times you set. It opens again at 18:00.", BlockUi("p", "App", "Social", BlockKind.HOURS, "18:00").reasonText())
        assertEquals("Fri at 9:00 AM", againPhrase("Fri 9:00 AM"))
        assertEquals("at 9:00 AM", againPhrase("9:00 AM"))
        assertEquals("at midnight", againPhrase("midnight"))
        assertEquals("soon", againPhrase("soon"))
        assertEquals("You're in a focus session until 15:45.", BlockUi("p", "App", "Focus session", BlockKind.FOCUS, "15:45").reasonText())
        assertEquals("Only your focus apps work until 15:45.", BlockUi("p", "App", "Focus session", BlockKind.FOCUS_ONLY, "15:45").reasonText())
        assertEquals("Only your focus apps work right now.", BlockUi("p", "App", "Focus session", BlockKind.FOCUS_ONLY, null).reasonText())
        assertEquals("You've used today's time for \"Social\".", BlockUi("p", "App", "Social", BlockKind.TIME_LIMIT, null).reasonText())
        fun status(enabled: Boolean, running: Boolean, blocks: Boolean) = TodayUi(null, HealthState(enabled, running), blocks, 0, 0).status()
        assertEquals(ShieldStatus.OFF, status(false, false, true))
        assertEquals(ShieldStatus.STOPPED, status(true, false, true))
        assertEquals(ShieldStatus.EMPTY, status(true, true, false))
        assertEquals(ShieldStatus.ON, status(true, true, true))
        assertTrue(HealthState(true, false).needsRestart)
        assertTrue(HealthState(true, true).protecting)
    }
}
