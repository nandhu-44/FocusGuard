package com.focusguard.app.data

import com.focusguard.core.model.Config
import com.focusguard.core.model.Goal
import com.focusguard.core.model.ThemeMode
import com.focusguard.core.net.DnsProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConfigStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun missingFileGivesDefaults() = runTest {
        val store = ConfigStore(ConfigStore.createStore(tmp.root.resolve("config.json"), backgroundScope))
        val config = store.config.first()
        assertEquals(Config(), config)
        assertFalse(config.onboardingDone)
        assertEquals(Config.CURRENT_SCHEMA, config.schemaVersion)
    }

    @Test fun corruptFileFallsBackToDefaults() = runTest {
        val file = tmp.newFile("config.json").apply { writeText("{not json at all") }
        val store = ConfigStore(ConfigStore.createStore(file, backgroundScope))
        assertEquals(Config(), store.config.first())
    }

    @Test fun unknownKeysAndEnumValuesAreTolerated() = runTest {
        val file = tmp.newFile("config.json").apply {
            writeText("""{"schemaVersion":1,"onboardingDone":true,"themeMode":"NEON","fromTheFuture":{"x":1}}""")
        }
        val config = ConfigStore(ConfigStore.createStore(file, backgroundScope)).config.first()
        assertTrue(config.onboardingDone)
        assertEquals(ThemeMode.DARK, config.themeMode)
    }

    @Test fun filesFromBeforeWebsiteBlockingGetSafeDefaults() = runTest {
        val file = tmp.newFile("config.json").apply {
            writeText("""{"schemaVersion":1,"onboardingDone":true,"blocklists":[{"id":"a","name":"A","services":["instagram"]}],"alwaysAllowed":[]}""")
        }
        val config = ConfigStore(ConfigStore.createStore(file, backgroundScope)).config.first()
        assertTrue(config.webBlocking)
        assertFalse(config.strictDns)
        assertTrue(config.hasWebsiteRules)
    }

    @Test fun filesFromBeforeM7GetSafeDefaultsAndUnknownFiltersFallBack() = runTest {
        val file = tmp.newFile("config.json").apply {
            writeText("""{"schemaVersion":1,"onboardingDone":true,"dnsProvider":"A_FILTER_FROM_THE_FUTURE"}""")
        }
        val config = ConfigStore(ConfigStore.createStore(file, backgroundScope)).config.first()
        assertTrue(config.onboardingDone)
        assertEquals(DnsProvider.NETWORK, config.dnsProvider)
        assertFalse(config.hideNotifications)
        assertFalse(config.dynamicColor)
    }

    @Test fun updatesArePersistedWithSchemaVersion() = runTest {
        val file = tmp.root.resolve("config.json")
        val store = ConfigStore(ConfigStore.createStore(file, backgroundScope))
        store.completeOnboarding(Goal.EXAM_LOCK_IN)
        store.setTheme(ThemeMode.LIGHT)
        val saved = StoreJson.decodeFromString(Config.serializer(), file.readText())
        assertEquals(Config(onboardingDone = true, goal = Goal.EXAM_LOCK_IN, themeMode = ThemeMode.LIGHT), saved)
        assertTrue(file.readText().contains("\"schemaVersion\":${Config.CURRENT_SCHEMA}"))
    }
}
