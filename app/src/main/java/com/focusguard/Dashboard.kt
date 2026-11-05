package com.focusguard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun DashboardScreen(store: Store, rev: Int) {
    val ctx = LocalContext.current
    var range by remember { mutableIntStateOf(7) }
    var goalRev by remember { mutableIntStateOf(0) }

    // Keep long-term history: record today's screen time (and any days we never saw) off the UI thread.
    LaunchedEffect(rev / 20) {
        withContext(Dispatchers.Default) { store.finalizeSession(); Usage.snapshot(ctx, store) }
    }

    val today = Schedule.epochDay(System.currentTimeMillis(), ZoneId.systemDefault())
    val days = remember(rev / 5, goalRev) { store.dayStats() }
    val sg = store.screenGoalMin
    val fg = store.focusGoalMin
    val win = Progress.window(days, today, range)
    val now = days[today] ?: DayStat(today)
    val (cur, prev) = Progress.thisAndLastWeek(days, today)
    val ciStreak = Streaks.streak(store.checkins.map { it.day }.toSet(), today)
    val focusStreak = Streaks.streak(store.sessions.filter { it.actualMin > 0 }.map { it.day }.toSet(), today)
    val usage = remember(rev / 30) { Usage.today(ctx) }
    val hasUsage = Usage.hasAccess(ctx)

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Progress", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile("Today's score", "${Progress.score(now, sg, fg)}", "out of 100", Modifier.weight(1f))
                Tile("Check-in streak", "$ciStreak", if (ciStreak == 1) "day" else "days", Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile("Focus streak", "$focusStreak", if (focusStreak == 1) "day" else "days", Modifier.weight(1f))
                Tile("Blocked this week", "${cur.blocks}", "distractions stopped", Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            val (td, tt) = Tasks.stats(store.tasks, today)
            val lim = store.limits
            val hit = Limits.overLimit(store.usedToday(), lim).size
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile("Tasks today", if (tt == 0) "-" else "$td/$tt", if (tt == 0) "none planned" else "done", Modifier.weight(1f))
                Tile("App limits", if (lim.isEmpty()) "-" else "$hit/${lim.size}", if (lim.isEmpty()) "none set" else "reached today", Modifier.weight(1f))
            }
        }
        if (!hasUsage) item {
            Panel { Text("Grant Usage access in Setup to chart your real screen time.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(range == 7, { range = 7 }, label = { Text("7 days") })
                FilterChip(range == 30, { range = 30 }, label = { Text("30 days") })
            }
        }
        item {
            Panel {
                Text("Screen time", fontWeight = FontWeight.SemiBold)
                Text("Goal ${minutesText(sg)} a day. Bars over it turn amber.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                BarChart(win.map { it.screenMin.coerceAtLeast(0).toFloat() }, sg.toFloat(), true, dayLabels(win, range))
            }
        }
        item {
            Panel {
                Text("Focus minutes", fontWeight = FontWeight.SemiBold)
                Text("Goal ${minutesText(fg)} a day. Bars reaching it turn light green.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                BarChart(win.map { it.focusMin.toFloat() }, fg.toFloat(), false, dayLabels(win, range))
            }
        }
        item {
            Panel {
                Text("This week vs last week", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                CompareRow("Screen time / day", if (cur.screenAvg >= 0) minutesText(cur.screenAvg) else "no data",
                    Progress.trend(cur.screenAvg.toDouble(), prev.screenAvg.toDouble(), lowerIsBetter = true).takeIf { cur.screenAvg >= 0 })
                CompareRow("Focus time", minutesText(cur.focusTotal),
                    Progress.trend(cur.focusTotal.toDouble(), prev.focusTotal.toDouble(), lowerIsBetter = false))
                CompareRow("Avg focus rating", if (cur.ratingAvg > 0) "%.1f / 5".format(cur.ratingAvg) else "no check-ins",
                    Progress.trend(cur.ratingAvg, prev.ratingAvg, lowerIsBetter = false))
                CompareRow("Distractions blocked", "${cur.blocks}", null)
                val tasksNow = Tasks.doneBetween(store.tasks, today - 6, today)
                CompareRow("Tasks done", "$tasksNow",
                    Progress.trend(tasksNow.toDouble(), Tasks.doneBetween(store.tasks, today - 13, today - 7).toDouble(), lowerIsBetter = false))
                if (store.installsRemoved > 0)
                    Text("${store.installsRemoved} blocked app install${if (store.installsRemoved == 1) "" else "s"} removed in total.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Panel {
                Text("Consistency", fontWeight = FontWeight.SemiBold)
                Text("Last 28 days, oldest at top left. Brighter is a better day.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Heatmap(Progress.window(days, today, 28).map { Progress.level(Progress.score(it, sg, fg)) })
            }
        }
        if (usage.isNotEmpty()) item {
            Panel {
                Text("Top distractions today", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                val top = usage.first().second.coerceAtLeast(1)
                usage.take(3).forEach { (pkg, ms) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(labelOf(ctx, pkg), Modifier.weight(1f))
                        Box(Modifier.width(90.dp).height(8.dp).background(MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp))) {
                            Box(Modifier.fillMaxWidth(ms.toFloat() / top).fillMaxHeight().background(MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp)))
                        }
                        Text(minutesText((ms / 60000).toInt()), Modifier.width(60.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        item {
            Panel {
                Text("Daily targets", fontWeight = FontWeight.SemiBold)
                Stepper("Max screen time", minutesText(sg), { store.screenGoalMin = sg - 15; goalRev++ }, { store.screenGoalMin = sg + 15; goalRev++ })
                Stepper("Focus goal", minutesText(fg), { store.focusGoalMin = fg - 10; goalRev++ }, { store.focusGoalMin = fg + 10; goalRev++ })
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

// ------------------------------------------------------------------ pieces

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) = Card(
    Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
) { Column(Modifier.padding(14.dp), content = content) }

@Composable
private fun Tile(title: String, value: String, sub: String, modifier: Modifier) = Card(
    modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
) {
    Column(Modifier.padding(14.dp)) {
        Text(title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontSize = 36.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CompareRow(label: String, value: String, trend: Trend?) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Text(value, fontWeight = FontWeight.SemiBold)
        Text(
            when {
                trend == null -> ""
                trend.pct == 0 -> "  =  "
                trend.pct < 0 -> "  ↓ ${-trend.pct}%"
                else -> "  ↑ ${trend.pct}%"
            },
            color = if (trend?.good == false) LocalAppTheme.current.warn.let { Color(it) } else MaterialTheme.colorScheme.primary,
            modifier = Modifier.widthIn(min = 64.dp), textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        OutlinedButton(onClick = onMinus, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("−") }
        Text(value, Modifier.widthIn(min = 72.dp), textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold)
        OutlinedButton(onClick = onPlus, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("+") }
    }
}

private fun dayLabels(win: List<DayStat>, range: Int): List<String> =
    if (range > 7) emptyList()
    else win.map { LocalDate.ofEpochDay(it.day).dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()) }

/** Simple bar chart. With [overIsBad] bars above [goal] turn amber; otherwise bars at/above it turn light green. */
@Composable
private fun BarChart(values: List<Float>, goal: Float?, overIsBad: Boolean, labels: List<String>, height: Dp = 120.dp) {
    val primary = MaterialTheme.colorScheme.primary
    val good = MaterialTheme.colorScheme.secondary
    val warn = LocalAppTheme.current.warn.let { Color(it) }
    val maxV = maxOf(values.maxOrNull() ?: 0f, goal ?: 0f, 1f) * 1.1f
    Canvas(Modifier.fillMaxWidth().height(height)) {
        val n = values.size.coerceAtLeast(1)
        val slot = size.width / n
        val barW = slot * if (n > 14) 0.7f else 0.55f
        values.forEachIndexed { i, v ->
            if (v <= 0f) return@forEachIndexed
            val h = size.height * (v / maxV)
            val color = when {
                goal == null -> primary
                overIsBad && v > goal -> warn
                !overIsBad && v >= goal -> good
                else -> primary
            }
            drawRoundRect(color, Offset(i * slot + (slot - barW) / 2, size.height - h), Size(barW, h), CornerRadius(4f, 4f))
        }
        goal?.let {
            val y = size.height - size.height * (it / maxV)
            drawLine(good, Offset(0f, y), Offset(size.width, y), strokeWidth = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f)))
        }
    }
    if (labels.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        labels.forEach { Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun Heatmap(levels: List<Int>) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        levels.chunked(7).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { Box(Modifier.weight(1f).aspectRatio(1.6f).background(Color(Themes.heat(LocalAppTheme.current, it)), RoundedCornerShape(4.dp))) }
                repeat(7 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
