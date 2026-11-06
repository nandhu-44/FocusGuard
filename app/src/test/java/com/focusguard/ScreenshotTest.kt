package com.focusguard

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.ZoneId

/**
 * Renders the real screens to PNG files so the layout can be checked without a phone.
 * Skipped in normal test runs; use `./gradlew recordRoborazziDebug` (images land in app/build/screenshots).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h851dp-port-xxhdpi")
class ScreenshotTest {
    @get:Rule val rule = createComposeRule()

    private lateinit var ctx: Context

    @Before fun setUp() {
        assumeTrue("screenshots only run via recordRoborazziDebug", System.getProperty("roborazzi.test.record") == "true")
        ctx = ApplicationProvider.getApplicationContext()
        File("build/screenshots").mkdirs()
    }

    /** A believable week of data. */
    private fun seeded(themeId: String = "terminal"): UiState {
        val store = Store(ctx)
        val today = Schedule.epochDay(System.currentTimeMillis(), ZoneId.systemDefault())
        store.themeId = themeId; store.welcomeSeen = true
        val gym = Template(1, "Gym", since = today - 5); val read = Template(2, "Read 20 pages", since = today - 5)
        val meditate = Template(3, "Meditate", since = today - 3)
        store.templates = listOf(gym, read, meditate)
        var id = 1L
        val tasks = ArrayList<Task>()
        for (d in today - 5..today) {
            for ((tpl, doneDays) in listOf(gym to setOf(-5L, -4L, -2L, -1L), read to setOf(-5L, -3L, -2L), meditate to setOf(-2L, -1L))) {
                if (d < tpl.since) continue
                val off = d - today
                tasks += Task(id++, tpl.title, d, templateId = tpl.id, doneAt = if (off in doneDays) 1L else null)
            }
        }
        tasks += Task(id++, "Call the dentist", today, priority = true)
        tasks += Task(id++, "Finish project report", today - 2, doneAt = 1L)
        store.tasks = tasks
        for (o in 0..5) store.saveCheckin(Checkin(today - o, 3 + o % 3, o % 2 == 0, "", 150 + o * 20))
        for (o in 0..6) store.saveScreenMinutes(today - o, listOf(240, 170, 130, 150, 95, 205, 110)[o])
        store.addBlocked("com.instagram.android", "Instagram"); store.addBlocked("com.zhiliaoapp.musically", "TikTok")
        store.limits = mapOf("com.google.android.youtube" to 45, "com.reddit.frontpage" to 30)
        store.windows = mapOf("com.snapchat.android" to Window(18 * 60, 19 * 60))
        store.sites = setOf("reddit.com", "9gag.com", "tiktok.com", "youtube.com")
        return UiState(ctx)
    }

    private fun shoot(name: String, tab: Int, seg: Int = 0, more: String? = null, appsSeg: Int = 0, theme: String = "terminal") {
        val ui = seeded(theme)
        val t = mutableIntStateOf(tab); val s = mutableIntStateOf(seg)
        rule.mainClock.autoAdvance = true
        rule.setContent { AppContent(ui, t, s, mutableStateOf(more), appsSeg) }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/screenshots/$name.png")
    }

    @Test fun home() = shoot("01_home", 0)
    @Test fun homeMidnight() = shoot("02_home_midnight", 0, theme = "midnight")
    @Test fun homePaper() = shoot("03_home_paper_light", 0, theme = "paper")
    @Test fun tasks() = shoot("04_tasks", 1)
    @Test fun checkin() = shoot("05_checkin", 1, seg = 1)
    @Test fun focus() = shoot("06_focus", 2)
    @Test fun appsBlocked() = shoot("07_apps_blocked", 3, appsSeg = 0)
    @Test fun appsLimits() = shoot("08_apps_limits", 3, appsSeg = 1)
    @Test fun appsWindows() = shoot("09_apps_windows", 3, appsSeg = 2)
    @Test fun appsSites() = shoot("17_apps_websites", 3, appsSeg = 3)
    @Test fun more() = shoot("10_more", 4)
    @Test fun themes() = shoot("11_themes", 4, more = "THEMES")
    @Test fun guide() = shoot("12_guide", 4, more = "GUIDE")
    @Test fun progress() = shoot("13_progress", 4, more = "PROGRESS")
    @Test fun protection() = shoot("14_protection", 4, more = "PROTECTION")

    private fun shootFocusHome(name: String, notice: String?, session: Boolean) {
        val store = Store(ctx)
        if (session) store.startSession(45, setOf("com.example.notes"), false, "Finish project report") else store.endSession()
        val ui = seeded()
        rule.setContent { FocusTheme(ui.theme) { FocusHomeContent(ui, notice, {}, {}) } }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/screenshots/$name.png")
    }

    @Test fun focusHome() = shootFocusHome("15_focus_home", null, session = true)
    @Test fun focusHomeNotice() = shootFocusHome("16_notice_window", "Snapchat opens at 18:00", session = false)
}
