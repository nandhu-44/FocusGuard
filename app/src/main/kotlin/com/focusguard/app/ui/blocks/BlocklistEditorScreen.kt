package com.focusguard.app.ui.blocks

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.focusguard.app.data.StoreJson
import com.focusguard.app.system.AppInfo
import com.focusguard.app.ui.components.AppIcon
import com.focusguard.app.ui.components.SectionCard
import com.focusguard.app.ui.components.ServiceChip
import com.focusguard.app.ui.format.TimeText
import com.focusguard.app.ui.theme.LocalExtraColors
import com.focusguard.core.catalog.ServiceCatalog
import com.focusguard.core.catalog.ServiceCategory
import com.focusguard.core.model.Activation
import com.focusguard.core.lock.Lock
import com.focusguard.app.ui.lock.untilText
import java.time.ZoneId
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.DailyLimit
import com.focusguard.core.model.TimeRange
import com.focusguard.core.model.WeeklySchedule
import com.focusguard.core.net.Hosts

val BlocklistSaver: Saver<Blocklist, String> = Saver(
    save = { StoreJson.encodeToString(Blocklist.serializer(), it) },
    restore = { StoreJson.decodeFromString(Blocklist.serializer(), it) },
)

fun Blocklist.isSavable(): Boolean {
    if (name.isBlank() || isEmpty) return false
    return when (val a = activation) {
        Activation.Always -> true
        is Activation.Scheduled -> a.schedule.days and WeeklySchedule.ALL_DAYS != 0 && a.schedule.ranges.isNotEmpty()
        is Activation.Limited -> a.limit.isValid
    }
}

private val dayNames = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

private data class Preset(val label: String, val range: TimeRange, val days: Int)

private val presets = listOf(
    Preset("Work 9–5", TimeRange(9 * 60, 17 * 60), WeeklySchedule.WEEKDAYS),
    Preset("Evenings", TimeRange(18 * 60, 22 * 60), WeeklySchedule.ALL_DAYS),
    Preset("Night", TimeRange(22 * 60, 7 * 60), WeeklySchedule.ALL_DAYS),
)

private val defaultSchedule = WeeklySchedule(WeeklySchedule.WEEKDAYS, listOf(TimeRange(9 * 60, 17 * 60)))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlocklistEditorScreen(
    initial: Blocklist,
    isNew: Boolean,
    apps: List<AppInfo>,
    appsLoaded: Boolean,
    servicePackages: Map<String, String>,
    essentials: Set<String>,
    is24h: Boolean,
    onLoadApps: () -> Unit,
    onSave: (Blocklist) -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
    webReady: Boolean = true,
    onTurnOnWebBlocking: () -> Unit = {},
    lock: Lock? = null,
    hasGuardian: Boolean = false,
    now: Long = 0L,
    onLock: () -> Unit = {},
) {
    var draft by rememberSaveable(initial.id, stateSaver = BlocklistSaver) { mutableStateOf(initial) }
    var picking by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val labels = remember(apps) { apps.associate { it.pkg to it.label } }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(if (isNew) "New block list" else "Edit block list") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    TextButton(onClick = { onSave(draft.copy(name = draft.name.trim())) }, enabled = draft.isSavable()) { Text("Save") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (lock != null) {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Locked ${lock.untilText(now, ZoneId.systemDefault(), is24h)}", style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (hasGuardian) {
                                    "You can add to this list. Removing things or making it block less needs your guardian's code."
                                } else {
                                    "You can add to this list. Removing things or making it block less waits until the lock ends."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            OutlinedTextField(
                value = draft.name,
                onValueChange = { draft = draft.copy(name = it.take(40)) },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = draft.note,
                onValueChange = { draft = draft.copy(note = it.take(Blocklist.MAX_NOTE)) },
                label = { Text("Reminder note (optional)") },
                supportingText = { Text("Shown on the block screen, like \"Finish the essay first\". ${draft.note.length}/${Blocklist.MAX_NOTE}") },
                modifier = Modifier.fillMaxWidth(),
            )
            WhenSection(draft.activation, is24h, websitesOnly = draft.apps.isEmpty() && draft.services.isEmpty() && draft.domains.isNotEmpty()) {
                draft = draft.copy(activation = it)
            }
            ServicesSection(draft.services, servicePackages) { id ->
                draft = draft.copy(services = if (id in draft.services) draft.services - id else draft.services + id)
            }
            SectionCard(title = "Other apps", subtitle = "Any app you have installed.") {
                draft.apps.sortedBy { (labels[it] ?: it).lowercase() }.forEach { pkg ->
                    val label = labels[pkg] ?: pkg
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(pkg, label, 32.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        IconButton(onClick = { draft = draft.copy(apps = draft.apps - pkg) }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Remove $label")
                        }
                    }
                }
                OutlinedButton(onClick = { onLoadApps(); picking = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Choose apps")
                }
            }
            WebsitesSection(
                domains = draft.domains,
                showOffNotice = !webReady && draft.hasWebsiteRules,
                onTurnOnWebBlocking = onTurnOnWebBlocking,
            ) { draft = draft.copy(domains = it) }
            if (!isNew && lock == null) {
                Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onLock) { Text("Lock this list") }
                    TextButton(onClick = { confirmDelete = true }) { Text("Delete list", color = MaterialTheme.colorScheme.error) }
                }
            }
            Text(
                "Settings, Phone, Messages and Camera are never blocked, even if you pick them.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (picking) {
        AppPickerDialog(
            apps = apps,
            loaded = appsLoaded,
            excluded = essentials,
            selected = draft.apps,
            onDone = { draft = draft.copy(apps = it); picking = false },
            onDismiss = { picking = false },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete \"${draft.name}\"?") },
            text = { Text("These apps and sites will open normally again.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun ServicesSection(selected: Set<String>, servicePackages: Map<String, String>, onToggle: (String) -> Unit) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    SectionCard(title = "Services", subtitle = "Each one covers every version of the app and its websites.") {
        if (showAll) {
            ServiceCatalog.byCategory().forEach { (category, services) ->
                Text(category.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (category == ServiceCategory.GAMES) {
                    Text(
                        "Games are blocked as apps. Roblox has its website blocked too.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ServiceChips(services.map { it.id }, selected, servicePackages, onToggle)
            }
        } else {
            ServiceChips(ServiceCatalog.services.filter { it.popular || it.id in selected }.map { it.id }, selected, servicePackages, onToggle)
        }
        TextButton(onClick = { showAll = !showAll }) {
            Text(if (showAll) "Show fewer" else "Show all ${ServiceCatalog.services.size} services")
        }
    }
}

@Composable
private fun ServiceChips(ids: List<String>, selected: Set<String>, servicePackages: Map<String, String>, onToggle: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ids.mapNotNull(ServiceCatalog::byId).forEach { service ->
            ServiceChip(service.name, servicePackages[service.id], service.id in selected) { onToggle(service.id) }
        }
    }
}

@Composable
fun WebsitesSection(
    domains: Set<String>,
    showOffNotice: Boolean,
    onTurnOnWebBlocking: () -> Unit,
    onChange: (Set<String>) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf("") }
    var invalid by rememberSaveable { mutableStateOf(false) }
    val add = {
        val host = Hosts.normalize(text)
        if (host == null) {
            invalid = true
        } else {
            onChange(domains + host)
            text = ""
            invalid = false
        }
    }
    SectionCard(title = "Websites", subtitle = "Blocks the site and everything under it, in every browser and app.") {
        domains.sorted().forEach { domain ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Language, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Text(domain, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                IconButton(onClick = { onChange(domains - domain) }) { Icon(Icons.Outlined.Close, contentDescription = "Remove $domain") }
            }
        }
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(MAX_SITE_LENGTH); invalid = false },
            label = { Text("Add a site") },
            placeholder = { Text("example.com") },
            singleLine = true,
            isError = invalid,
            supportingText = if (invalid) ({ Text("Enter a site like example.com") }) else null,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { add() }),
            trailingIcon = {
                IconButton(onClick = add, enabled = text.isNotBlank()) { Icon(Icons.Outlined.Add, contentDescription = "Add site") }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        if (showOffNotice) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Website blocking is off, so these sites still open.",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onTurnOnWebBlocking) { Text("Turn on") }
            }
        }
    }
}

@Composable
private fun DayToggles(days: Int, onToggle: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        (1..7).forEach { dow ->
            val selected = days and (1 shl (dow - 1)) != 0
            Surface(
                shape = CircleShape,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .size(40.dp)
                    .semantics { contentDescription = dayNames[dow - 1] }
                    .toggleable(value = selected, role = Role.Checkbox) { onToggle(dow) },
            ) {
                Box(contentAlignment = Alignment.Center) { Text(TimeText.dayLetter(dow - 1), style = MaterialTheme.typography.labelLarge) }
            }
        }
    }
}

@Composable
private fun WhenSection(activation: Activation, is24h: Boolean, websitesOnly: Boolean, onChange: (Activation) -> Unit) {
    SectionCard(title = "When") {
        val options = listOf("Always", "Schedule", "Limit")
        val current = when (activation) {
            Activation.Always -> 0
            is Activation.Scheduled -> 1
            is Activation.Limited -> 2
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, label ->
                SegmentedButton(
                    selected = current == index,
                    onClick = {
                        if (current != index) {
                            onChange(
                                when (index) {
                                    0 -> Activation.Always
                                    1 -> Activation.Scheduled(defaultSchedule)
                                    else -> Activation.Limited(defaultLimit)
                                },
                            )
                        }
                    },
                    shape = SegmentedButtonDefaults.itemShape(index, options.size),
                ) { Text(label, maxLines = 1) }
            }
        }
        when (activation) {
            Activation.Always -> Text(
                "Blocked all day, every day, until you pause or delete the list.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            is Activation.Scheduled -> {
                Text("Blocked during these times.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ScheduleEditor(activation.schedule, is24h, showPresets = true) { onChange(Activation.Scheduled(it)) }
            }
            is Activation.Limited -> LimitEditor(activation.limit, is24h, websitesOnly) { onChange(Activation.Limited(it)) }
        }
    }
}

private val defaultLimit = DailyLimit(minutes = 30)
private val minuteChoices = listOf(null, 15, 30, 45, 60, 120)
private val openChoices = listOf(null, 3, 5, 10, 20)
private val defaultHours = WeeklySchedule(WeeklySchedule.ALL_DAYS, listOf(TimeRange(18 * 60, 21 * 60)))

@Composable
private fun LimitEditor(limit: DailyLimit, is24h: Boolean, websitesOnly: Boolean, onChange: (DailyLimit) -> Unit) {
    Text(
        "Time and opens are shared by everything in this list. Make another list for a separate limit.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text("Time a day", style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        minuteChoices.forEach { minutes ->
            FilterChip(
                selected = limit.budgetMs?.let { (it / 60_000L).toInt() } == minutes,
                onClick = { onChange(limit.copy(minutes = minutes)) },
                label = { Text(minutes?.let(TimeText::duration) ?: "No limit") },
            )
        }
    }
    Text("Opens a day", style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        openChoices.forEach { opens ->
            FilterChip(
                selected = limit.opensPerDay == opens,
                onClick = { onChange(limit.copy(opens = opens)) },
                label = { Text(opens?.toString() ?: "No limit") },
            )
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Only at set times", style = MaterialTheme.typography.labelLarge)
            Text(
                "Outside these hours the list stays blocked.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = limit.hours != null, onCheckedChange = { on -> onChange(limit.copy(hours = if (on) defaultHours else null)) })
    }
    limit.hours?.let { hours -> ScheduleEditor(hours, is24h, showPresets = false) { onChange(limit.copy(hours = it)) } }
    if (!limit.isValid) {
        Text(
            "Pick a daily time, a number of opens, or set times.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
    if (websitesOnly && limit.hours == null && (limit.budgetMs != null || limit.opensPerDay != null)) {
        Text(
            "Time spent in a browser isn't counted, so these sites never run out. Use \"Only at set times\" for websites.",
            style = MaterialTheme.typography.bodySmall,
            color = LocalExtraColors.current.warn,
        )
    }
}

@Composable
private fun ScheduleEditor(schedule: WeeklySchedule, is24h: Boolean, showPresets: Boolean, onChange: (WeeklySchedule) -> Unit) {
    var editing by remember { mutableStateOf<Pair<Int, Boolean>?>(null) }
    DayToggles(schedule.days) { dow -> onChange(schedule.copy(days = WeeklySchedule.toggleDay(schedule.days, dow))) }
    Text(TimeText.days(schedule.days), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    schedule.ranges.forEachIndexed { index, range ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { editing = index to true }) { Text(TimeText.clock(range.startMinute, is24h)) }
            Text("to")
            OutlinedButton(onClick = { editing = index to false }) { Text(TimeText.clock(range.endMinute, is24h)) }
            Spacer(Modifier.weight(1f))
            if (schedule.ranges.size > 1) {
                IconButton(onClick = { onChange(schedule.copy(ranges = schedule.ranges.filterIndexed { i, _ -> i != index })) }) {
                    Icon(Icons.Outlined.Close, contentDescription = "Remove time range")
                }
            }
        }
    }
    TextButton(onClick = { onChange(schedule.copy(ranges = schedule.ranges + TimeRange(18 * 60, 22 * 60))) }) {
        Icon(Icons.Outlined.Add, contentDescription = null)
        Spacer(Modifier.width(6.dp))
        Text("Add time range")
    }
    if (showPresets) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            presets.forEach { preset ->
                AssistChip(
                    onClick = { onChange(WeeklySchedule(preset.days, listOf(preset.range))) },
                    label = { Text(preset.label) },
                )
            }
        }
    }
    val target = editing
    val range = target?.let { schedule.ranges.getOrNull(it.first) }
    if (target != null && range != null) {
        val (index, isStart) = target
        TimePickerDialog(
            initialMinute = if (isStart) range.startMinute else range.endMinute,
            is24h = is24h,
            onDismiss = { editing = null },
            onConfirm = { minute ->
                val updated = if (isStart) range.copy(startMinute = minute) else range.copy(endMinute = minute)
                onChange(schedule.copy(ranges = schedule.ranges.mapIndexed { i, r -> if (i == index) updated else r }))
                editing = null
            },
        )
    }
}

private const val MAX_SITE_LENGTH = 253
