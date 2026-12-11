package com.focusguard.app.system

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EssentialsProviderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun register(pkg: String, filter: IntentFilter) {
        val component = ComponentName(pkg, "$pkg.Picker")
        val pm = shadowOf(context.packageManager)
        pm.addActivityIfNotPresent(component)
        pm.addIntentFilterForActivity(component, filter)
    }

    @Test fun filePickersAndGalleriesOnThePhoneAreFound() {
        register("com.sec.android.app.myfiles", IntentFilter(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            addCategory(Intent.CATEGORY_OPENABLE)
            addDataType("*/*")
        })
        register("com.example.gallery", IntentFilter(Intent.ACTION_PICK).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            addDataType("image/*")
        })
        register("com.example.game", IntentFilter(Intent.ACTION_VIEW).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            addDataType("image/*")
        })
        val provider = EssentialsProvider(context)
        provider.refresh()
        val pickers = provider.pickers.value
        assertTrue("com.sec.android.app.myfiles" in pickers, "$pickers")
        assertTrue("com.example.gallery" in pickers, "$pickers")
        assertFalse("com.example.game" in pickers)
        assertFalse(context.packageName in pickers)
    }
}
