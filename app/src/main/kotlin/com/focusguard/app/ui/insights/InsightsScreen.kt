package com.focusguard.app.ui.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.PhonelinkLock
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.focusguard.app.ui.components.AppIcon
import com.focusguard.app.ui.components.PromiseRow
import com.focusguard.app.ui.components.SectionCard
import com.focusguard.app.ui.format.TimeText
import com.focusguard.app.ui.theme.LocalExtraColors
import com.focusguard.core.model.DayUsage
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

data class AppTime(val pkg: String, val label: String, val ms: Long, val opens: Int)

fun DayUsage.topApps(labels: Map<String, String>, limit: Int = 8): List<AppTime> =
    (ms.keys + opens.keys).distinct()
        .map { AppTime(it, labels[it] ?: it, ms[it] ?: 0L, opens[it] ?: 0) }
        .filter { it.ms >= 60_000L || it.opens > 0 }
        .sortedWith(compareByDescending<AppTime> { it.ms }.thenByDescending { it.opens })
        .take(limit)

fun compactDuration(ms: Long): String {
    val minutes = (ms / 60_000L).toInt()
    val h = minutes / 60
    val m = minutes % 60
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}

fun dayName(epochDay: Long, today: Long, locale: Locale): String = when (epochDay) {
    today -> "Today"
    today - 1 -> "Yesterday"
    else -> LocalDate.ofEpochDay(epochDay).dayOfWeek.getDisplayName(TextStyle.FULL, locale)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InsightsScreen(days: List<DayUsage>, labels: Map<String, String>, onBack: () -> Unit) {
    var selected by rememberSaveable(days.size) { mutableIntStateOf(days.lastIndex) }
    val day = days.getOrNull(selected)
    val today = days.lastOrNull()?.day ?: 0L
    val locale = LocalConfiguration.current.locales[0]
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Insights") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (day == null) {
                SectionCard(title = "Nothing counted yet", subtitle = "FocusGuard counts the apps you open while the app blocker is on.")
                return@Column
            }
            Text(dayName(day.day, today, locale), style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("Screen time", TimeText.durationMs(day.screenMs), Modifier.weight(1f))
                StatTile("Opens", day.totalOpens.toString(), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("Blocked", day.blocks.toString(), Modifier.weight(1f))
                StatTile("Focus", TimeText.durationMs(day.focusMs), Modifier.weight(1f))
            }
            WeekChart(days, selected, today, locale) { selected = it }
            TopApps(day, labels)
            SectionCard {
                PromiseRow(Icons.Outlined.PhonelinkLock, "Counted on this phone by the app blocker, only while your screen is on. Nothing leaves your phone.")
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    SectionCard(modifier) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun WeekChart(days: List<DayUsage>, selected: Int, today: Long, locale: Locale, onSelect: (Int) -> Unit) {
    var showNumbers by rememberSaveable { mutableStateOf(false) }
    val max = days.maxOfOrNull { it.screenMs }?.takeIf { it > 0 } ?: 1L
    val accent = MaterialTheme.colorScheme.primary
    val muted = LocalExtraColors.current.chartMuted
    SectionCard(title = "Screen time, last ${days.size} days") {
        Row(Modifier.fillMaxWidth().height(PLOT_HEIGHT + 22.dp), verticalAlignment = Alignment.Bottom) {
            days.forEachIndexed { index, d ->
                val isSelected = index == selected
                val name = dayName(d.day, today, locale)
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(role = Role.Tab) { onSelect(index) }
                        .semantics {
                            this.selected = isSelected
                            contentDescription = "$name, ${TimeText.durationMs(d.screenMs)}"
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    if (isSelected) {
                        Text(
                            compactDuration(d.screenMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    val fraction = d.screenMs.toFloat() / max
                    if (d.screenMs > 0) {
                        Box(
                            Modifier
                                .width(BAR_WIDTH)
                                .height((PLOT_HEIGHT * fraction).coerceAtLeast(2.dp))
                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                .background(if (isSelected) accent else muted),
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth()) {
            days.forEachIndexed { index, d ->
                Text(
                    LocalDate.ofEpochDay(d.day).dayOfWeek.getDisplayName(TextStyle.SHORT, locale),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (index == selected) FontWeight.Bold else FontWeight.Normal,
                    color = if (index == selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
        TextButton(onClick = { showNumbers = !showNumbers }) { Text(if (showNumbers) "Hide numbers" else "Show numbers") }
        if (showNumbers) {
            days.asReversed().forEach { d ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Text(dayName(d.day, today, locale), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Text(TimeText.durationMs(d.screenMs), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun TopApps(day: DayUsage, labels: Map<String, String>) {
    val apps = day.topApps(labels)
    SectionCard(title = "Most used") {
        if (apps.isEmpty()) {
            Text(
                "No app time counted on this day.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val max = apps.maxOfOrNull { it.ms }?.takeIf { it > 0 } ?: 1L
        apps.forEach { app ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app.pkg, app.label, 32.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row {
                        Text(app.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(TimeText.durationMs(app.ms), style = MaterialTheme.typography.bodyMedium)
                    }
                    Box(
                        Modifier
                            .fillMaxWidth((app.ms.toFloat() / max).coerceAtLeast(0.02f))
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(MaterialTheme.colorScheme.primary),
                    )
                    Text(
                        "${app.opens} ${if (app.opens == 1) "open" else "opens"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private val PLOT_HEIGHT = 120.dp
private val BAR_WIDTH = 20.dp
