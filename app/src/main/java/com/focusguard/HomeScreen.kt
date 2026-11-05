package com.focusguard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** The opening screen: a task-by-day calendar on top, key numbers underneath. */
@Composable
internal fun HomeScreen(ui: UiState, goTasks: () -> Unit, goGuide: () -> Unit, goProgress: () -> Unit) {
    val ctx = LocalContext.current
    // Keep long-term history: save today's screen time (and days we never saw) off the UI thread.
    LaunchedEffect(ui.now / 30_000) {
        withContext(Dispatchers.Default) { Usage.snapshot(ctx, ui.store) }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!ui.welcomeSeen) WelcomeBar(onGuide = { ui.dismissWelcome(); goGuide() }, onDismiss = { ui.dismissWelcome() })
        Box(Modifier.weight(0.56f)) { CalendarPane(ui, goTasks) }
        Box(Modifier.weight(0.44f)) { MetricsPane(ui, goProgress) }
    }
}

@Composable
private fun WelcomeBar(onGuide: () -> Unit, onDismiss: () -> Unit) = Card(
    Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
) {
    Row(Modifier.padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("New here? A 1-minute guide helps you set up.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = onGuide) { Text("Open guide") }
        TextButton(onClick = onDismiss) { Text("Hide") }
    }
}

// ------------------------------------------------------------------ calendar pane

@Composable
private fun CalendarPane(ui: UiState, goTasks: () -> Unit) {
    var weeksBack by remember { mutableIntStateOf(0) }
    val today = ui.today
    val end = CalendarGrid.endDay(today, weeksBack)
    val days = (end - 6..end).toList()
    val rows = remember(ui.tasks, ui.templates, end, today) { CalendarGrid.build(ui.tasks, ui.templates, end, 7, today) }
    val (done, total) = Tasks.stats(ui.tasks, today)
    val fmt = DateTimeFormatter.ofPattern("MMM d")
    val primary = MaterialTheme.colorScheme.primary

    Card(
        Modifier.fillMaxSize(), shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            // header: week range with paging arrows
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Task calendar", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                IconButton(onClick = { if (weeksBack < 8) weeksBack++ }, Modifier.size(32.dp)) { Icon(Icons.Default.ChevronLeft, "Earlier week") }
                Text("${LocalDate.ofEpochDay(end - 6).format(fmt)} - ${LocalDate.ofEpochDay(end).format(fmt)}", style = MaterialTheme.typography.labelMedium)
                IconButton(onClick = { if (weeksBack > 0) weeksBack-- }, Modifier.size(32.dp), enabled = weeksBack > 0) { Icon(Icons.Default.ChevronRight, "Later week") }
            }
            // day header
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(TITLE_W))
                days.forEach { d ->
                    val date = LocalDate.ofEpochDay(d)
                    val isToday = d == today
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(date.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Box(
                            Modifier.size(22.dp).clip(CircleShape).background(if (isToday) primary else Color.Transparent),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("${date.dayOfMonth}", fontSize = 11.sp, fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                color = if (isToday) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outline)
            // rows
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                if (rows.isEmpty()) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("No tasks this week", style = MaterialTheme.typography.bodyMedium)
                        Muted("Add a task and it appears here.")
                        TextButton(onClick = goTasks) { Text("Add a task") }
                    }
                }
                rows.forEach { r ->
                    Row(Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(TITLE_W).padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (r.priority) Icon(Icons.Default.Star, null, Modifier.size(12.dp).padding(end = 2.dp), tint = Color(LocalAppTheme.current.warn))
                            Text(r.title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        r.cells.forEachIndexed { i, cell ->
                            val isToday = days[i] == today
                            val tappable = isToday && r.todayTaskId != null
                            Box(
                                Modifier.weight(1f).fillMaxHeight()
                                    .then(if (tappable) Modifier.clickable { ui.toggleTask(r.todayTaskId!!) } else Modifier),
                                contentAlignment = Alignment.Center,
                            ) { CellMark(cell) }
                        }
                    }
                }
            }
            if (total > 0) Muted("Today: $done of $total done. Tap today's mark to tick it.", Modifier.padding(top = 4.dp))
        }
    }
}

private const val TITLE_W = 2.3f

@Composable
private fun CellMark(cell: Cell) {
    val primary = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    when (cell) {
        Cell.DONE -> Icon(Icons.Default.Check, "Done", Modifier.size(18.dp), tint = primary)
        Cell.MISSED -> Box(Modifier.size(width = 10.dp, height = 2.dp).background(muted.copy(alpha = 0.6f)))
        Cell.PENDING -> Box(Modifier.size(14.dp).border(BorderStroke(1.5.dp, primary), CircleShape))
        Cell.NONE -> {}
    }
}

// ------------------------------------------------------------------ metrics pane

@Composable
private fun MetricsPane(ui: UiState, goProgress: () -> Unit) {
    val today = ui.today
    val days = remember(ui.now / 30_000, ui.checkins) { ui.store.dayStats() }
    val stat = days[today] ?: DayStat(today)
    val (td, tt) = Tasks.stats(ui.tasks, today)
    val streak = Streaks.streak(ui.checkins.map { it.day }.toSet(), today)
    val week = Progress.window(days, today, 7)

    Card(
        Modifier.fillMaxSize().clickable(onClick = goProgress), shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Today at a glance", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Stat("Score", "${Progress.score(stat, ui.screenGoal, ui.focusGoal)}", "out of 100", Modifier.weight(1f))
                Stat("Check-in streak", "$streak", if (streak == 1) "day" else "days", Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Stat("Tasks", if (tt == 0) "-" else "$td/$tt", if (tt == 0) "none yet" else "done", Modifier.weight(1f))
                Stat("Screen time", if (stat.screenMin >= 0) minutesText(stat.screenMin) else "-",
                    "goal ${minutesText(ui.screenGoal)}", Modifier.weight(1f))
            }
            Muted("Screen time, last 7 days")
            MiniBars(week.map { it.screenMin.coerceAtLeast(0).toFloat() }, ui.screenGoal.toFloat())
            Muted("Tap for full charts", Modifier.align(Alignment.End))
        }
    }
}
