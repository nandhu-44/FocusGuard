package com.focusguard

import android.Manifest
import android.app.TimePickerDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.app.admin.DevicePolicyManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.time.ZoneId

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_TAB = "tab"
        const val TAB_TODAY = 3
        const val EXTRA_SEG = "seg"
    }

    private val tab = mutableIntStateOf(0)
    private val seg = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val black = SystemBarStyle.dark(android.graphics.Color.BLACK)
        enableEdgeToEdge(statusBarStyle = black, navigationBarStyle = black)
        tab.intValue = intent.getIntExtra(EXTRA_TAB, 0)
        seg.intValue = intent.getIntExtra(EXTRA_SEG, 0)
        setContent { FocusTheme { App(tab, seg) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        tab.intValue = intent.getIntExtra(EXTRA_TAB, tab.intValue)
        if (intent.hasExtra(EXTRA_SEG)) seg.intValue = intent.getIntExtra(EXTRA_SEG, 0)
    }
}

// ---------------------------------------------------------------- shell

private val TABS = listOf("Focus", "Apps", "Progress", "Today", "Setup")

@Composable
private fun App(tab: MutableIntState, seg: MutableIntState) {
    val ctx = LocalContext.current
    val store = remember { Store(ctx) }
    var rev by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); store.finalizeSession(); rev++ } }
    val bump: () -> Unit = { rev++ }
    var goalSeed by remember { mutableStateOf("") }

    Scaffold(bottomBar = {
        NavigationBar {
            val icons = listOf(Icons.Default.Timer, Icons.Default.Block, Icons.Default.BarChart, Icons.Default.CheckCircle, Icons.Default.Settings)
            TABS.forEachIndexed { i, label ->
                NavigationBarItem(
                    selected = tab.intValue == i, onClick = { tab.intValue = i },
                    icon = { Icon(icons[i], null) }, label = { Text(label) })
            }
        }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab.intValue) {
                0 -> FocusScreen(store, rev, bump, goalSeed)
                1 -> AppsScreen(store, rev, bump)
                2 -> DashboardScreen(store, rev)
                3 -> TodayScreen(store, rev, bump, seg) { title -> goalSeed = title; tab.intValue = 0 }
                else -> SetupScreen(store, rev, bump)
            }
        }
    }
}

// ---------------------------------------------------------------- helpers

internal data class AppRow(val pkg: String, val label: String)

internal fun launchableApps(ctx: Context): List<AppRow> {
    val pm = ctx.packageManager
    return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { AppRow(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
        .filter { it.pkg != ctx.packageName }
        .distinctBy { it.pkg }
        .sortedBy { it.label.lowercase() }
}

internal fun labelOf(ctx: Context, pkg: String): String = runCatching {
    ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
}.getOrDefault(pkg)

private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%02d:%02d".format(s / 60, s % 60)
}

internal fun toast(ctx: Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()

internal fun minutesText(m: Int) = if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m"

@Composable
internal fun PinDialog(title: String, onDismiss: () -> Unit, onPin: (String) -> Unit) {
    var v by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = v, onValueChange = { v = it.filter(Char::isDigit).take(8) }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
        },
        confirmButton = { TextButton(onClick = { onPin(v) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
internal fun Title(t: String) = Text(t, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))

// ---------------------------------------------------------------- Focus

@Composable
private fun FocusScreen(store: Store, rev: Int, bump: () -> Unit, goalSeed: String) {
    val ctx = LocalContext.current
    val now = System.currentTimeMillis()
    if (store.sessionActive(now)) ActiveSession(store, now, bump) else NewSession(store, rev, bump, goalSeed)
}

@Composable
private fun ActiveSession(store: Store, now: Long, bump: () -> Unit) {
    val ctx = LocalContext.current
    var askPin by remember { mutableStateOf(false) }
    var askPhrase by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("Deep focus", fontSize = 18.sp)
        Text(clock(store.sessionEnd - now), fontSize = 72.sp, fontWeight = FontWeight.Bold)
        if (store.sessionGoal.isNotBlank()) Text("Goal: ${store.sessionGoal}", fontSize = 18.sp)
        Spacer(Modifier.height(8.dp))
        Text(if (store.sessionStrict) "Strict: cannot be ended early" else "Everything except your allowed apps is blocked",
            style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(32.dp))
        OutlinedButton(onClick = {
            when {
                store.hasPin -> askPin = true
                store.sessionStrict -> toast(ctx, "Strict session. Only your partner's PIN can end it early.")
                else -> askPhrase = true
            }
        }) { Text("End early") }
    }

    if (askPin) PinDialog("Partner PIN to end session", { askPin = false }) {
        if (Pin.verify(it, store.pinHash)) { store.endSession(); askPin = false; bump() } else toast(ctx, "Wrong PIN")
    }
    if (askPhrase) {
        var typed by remember { mutableStateOf("") }
        val phrase = "I am choosing distraction"
        AlertDialog(
            onDismissRequest = { askPhrase = false },
            title = { Text("Really quit?") },
            text = {
                Column {
                    Text("Type exactly:\n$phrase")
                    OutlinedTextField(typed, { typed = it }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(enabled = typed == phrase, onClick = { store.endSession(); askPhrase = false; bump() }) { Text("End session") }
            },
            dismissButton = { TextButton(onClick = { askPhrase = false }) { Text("Keep going") } })
    }
}

@Composable
private fun NewSession(store: Store, rev: Int, bump: () -> Unit, goalSeed: String) {
    val ctx = LocalContext.current
    val apps = remember { launchableApps(ctx) }
    var minutes by remember { mutableIntStateOf(45) }
    var goal by remember(goalSeed) { mutableStateOf(goalSeed) }
    var strict by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(store.sessionAllowed) }
    val blocked = store.blocked.keys
    val usage = remember(rev / 30) { Usage.today(ctx) }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            Title("Start a focus session")
            if (Usage.hasAccess(ctx)) {
                Text("Screen time today: ${minutesText(Usage.totalMinutes(usage))}", style = MaterialTheme.typography.bodyLarge)
                usage.take(3).forEach { Text("  ${labelOf(ctx, it.first)}  ${minutesText((it.second / 60000).toInt())}", style = MaterialTheme.typography.bodySmall) }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(15, 25, 45, 60, 90).forEach { m ->
                    FilterChip(selected = minutes == m, onClick = { minutes = m }, label = { Text("${m}m") })
                }
            }
            OutlinedTextField(goal, { goal = it }, label = { Text("What will you do?") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(strict, { strict = it })
                Spacer(Modifier.width(8.dp))
                Text("Strict mode (no early exit without partner PIN)")
            }
            Spacer(Modifier.height(8.dp))
            Text("Allowed apps (launcher, phone and keyboard are always allowed)", fontWeight = FontWeight.SemiBold)
        }
        items(apps.filter { it.pkg !in blocked }, key = { it.pkg }) { a ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(a.pkg in allowed, { c -> allowed = if (c) allowed + a.pkg else allowed - a.pkg })
                Text(a.label)
            }
        }
        item {
            Button(
                onClick = {
                    if (!isAccessibilityOn(ctx)) { toast(ctx, "Enable the FocusGuard accessibility service in Setup first"); return@Button }
                    store.startSession(minutes, allowed, strict, goal.trim())
                    GuardService.instance?.sweep()
                    bump()
                },
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)
            ) { Text("Start ${minutes}-minute session") }
        }
    }
}

// ---------------------------------------------------------------- Blocked

@Composable
internal fun BlockedScreen(store: Store, rev: Int, bump: () -> Unit) {
    val ctx = LocalContext.current
    var showPicker by remember { mutableStateOf(false) }
    var pinFor by remember { mutableStateOf<String?>(null) }
    val blocked = store.blocked

    fun afterChange() { GuardService.instance?.sweep(); DeviceOwner.apply(ctx); bump() }

    fun tryRemove(pkg: String) {
        val now = System.currentTimeMillis()
        when (val g = Gate.check(store.hasPin, store.removalRequest(pkg), now, 24 * 3_600_000L)) {
            Gate.NeedPin -> pinFor = pkg
            Gate.StartWait -> { store.setRemovalRequest(pkg, now); toast(ctx, "Removal requested. Confirm again after 24 hours.") }
            is Gate.Waiting -> toast(ctx, "Still waiting: ${g.remainingMs / 3_600_000 + 1}h left")
            Gate.Open -> { store.removeBlocked(pkg); store.setRemovalRequest(pkg, null); bump() }
        }
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            Title("Blocked apps")
            Text("These are sent home when opened, and uninstalled the moment they are installed.", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                Button(onClick = {
                    Presets.APPS.forEach { store.addBlocked(it.first, it.second) }; afterChange()
                }) { Text("Add popular apps") }
                OutlinedButton(onClick = { showPicker = true }) { Text("Pick from phone") }
            }
        }
        items(blocked.entries.sortedBy { it.value.lowercase() }.toList(), key = { it.key }) { e ->
            val installed = DeviceOwner.isInstalled(ctx, e.key)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(e.value, fontWeight = FontWeight.SemiBold)
                    Text(if (installed) "installed, will be removed" else "not installed", style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = { tryRemove(e.key) }) { Icon(Icons.Default.Delete, "Remove") }
            }
        }
    }

    if (showPicker) {
        val apps = remember { launchableApps(ctx) }.filter { it.pkg !in blocked }
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title = { Text("Block which app?") },
            text = {
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(apps, key = { it.pkg }) { a ->
                        TextButton(onClick = { store.addBlocked(a.pkg, a.label); showPicker = false; afterChange() }) { Text(a.label) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPicker = false }) { Text("Close") } })
    }
    pinFor?.let { pkg ->
        PinDialog("Partner PIN to unblock", { pinFor = null }) {
            if (Pin.verify(it, store.pinHash)) { store.removeBlocked(pkg); pinFor = null; bump() } else toast(ctx, "Wrong PIN")
        }
    }
}

// ---------------------------------------------------------------- Check-in

@Composable
internal fun CheckinScreen(store: Store, rev: Int, bump: () -> Unit) {
    val ctx = LocalContext.current
    val zone = ZoneId.systemDefault()
    val today = Schedule.epochDay(System.currentTimeMillis(), zone)
    val existing = store.checkins.find { it.day == today }
    var rating by remember(existing) { mutableFloatStateOf((existing?.rating ?: 3).toFloat()) }
    var goalDone by remember(existing) { mutableStateOf(existing?.goalDone ?: false) }
    var note by remember(existing) { mutableStateOf(existing?.note ?: "") }
    val usage = remember(rev / 30) { Usage.today(ctx) }
    val screenMin = if (Usage.hasAccess(ctx)) Usage.totalMinutes(usage) else -1
    val all = store.checkins
    val streak = Streaks.streak(all.map { it.day }.toSet(), today)

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            Title("Daily check-in")
            Text("Streak: $streak day${if (streak == 1) "" else "s"}   |   Avg focus: ${"%.1f".format(Streaks.averageRating(all.takeLast(14)))}/5")
            val (td, tt) = Tasks.stats(store.tasks, today)
            if (tt > 0) Text("Tasks done today: $td of $tt")
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(store.checkinEnabled, { store.checkinEnabled = it; CheckinAlarm.schedule(ctx); bump() })
                Spacer(Modifier.width(8.dp))
                Text("Remind me daily at ")
                TextButton(onClick = {
                    TimePickerDialog(ctx, { _, h, m ->
                        store.checkinHour = h; store.checkinMinute = m; CheckinAlarm.schedule(ctx); bump()
                    }, store.checkinHour, store.checkinMinute, true).show()
                }) { Text("%02d:%02d".format(store.checkinHour, store.checkinMinute)) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(store.checkinGate, { store.checkinGate = it; bump() })
                Spacer(Modifier.width(8.dp))
                Text("Block other apps until I check in", Modifier.weight(1f))
            }
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text(if (existing == null) "Today" else "Today (logged, you can edit)", fontWeight = FontWeight.SemiBold)
            Text("How focused did the day feel? ${rating.toInt()}/5")
            Slider(rating, { rating = it }, valueRange = 1f..5f, steps = 3)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(goalDone, { goalDone = it }); Text("I did what I set out to do")
            }
            Text(if (screenMin >= 0) "Screen time today: ${minutesText(screenMin)}" else "Grant usage access in Setup to log screen time automatically",
                style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(note, { note = it }, label = { Text("One real-world win today") }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
            Button(onClick = {
                store.saveCheckin(Checkin(today, rating.toInt(), goalDone, note.trim(), screenMin)); bump()
                toast(ctx, "Logged. Nice.")
            }, modifier = Modifier.fillMaxWidth()) { Text(if (existing == null) "Save check-in" else "Update check-in") }
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text("History", fontWeight = FontWeight.SemiBold)
        }
        items(all.takeLast(14).reversed(), key = { it.day }) { c ->
            val date = java.time.LocalDate.ofEpochDay(c.day)
            Column(Modifier.padding(vertical = 4.dp)) {
                Text("$date   focus ${c.rating}/5   ${if (c.goalDone) "goal done" else "goal missed"}" +
                    (if (c.screenMinutes >= 0) "   ${minutesText(c.screenMinutes)} screen" else ""))
                if (c.note.isNotBlank()) Text(c.note, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

// ---------------------------------------------------------------- Setup

private fun isAccessibilityOn(ctx: Context): Boolean {
    val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
    val cn = ComponentName(ctx, GuardService::class.java)
    return enabled.split(':').any { it.equals(cn.flattenToString(), true) || it.equals(cn.flattenToShortString(), true) }
}

@Composable
private fun StatusRow(title: String, ok: Boolean, detail: String, action: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("${if (ok) "[on]" else "[off]"}  $title", fontWeight = FontWeight.SemiBold)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
        if (!ok) Button(onClick = onClick) { Text(action) }
    }
}

@Composable
private fun SetupScreen(store: Store, rev: Int, bump: () -> Unit) {
    val ctx = LocalContext.current
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { bump() }
    var step by remember { mutableIntStateOf(0) } // 1 = verify old PIN, 2 = new PIN, 3 = unlock PIN
    var oldOk by remember { mutableStateOf(false) }
    val now = System.currentTimeMillis()

    fun open(i: Intent) { runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }

    var removePin by remember { mutableStateOf(false) }

    /** Turns off every protection, then opens the system uninstall screen. */
    fun doRemove() {
        DeviceOwner.release(ctx)
        GuardService.instance?.disableSelf()
        open(Intent(Intent.ACTION_DELETE, Uri.parse("package:${ctx.packageName}")))
    }

    fun startRemove() {
        val t = System.currentTimeMillis()
        if (store.sessionActive(t)) { toast(ctx, "End your focus session first."); return }
        when (val g = Gate.check(store.hasPin, store.removalRequest("self"), t, 30 * 60_000L)) {
            Gate.NeedPin -> removePin = true
            Gate.StartWait -> { store.setRemovalRequest("self", t); toast(ctx, "Tap Remove again in 30 minutes."); bump() }
            is Gate.Waiting -> toast(ctx, "${g.remainingMs / 60_000 + 1} min left")
            Gate.Open -> { store.setRemovalRequest("self", null); doRemove() }
        }
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            Title("Setup and protection")
            StatusRow("Accessibility service", isAccessibilityOn(ctx),
                "The engine: blocks apps, enforces focus, removes blocked installs.", "Enable") {
                open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            StatusRow("Device admin", DeviceOwner.isAdmin(ctx),
                "Stops the app being uninstalled from Settings.", "Activate") {
                open(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                    .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, AdminReceiver.component(ctx))
                    .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Prevents FocusGuard from being uninstalled."))
            }
            StatusRow("Usage access", Usage.hasAccess(ctx), "Lets check-ins record real screen time.", "Grant") {
                open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
            if (Build.VERSION.SDK_INT >= 33) {
                val granted = ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                StatusRow("Notifications", granted, "Needed for the daily check-in alert.", "Allow") {
                    notif.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            if (Build.VERSION.SDK_INT >= 31) {
                val exact = ctx.getSystemService(android.app.AlarmManager::class.java).canScheduleExactAlarms()
                StatusRow("Exact alarms", exact, "Makes the check-in fire on the minute.", "Allow") {
                    open(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}")))
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 12.dp))

            Text("Partner PIN", fontWeight = FontWeight.SemiBold)
            Text(if (store.hasPin) "A PIN is set. It is required to end strict sessions, unblock apps and unlock Settings."
            else "No PIN set. Ask a friend to type a PIN here so you never know it. Without one, strict sessions can't be ended at all and unblocking waits 24 hours.",
                style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                OutlinedButton(onClick = { oldOk = false; step = if (store.hasPin) 1 else 2 }) { Text(if (store.hasPin) "Change PIN" else "Set PIN") }
                OutlinedButton(onClick = {
                    if (store.hasPin) { step = 3 } else when (val g = Gate.check(false, store.unlockRequestedAt, now, 30 * 60_000L)) {
                        Gate.StartWait -> { store.unlockRequestedAt = now; toast(ctx, "Come back in 30 minutes to unlock Settings for 5 minutes.") }
                        is Gate.Waiting -> toast(ctx, "${g.remainingMs / 60_000 + 1} min left")
                        else -> { store.unlockedUntil = now + 5 * 60_000L; store.unlockRequestedAt = null; bump() }
                    }
                }) { Text("Unlock Settings (5 min)") }
            }
            val unlockReq = store.unlockRequestedAt
            if (!store.hasPin && unlockReq != null && now - unlockReq < 30 * 60_000L)
                Text("Unlock available in ${(30 * 60_000L - (now - unlockReq)) / 60_000 + 1} min. Tap Unlock again then.", style = MaterialTheme.typography.bodySmall)
            if (store.settingsUnlocked(now)) Text("Settings unlocked for ${(store.unlockedUntil - now) / 1000}s. You can now change or disable FocusGuard.", color = MaterialTheme.colorScheme.error)
            HorizontalDivider(Modifier.padding(vertical = 12.dp))

            Text("Maximum strength (optional)", fontWeight = FontWeight.SemiBold)
            Text(if (DeviceOwner.isOwner(ctx)) "Device Owner is ON: blocked apps are suspended and hidden, uninstall, safe mode, factory reset, force-stop and clock changes are disabled."
            else "Device Owner is off. Without it, safe mode, adb or a factory reset can still get around FocusGuard, and changing the phone\'s clock can reset daily app limits. To turn it on, remove all accounts from the phone, then run from a computer:",
                style = MaterialTheme.typography.bodySmall)
            if (!DeviceOwner.isOwner(ctx)) {
                Text("adb shell dpm set-device-owner com.focusguard/.AdminReceiver", fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
                Text("Then add your accounts back. To undo it later, use Remove FocusGuard below.", style = MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text("Remove FocusGuard", fontWeight = FontWeight.SemiBold)
            Text("Turns off blocking, device admin and Device Owner, then opens the uninstall screen. " +
                (if (store.hasPin) "Needs the partner PIN." else "With no PIN set there is a 30 minute wait."),
                style = MaterialTheme.typography.bodySmall)
            val removeReq = store.removalRequest("self")
            if (!store.hasPin && removeReq != null && now - removeReq < 30 * 60_000L)
                Text("Remove available in ${(30 * 60_000L - (now - removeReq)) / 60_000 + 1} min. Tap Remove again then.", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { startRemove() }, modifier = Modifier.padding(vertical = 8.dp)) { Text("Remove FocusGuard") }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (removePin) PinDialog("Partner PIN to remove FocusGuard", { removePin = false }) {
        if (Pin.verify(it, store.pinHash)) { removePin = false; doRemove() } else toast(ctx, "Wrong PIN")
    }

    when (step) {
        1 -> PinDialog("Current PIN", { step = 0 }) {
            if (Pin.verify(it, store.pinHash)) { oldOk = true; step = 2 } else toast(ctx, "Wrong PIN")
        }
        2 -> PinDialog("New PIN (4 to 8 digits)", { step = 0 }) {
            if (!Pin.isValid(it)) toast(ctx, "Use at least 4 digits")
            else { store.pinHash = Pin.hash(it); step = 0; bump(); toast(ctx, "PIN saved") }
        }
        3 -> PinDialog("Partner PIN", { step = 0 }) {
            if (Pin.verify(it, store.pinHash)) { store.unlockedUntil = System.currentTimeMillis() + 5 * 60_000L; step = 0; bump() }
            else toast(ctx, "Wrong PIN")
        }
    }
}
