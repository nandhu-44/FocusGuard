package com.focusguard

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.telecom.TelecomManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast

/**
 * The enforcement engine. Runs while the accessibility service is enabled and:
 *  1. sends blocked / off-allowlist apps back to the launcher,
 *  2. uninstalls blocked apps as soon as they get installed (and auto-confirms the dialog),
 *  3. guards Play Store / installer / Settings screens,
 *  4. shields FocusGuard itself from being removed or switched off.
 */
class GuardService : AccessibilityService() {
    companion object {
        @Volatile var instance: GuardService? = null
        private val CONFIRM_WORDS = setOf("ok", "uninstall", "delete")
    }

    private lateinit var store: Store
    private val handler = Handler(Looper.getMainLooper())
    private var lastScan = 0L
    private var lastToast = 0L
    private var lastSiteScan = 0L

    /** Known browsers plus anything installed that opens web links. */
    private val browserPkgs: Set<String> by lazy {
        Browsers.PACKAGES + runCatching {
            packageManager.queryIntentActivities(
                Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com")).addCategory(Intent.CATEGORY_BROWSABLE),
                PackageManager.MATCH_ALL).map { it.activityInfo.packageName }.toSet()
        }.getOrDefault(emptySet())
    }

    /** The web address shown in the browser's address bar, if it can be found. */
    private fun addressBarText(root: AccessibilityNodeInfo, pkg: String): String? {
        for (id in Browsers.urlBarIds(pkg)) {
            val t = root.findAccessibilityNodeInfosByViewId(id).firstNotNullOfOrNull { it.text?.toString() }
            if (!t.isNullOrBlank()) return t
        }
        // Unknown layout: any text field that holds a web address.
        val texts = ArrayList<String>(); val nodes = ArrayList<AccessibilityNodeInfo>()
        collect(root, texts, nodes, 0)
        return nodes.firstOrNull {
            (it.className?.toString() ?: "").contains("EditText") && Sites.extractHost(it.text?.toString().orEmpty()) != null
        }?.text?.toString()
    }

    // ---- per-app time tracking
    private var fgPkg: String? = null
    private var fgSince = 0L

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { flush(System.currentTimeMillis()); fgPkg = null }
    }

    private val tick = object : Runnable {
        override fun run() {
            val p = fgPkg ?: return
            val now = System.currentTimeMillis()
            flush(now)
            val w = store.windows[p]
            if (w != null) {
                val (min, dow) = nowMinute(now)
                if (!Windows.isOpen(min, dow, w)) {
                    redirect(opensMessage(p, now)); store.incBlocks(now); fgPkg = null; return
                }
                val left = Windows.minutesUntilClose(min, dow, w)
                if (left != null && left <= 5 && !store.warnedToday("w:$p")) {
                    store.markWarned("w:$p"); toast("${labelOf(p)} closes in $left min")
                }
            }
            val lim = store.limits[p]
            if (lim != null) {
                val rem = Limits.remainingMs(usedMs(p, now), lim)
                if (rem <= 0) {
                    redirect("Daily limit reached for ${labelOf(p)}. It is back tomorrow."); store.incBlocks(now); fgPkg = null; return
                }
                if (Limits.warnDue(rem, store.warnedToday(p))) {
                    store.markWarned(p); toast("${rem / 60_000 + 1} min left today in ${labelOf(p)}")
                }
            }
            handler.postDelayed(this, 10_000)
        }
    }

    /** Saves the time the current app has been in front since the last flush. */
    private fun flush(now: Long) {
        val p = fgPkg ?: return
        if (now > fgSince) store.addUsage(p, fgSince, now)
        fgSince = now
    }

    /** Today's usage of [pkg]: the larger of our own tally and Android's usage stats. */
    private fun usedMs(pkg: String, now: Long): Long =
        maxOf(store.usedToday(now)[pkg] ?: 0L, Usage.msToday(this, pkg))

    private fun limitReached(pkg: String, now: Long): Boolean {
        val lim = store.limits[pkg] ?: return false
        return Limits.remainingMs(usedMs(pkg, now), lim) <= 0
    }

    private fun nowMinute(now: Long): Pair<Int, Int> {
        val t = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault())
        return t.hour * 60 + t.minute to t.dayOfWeek.value
    }

    /** True when [pkg] has an allowed time window and we are outside it. */
    private fun windowClosed(pkg: String, now: Long): Boolean {
        val w = store.windows[pkg] ?: return false
        val (min, dow) = nowMinute(now)
        return !Windows.isOpen(min, dow, w)
    }

    private fun opensMessage(pkg: String, now: Long): String {
        val w = store.windows[pkg] ?: return "Not allowed right now"
        val (min, dow) = nowMinute(now)
        val until = Windows.minutesUntilOpen(min, dow, w) ?: return "${labelOf(pkg)} has no open days"
        return "${labelOf(pkg)} opens at ${Windows.fmt(w.startMin)}" + if (until >= 1440) " (${Windows.daysLabel(w.days)})" else ""
    }

    private fun labelOf(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun track(pkg: String, now: Long) {
        val skip = HashSet<String>().apply {
            add("android"); add("com.android.systemui")
            getSystemService(InputMethodManager::class.java)?.enabledInputMethodList?.forEach { add(it.packageName) }
        }
        if (pkg in skip) return            // keyboards and system overlays don't change the app in front
        flush(now)
        val homes = packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0).map { it.activityInfo.packageName }
        fgPkg = if (pkg in homes) null else pkg
        fgSince = now
        handler.removeCallbacks(tick)
        if (fgPkg != null) handler.postDelayed(tick, 10_000)
    }

    private val pkgReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val pkg = i.data?.schemeSpecificPart ?: return
            when (i.action) {
                Intent.ACTION_PACKAGE_ADDED -> if (pkg in store.blocked) {
                    store.installsRemoved += 1
                    removeApp(pkg)
                }
                Intent.ACTION_PACKAGE_REMOVED -> {
                    store.pendingUninstall = store.pendingUninstall - pkg
                    handler.postDelayed({ sweep() }, 1500)   // next one, if any
                }
            }
        }
    }

    override fun onServiceConnected() {
        instance = this
        store = Store(this)
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        registerReceiver(pkgReceiver, f)
        registerReceiver(screenReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        DeviceOwner.apply(this)
        CheckinAlarm.schedule(this)
        store.finalizeSession()
        sweep()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        flush(System.currentTimeMillis()); fgPkg = null; handler.removeCallbacks(tick)
        runCatching { unregisterReceiver(pkgReceiver) }
        runCatching { unregisterReceiver(screenReceiver) }
        return super.onUnbind(intent)
    }

    override fun onInterrupt() {}

    // ------------------------------------------------------------------ events

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        val now = System.currentTimeMillis()
        if (pkg == packageName) {
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) { flush(now); fgPkg = null }
            return
        }
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) track(pkg, now)
        store.finalizeSession(now)   // logs a session that has just run out; no-op otherwise

        if (pkg in browserPkgs && now - lastSiteScan > 300) {
            val sites = store.sites
            if (sites.isNotEmpty()) {
                lastSiteScan = now
                val root = rootInActiveWindow
                if (root != null && root.packageName?.toString() == pkg) {
                    val hit = addressBarText(root, pkg)?.let { Sites.check(it, sites) }
                    if (hit != null) { redirect("$hit is blocked by FocusGuard."); store.incBlocks(now); return }
                }
            }
        }

        if (pkg in ScreenRules.WATCHED && now - lastScan > 350) {
            lastScan = now
            val root = rootInActiveWindow
            if (root != null) {
                val texts = ArrayList<String>(); val nodes = ArrayList<AccessibilityNodeInfo>()
                collect(root, texts, nodes, 0)
                if (pkg in ScreenRules.INSTALLERS && store.pendingUninstall.isNotEmpty()) confirmDialog(nodes)
                val blockedLabels = store.blocked.values
                if (ScreenRules.shouldBounce(pkg, texts, blockedLabels, getString(R.string.app_name), store.settingsUnlocked(now), armed = DeviceOwner.isAdmin(this))) {
                    bounce(); return
                }
            }
        }

        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val over = if (pkg in store.limits && limitReached(pkg, now)) setOf(pkg) else emptySet()
        val closed = if (pkg in store.windows && windowClosed(pkg, now)) setOf(pkg) else emptySet()
        when (Policy.decide(pkg, store.guardState(now, over, closed), essentials())) {
            Verdict.ALLOW -> {}
            Verdict.GO_HOME -> {
                redirect()                                   // Focus Home during a session, otherwise the launcher
                store.incBlocks(now)
                if (!store.sessionActive(now)) toast("Blocked by FocusGuard")
            }
            Verdict.LIMIT_REACHED -> { redirect("Daily limit reached for ${labelOf(pkg)}. It is back tomorrow."); store.incBlocks(now); fgPkg = null }
            Verdict.WINDOW_CLOSED -> { redirect(opensMessage(pkg, now)); store.incBlocks(now); fgPkg = null }
            Verdict.CHECKIN -> { toast("Do your daily check-in first"); launchCheckin() }
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun essentials(): Set<String> {
        val homes = packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0).map { it.activityInfo.packageName }
        val camera = packageManager.resolveActivity(
            Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
        val imes = getSystemService(InputMethodManager::class.java)?.enabledInputMethodList?.map { it.packageName }.orEmpty()
        return Essentials.build(packageName, homes, getSystemService(TelecomManager::class.java)?.defaultDialerPackage,
            camera, imes, store.pendingUninstall.isNotEmpty())
    }

    private fun collect(n: AccessibilityNodeInfo?, texts: MutableList<String>, nodes: MutableList<AccessibilityNodeInfo>, depth: Int) {
        if (n == null || depth > 25 || nodes.size > 600) return
        nodes += n
        n.text?.toString()?.takeIf { it.isNotBlank() }?.let { texts += it }
        n.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { texts += it }
        for (i in 0 until n.childCount) collect(n.getChild(i), texts, nodes, depth + 1)
    }

    private fun confirmDialog(nodes: List<AccessibilityNodeInfo>) {
        for (n in nodes) {
            if (n.text?.toString()?.trim()?.lowercase() in CONFIRM_WORDS) {
                var t: AccessibilityNodeInfo? = n
                while (t != null && !t.isClickable) t = t.parent
                if (t?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) return
            }
        }
    }

    private fun bounce() { performGlobalAction(GLOBAL_ACTION_HOME) }

    /**
     * Shows the Focus Home page instead of the blocked app: during a session (timer plus the allowed apps,
     * Phone and Camera) or with a short [notice]. Otherwise just goes to the launcher.
     */
    private fun redirect(notice: String? = null) {
        if (notice == null && !store.sessionActive()) { bounce(); return }
        val i = Intent(this, FocusHomeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        notice?.let { i.putExtra(FocusHomeActivity.EXTRA_NOTICE, it) }
        startActivity(i)
    }

    private fun toast(msg: String) {
        val now = System.currentTimeMillis()
        if (now - lastToast < 2000) return
        lastToast = now
        handler.post { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
    }

    fun launchCheckin() = launchToday(CheckinAlarm.CHECKIN)

    /** Opens the Today tab: Tasks for the morning plan, Check-in for the evening. */
    fun launchToday(kind: String) {
        startActivity(CheckinAlarm.openIntent(this, kind))
    }

    /** Remove one blocked app: silently if Device Owner, otherwise via the uninstall dialog. */
    fun removeApp(pkg: String) {
        if (!DeviceOwner.isInstalled(this, pkg)) return
        if (DeviceOwner.isOwner(this)) {
            runCatching { DeviceOwner.dpm(this).setApplicationHidden(AdminReceiver.component(this), pkg, true) }
            return
        }
        store.pendingUninstall = store.pendingUninstall + pkg
        startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Find an installed, uninstallable blocked app and start removing it. */
    fun sweep() {
        if (!::store.isInitialized) return
        val target = store.blocked.keys.firstOrNull { pkg ->
            runCatching {
                val ai = packageManager.getApplicationInfo(pkg, 0)
                // Preinstalled system apps can't be uninstalled; the launch block still covers them.
                ai.flags and ApplicationInfo.FLAG_SYSTEM == 0 || DeviceOwner.isOwner(this)
            }.getOrDefault(false)
        }
        if (target != null) removeApp(target)
    }
}
