package com.focusguard.app.enforce

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.LruCache
import android.widget.Toast
import com.focusguard.app.AppGraph
import com.focusguard.app.system.attempt
import com.focusguard.core.enforce.EnforcementHost
import com.focusguard.core.model.DayUsage
import com.focusguard.core.policy.Verdict

class AndroidEnforcementHost(
    private val context: Context,
    private val graph: AppGraph,
    private val launch: (String, Verdict.Block) -> Unit,
    private val onCheckDue: () -> Unit,
    private val trustClasses: Boolean = false,
) : EnforcementHost {
    private val handler = Handler(Looper.getMainLooper())
    private val checkToken = Any()
    private val activityWindows = LruCache<String, Boolean>(512)

    override val ownPackage: String get() = context.packageName

    override fun now(): Long = graph.now()

    override fun elapsed(): Long = SystemClock.elapsedRealtime()

    override fun isTransient(pkg: String): Boolean = pkg in graph.essentials.transient.value

    override fun isHome(pkg: String): Boolean = pkg in graph.essentials.home.value

    override fun isActivityWindow(pkg: String, className: String?): Boolean {
        if (trustClasses) return true
        if (className.isNullOrEmpty()) return false
        val key = "$pkg/$className"
        activityWindows.get(key)?.let { return it }
        val isActivity = try {
            context.packageManager.getActivityInfo(ComponentName.createRelative(pkg, className), 0)
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        } catch (e: IllegalArgumentException) {
            false
        }
        activityWindows.put(key, isActivity)
        return isActivity
    }

    override fun showBlock(pkg: String, block: Verdict.Block) = launch(pkg, block)

    override fun scheduleCheck(atMs: Long) {
        handler.removeCallbacksAndMessages(checkToken)
        val delay = (atMs - now()).coerceAtLeast(0)
        handler.postAtTime({ onCheckDue() }, checkToken, SystemClock.uptimeMillis() + delay)
    }

    override fun cancelCheck() {
        handler.removeCallbacksAndMessages(checkToken)
    }

    override fun onBlocked(pkg: String) {
        graph.ledger.recordBlock(now(), pkg)
    }

    override fun usage(): DayUsage? = graph.ledger.today()

    override fun recordUsage(pkg: String, fromMs: Long, toMs: Long) = graph.ledger.recordTime(pkg, fromMs, toMs)

    override fun recordOpen(pkg: String, atMs: Long) = graph.ledger.recordOpen(pkg, atMs)

    override fun warnLimit(listName: String, minutesLeft: Int) {
        val text = if (minutesLeft <= 1) "Less than a minute left in \"$listName\" today" else "$minutesLeft minutes left in \"$listName\" today"
        attempt { Toast.makeText(context, text, Toast.LENGTH_LONG).show() }
    }

    override fun onVisitingChanged(packages: Set<String>) {
        graph.ledger.visiting.value = packages
    }

    fun forgetActivities() = activityWindows.evictAll()

    fun dispose() = handler.removeCallbacksAndMessages(checkToken)
}
