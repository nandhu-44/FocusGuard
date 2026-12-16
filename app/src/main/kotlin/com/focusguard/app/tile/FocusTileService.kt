package com.focusguard.app.tile

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.focusguard.app.AppGraph
import com.focusguard.app.FocusGuardApp
import com.focusguard.app.MainActivity
import com.focusguard.app.system.attempt
import com.focusguard.core.model.Config
import com.focusguard.core.model.FocusPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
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
        graph.watchController.sync()
        graph.scope.launch(Dispatchers.Main) {
            val config = loadedConfig(graph)
            if (config != null) graph.watchController.sync(config)
            val session = withTimeoutOrNull(LOAD_TIMEOUT_MS) { graph.stateStore.state.first() }?.session
            val running = session?.isActiveAt(graph.now()) == true
            when (val action = FocusTile.action(config, running)) {
                TileAction.OpenSession, TileAction.OpenSetup -> openFocus()
                is TileAction.Start -> if (isLocked) unlockAndRun { start(action.prefs, config) } else start(action.prefs, config)
            }
        }
    }

    private fun start(prefs: FocusPrefs, config: Config?) {
        val graph = (application as FocusGuardApp).graph
        if (config == null) return openFocus()
        graph.scope.launch(Dispatchers.Main) {
            graph.focusController.start(prefs, config, "") { UUID.randomUUID().toString() }.join()
            val session = graph.stateStore.state.first().session?.takeIf { it.isActiveAt(graph.now()) }
            if (session != null) show(session.remainingMs(graph.now()), config)
            attempt { requestListeningState(this@FocusTileService, android.content.ComponentName(this@FocusTileService, FocusTileService::class.java)) }
        }
    }

    private fun refresh() {
        val graph = (application as FocusGuardApp).graph
        val config = graph.policyRepository.domain.value?.config
        val session = graph.focusController.session.value?.takeIf { it.isActiveAt(graph.now()) }
        if (config != null) return show(session?.remainingMs(graph.now()), config)
        graph.scope.launch(Dispatchers.Main) {
            val loaded = loadedConfig(graph)
            val live = withTimeoutOrNull(LOAD_TIMEOUT_MS) { graph.stateStore.state.first() }?.session?.takeIf { it.isActiveAt(graph.now()) }
            show(live?.remainingMs(graph.now()), loaded)
        }
    }

    private fun show(remainingMs: Long?, config: Config?) {
        val tile = qsTile ?: return
        tile.state = if (remainingMs != null) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = FocusTile.subtitle(config, remainingMs?.let { (it + 59_999) / 60_000 })
        }
        attempt { tile.updateTile() }
    }

    private suspend fun loadedConfig(graph: AppGraph): Config? =
        graph.policyRepository.domain.value?.config ?: withTimeoutOrNull(LOAD_TIMEOUT_MS) { graph.configStore.config.first() }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openFocus() {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_FOCUS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            attempt { startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)) }
        } else {
            @Suppress("DEPRECATION")
            attempt { startActivityAndCollapse(intent) }
        }
    }
}

private const val LOAD_TIMEOUT_MS = 3_000L
