package com.focusguard.app.watch

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.focusguard.app.system.attempt
import com.focusguard.core.model.AppBlocking
import com.focusguard.core.model.Config
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class WatchController(
    private val context: Context,
    private val config: Flow<Config>,
    private val scope: CoroutineScope,
) {
    private val _startRefused = MutableStateFlow(false)
    val startRefused: StateFlow<Boolean> = _startRefused.asStateFlow()

    @Volatile
    var wanted: Boolean = false
        private set

    fun start() {
        scope.launch(Dispatchers.Main) {
            config.map { wants(it) }.distinctUntilChanged().collect { want ->
                wanted = want
                if (want) startService() else stopService()
            }
        }
        scope.launch(Dispatchers.Main) {
            AppWatchService.running.collect { if (it) _startRefused.value = false }
        }
    }

    fun sync() {
        if (!wanted) return
        if (!AppWatchService.running.value) startService() else ensurePolling()
    }

    private fun ensurePolling() {
        if (AppWatchService.polling.value) return
        try {
            context.startService(Intent(context, AppWatchService::class.java).setAction(AppWatchService.ACTION_RESUME))
        } catch (e: IllegalStateException) {
            return
        } catch (e: SecurityException) {
            return
        }
    }

    fun sync(config: Config) {
        wanted = wants(config)
        sync()
    }

    internal fun refused() {
        _startRefused.value = true
    }

    private fun startService() {
        val refused = try {
            ContextCompat.startForegroundService(context, Intent(context, AppWatchService::class.java))
            false
        } catch (e: IllegalStateException) {
            true
        } catch (e: SecurityException) {
            true
        }
        if (refused) _startRefused.value = true
    }

    private fun stopService() {
        _startRefused.value = false
        attempt { context.stopService(Intent(context, AppWatchService::class.java)) }
    }

    companion object {
        fun wants(config: Config): Boolean = config.onboardingDone && config.appBlocking == AppBlocking.USAGE_ACCESS
    }
}
