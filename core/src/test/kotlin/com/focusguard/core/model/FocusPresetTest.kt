package com.focusguard.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FocusPresetTest {
    private val prefs = FocusPrefs(minutes = 90, allowOnly = true, allowedApps = setOf("com.notes"), locked = true)

    @Test fun aPresetRestoresTheWholeSetup() {
        val preset = FocusPreset.from("p1", "  Deep work  ", prefs)
        assertEquals("Deep work", preset.name)
        val restored = FocusPrefs(minutes = 25).apply(preset)
        assertEquals(90, restored.minutes)
        assertTrue(restored.allowOnly)
        assertEquals(setOf("com.notes"), restored.allowedApps)
        assertTrue(restored.locked)
        assertTrue(preset.matches(restored))
        assertFalse(preset.matches(restored.copy(minutes = 30)))
    }

    @Test fun atMostFourPresetsAndSavingAgainReplaces() {
        var p = FocusPrefs()
        repeat(5) { p = p.withPreset(FocusPreset.from("p$it", "Preset $it", p.copy(minutes = 20 + it))) }
        assertEquals(FocusPrefs.MAX_PRESETS, p.presets.size)
        assertFalse(p.canSavePreset)
        p = p.withPreset(FocusPreset.from("p1", "Renamed", p.copy(minutes = 60)))
        assertEquals(listOf("p0", "p1", "p2", "p3"), p.presets.map { it.id })
        assertEquals(60, p.presets[1].minutes)
    }

    @Test fun renameAndRemove() {
        var p = FocusPrefs().withPreset(FocusPreset.from("a", "One", FocusPrefs()))
        p = p.renamePreset("a", "   ")
        assertEquals("One", p.presets.single().name)
        p = p.renamePreset("a", "A very long preset name that keeps going")
        assertEquals(FocusPreset.MAX_NAME, p.presets.single().name.length)
        assertTrue(p.withoutPreset("a").presets.isEmpty())
    }

    @Test fun blankNamesAreNotSaved() {
        assertTrue(FocusPrefs().withPreset(FocusPreset.from("a", " ", FocusPrefs())).presets.isEmpty())
    }

    @Test fun outOfRangeMinutesAreClampedWhenApplied() {
        val preset = FocusPreset("x", "Odd", minutes = 1)
        assertEquals(FocusSession.MIN_MINUTES, FocusPrefs().apply(preset).minutes)
    }

    @Test fun presetsSurviveTheConfigRoundTrip() {
        val config = Config(focus = FocusPrefs().withPreset(FocusPreset.from("a", "Read", FocusPrefs(minutes = 30))))
        val json = kotlinx.serialization.json.Json { encodeDefaults = true }
        assertEquals(config, json.decodeFromString(Config.serializer(), json.encodeToString(Config.serializer(), config)))
    }
}
