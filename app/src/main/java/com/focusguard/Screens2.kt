package com.focusguard

import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import java.time.ZoneId

@Composable
internal fun Segments(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, o -> FilterChip(selected == i, { onSelect(i) }, label = { Text(o) }) }
    }
}

// ---------------------------------------------------------------- Apps = Blocked | Limits

@Composable
internal fun AppsScreen(store: Store, rev: Int, bump: () -> Unit) {
    var seg by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Segments(listOf("Blocked", "Daily limits"), seg) { seg = it }
        Box(Modifier.weight(1f)) {
            if (seg == 0) BlockedScreen(store, rev, bump) else LimitsScreen(store, rev, bump)
        }
    }
}

@Composable
private fun LimitsScreen(store: Store, rev: Int, bump: () -> Unit) {
    val ctx = LocalContext.current
    var showPicker by remember { mutableStateOf(false) }
    var pinFor by remember { mutableStateOf<Pair<String, Int?>?>(null) }
    val limits = store.limits
    val usage = remember(rev / 10) { Usage.today(ctx).toMap() }
    val tally = store.usedToday()
    val warn = Color(Palette.WARN)

    fun apply(pkg: String, min: Int?) {
        store.limits = if (min == null) store.limits - pkg else store.limits + (pkg to Limits.clampLimit(min))
        store.setRemovalRequest("limit:$pkg", null); bump()
    }

    /** Tightening is instant. Loosening or removing needs the partner PIN, or a 24 h wait without one. */
    fun change(pkg: String, min: Int?) {
        if (!Limits.isLoosening(limits[pkg], min)) { apply(pkg, min); return }
        val now = System.currentTimeMillis(); val key = "limit:$pkg"
        when (val g = Gate.check(store.hasPin, store.removalRequest(key), now, 24 * 3_600_000L)) {
            Gate.NeedPin -> pinFor = pkg to min
            Gate.StartWait -> { store.setRemovalRequest(key, now); toast(ctx, "Saved. Repeat this change after 24 hours.") }
            is Gate.Waiting -> toast(ctx, "Still waiting: ${g.remainingMs / 3_600_000 + 1}h left")
            Gate.Open -> apply(pkg, min)
        }
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            Title("Daily limits")
            Text("Set how long an app may be used each day. At the limit it is sent home until tomorrow. " +
                "Lowering a limit is instant; raising or removing one needs your partner PIN (or a 24 hour wait).",
                style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { showPicker = true }, modifier = Modifier.padding(vertical = 8.dp)) { Text("Add a limit") }
            if (!Usage.hasAccess(ctx)) Text("Tip: grant Usage access in Setup for more accurate timing.", style = MaterialTheme.typography.bodySmall)
        }
        items(limits.entries.sortedBy { labelOf(ctx, it.key).lowercase() }.toList(), key = { it.key }) { e ->
            val usedMs = maxOf(tally[e.key] ?: 0L, usage[e.key] ?: 0L)
            val over = usedMs >= e.value * 60_000L
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(labelOf(ctx, e.key), fontWeight = FontWeight.SemiBold)
                        Text(if (over) "Limit reached. Back tomorrow." else "${minutesText((usedMs / 60_000).toInt())} of ${minutesText(e.value)} used",
                            style = MaterialTheme.typography.bodySmall, color = if (over) warn else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton(onClick = { change(e.key, maxOf(5, e.value - 15)) }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("−") }
                    Text(minutesText(e.value), Modifier.widthIn(min = 56.dp), fontWeight = FontWeight.SemiBold)
                    OutlinedButton(onClick = { change(e.key, e.value + 15) }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("+") }
                    IconButton(onClick = { change(e.key, null) }) { Icon(Icons.Default.Delete, "Remove limit") }
                }
                LinearProgressIndicator(
                    progress = { (usedMs.toFloat() / (e.value * 60_000f)).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp).padding(top = 2.dp),
                    color = if (over) warn else MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.outline)
            }
        }
        if (limits.isEmpty()) item { Text("No limits yet.", style = MaterialTheme.typography.bodyMedium) }
    }

    if (showPicker) {
        val apps = remember { launchableApps(ctx) }.filter { it.pkg !in limits && it.pkg !in store.blocked }
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title = { Text("Limit which app? (starts at 30 min)") },
            text = {
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(apps, key = { it.pkg }) { a ->
                        TextButton(onClick = { showPicker = false; apply(a.pkg, 30) }) { Text(a.label) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPicker = false }) { Text("Close") } })
    }
    pinFor?.let { (pkg, min) ->
        PinDialog("Partner PIN to loosen limit", { pinFor = null }) {
            if (Pin.verify(it, store.pinHash)) { apply(pkg, min); pinFor = null } else toast(ctx, "Wrong PIN")
        }
    }
}

// ---------------------------------------------------------------- Today = Tasks | Check-in

@Composable
internal fun TodayScreen(store: Store, rev: Int, bump: () -> Unit, seg: MutableIntState, onFocus: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Segments(listOf("Tasks", "Check-in"), seg.intValue) { seg.intValue = it }
        Box(Modifier.weight(1f)) {
            if (seg.intValue == 0) TasksScreen(store, rev, bump, onFocus) else CheckinScreen(store, rev, bump)
        }
    }
}

@Composable
private fun TasksScreen(store: Store, rev: Int, bump: () -> Unit, onFocus: (String) -> Unit) {
    val ctx = LocalContext.current
    val zone = ZoneId.systemDefault()
    val today = Schedule.epochDay(System.currentTimeMillis(), zone)
    // Daily rollover runs before the list is read, once per day shown (remember returns a value, not Unit).
    remember(today) { store.syncTasks(today); today }
    var newTask by remember { mutableStateOf("") }
    var newRoutine by remember { mutableStateOf("") }
    val all = store.tasks
    val list = Tasks.ordered(all, today)
    val (done, total) = Tasks.stats(all, today)
    val templates = store.templates

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            Title("Today's tasks")
            Text(if (total == 0) "Nothing planned yet. Add what matters today." else "$done of $total done",
                style = MaterialTheme.typography.bodyMedium)
            if (total > 0) LinearProgressIndicator(
                progress = { done.toFloat() / total }, modifier = Modifier.fillMaxWidth().height(6.dp).padding(top = 4.dp),
                color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.outline)
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(newTask, { newTask = it }, label = { Text("Add a task") }, singleLine = true, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Button(onClick = { store.tasks = Tasks.add(store.tasks, newTask, today); newTask = ""; bump() }, enabled = newTask.isNotBlank()) { Text("Add") }
            }
            Text("Star up to 3 top priorities for the day.", style = MaterialTheme.typography.bodySmall)
        }
        items(list, key = { it.id }) { t ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(t.done, { store.tasks = Tasks.toggle(store.tasks, t.id, System.currentTimeMillis()); bump() })
                Column(Modifier.weight(1f)) {
                    Text(t.title, textDecoration = if (t.done) TextDecoration.LineThrough else null,
                        color = if (t.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                    val note = listOfNotNull(
                        if (t.templateId != null) "daily" else null,
                        if (t.carried > 0) "carried over ${t.carried}d" else null).joinToString(", ")
                    if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = {
                    val next = Tasks.setPriority(store.tasks, t.id, !t.priority)
                    if (next == store.tasks) toast(ctx, "Only ${Tasks.MAX_PRIORITY} top priorities a day.")
                    store.tasks = next; bump()
                }) { Icon(if (t.priority) Icons.Default.Star else Icons.Default.StarBorder, "Priority", tint = if (t.priority) Color(Palette.WARN) else MaterialTheme.colorScheme.onSurfaceVariant) }
                if (!t.done) TextButton(onClick = { onFocus(t.title) }) { Text("Focus") }
                if (t.templateId == null) IconButton(onClick = { store.tasks = Tasks.remove(store.tasks, t.id); bump() }) { Icon(Icons.Default.Delete, "Delete") }
            }
        }
        item {
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text("Daily routine", fontWeight = FontWeight.SemiBold)
            Text("These are added to your list automatically every day.", style = MaterialTheme.typography.bodySmall)
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(newRoutine, { newRoutine = it }, label = { Text("e.g. Gym, Read 20 pages") }, singleLine = true, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Button(onClick = { store.templates = Tasks.addTemplate(store.templates, newRoutine); newRoutine = ""; store.syncTasks(today); bump() }, enabled = newRoutine.isNotBlank()) { Text("Add") }
            }
        }
        items(templates, key = { "t${it.id}" }) { tpl ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Switch(tpl.enabled, { on -> store.templates = store.templates.map { if (it.id == tpl.id) it.copy(enabled = on) else it }; store.syncTasks(today); bump() })
                Spacer(Modifier.width(8.dp))
                Text(tpl.title, Modifier.weight(1f))
                IconButton(onClick = { store.templates = store.templates.filter { it.id != tpl.id }; store.syncTasks(today); bump() }) { Icon(Icons.Default.Delete, "Delete routine item") }
            }
        }
        item {
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(store.planEnabled, { store.planEnabled = it; CheckinAlarm.schedule(ctx, CheckinAlarm.PLAN); bump() })
                Spacer(Modifier.width(8.dp))
                Text("Remind me to plan my day at ")
                TextButton(onClick = {
                    TimePickerDialog(ctx, { _, h, m ->
                        store.planHour = h; store.planMinute = m; CheckinAlarm.schedule(ctx, CheckinAlarm.PLAN); bump()
                    }, store.planHour, store.planMinute, true).show()
                }) { Text("%02d:%02d".format(store.planHour, store.planMinute)) }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
