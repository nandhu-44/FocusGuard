package com.focusguard.app.time

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import com.focusguard.core.time.ClockAnchor
import com.focusguard.core.time.ClockSample
import com.focusguard.core.time.TrustedClock
import com.focusguard.core.time.TrustedTime
import java.time.DateTimeException

class ClockService(private val context: Context) {
    private val bootCount: Int by lazy {
        try {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
        } catch (e: SecurityException) {
            0
        }
    }

    @Volatile var anchor: ClockAnchor? = null
        private set

    @Synchronized
    fun restore(saved: ClockAnchor?) {
        if (saved != null) anchor = saved
    }

    fun sample(withNetwork: Boolean = false): ClockSample = ClockSample(
        System.currentTimeMillis(),
        SystemClock.elapsedRealtime(),
        bootCount,
        autoTime(),
        if (withNetwork) networkTime() else null,
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
    )

    @Synchronized
    fun trusted(): TrustedTime {
        val time = TrustedClock.read(anchor, sample(withNetwork = true))
        anchor = time.anchor
        return time
    }

    @Synchronized
    fun followWall() {
        anchor = sample().anchor()
    }

    fun autoTime(): Boolean = try {
        Settings.Global.getInt(context.contentResolver, Settings.Global.AUTO_TIME, 0) == 1
    } catch (e: SecurityException) {
        false
    }

    private var networkReadAt = Long.MIN_VALUE
    private var networkValue: Long? = null

    private fun networkTime(): Long? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val elapsed = SystemClock.elapsedRealtime()
        if (networkReadAt != Long.MIN_VALUE && elapsed - networkReadAt in 0 until NETWORK_CACHE_MS) {
            return networkValue?.let { it + (elapsed - networkReadAt) }
        }
        networkReadAt = elapsed
        networkValue = try {
            SystemClock.currentNetworkTimeClock().millis()
        } catch (e: DateTimeException) {
            null
        } catch (e: RuntimeException) {
            null
        }
        return networkValue
    }

    private companion object {
        const val NETWORK_CACHE_MS = 30_000L
    }
}
