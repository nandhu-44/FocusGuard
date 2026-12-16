package com.focusguard.app.ui.blocks

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import com.focusguard.core.policy.LimitProgress
import com.focusguard.core.model.Templates
import com.focusguard.core.model.ListTemplate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.HourglassBottom
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.focusguard.core.catalog.ServiceCatalog
import com.focusguard.core.model.Activation
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.DailyLimit
import com.focusguard.core.model.DayUsage
import com.focusguard.core.lock.Lock
import com.focusguard.app.ui.theme.LocalExtraColors
import com.focusguard.app.ui.lock.untilText
import java.time.ZoneId
import com.focusguard.app.ui.components.CardShape
import com.focusguard.app.ui.components.IconBadge
import com.focusguard.app.ui.components.ScreenHeader
import com.focusguard.app.ui.components.SectionCard
import com.focusguard.app.ui.format.TimeText
import com.focusguard.app.ui.today.plural
import com.focusguard.app.ui.components.NavRow
import com.focusguard.app.ui.lock.LockSummaryCard
import com.focusguard.app.ui.web.label
import com.focusguard.app.vpn.WebState
import com.focusguard.app.vpn.WebStatus

fun Blocklist.targetsSummary(): String {
    val names = services.mapNotNull { ServiceCatalog.byId(it)?.name }.sorted()
    val parts = buildList {
        if (names.isNotEmpty()) add(if (names.size <= 3) names.joinToString(", ") else "${names.take(3).joinToString(", ")} +${names.size - 3}")
        if (apps.isNotEmpty()) add(plural(apps.size, "other app"))
        if (domains.isNotEmpty()) add(plural(domains.size, "website"))
    }
    return parts.joinToString(" · ").ifEmpty { "Empty" }
}

fun Activation.summary(is24h: Boolean): String = when (this) {
    Activation.Always -> "Always on"
    is Activation.Scheduled -> TimeText.schedule(schedule, is24h)
    is Activation.Limited -> limit.summary(is24h)
}

fun Blocklist.budgetLeft(today: DayUsage?): String? {
    val limit = (activation as? Activation.Limited)?.limit ?: return null
    val packages = packages
    val parts = buildList {
        limit.budgetMs?.let { budget ->
            val left = budget - (today?.usedMs(packages) ?: 0L)
            add(if (left > 0) "${TimeText.durationMs(left + 59_999)} left today" else "Time used up today")
        }
        limit.opensPerDay?.let { opens ->
            val left = opens - (today?.opensOf(packages) ?: 0)
            add(if (left > 0) "${plural(left, "open")} left" else "No opens left today")
        }
    }
    return parts.joinToString(" · ").ifEmpty { null }
}

fun DailyLimit.summary(is24h: Boolean): String = buildList {
    budgetMs?.let { add("${TimeText.duration((it / 60_000L).toInt())} a day") }
    opensPerDay?.let { add(plural(it, "open")) }
    hours?.let { add("allowed ${TimeText.schedule(it, is24h)}") }
}.joinToString(" · ").replaceFirstChar { it.uppercase() }.ifEmpty { "Daily limit" }

@Composable
fun BlocksScreen(
    lists: List<Blocklist>,
    is24h: Boolean,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onToggle: (String, Boolean) -> Unit,
    today: DayUsage? = null,
    locks: Map<String, Lock?> = emptyMap(),
    breaks: Map<String, Long> = emptyMap(),
    now: Long = 0L,
    onLock: () -> Unit = {},
    activeLocks: List<Lock> = emptyList(),
    onLocks: () -> Unit = {},
    web: WebStatus = WebStatus(),
    onWebsites: () -> Unit = {},
    onNewFromTemplate: (ListTemplate) -> Unit = {},
) {
    var choosing by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenHeader("Blocks", subtitle = "Apps and services you keep out of reach")
        if (activeLocks.isNotEmpty()) LockSummaryCard(activeLocks, lists, now, onLocks)
        if (lists.isEmpty()) {
            SectionCard(
                title = "Nothing blocked yet",
                subtitle = "Make a list of the apps that pull you in. Choose a service such as Instagram and every version of its app is covered.",
            ) {
                Button(onClick = onNew, modifier = Modifier.fillMaxWidth()) { Text("Add distractions") }
                OutlinedButton(onClick = { choosing = true }, modifier = Modifier.fillMaxWidth()) { Text("Start from a template") }
            }
        } else {
            lists.forEach { list ->
                BlocklistCard(list, is24h, today, locks[list.id], breaks[list.id], now, onOpen = { onOpen(list.id) }, onToggle = { onToggle(list.id, it) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { choosing = true }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("New list")
                }
                OutlinedButton(onClick = onLock, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.Lock, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Lock lists")
                }
            }
            SectionCard {
                NavRow(
                    "Website blocking",
                    when (web.state) {
                        WebState.NO_RULES -> "Add a site or a service to a list to block websites too"
                        WebState.OFF -> "Off, so sites in your lists still open"
                        else -> "Custom DNS, strict mode and recently blocked sites"
                    },
                    Icons.Outlined.Language,
                    trailing = web.label(),
                    onClick = onWebsites,
                )
            }
        }
        Text(
            "Settings, Phone, Messages and Camera can never be blocked.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (choosing) {
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text("New list") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    NavRow("Blank list", "Pick the apps, services and sites yourself", Icons.Outlined.Add, onClick = {
                        choosing = false
                        onNew()
                    })
                    ListTemplate.entries.forEach { template ->
                        NavRow(template.title, Templates.activation(template).summary(is24h), template.icon(), onClick = {
                            choosing = false
                            onNewFromTemplate(template)
                        })
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosing = false }) { Text("Cancel") } },
        )
    }
}

private fun ListTemplate.icon(): ImageVector = when (this) {
    ListTemplate.NIGHT_WIND_DOWN -> Icons.Outlined.Bedtime
    ListTemplate.STUDY_HOURS -> Icons.Outlined.School
    ListTemplate.SOCIAL_LIMIT -> Icons.Outlined.HourglassBottom
}

@Composable
private fun LimitBars(progress: LimitProgress) {
    val color = when {
        progress.usedUp -> MaterialTheme.colorScheme.error
        progress.nearlyUsedUp -> LocalExtraColors.current.warn
        else -> MaterialTheme.colorScheme.primary
    }
    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val budget = progress.budgetMs
        val time = progress.timeFraction
        if (budget != null && time != null) {
            val text = "${TimeText.durationMs(progress.usedMs)} of ${TimeText.durationMs(budget)}"
            Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LinearProgressIndicator(
                progress = { time },
                modifier = Modifier.fillMaxWidth().height(6.dp).semantics { contentDescription = "$text used today" },
                color = color,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
        val limit = progress.opensLimit
        val opens = progress.opensFraction
        if (limit != null && opens != null) {
            val text = "${progress.opens} of $limit opens"
            Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LinearProgressIndicator(
                progress = { opens },
                modifier = Modifier.fillMaxWidth().height(6.dp).semantics { contentDescription = "$text today" },
                color = color,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
        if (progress.usedUp) Text("Used up, back at midnight", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun BlocklistCard(list: Blocklist, is24h: Boolean, today: DayUsage?, lock: Lock?, breakEnd: Long?, now: Long, onOpen: () -> Unit, onToggle: (Boolean) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Edit ${list.name}", onClick = onOpen),
        shape = CardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(
                when (list.activation) {
                    is Activation.Scheduled -> Icons.Outlined.Schedule
                    is Activation.Limited -> Icons.Outlined.HourglassBottom
                    Activation.Always -> Icons.Outlined.Shield
                },
                MaterialTheme.colorScheme.primary,
                MaterialTheme.colorScheme.primaryContainer,
                44,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(list.name, style = MaterialTheme.typography.titleMedium)
                Text(list.targetsSummary(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    if (list.enabled) list.activation.summary(is24h) else "Paused",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (list.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (list.enabled) {
                    list.budgetLeft(today)?.let {
                        Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    (list.activation as? Activation.Limited)?.limit?.let { limit ->
                        val progress = LimitProgress.of(limit, list.packages, today)
                        if (progress.hasBars) LimitBars(progress)
                    }
                }
                if (lock != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "Locked ${lock.untilText(now, ZoneId.systemDefault(), is24h)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (breakEnd != null && breakEnd > now) {
                        Text(
                            "On a break until ${TimeText.until(breakEnd, now, ZoneId.systemDefault(), is24h)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = LocalExtraColors.current.warn,
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Switch(checked = list.enabled, onCheckedChange = onToggle, enabled = lock == null || !list.enabled)
        }
    }
}
