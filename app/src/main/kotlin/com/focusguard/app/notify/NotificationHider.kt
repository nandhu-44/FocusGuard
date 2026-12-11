package com.focusguard.app.notify

import android.annotation.SuppressLint
import android.app.Notification
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Resources
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.content.ContextCompat
import androidx.core.os.BundleCompat
import com.focusguard.app.AppGraph
import com.focusguard.app.FocusGuardApp
import com.focusguard.app.system.attempt
import com.focusguard.core.model.DayUsage
import com.focusguard.core.notify.HidingController
import com.focusguard.core.notify.HidingHost
import com.focusguard.core.notify.OneTimeCode
import com.focusguard.core.notify.PostedNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class NotificationHider : NotificationListenerService(), HidingHost {

    private val handler = Handler(Looper.getMainLooper())
    private val sweepToken = Any()
    private var scope: CoroutineScope? = null
    private var graph: AppGraph? = null
    private var controller: HidingController? = null
    private var receiving = false
    private val redacted: String? by lazy { redactedMessage() }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            controller?.sweep()
        }
    }

    override val ownPackage: String get() = packageName

    internal val heldKeys: Set<String> get() = controller?.heldKeys.orEmpty()

    override fun onListenerConnected() {
        teardown()
        val g = (application as FocusGuardApp).graph
        graph = g
        val hiding = HidingController(this) { g.policyRepository.policy.value }
        controller = hiding
        val screen = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, screenReceiver, screen, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiving = true
        val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = serviceScope
        serviceScope.launch {
            g.configStore.config.map { it.hideNotifications }.distinctUntilChanged().collect { on ->
                hiding.setEnabled(on)
                if (!on) attempt { requestUnbind() }
            }
        }
        serviceScope.launch { g.policyRepository.policy.drop(1).collect { hiding.sweep() } }
        serviceScope.launch { g.spent.drop(1).collect { hiding.sweep() } }
        _listening.value = true
    }

    override fun onListenerDisconnected() {
        teardown()
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val posted = sbn ?: return
        controller?.onPosted(describe(posted))
    }

    override fun now(): Long = graph?.now() ?: System.currentTimeMillis()

    override fun usage(): DayUsage? = graph?.ledger?.today()

    override fun active(): List<PostedNotification> = try {
        activeNotifications.orEmpty().map(::describe)
    } catch (e: RuntimeException) {
        emptyList()
    }

    override fun hold(key: String, ms: Long) = attempt { snoozeNotification(key, ms) }

    override fun scheduleSweep(atMs: Long) {
        handler.removeCallbacksAndMessages(sweepToken)
        val delay = (atMs - now()).coerceAtLeast(0)
        handler.postAtTime({ controller?.sweep() }, sweepToken, SystemClock.uptimeMillis() + delay)
    }

    override fun cancelSweep() {
        handler.removeCallbacksAndMessages(sweepToken)
    }

    internal fun describe(sbn: StatusBarNotification): PostedNotification {
        val notification = sbn.notification
        return PostedNotification(
            key = sbn.key,
            pkg = sbn.packageName,
            category = notification.category,
            ongoing = sbn.isOngoing || notification.flags and Notification.FLAG_FOREGROUND_SERVICE != 0,
            clearable = sbn.isClearable,
            group = if (sbn.isGroup) sbn.groupKey else null,
            summary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            showsCode = { showsCode(notification) },
        )
    }

    private fun showsCode(notification: Notification): Boolean = try {
        val parts = textOf(notification)
        val marker = redacted
        (marker != null && parts.any { it.contains(marker) }) || OneTimeCode.inText(parts.joinToString("\n"))
    } catch (e: RuntimeException) {
        true
    }

    private fun textOf(notification: Notification): List<CharSequence> {
        val parts = ArrayList<CharSequence>()
        notification.tickerText?.let(parts::add)
        val extras = notification.extras ?: return parts
        TEXT_KEYS.forEach { key -> extras.getCharSequence(key)?.let(parts::add) }
        extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.filterNotNullTo(parts)
        BundleCompat.getParcelableArray(extras, Notification.EXTRA_MESSAGES, Bundle::class.java)?.forEach { message ->
            (message as? Bundle)?.getCharSequence(MESSAGE_TEXT)?.let(parts::add)
        }
        return parts
    }

    @SuppressLint("DiscouragedApi")
    private fun redactedMessage(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return null
        val system = Resources.getSystem()
        val id = system.getIdentifier("redacted_notification_message", "string", "android")
        if (id == 0) return null
        return try {
            system.getString(id).takeIf { it.isNotBlank() }
        } catch (e: Resources.NotFoundException) {
            null
        }
    }

    private fun teardown() {
        _listening.value = false
        handler.removeCallbacksAndMessages(null)
        if (receiving) {
            receiving = false
            attempt { unregisterReceiver(screenReceiver) }
        }
        scope?.cancel()
        scope = null
        controller = null
    }

    companion object {
        private const val MESSAGE_TEXT = "text"
        private val TEXT_KEYS = listOf(
            Notification.EXTRA_TITLE, Notification.EXTRA_TITLE_BIG, Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT,
            Notification.EXTRA_SUB_TEXT, Notification.EXTRA_SUMMARY_TEXT, Notification.EXTRA_INFO_TEXT,
        )
        private val _listening = MutableStateFlow(false)
        val listening: StateFlow<Boolean> = _listening.asStateFlow()

        fun component(context: Context) = ComponentName(context, NotificationHider::class.java)

        fun rebind(context: Context) = attempt { requestRebind(component(context)) }
    }
}
