package com.focusguard.app.focus

import androidx.test.core.app.ApplicationProvider
import com.focusguard.app.FocusGuardApp
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.FocusPrefs
import com.focusguard.core.model.Window
import com.focusguard.core.policy.DnsVerdict
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config as RobolectricConfig
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@RobolectricConfig(sdk = [35])
class PausedListsEndToEndTest {
    @Test fun aDefaultFocusSessionBlocksActiveListsButNotPausedOnes() = runBlocking {
        withTimeout(10_000) {
            val graph = ApplicationProvider.getApplicationContext<FocusGuardApp>().graph
            graph.awaitClock()
            val config = Config(
                onboardingDone = true,
                blocklists = listOf(
                    Blocklist("on", "Distractions", services = setOf("instagram")),
                    Blocklist("off", "Old exam", services = setOf("tiktok"), enabled = false),
                ),
            )
            graph.configStore.update { config }
            graph.focusController.start(FocusPrefs(), config, "", { "s1" }).join()
            val state = graph.policyRepository.domain.first { d -> d?.policy?.lists?.any { it.timing is Window } == true }!!
            val now = graph.now()
            assertEquals(setOf("on"), graph.runtime.value!!.session!!.listIds)
            assertIs<DnsVerdict.Block>(state.policy.decide("www.instagram.com", now))
            assertIs<DnsVerdict.Allow>(state.policy.decide("www.tiktok.com", now))
            assertTrue(graph.policyRepository.policy.value.decide("com.zhiliaoapp.musically", now) !is com.focusguard.core.policy.Verdict.Block)
        }
    }
}
