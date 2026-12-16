package com.focusguard.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.focusguard.app.system.HealthState
import com.focusguard.app.ui.focus.LocalFixedNow
import com.focusguard.app.ui.nav.AppRoot
import com.focusguard.app.ui.nav.Tab
import com.focusguard.app.ui.theme.FocusGuardTheme
import com.focusguard.core.model.Config
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Config as RobolectricConfig
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RobolectricConfig(sdk = [35], qualifiers = "w360dp-h780dp-xhdpi")
class BottomBarTest {
    @get:Rule val compose = createComposeRule()

    private val now = 1_796_558_400_000L
    private val state = AppUiState(Config(onboardingDone = true), health = HealthState(accessibilityEnabled = true, serviceRunning = true), now = now)
    private val inBar = hasAnyAncestor(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

    private fun show(fontScale: Float) = compose.setContent {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalFixedNow provides now, LocalDensity provides Density(density.density, fontScale)) {
            FocusGuardTheme { AppRoot(state, "t", AppActions(), startTab = Tab.TODAY) }
        }
    }

    private fun lines(): List<Pair<Int, Float>> = Tab.entries.map { tab ->
        val node = compose.onNode(hasText(tab.label) and inBar, useUnmergedTree = true).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        check(node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results) == true)
        val layout = results.single()
        layout.lineCount to node.positionInRoot.y + layout.firstBaseline
    }

    private fun assertOneLineOnOneBaseline() {
        val labels = lines()
        labels.forEachIndexed { i, (count, _) -> assertEquals(1, count, "${Tab.entries[i].label} wraps onto $count lines") }
        val baselines = labels.map { it.second }
        assertTrue(baselines.max() - baselines.min() < 0.5f, "labels sit on different baselines: $baselines")
    }

    @Test fun withLargeTextEveryLabelStaysOnOneLineAndOneBaseline() {
        show(1.8f)
        assertOneLineOnOneBaseline()
    }

    @Test fun withNormalTextEveryLabelSharesOneBaseline() {
        show(1f)
        assertOneLineOnOneBaseline()
    }
}
