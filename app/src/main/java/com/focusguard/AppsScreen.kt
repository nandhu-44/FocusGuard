package com.focusguard

import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId

private const val DAY_MS = 24 * 3_600_000L

/** Apps tab: block apps, cap their daily time, or allow them only at certain hours. */
@Composable
internal fun AppsTab(ui: UiState) {
    var seg by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Segments(listOf("Blocked", "Daily limits", "Time windows"), seg) { seg = it }
        Box(Modifier.weight(1f)) {
            when (seg) { 0 -> BlockedSection(ui); 1 -> LimitsSection(ui); else -> WindowsSection(ui) }
        }
    }
}

/** Friction for loosening a rule: partner PIN, or a 24 hour wait when no PIN is set. */
private class Loosen(val ui: UiState) {
    var pinFor by mutableStateOf<(() -> Unit)?>(null)

    fun run(key: String, ctx: android.content.Context, action: () -> Unit) {
        val store = ui.store
        val now = System.currentTimeMillis()
        when (val g = Gate.check(store.hasPin, store.removalRequest(key), now, DAY_MS)) {
            Gate.NeedPin -> pinFor = action
            Gate.StartWait -> { store.setRemovalRequest(key, now); toast(ctx, "Saved. Repeat this change after 24 hours.") }
            is Gate.Waiting -> toast(ctx, "Still waiting: ${g.remainingMs / 3_600_000 + 1}h left")
            Gate.Open -> { store.setRemovalRequest(key, null); action() }
        }
    }
}

@Composable
private fun LoosenPin(l: Loosen) {
    val ctx = LocalContext.current
    l.pinFor?.let { action ->
        PinDialog("Partner PIN", { l.pinFor = null }) {
            if (Pin.verify(it, l.ui.store.pinHash)) { l.pinFor = null; action() } else toast(ctx, "Wrong PIN")
        }
    }
}

// ------------------------------------------------------------------ blocked

@Composable
private fun BlockedSection(ui: UiState) {
    val ctx = LocalContext.current
    val loosen = remember { Loosen(ui) }
    var picker by remember { mutableStateOf(false) }
    val blocked = ui.blocked

    fun changed() { GuardService.instance?.sweep(); DeviceOwner.apply(ctx) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            SectionCard("Blocked apps", "Blocked apps are sent home when opened, and uninstalled the moment they are installed.") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { ui.updateBlocked(blocked + Presets.APPS.toMap()); changed() }) { Text("Add popular apps") }
                    OutlinedButton(onClick = { picker = true }) { Text("Choose an app") }
                }
            }
        }
        if (blocked.isEmpty()) item { EmptyState("Nothing blocked yet.") }
        items(blocked.entries.sortedBy { it.value.lowercase() }.toList(), key = { it.key }) { e ->
            val installed = DeviceOwner.isInstalled(ctx, e.key)
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (installed) { AppIcon(e.key, 36.dp); Spacer(Modifier.width(12.dp)) }
                    Column(Modifier.weight(1f)) {
                        Text(e.value, fontWeight = FontWeight.SemiBold)
                        Muted(if (installed) "Installed. It will be removed." else "Not installed")
                    }
                    IconButton(onClick = {
                        loosen.run("unblock:${e.key}", ctx) { ui.updateBlocked(ui.blocked - e.key) }
                    }) { Icon(Icons.Default.Delete, "Unblock") }
                }
            }
        }
    }
    LoosenPin(loosen)
    if (picker) AppPicker("Block which app?", remember { launchableApps(ctx) }.filter { it.pkg !in blocked }, multi = false,
        onDismiss = { picker = false }) { sel ->
        picker = false
        sel.firstOrNull()?.let { pkg -> ui.updateBlocked(blocked + (pkg to labelOf(ctx, pkg))); changed() }
    }
}

// ------------------------------------------------------------------ daily limits

@Composable
private fun LimitsSection(ui: UiState) {
    val ctx = LocalContext.current
    val loosen = remember { Loosen(ui) }
    var picker by remember { mutableStateOf(false) }
    val limits = ui.limits
    val usage = remember(ui.now / 10_000) { Usage.today(ctx).toMap() }
    val tally = ui.store.usedToday(ui.now)
    val warn = Color(LocalAppTheme.current.warn)

    fun set(pkg: String, min: Int?) {
        val old = limits[pkg]
        val apply = { ui.updateLimits(if (min == null) ui.limits - pkg else ui.limits + (pkg to Limits.clampLimit(min))) }
        if (Limits.isLoosening(old, min)) loosen.run("limit:$pkg", ctx, apply) else apply()
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            SectionCard("Daily limits", "Cap how long an app can be used each day. At the limit it is closed until tomorrow. " +
                "Lowering a limit is instant; raising or removing one needs your partner PIN (or a 24 hour wait).") {
                Button(onClick = { picker = true }) { Text("Add a limit") }
                if (!Usage.hasAccess(ctx)) Muted("Tip: allow Usage access (More > Protection) for more accurate timing.")
            }
        }
        if (limits.isEmpty()) item { EmptyState("No limits yet.") }
        items(limits.entries.sortedBy { labelOf(ctx, it.key).lowercase() }.toList(), key = { it.key }) { e ->
            val usedMs = maxOf(tally[e.key] ?: 0L, usage[e.key] ?: 0L)
            val over = usedMs >= e.value * 60_000L
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(e.key, 36.dp); Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(labelOf(ctx, e.key), fontWeight = FontWeight.SemiBold)
                        Text(if (over) "Limit reached. Back tomorrow." else "${minutesText((usedMs / 60_000).toInt())} of ${minutesText(e.value)} used",
                            style = MaterialTheme.typography.bodySmall, color = if (over) warn else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { set(e.key, null) }) { Icon(Icons.Default.Delete, "Remove limit") }
                }
                LinearProgressIndicator(
                    progress = { (usedMs.toFloat() / (e.value * 60_000f)).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                    color = if (over) warn else MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.outline)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Daily limit", Modifier.weight(1f))
                    OutlinedButton(onClick = { set(e.key, maxOf(5, e.value - 15)) }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("−") }
                    Text(minutesText(e.value), fontWeight = FontWeight.SemiBold)
                    OutlinedButton(onClick = { set(e.key, e.value + 15) }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("+") }
                }
            }
        }
    }
    LoosenPin(loosen)
    if (picker) AppPicker("Limit which app?", remember { launchableApps(ctx) }.filter { it.pkg !in limits && it.pkg !in ui.blocked },
        multi = false, onDismiss = { picker = false }) { sel ->
        picker = false
        sel.firstOrNull()?.let { ui.updateLimits(ui.limits + (it to 30)) }
    }
}

// ------------------------------------------------------------------ time windows

@Composable
private fun WindowsSection(ui: UiState) {
    val ctx = LocalContext.current
    val loosen = remember { Loosen(ui) }
    var picker by remember { mutableStateOf(false) }
    val windows = ui.windows
    val zoned = Instant.ofEpochMilli(ui.now).atZone(ZoneId.systemDefault())
    val minute = zoned.hour * 60 + zoned.minute
    val dow = zoned.dayOfWeek.value

    fun change(pkg: String, w: Window?) {
        val apply = { ui.updateWindows(if (w == null) ui.windows - pkg else ui.windows + (pkg to w)) }
        if (Windows.isLoosening(windows[pkg], w)) loosen.run("win:$pkg", ctx, apply) else apply()
    }

    fun pickTime(initial: Int, onPicked: (Int) -> Unit) =
        TimePickerDialog(ctx, { _, h, m -> onPicked(h * 60 + m) }, initial / 60, initial % 60, true).show()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            SectionCard("Time windows", "Choose when an app may be used, for example 18:00 to 19:00. " +
                "Outside that time it is closed. Making a window longer, or removing it, needs your partner PIN (or a 24 hour wait).") {
                Button(onClick = { picker = true }) { Text("Add a time window") }
            }
        }
        if (windows.isEmpty()) item { EmptyState("No time windows yet.") }
        items(windows.entries.sortedBy { labelOf(ctx, it.key).lowercase() }.toList(), key = { it.key }) { e ->
            val w = e.value
            val open = Windows.isOpen(minute, dow, w)
            val status = when {
                open -> Windows.minutesUntilClose(minute, dow, w)?.let { "Open now, closes in ${minutesText(it)}" } ?: "Open now"
                else -> Windows.minutesUntilOpen(minute, dow, w)?.let { "Closed, opens in ${minutesText(it)}" } ?: "Never opens"
            }
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(e.key, 36.dp); Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(labelOf(ctx, e.key), fontWeight = FontWeight.SemiBold)
                        Text(status, style = MaterialTheme.typography.bodySmall,
                            color = if (open) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { change(e.key, null) }) { Icon(Icons.Default.Delete, "Remove window") }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("From")
                    OutlinedButton(onClick = { pickTime(w.startMin) { change(e.key, w.copy(startMin = it)) } }) { Text(Windows.fmt(w.startMin)) }
                    Text("to")
                    OutlinedButton(onClick = { pickTime(w.endMin) { change(e.key, w.copy(endMin = it)) } }) { Text(Windows.fmt(w.endMin)) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("M", "T", "W", "T", "F", "S", "S").forEachIndexed { i, d ->
                        FilterChip(w.days and (1 shl i) != 0, { change(e.key, w.copy(days = Windows.toggleDay(w.days, i))) },
                            label = { Text(d) }, modifier = Modifier.weight(1f))
                    }
                }
                Muted(Windows.daysLabel(w.days))
            }
        }
    }
    LoosenPin(loosen)
    if (picker) AppPicker("Add a window for which app?", remember { launchableApps(ctx) }.filter { it.pkg !in windows && it.pkg !in ui.blocked },
        multi = false, onDismiss = { picker = false }) { sel ->
        picker = false
        sel.firstOrNull()?.let { ui.updateWindows(ui.windows + (it to Window(18 * 60, 19 * 60))) }
    }
}
