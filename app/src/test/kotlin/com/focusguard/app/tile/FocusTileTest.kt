package com.focusguard.app.tile

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.focusguard.app.FocusGuardApp
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.FocusPrefs
import com.focusguard.core.model.FocusPreset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config as RobolectricConfig
import kotlin.test.assertEquals
import kotlin.test.assertIs

@RunWith(RobolectricTestRunner::class)
@RobolectricConfig(sdk = [35])
class FocusTileTest {
    private val list = Blocklist("d", "Distractions", services = setOf("instagram"))
    private val ready = Config(onboardingDone = true, blocklists = listOf(list))

    @Test fun aRunningSessionOpensInsteadOfStopping() {
        assertEquals(TileAction.OpenSession, FocusTile.action(ready, sessionRunning = true))
    }

    @Test fun theFirstPresetStartsInOneTap() {
        val config = ready.copy(focus = FocusPrefs(minutes = 25, presets = listOf(FocusPreset("p", "Deep work", minutes = 90))))
        val action = assertIs<TileAction.Start>(FocusTile.action(config, sessionRunning = false))
        assertEquals(90, action.prefs.minutes)
        assertEquals("Deep work", FocusTile.subtitle(config, null))
        assertEquals("12 min left", FocusTile.subtitle(config, 12))
    }

    @Test fun aLockedPresetOrNothingToBlockOpensTheAppToConfirm() {
        val locked = ready.copy(focus = FocusPrefs(presets = listOf(FocusPreset("p", "Locked", minutes = 60, locked = true))))
        assertEquals(TileAction.OpenSetup, FocusTile.action(locked, sessionRunning = false))
        assertEquals(TileAction.OpenSetup, FocusTile.action(Config(onboardingDone = true), sessionRunning = false))
        assertEquals(TileAction.OpenSetup, FocusTile.action(ready.copy(onboardingDone = false), sessionRunning = false))
        assertEquals(TileAction.OpenSetup, FocusTile.action(null, sessionRunning = false))
    }

    @Test fun startingASessionKeepsSavedPresets() {
        val graph = ApplicationProvider.getApplicationContext<FocusGuardApp>().graph
        val presets = listOf(FocusPreset("p", "Deep work", minutes = 90))
        runBlocking {
            withTimeout(5_000) {
                graph.awaitClock()
                graph.configStore.update { ready.copy(focus = FocusPrefs(presets = presets)) }
                graph.focusController.start(FocusPrefs(minutes = 30), graph.configStore.config.first(), "") { "s" }.join()
                val config = graph.configStore.config.first()
                assertEquals(30, config.focus.minutes)
                assertEquals(presets, config.focus.presets)
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
    }
}
