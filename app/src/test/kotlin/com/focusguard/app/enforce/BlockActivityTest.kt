package com.focusguard.app.enforce

import android.app.Application
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import com.focusguard.core.policy.BlockKind
import com.focusguard.core.policy.BlockReason
import com.focusguard.core.policy.Verdict
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BlockActivityTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val block = Verdict.Block(BlockReason("d", "Distractions", BlockKind.LIST), null)

    @Test fun leavingTheBlockScreenClosesItSoItNeverLingersInTheBackground() {
        val controller = Robolectric.buildActivity(BlockActivity::class.java, BlockActivity.intent(app, "com.example.blocked", block)).setup()
        controller.pause().stop()
        assertTrue(controller.get().isFinishing, "switching away finishes the block screen")
    }

    @Test fun turningTheScreenOffKeepsTheBlockScreenInPlace() {
        val power = shadowOf(app.getSystemService(PowerManager::class.java))
        val controller = Robolectric.buildActivity(BlockActivity::class.java, BlockActivity.intent(app, "com.example.blocked", block)).setup()
        try {
            power.setIsInteractive(false)
            controller.pause().stop()
            assertFalse(controller.get().isFinishing, "the blocked app doesn't reappear when the screen comes back on")
        } finally {
            power.setIsInteractive(true)
        }
    }
}
