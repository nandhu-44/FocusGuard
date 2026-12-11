package com.focusguard.app.notify

import android.app.Notification
import android.content.Context
import android.content.res.Resources
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import android.provider.Settings
import com.focusguard.app.FocusGuardApp
import com.focusguard.app.MainViewModel
import com.focusguard.app.system.Health
import com.focusguard.core.model.Blocklist
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNotificationListenerService
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotificationHiderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val graph = (context as FocusGuardApp).graph
    private val controller = Robolectric.buildService(NotificationHider::class.java).create()
    private val service = controller.get()

    @After fun tearDown() {
        service.onListenerDisconnected()
        ShadowNotificationListenerService.reset()
        setAccess(false)
    }

    private fun setAccess(allowed: Boolean) = Settings.Secure.putString(
        context.contentResolver,
        "enabled_notification_listeners",
        if (allowed) NotificationHider.component(context).flattenToString() else "",
    )

    private fun notification(text: String = "New post", build: NotificationCompat.Builder.() -> Unit = {}): Notification =
        NotificationCompat.Builder(context, "c").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Social").setContentText(text).apply(build).build()

    private fun post(pkg: String, id: Int, notification: Notification): String = shadowOf(service).addActiveNotification(pkg, id, notification)

    private fun described(key: String) = service.active().single { it.key == key }

    private fun idleUntil(check: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!check() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue(check(), "timed out")
    }

    @Test fun flagsGroupsAndKindsAreRead() {
        val plainKey = post("com.social", 1, notification { setCategory(NotificationCompat.CATEGORY_MESSAGE) })
        val ongoingKey = post("com.social", 2, notification { setOngoing(true) })
        val summaryKey = post("com.social", 3, notification { setGroup("chat").setGroupSummary(true) })
        val childKey = post("com.social", 4, notification { setGroup("chat") })
        val plain = described(plainKey)
        assertEquals("com.social", plain.pkg)
        assertEquals("msg", plain.category)
        assertFalse(plain.ongoing)
        assertTrue(plain.clearable)
        assertNull(plain.group)
        assertFalse(plain.summary)
        assertTrue(described(ongoingKey).ongoing)
        assertFalse(described(ongoingKey).clearable)
        assertTrue(described(summaryKey).summary)
        assertEquals(described(summaryKey).group, described(childKey).group)
        assertFalse(described(childKey).summary)
    }

    @Test fun codesAreFoundWhereverAppsPutThem() {
        val big = post("com.social", 1, notification("Tap to read") { setStyle(NotificationCompat.BigTextStyle().bigText("Your login code is 482913")) })
        val inbox = post("com.social", 2, notification("2 messages") { setStyle(NotificationCompat.InboxStyle().addLine("hi").addLine("OTP 7731 for your order")) })
        val chat = post(
            "com.social",
            3,
            notification("Chat") {
                setStyle(NotificationCompat.MessagingStyle(Person.Builder().setName("Me").build()).addMessage("Use 5521 to verify", 0L, Person.Builder().setName("Bank").build()))
            },
        )
        val plain = post("com.social", 4, notification("3 new likes on your post 2024"))
        assertTrue(described(big).showsCode())
        assertTrue(described(inbox).showsCode())
        assertTrue(described(chat).showsCode())
        assertFalse(described(plain).showsCode())
    }

    @Test fun textAndroidHidesBecauseItHoldsACodeIsNeverHeld() {
        val system = Resources.getSystem()
        val id = system.getIdentifier("redacted_notification_message", "string", "android")
        assumeTrue(id != 0)
        val key = post("com.social", 1, notification(system.getString(id)))
        assertTrue(described(key).showsCode())
    }

    @Test fun switchedOffItAsksAndroidToUnbindIt() {
        service.onListenerConnected()
        idleUntil { shadowOf(service).unbindRequestCount > 0 }
        assertTrue(NotificationHider.listening.value)
        service.onListenerDisconnected()
        assertFalse(NotificationHider.listening.value)
    }

    @Test fun switchedOnItHoldsBackNotificationsOfBlockedAppsOnly() {
        runBlocking {
            graph.configStore.update { it.copy(hideNotifications = true, blocklists = listOf(Blocklist("d", "Distractions", apps = setOf("com.social")))) }
            withTimeout(10_000) { graph.policyRepository.policy.first { "com.social" in it.watchedPackages } }
        }
        val blocked = post("com.social", 1, notification())
        val call = post("com.social", 2, notification { setCategory(NotificationCompat.CATEGORY_CALL) })
        val code = post("com.social", 3, notification("Your code is 123456"))
        val other = post("com.other", 4, notification())
        service.onListenerConnected()
        idleUntil { blocked in service.heldKeys }
        assertEquals(setOf(blocked), service.heldKeys)
        assertFalse(call in service.heldKeys || code in service.heldKeys || other in service.heldKeys)
        assertEquals(0, shadowOf(service).unbindRequestCount)
        runBlocking { graph.configStore.update { it.copy(hideNotifications = false) } }
        idleUntil { shadowOf(service).unbindRequestCount > 0 }
        assertTrue(service.heldKeys.isEmpty())
    }

    @Test fun switchingItOnWithAccessSavesTheChoiceThenAsksAndroidToBindIt() {
        setAccess(true)
        assertTrue(Health.notificationAccess(context))
        val before = ShadowNotificationListenerService.getRebindRequestCount()
        MainViewModel(graph).setHideNotifications(true)
        idleUntil { ShadowNotificationListenerService.getRebindRequestCount() > before }
        assertTrue(runBlocking { graph.configStore.config.first() }.hideNotifications)
    }

    @Test fun switchingItOnWithoutAccessOnlySavesTheChoice() {
        setAccess(false)
        assertFalse(Health.notificationAccess(context))
        val before = ShadowNotificationListenerService.getRebindRequestCount()
        MainViewModel(graph).setHideNotifications(true)
        idleUntil { runBlocking { graph.configStore.config.first() }.hideNotifications }
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertEquals(before, ShadowNotificationListenerService.getRebindRequestCount())
    }

    private fun rebindsOnReopen(): Int {
        val before = ShadowNotificationListenerService.getRebindRequestCount()
        val vm = MainViewModel(graph)
        val ui = vm.viewModelScope.launch { vm.state.collect {} }
        vm.refresh()
        idleUntil { vm.state.value?.health?.notificationAccess == true }
        ui.cancel()
        return ShadowNotificationListenerService.getRebindRequestCount() - before
    }

    @Test fun reopeningTheAppRebindsHidingThatAndroidHasNotStarted() {
        setAccess(true)
        runBlocking { graph.configStore.update { it.copy(hideNotifications = true) } }
        assertEquals(1, rebindsOnReopen())
    }

    @Test fun reopeningTheAppLeavesHidingAloneWhenItIsOff() {
        setAccess(true)
        assertEquals(0, rebindsOnReopen())
    }

    @Test fun reopeningTheAppLeavesRunningHidingAlone() {
        setAccess(true)
        runBlocking { graph.configStore.update { it.copy(hideNotifications = true) } }
        service.onListenerConnected()
        assertTrue(NotificationHider.listening.value)
        assertEquals(0, rebindsOnReopen())
    }

    @Test fun turningItOnAsksAndroidToBindItAgain() {
        val before = ShadowNotificationListenerService.getRebindRequestCount()
        NotificationHider.rebind(context)
        assertEquals(before + 1, ShadowNotificationListenerService.getRebindRequestCount())
    }
}
