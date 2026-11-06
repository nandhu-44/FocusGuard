package com.focusguard

import android.Manifest
import android.app.AlarmManager
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private enum class MoreSection(val title: String, val subtitle: String, val icon: ImageVector) {
    PROGRESS("Progress", "Charts and trends", Icons.Default.BarChart),
    THEMES("Themes", "Pick how the app looks", Icons.Default.Palette),
    GUIDE("How to use", "A quick guide and answers", Icons.Default.Info),
    PROTECTION("Protection and setup", "Permissions, PIN, remove the app", Icons.Default.Lock),
}

/** More tab: a menu of secondary screens. [open] holds which one is showing (null = the menu). */
@Composable
internal fun MoreTab(ui: UiState, open: MutableState<String?>) {
    val section = MoreSection.entries.firstOrNull { it.name == open.value }
    BackHandler(enabled = section != null) { open.value = null }

    if (section == null) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ScreenTitle("More")
            MoreSection.entries.forEach { s ->
                Card(Modifier.fillMaxWidth().clickable { open.value = s.name }, shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(s.icon, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) { Text(s.title, fontWeight = FontWeight.SemiBold); Muted(s.subtitle) }
                        Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Muted("FocusGuard 1.4.0", Modifier.align(Alignment.CenterHorizontally))
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { open.value = null }) { Icon(Icons.Default.ArrowBack, "Back") }
            Text(section.title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.weight(1f)) {
            when (section) {
                MoreSection.PROGRESS -> DashboardScreen(ui.store, (ui.now / 1000).toInt())
                MoreSection.THEMES -> ThemesSection(ui)
                MoreSection.GUIDE -> GuideSection(ui, goProtection = { open.value = MoreSection.PROTECTION.name })
                MoreSection.PROTECTION -> ProtectionSection(ui)
            }
        }
    }
}

// ------------------------------------------------------------------ themes

@Composable
private fun ThemesSection(ui: UiState) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Muted("Pick a look. It applies right away.") }
        items(Themes.ALL.chunked(2)) { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { t -> ThemeCard(t, t.id == ui.themeId, Modifier.weight(1f)) { ui.setTheme(t.id) } }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ThemeCard(t: AppTheme, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val outline = if (selected) Color(t.primary) else Color(t.outline)
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(Color(t.background))
            .border(BorderStroke(if (selected) 2.dp else 1.dp, outline), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t.name, Modifier.weight(1f), color = Color(t.text), fontWeight = FontWeight.SemiBold)
            if (selected) Icon(Icons.Default.Check, "Selected", tint = Color(t.primary), modifier = Modifier.size(18.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(t.surfaceVariant, t.primary, t.secondary, t.warn).forEach {
                Box(Modifier.size(20.dp).clip(CircleShape).background(Color(it)).border(BorderStroke(1.dp, Color(t.outline)), CircleShape))
            }
        }
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color(t.primary)).padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
            Text(if (t.dark) "Dark" else "Light", color = Color(t.onPrimary), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

// ------------------------------------------------------------------ guide

@Composable
private fun GuideSection(ui: UiState, goProtection: () -> Unit) {
    val ctx = LocalContext.current
    val notifOk = Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    val checks = listOf(
        "Accessibility service" to isAccessibilityOn(ctx),
        "Device admin" to DeviceOwner.isAdmin(ctx),
        "Usage access" to Usage.hasAccess(ctx),
        "Notifications" to notifOk,
    )
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            SectionCard("1. Get set up", "Four switches make everything work. Turn each one on in Protection and setup.") {
                checks.forEach { (name, ok) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (ok) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, null,
                            tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(10.dp)); Text(name)
                    }
                }
                Button(onClick = goProtection) { Text("Open Protection and setup") }
            }
        }
        item { Text("2. What each tab does", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp)) }
        val tabs = listOf(
            "Home" to "Your week at a glance. Tasks are rows and days are columns; a tick means done. Tap today's mark to tick a task. Below it are today's score, streak and screen time.",
            "Tasks" to "Add what you want to get done. Switch on \"Repeat every day\" for habits like gym or reading. Star up to 3 top priorities. The Check-in section is your evening review.",
            "Focus" to "Pick a time and the apps you need. Until it ends, only those apps plus Phone and Camera work. Strict mode stops you ending it early.",
            "Apps" to "Apps: apps that never open. Limits: a time cap per app. Windows: an app only works inside hours you choose, for example 18:00 to 19:00. Websites: sites that close in your browser, from a popular list or ones you type in.",
            "More" to "Progress charts, themes, this guide, and Protection and setup where you set the partner PIN or remove the app.",
        )
        items(tabs) { (t, d) -> SectionCard(t) { Text(d, style = MaterialTheme.typography.bodyMedium) } }
        item { Text("3. Common questions", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp)) }
        val faq = listOf(
            "What is the partner PIN?" to "A PIN a friend types in so you never learn it. It is needed to end a strict session, unblock an app, or loosen a limit or window.",
            "Why did an app close by itself?" to "It is blocked, over its daily limit, outside its time window, or not on your focus list. Phone and Camera are never closed.",
            "A blocked app is still on my phone." to "Built-in apps can't be uninstalled, but they are still closed every time you open them.",
            "How do I remove FocusGuard?" to "More > Protection and setup > Remove FocusGuard. It needs the partner PIN, or a 30 minute wait if no PIN is set.",
            "Nothing is being blocked." to "Check that the accessibility service is on, and that your phone isn't stopping FocusGuard in the background (battery settings).",
        )
        items(faq) { (q, a) -> SectionCard(q) { Text(a, style = MaterialTheme.typography.bodyMedium) } }
    }
}

// ------------------------------------------------------------------ protection and setup

@Composable
private fun StatusRow(title: String, ok: Boolean, detail: String, action: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (ok) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, null,
            tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold); Muted(detail) }
        if (!ok) Button(onClick = onClick, contentPadding = PaddingValues(horizontal = 14.dp)) { Text(action) }
    }
}

@Composable
private fun ProtectionSection(ui: UiState) {
    val ctx = LocalContext.current
    val store = ui.store
    val now = ui.now
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var step by remember { mutableIntStateOf(0) } // 1 = verify old PIN, 2 = new PIN, 3 = unlock PIN
    var removePin by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }

    fun open(i: Intent) { runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }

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
            Gate.StartWait -> { store.setRemovalRequest("self", t); toast(ctx, "Tap Remove again in 30 minutes.") }
            is Gate.Waiting -> toast(ctx, "${g.remainingMs / 60_000 + 1} min left")
            Gate.Open -> { store.setRemovalRequest("self", null); doRemove() }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionCard("Permissions", "FocusGuard needs these to work.") {
            StatusRow("Accessibility service", isAccessibilityOn(ctx), "Watches which app is open and closes blocked ones.", "Turn on") {
                open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            StatusRow("Device admin", DeviceOwner.isAdmin(ctx), "Stops the app being uninstalled from Settings.", "Turn on") {
                open(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                    .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, AdminReceiver.component(ctx))
                    .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Prevents FocusGuard from being uninstalled."))
            }
            StatusRow("Usage access", Usage.hasAccess(ctx), "Lets check-ins record real screen time.", "Allow") {
                open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
            if (Build.VERSION.SDK_INT >= 33) {
                val granted = ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                StatusRow("Notifications", granted, "Needed for the daily reminders.", "Allow") { notif.launch(Manifest.permission.POST_NOTIFICATIONS) }
            }
            if (Build.VERSION.SDK_INT >= 31) {
                val exact = ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
                StatusRow("Exact alarms", exact, "Makes reminders fire on the minute.", "Allow") {
                    open(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}")))
                }
            }
        }

        SectionCard("Partner PIN", if (store.hasPin) "A PIN is set. It is needed to end strict sessions, unblock apps, loosen limits and unlock Settings."
        else "No PIN set. Ask a friend to type one here so you never know it. Without one, strict sessions can't be ended and unblocking waits 24 hours.") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { step = if (store.hasPin) 1 else 2 }) { Text(if (store.hasPin) "Change PIN" else "Set PIN") }
                OutlinedButton(onClick = {
                    if (store.hasPin) step = 3 else when (val g = Gate.check(false, store.unlockRequestedAt, now, 30 * 60_000L)) {
                        Gate.StartWait -> { store.unlockRequestedAt = now; toast(ctx, "Come back in 30 minutes to unlock Settings for 5 minutes.") }
                        is Gate.Waiting -> toast(ctx, "${g.remainingMs / 60_000 + 1} min left")
                        else -> { store.unlockedUntil = now + 5 * 60_000L; store.unlockRequestedAt = null }
                    }
                }) { Text("Unlock Settings (5 min)") }
            }
            val unlockReq = store.unlockRequestedAt
            if (!store.hasPin && unlockReq != null && now - unlockReq < 30 * 60_000L)
                Muted("Unlock available in ${(30 * 60_000L - (now - unlockReq)) / 60_000 + 1} min. Tap Unlock again then.")
            if (store.settingsUnlocked(now))
                Text("Settings unlocked for ${(store.unlockedUntil - now) / 1000}s. You can now change or disable FocusGuard.", color = MaterialTheme.colorScheme.error)
        }

        SectionCard("Advanced: maximum strength", "Optional. Stops safe mode, factory reset, force-stop and clock changes.") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (DeviceOwner.isOwner(ctx)) "Device Owner is ON." else "Device Owner is off.", Modifier.weight(1f))
                TextButton(onClick = { showAdvanced = !showAdvanced }) { Text(if (showAdvanced) "Hide" else "Show steps") }
            }
            if (showAdvanced && !DeviceOwner.isOwner(ctx)) {
                Muted("Remove all accounts from the phone, then run this from a computer:")
                Text("adb shell dpm set-device-owner com.focusguard/.AdminReceiver", fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                Muted("Then add your accounts back. Use Remove FocusGuard below to undo it. Without Device Owner, safe mode, adb or a factory reset can still bypass FocusGuard, and changing the clock can reset daily limits.")
            }
        }

        SectionCard("Remove FocusGuard", "Turns off blocking, device admin and Device Owner, then opens the uninstall screen. " +
            (if (store.hasPin) "Needs the partner PIN." else "With no PIN set there is a 30 minute wait.")) {
            val removeReq = store.removalRequest("self")
            if (!store.hasPin && removeReq != null && now - removeReq < 30 * 60_000L)
                Muted("Remove available in ${(30 * 60_000L - (now - removeReq)) / 60_000 + 1} min. Tap Remove again then.")
            OutlinedButton(onClick = { startRemove() }) { Text("Remove FocusGuard") }
        }
    }

    if (removePin) PinDialog("Partner PIN to remove FocusGuard", { removePin = false }) {
        if (Pin.verify(it, store.pinHash)) { removePin = false; doRemove() } else toast(ctx, "Wrong PIN")
    }
    when (step) {
        1 -> PinDialog("Current PIN", { step = 0 }) { if (Pin.verify(it, store.pinHash)) step = 2 else toast(ctx, "Wrong PIN") }
        2 -> PinDialog("New PIN (4 to 8 digits)", { step = 0 }) {
            if (!Pin.isValid(it)) toast(ctx, "Use at least 4 digits") else { store.pinHash = Pin.hash(it); step = 0; toast(ctx, "PIN saved") }
        }
        3 -> PinDialog("Partner PIN", { step = 0 }) {
            if (Pin.verify(it, store.pinHash)) { store.unlockedUntil = System.currentTimeMillis() + 5 * 60_000L; step = 0 } else toast(ctx, "Wrong PIN")
        }
    }
}
