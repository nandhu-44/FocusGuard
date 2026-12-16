package com.focusguard.app.tile

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.focusguard.app.FocusGuardApp
import com.focusguard.app.MainActivity
import com.focusguard.app.system.attempt
import com.focusguard.core.model.Config
import com.focusguard.core.model.FocusPrefs
import kotlinx.coroutines.launch
import java.util.UUID

sealed interface TileAction {
    data object OpenSession : TileAction

    data class Start(val prefs: FocusPrefs) : TileAction

    data object OpenSetup : TileAction
}

object FocusTile {
    fun prefs(config: Config): FocusPrefs = config.focus.presets.firstOrNull()?.let { config.focus.apply(it) } ?: config.focus

    fun action(config: Config?, sessionRunning: Boolean): TileAction {
        if (sessionRunning) return TileAction.OpenSession
        if (config == null || !config.onboardingDone) return TileAction.OpenSetup
        val prefs = prefs(config)
        return if (prefs.locked || !prefs.canStart(config)) TileAction.OpenSetup else TileAction.Start(prefs)
    }

    fun subtitle(config: Config?, remainingMinutes: Long?): String = when {
        remainingMinutes != null -> "$remainingMinutes min left"
        config == null -> "Open FocusGuard"
        else -> config.focus.presets.firstOrNull()?.name ?: "${prefs(config).minutes} min"
    }
}

class FocusTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    override fun onClick() {
        super.onClick()
        val graph = (application as FocusGuardApp).graph
        val running = graph.focusController.session.value?.isActiveAt(graph.now()) == true
        when (val action = FocusTile.action(graph.policyRepository.domain.value?.config, running)) {
            TileAction.OpenSession, TileAction.OpenSetup -> openFocus()
            is TileAction.Start -> if (isLocked) unlockAndRun { start(action.prefs) } else start(action.prefs)
        }
    }

    private fun start(prefs: FocusPrefs) {
        val graph = (application as FocusGuardApp).graph
        val config = graph.policyRepository.domain.value?.config ?: return openFocus()
        graph.scope.launch {
            graph.focusController.start(prefs, config, "") { UUID.randomUUID().toString() }.join()
            attempt { requestListeningState(this@FocusTileService, android.content.ComponentName(this@FocusTileService, FocusTileService::class.java)) }
        }
        qsTile?.let {
            it.state = Tile.STATE_ACTIVE
            it.updateTile()
        }
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val graph = (application as FocusGuardApp).graph
        val session = graph.focusController.session.value?.takeIf { it.isActiveAt(graph.now()) }
        tile.state = if (session != null) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = FocusTile.subtitle(graph.policyRepository.domain.value?.config, session?.let { (it.remainingMs(graph.now()) + 59_999) / 60_000 })
        }
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openFocus() {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_FOCUS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            attempt { startActivityAndCollapse(intent) }
        }
    }
}
