package com.focusguard

import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Repeat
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
import java.time.LocalDate

/** Tasks tab: the to-do list and the evening check-in, as two sections. */
@Composable
internal fun TasksTab(ui: UiState, seg: MutableIntState, onFocus: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Segments(listOf("Tasks", "Check-in"), seg.intValue) { seg.intValue = it }
        Box(Modifier.weight(1f)) {
            if (seg.intValue == 0) TaskList(ui, onFocus) else CheckinSection(ui)
        }
    }
}

@Composable
private fun TaskList(ui: UiState, onFocus: (String) -> Unit) {
    val ctx = LocalContext.current
    var title by remember { mutableStateOf("") }
    var daily by remember { mutableStateOf(false) }
    var view by remember { mutableIntStateOf(0) }            // 0 = today's list, 1 = daily routine
    val store = ui.store
    val list = Tasks.ordered(ui.tasks, ui.today)
    val (done, total) = Tasks.stats(ui.tasks, ui.today)
    var planOn by remember { mutableStateOf(store.planEnabled) }
    var planTime by remember { mutableStateOf(store.planHour * 60 + store.planMinute) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            SectionCard("Add a task") {
                OutlinedTextField(title, { title = it }, label = { Text("What needs doing?") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(daily, { daily = it })
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Repeat every day")
                        Muted(if (daily) "It will show up fresh every morning." else "Just for today. Unfinished tasks carry over.")
                    }
                }
                Button(
                    onClick = { ui.addTask(title, daily); title = ""; if (daily) view = 0 },
                    enabled = title.isNotBlank(), modifier = Modifier.fillMaxWidth(),
                ) { Text(if (daily) "Add daily task" else "Add task") }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(view == 0, { view = 0 }, label = { Text("Today ($done/$total)") })
                FilterChip(view == 1, { view = 1 }, label = { Text("Daily routine (${ui.templates.size})") })
            }
        }
        if (view == 0) {
            if (total > 0) item {
                LinearProgressIndicator(progress = { done.toFloat() / total }, Modifier.fillMaxWidth().height(6.dp),
                    color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.outline)
            }
            if (list.isEmpty()) item { EmptyState("Nothing planned for today. Add your first task above.") }
            items(list, key = { it.id }) { t ->
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(t.done, { ui.toggleTask(t.id) })
                        Column(Modifier.weight(1f)) {
                            Text(t.title, textDecoration = if (t.done) TextDecoration.LineThrough else null,
                                color = if (t.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                            val note = listOfNotNull(if (t.carried > 0) "carried over ${t.carried}d" else null).joinToString()
                            if (t.templateId != null || note.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                                if (t.templateId != null) { Icon(Icons.Default.Repeat, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(4.dp)); Muted("daily") }
                                if (note.isNotEmpty()) Muted(if (t.templateId != null) ", $note" else note)
                            }
                        }
                        IconButton(onClick = {
                            if (!ui.setPriority(t.id, !t.priority)) toast(ctx, "Only ${Tasks.MAX_PRIORITY} top priorities a day.")
                        }) { Icon(if (t.priority) Icons.Default.Star else Icons.Default.StarBorder, "Priority",
                            tint = if (t.priority) Color(LocalAppTheme.current.warn) else MaterialTheme.colorScheme.onSurfaceVariant) }
                        if (!t.done) TextButton(onClick = { onFocus(t.title) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Focus") }
                        if (t.templateId == null) IconButton(onClick = { ui.removeTask(t.id) }) { Icon(Icons.Default.Delete, "Delete") }
                    }
                }
            }
        } else {
            if (ui.templates.isEmpty()) item { EmptyState("No daily tasks yet. Switch on \"Repeat every day\" when adding a task.") }
            items(ui.templates, key = { "r${it.id}" }) { r ->
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Switch(r.enabled, { ui.setRoutineEnabled(r.id, it) })
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.title)
                            Muted(if (r.enabled) "Added every day" else "Paused")
                        }
                        IconButton(onClick = { ui.removeRoutine(r.id) }) { Icon(Icons.Default.Delete, "Delete daily task") }
                    }
                }
            }
        }
        item {
            SectionCard("Morning plan reminder", "A nudge to plan your day.") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(planOn, { planOn = it; store.planEnabled = it; CheckinAlarm.schedule(ctx, CheckinAlarm.PLAN) })
                    Spacer(Modifier.width(10.dp))
                    Text("Remind me at", Modifier.weight(1f))
                    OutlinedButton(onClick = {
                        TimePickerDialog(ctx, { _, h, m ->
                            store.planHour = h; store.planMinute = m; planTime = h * 60 + m
                            CheckinAlarm.schedule(ctx, CheckinAlarm.PLAN)
                        }, store.planHour, store.planMinute, true).show()
                    }) { Text(Windows.fmt(planTime)) }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ check-in

@Composable
private fun CheckinSection(ui: UiState) {
    val ctx = LocalContext.current
    val store = ui.store
    val today = ui.today
    val existing = ui.checkins.find { it.day == today }
    var rating by remember(existing) { mutableFloatStateOf((existing?.rating ?: 3).toFloat()) }
    var goalDone by remember(existing) { mutableStateOf(existing?.goalDone ?: false) }
    var note by remember(existing) { mutableStateOf(existing?.note ?: "") }
    var enabled by remember { mutableStateOf(store.checkinEnabled) }
    var gate by remember { mutableStateOf(store.checkinGate) }
    var time by remember { mutableIntStateOf(store.checkinHour * 60 + store.checkinMinute) }
    val usage = remember(ui.now / 30_000) { Usage.today(ctx) }
    val screenMin = if (Usage.hasAccess(ctx)) Usage.totalMinutes(usage) else -1
    val streak = Streaks.streak(ui.checkins.map { it.day }.toSet(), today)
    val (td, tt) = Tasks.stats(ui.tasks, today)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            SectionCard(if (existing == null) "How did today go?" else "Today (saved, you can edit)",
                "Streak: $streak ${if (streak == 1) "day" else "days"}   |   Average focus: ${"%.1f".format(Streaks.averageRating(ui.checkins.takeLast(14)))}/5") {
                Text("Focus today: ${rating.toInt()} out of 5")
                Slider(rating, { rating = it }, valueRange = 1f..5f, steps = 3)
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(goalDone, { goalDone = it }); Text("I did what I set out to do") }
                if (tt > 0) Muted("Tasks done today: $td of $tt")
                Muted(if (screenMin >= 0) "Screen time today: ${minutesText(screenMin)}" else "Allow Usage access (More > Protection) to log screen time automatically.")
                OutlinedTextField(note, { note = it }, label = { Text("One real-world win today") }, modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    ui.saveCheckin(Checkin(today, rating.toInt(), goalDone, note.trim(), screenMin)); toast(ctx, "Saved. Nice work.")
                }, modifier = Modifier.fillMaxWidth()) { Text(if (existing == null) "Save check-in" else "Update check-in") }
            }
        }
        item {
            SectionCard("Evening reminder") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(enabled, { enabled = it; store.checkinEnabled = it; CheckinAlarm.schedule(ctx, CheckinAlarm.CHECKIN) })
                    Spacer(Modifier.width(10.dp))
                    Text("Remind me at", Modifier.weight(1f))
                    OutlinedButton(onClick = {
                        TimePickerDialog(ctx, { _, h, m ->
                            store.checkinHour = h; store.checkinMinute = m; time = h * 60 + m
                            CheckinAlarm.schedule(ctx, CheckinAlarm.CHECKIN)
                        }, store.checkinHour, store.checkinMinute, true).show()
                    }) { Text(Windows.fmt(time)) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(gate, { gate = it; store.checkinGate = it })
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Lock other apps until I check in")
                        Muted("Apps open the check-in first once the reminder time has passed.")
                    }
                }
            }
        }
        item { Text("History", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp)) }
        if (ui.checkins.isEmpty()) item { EmptyState("No check-ins yet.") }
        items(ui.checkins.takeLast(14).reversed(), key = { it.day }) { c ->
            SectionCard {
                Text("${LocalDate.ofEpochDay(c.day)}   focus ${c.rating}/5   ${if (c.goalDone) "goal done" else "goal missed"}" +
                    (if (c.screenMinutes >= 0) "   ${minutesText(c.screenMinutes)} screen" else ""))
                if (c.note.isNotBlank()) Muted(c.note)
            }
        }
    }
}
