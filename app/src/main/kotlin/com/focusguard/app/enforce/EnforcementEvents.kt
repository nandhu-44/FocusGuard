package com.focusguard.app.enforce

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.focusguard.app.AppGraph
import com.focusguard.app.system.attempt
import com.focusguard.core.enforce.EnforcementController
import kotlinx.coroutines.launch

class EnforcementEvents(
    private val context: Context,
    private val graph: AppGraph,
    private val controller: () -> EnforcementController,
    private val onScreenOff: () -> Unit = {},
    private val onAwake: () -> Unit = {},
    private val onClockChanged: () -> Unit = {},
    private val onScreenOn: () -> Unit = onAwake,
    private val onUserPresent: () -> Unit = onAwake,
) {
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    controller().onScreenOff()
                    graph.ledger.flush()
                    graph.lockController.persistClock()
                    onScreenOff()
                }
                Intent.ACTION_SCREEN_ON -> {
                    refreshEssentials()
                    controller().onScreenOn()
                    onScreenOn()
                }
                Intent.ACTION_SHUTDOWN -> {
                    graph.ledger.flush()
                    graph.lockController.persistClock(force = true)
                }
                Intent.ACTION_USER_PRESENT -> {
                    refreshEssentials()
                    controller().onUnlocked()
                    onUserPresent()
                }
                Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED -> {
                    graph.policyRepository.refreshZone()
                    graph.ledger.rollToNow()
                    controller().onPolicyChanged()
                    graph.vpnController.forgetScheduledEdge()
                    graph.vpnController.sync()
                    onClockChanged()
                }
                Intent.ACTION_INPUT_METHOD_CHANGED -> refreshEssentials()
            }
        }
    }

    fun register() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SHUTDOWN)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_INPUT_METHOD_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun unregister() {
        attempt { context.unregisterReceiver(receiver) }
    }

    fun refreshEssentials() {
        graph.scope.launch { graph.essentials.refresh() }
    }
}
