package com.focusguard.app.ui.exam

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.focusguard.app.exam.ExamDraft
import com.focusguard.app.system.AppInfo
import com.focusguard.app.ui.blocks.AppPickerDialog
import com.focusguard.app.ui.blocks.ServicesSection
import com.focusguard.app.ui.blocks.TimePickerDialog
import com.focusguard.app.ui.blocks.WebsitesSection
import com.focusguard.app.ui.blocks.targetsSummary
import com.focusguard.app.ui.components.AppIcon
import com.focusguard.app.ui.components.Mascot
import com.focusguard.app.ui.components.MascotPose
import com.focusguard.app.ui.components.SectionCard
import com.focusguard.app.ui.focus.LocalClock
import com.focusguard.app.ui.focus.LocalFixedNow
import com.focusguard.app.ui.focus.rememberNow
import com.focusguard.app.ui.format.TimeText
import com.focusguard.app.ui.lock.ProtectRow
import com.focusguard.app.ui.lock.cooldownText
import com.focusguard.app.ui.lock.lockExtrasText
import com.focusguard.app.ui.lock.untilText
import com.focusguard.app.ui.nav.LocalIs24Hour
import com.focusguard.app.ui.theme.LocalExtraColors
import com.focusguard.core.catalog.ServiceCatalog
import com.focusguard.core.catalog.ServiceCategory
import com.focusguard.core.exam.Exam
import com.focusguard.core.exam.UninstallItem
import com.focusguard.core.exam.UninstallStatus
import com.focusguard.core.exam.VaultApp
import com.focusguard.core.lock.Lock
import com.focusguard.core.model.Blocklist
import com.focusguard.core.time.DayMath
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

enum class ExamEnd(val label: String, val days: Long?) {
    WEEK("1 week", 7),
    TWO_WEEKS("2 weeks", 14),
    MONTH("4 weeks", 28),
    DATE("Pick a date", null),
    GUARDIAN("Until my guardian ends it", null),
}

private const val END_MINUTE = 18 * 60
const val EXAM_COOLDOWN_HOURS = 48

fun ExamEnd.endsAt(now: Long, zone: ZoneId, picked: Long?): Long? = when (this) {
    ExamEnd.WEEK, ExamEnd.TWO_WEEKS, ExamEnd.MONTH -> DayMath.at(DayMath.epochDay(now, zone) + (days ?: 0), END_MINUTE, zone)
    ExamEnd.DATE -> picked
    ExamEnd.GUARDIAN -> null
}

fun examDefaults(lists: List<Blocklist>, installedServices: Set<String>): Set<String> {
    val known = lists.filter { it.enabled }.flatMapTo(LinkedHashSet()) { it.services }.filterTo(LinkedHashSet()) { it in installedServices }
    if (known.isNotEmpty()) return known
    return ServiceCatalog.services.filter { it.popular && it.category != ServiceCategory.MESSAGING && it.id in installedServices }.mapTo(LinkedHashSet()) { it.id }
}

fun uninstallCandidates(services: Set<String>, apps: Set<String>, serviceApps: Map<String, List<AppInfo>>, allApps: List<AppInfo>): List<AppInfo> {
    val fromServices = services.flatMap { serviceApps[it].orEmpty() }
    val fromApps = apps.mapNotNull { pkg -> allApps.firstOrNull { it.pkg == pkg } }
    return (fromServices + fromApps).distinctBy { it.pkg }.sortedBy { it.label.lowercase() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamSetupScreen(
    lists: List<Blocklist>,
    serviceApps: Map<String, List<AppInfo>>,
    servicePackages: Map<String, String>,
    apps: List<AppInfo>,
    appsLoaded: Boolean,
    essentials: Set<String>,
    hasGuardian: Boolean,
    vault: List<VaultApp>,
    onLoadApps: () -> Unit,
    onBack: () -> Unit,
    onStart: (ExamDraft) -> Unit,
    onAddGuardian: () -> Unit,
    onOpenAppInfo: (String) -> Unit,
    onReinstall: (String) -> Unit,
    onForget: (String) -> Unit,
    onClearVault: () -> Unit,
    serviceAppsLoaded: Boolean = true,
    reusableListId: String? = null,
    usageEngine: Boolean = false,
) {
    val now = rememberNow()
    val clock = LocalClock.current
    val fixedNow = LocalFixedNow.current
    val zone = ZoneId.systemDefault()
    val is24h = LocalIs24Hour.current
    val others = lists.filter { !it.isEmpty && it.id != reusableListId }
    var end by rememberSaveable { mutableStateOf(ExamEnd.WEEK) }
    var picked by rememberSaveable { mutableLongStateOf(0L) }
    var services by rememberSaveable { mutableStateOf(if (serviceAppsLoaded) examDefaults(lists, serviceApps.keys).toList() else emptyList()) }
    var servicesTouched by rememberSaveable { mutableStateOf(false) }
    var seeded by rememberSaveable { mutableStateOf(serviceAppsLoaded) }
    LaunchedEffect(serviceAppsLoaded) {
        if (serviceAppsLoaded && !seeded) {
            if (!servicesTouched) services = examDefaults(lists, serviceApps.keys).toList()
            seeded = true
        }
    }
    LaunchedEffect(Unit) { onLoadApps() }
    var chosenApps by rememberSaveable { mutableStateOf(listOf<String>()) }
    var domains by rememberSaveable { mutableStateOf(listOf<String>()) }
    var otherLists by rememberSaveable { mutableStateOf(others.filter { it.enabled }.map { it.id }) }
    var uninstall by rememberSaveable { mutableStateOf(listOf<String>()) }
    var cooldown by rememberSaveable { mutableIntStateOf(EXAM_COOLDOWN_HOURS) }
    var strict by rememberSaveable { mutableStateOf(true) }
    var guard by rememberSaveable { mutableStateOf(true) }
    var picking by remember { mutableStateOf(false) }
    var pickingDate by remember { mutableStateOf(false) }
    var pickingTime by remember { mutableStateOf<Long?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val endsAt = end.endsAt(now, zone, picked.takeIf { it > now })
    val lockedOthers = others.filter { it.id in otherLists }
    val candidates = uninstallCandidates(
        services.toSet() + lockedOthers.flatMap { it.services },
        chosenApps.toSet() + lockedOthers.flatMap { it.apps },
        serviceApps,
        apps,
    )
    val removable = candidates.filter { !it.preinstalled }.map { it.pkg }.toSet()
    val toRemove = uninstall.filter { it in removable }
    val ownTargets = services.isNotEmpty() || chosenApps.isNotEmpty() || domains.isNotEmpty()
    val hasTargets = ownTargets || lockedOthers.isNotEmpty()
    val ready = hasTargets && (end == ExamEnd.GUARDIAN || (endsAt != null && endsAt > now))
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Exam mode") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (vault.isNotEmpty()) VaultCard(vault, examRunning = false, onReinstall = onReinstall, onForget = onForget, onClear = onClearVault)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Mascot(MascotPose.EXAM, 72.dp)
                Spacer(Modifier.width(14.dp))
                Text(
                    "Lock your distractions until your last exam. You can uninstall them now and get them back from the Exam Vault afterwards.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SectionCard(title = "1 · When does your exam end?") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExamEnd.entries.filter { it != ExamEnd.GUARDIAN || hasGuardian }.forEach { choice ->
                        FilterChip(
                            selected = end == choice,
                            onClick = {
                                end = choice
                                if (choice == ExamEnd.DATE) pickingDate = true
                            },
                            label = { Text(choice.label) },
                        )
                    }
                }
                Text(
                    when {
                        end == ExamEnd.GUARDIAN -> "Only your guardian's code or the emergency exit ends it."
                        endsAt != null && endsAt > now -> "Ends ${TimeText.until(endsAt, now, zone, is24h)}."
                        else -> "Pick a date and time in the future."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text("2 · What stays locked", style = MaterialTheme.typography.titleMedium)
            ServicesSection(services.toSet(), servicePackages) { id ->
                servicesTouched = true
                services = if (id in services) services - id else services + id
            }
            SectionCard(title = "Other apps") {
                chosenApps.forEach { pkg ->
                    val name = apps.firstOrNull { it.pkg == pkg }?.label ?: pkg
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(pkg, name, 32.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        IconButton(onClick = { chosenApps = chosenApps - pkg }) { Icon(Icons.Outlined.Close, contentDescription = "Remove $name") }
                    }
                }
                OutlinedButton(onClick = { onLoadApps(); picking = true }, modifier = Modifier.fillMaxWidth()) { Text("Choose apps") }
            }
            WebsitesSection(domains.toSet(), showOffNotice = false, onTurnOnWebBlocking = {}) { domains = it.sorted() }
            if (others.isNotEmpty()) {
                SectionCard(title = "Also lock these lists") {
                    others.forEach { list ->
                        CheckRow(list.name, list.targetsSummary(), list.id in otherLists, note = if (list.enabled) null else "Paused now. Locking turns it on.") {
                            otherLists = if (list.id in otherLists) otherLists - list.id else otherLists + list.id
                        }
                    }
                }
            }
            SectionCard(
                title = "3 · Uninstall for the exam (optional)",
                subtitle = "Android asks you to confirm each one. You can skip any. Removed apps wait in your Exam Vault, with Play Store links for after the exam.",
            ) {
                if (candidates.isEmpty()) Text("Pick services or apps above to see what can be removed.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                candidates.forEach { app ->
                    if (app.preinstalled) {
                        PreinstalledRow(app.pkg, app.label, onOpenAppInfo)
                    } else {
                        CheckRow(app.label, null, app.pkg in uninstall, app.pkg) {
                            uninstall = if (app.pkg in uninstall) uninstall - app.pkg else uninstall + app.pkg
                        }
                    }
                }
            }
            SectionCard(title = "4 · Ending early", subtitle = "The emergency exit always works after this wait. It can't be shortened once the exam lock starts.") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Lock.COOLDOWNS.forEach { hours -> FilterChip(selected = cooldown == hours, onClick = { cooldown = hours }, label = { Text(cooldownText(hours)) }) }
                }
                if (hasGuardian) {
                    Text("Your guardian's code can also end it or give a short break.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    TextButton(onClick = onAddGuardian) { Text("Add a guardian who can end it with a code") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Strict mode during this lock", style = MaterialTheme.typography.titleSmall)
                        Text("Keeps Strict mode on until the exam lock ends.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = strict, onCheckedChange = { strict = it })
                }
                ProtectRow(guard, usageEngine) { guard = it }
            }
            Button(onClick = { confirm = true }, enabled = ready, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Start exam lock") }
            Spacer(Modifier.height(8.dp))
        }
    }
    if (picking) {
        AppPickerDialog(
            apps = apps,
            loaded = appsLoaded,
            excluded = essentials,
            selected = chosenApps.toSet(),
            onDone = { chosenApps = it.toList(); picking = false },
            onDismiss = { picking = false },
        )
    }
    if (pickingDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = LocalDate.ofEpochDay(DayMath.epochDay(now, zone) + 7).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickingDate = false
                    state.selectedDateMillis?.let { pickingTime = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay() }
                }) { Text("Next") }
            },
            dismissButton = { TextButton(onClick = { pickingDate = false }) { Text("Cancel") } },
        ) { DatePicker(state = state) }
    }
    pickingTime?.let { day ->
        TimePickerDialog(
            initialMinute = END_MINUTE,
            is24h = is24h,
            onDismiss = { pickingTime = null },
            onConfirm = { minute ->
                picked = DayMath.at(day, minute, zone)
                pickingTime = null
            },
        )
    }
    if (confirm) {
        val until = if (end == ExamEnd.GUARDIAN) "until your guardian ends it" else "until ${endsAt?.let { TimeText.until(it, now, zone, is24h) }}"
        val removal = when (toRemove.size) {
            0 -> ""
            1 -> " Then Android asks you to confirm uninstalling 1 app."
            else -> " Then Android asks you to confirm uninstalling ${toRemove.size} apps, one at a time."
        }
        val parts = buildList {
            if (ownTargets) add("Your exam list")
            addAll(lockedOthers.map { "\"${it.name}\"" })
        }
        val subject = if (parts.size == 1) parts.single() else parts.dropLast(1).joinToString(", ") + " and " + parts.last()
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Start your exam lock?") },
            text = {
                Text(
                    "$subject ${if (parts.size == 1) "stays" else "stay"} locked $until. Ending it early needs " +
                        (if (hasGuardian) "your guardian's code or " else "") +
                        "the emergency exit (a ${cooldownText(cooldown)} wait).$removal" + lockExtrasText(strict, guard, usageEngine),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    val at = fixedNow ?: clock()
                    val fresh = end.endsAt(at, zone, picked.takeIf { it > at })
                    if (end == ExamEnd.GUARDIAN || (fresh != null && fresh > at)) {
                        onStart(
                            ExamDraft(
                                endsAt = if (end == ExamEnd.GUARDIAN) null else fresh,
                                services = services.toSet(),
                                apps = chosenApps.toSet(),
                                domains = domains.toSet(),
                                otherLists = lockedOthers.map { it.id }.toSet(),
                                uninstall = toRemove.toSet(),
                                keep = candidates.filter { it.preinstalled }.map { it.pkg }.toSet(),
                                cooldownHours = cooldown,
                                strictDns = strict,
                                guard = guard,
                            ),
                        )
                    }
                }) { Text("Start") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamStatusScreen(
    exam: Exam,
    lock: Lock?,
    lists: List<Blocklist>,
    vault: List<VaultApp>,
    labels: Map<String, String>,
    onBack: () -> Unit,
    onLocks: () -> Unit,
    onContinue: () -> Unit,
    onStop: () -> Unit,
    onOpenAppInfo: (String) -> Unit,
) {
    val now = rememberNow()
    val is24h = LocalIs24Hour.current
    val zone = ZoneId.systemDefault()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Exam mode") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Mascot(MascotPose.EXAM, 72.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(lock?.let { "Exam lock ${it.untilText(now, zone, is24h)}" } ?: "Exam lock", style = MaterialTheme.typography.titleMedium)
                        val names = lock?.listIds.orEmpty().mapNotNull { id -> lists.firstOrNull { it.id == id }?.name }
                        if (names.isNotEmpty()) Text(names.joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                OutlinedButton(onClick = onLocks, modifier = Modifier.fillMaxWidth()) { Text("Lock options") }
            }
            if (exam.queue.isNotEmpty()) QueueCard(exam, onContinue, onStop, onOpenAppInfo)
            if (exam.keep.isNotEmpty()) {
                SectionCard(title = "Preinstalled apps stay blocked", subtitle = "They came with your phone, so they can't be uninstalled. Disable them in App info to hide them too.") {
                    exam.keep.forEach { pkg -> PreinstalledRow(pkg, exam.keepLabels[pkg] ?: labels[pkg] ?: pkg, onOpenAppInfo) }
                }
            }
            if (vault.isNotEmpty()) VaultCard(vault, examRunning = true, onReinstall = {}, onForget = {}, onClear = {})
        }
    }
}

@Composable
private fun QueueCard(exam: Exam, onContinue: () -> Unit, onStop: () -> Unit, onOpenAppInfo: (String) -> Unit) {
    val removed = exam.queue.count { it.status == UninstallStatus.REMOVED }
    val skipped = exam.queue.count { it.status == UninstallStatus.SKIPPED }
    val waiting = exam.queue.any { it.status == UninstallStatus.WAITING }
    val pending = exam.queue.any { it.status == UninstallStatus.PENDING }
    SectionCard(
        title = "Uninstalling for your exam",
        subtitle = when {
            exam.queueDone -> "Done: $removed removed" + (if (skipped > 0) ", $skipped skipped" else "") + "."
            waiting -> "Android is asking you to confirm. Each app you remove goes to your Exam Vault."
            else -> "Paused. Continue when you're ready."
        },
    ) {
        exam.queue.forEach { item -> QueueRow(item, onOpenAppInfo) }
        if (!exam.queueDone) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (pending && !waiting) Button(onClick = onContinue, modifier = Modifier.weight(1f)) { Text("Continue") }
                OutlinedButton(onClick = onStop, modifier = Modifier.weight(1f)) { Text("Stop uninstalling") }
            }
        }
    }
}

@Composable
private fun QueueRow(item: UninstallItem, onOpenAppInfo: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppIcon(item.pkg, item.label, 32.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.label, style = MaterialTheme.typography.bodyLarge)
            Text(
                when (item.status) {
                    UninstallStatus.PENDING -> "Next"
                    UninstallStatus.WAITING -> "Waiting for you to confirm"
                    UninstallStatus.REMOVED -> "Removed · in your Exam Vault"
                    UninstallStatus.SKIPPED -> "Skipped · stays blocked"
                    UninstallStatus.FAILED -> "Couldn't remove · stays blocked"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (item.status == UninstallStatus.FAILED) LocalExtraColors.current.warn else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (item.status == UninstallStatus.FAILED) TextButton(onClick = { onOpenAppInfo(item.pkg) }) { Text("App info") }
    }
}

@Composable
fun VaultCard(vault: List<VaultApp>, examRunning: Boolean, onReinstall: (String) -> Unit, onForget: (String) -> Unit, onClear: () -> Unit) {
    SectionCard(
        title = "Exam Vault",
        subtitle = if (examRunning) "Apps you removed for the exam. Reinstall links open when it ends." else "Your exam is over. Reinstall what you need from the Play Store.",
    ) {
        vault.sortedBy { it.label.lowercase() }.forEach { app ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(null, app.label, 32.dp)
                Spacer(Modifier.width(12.dp))
                Text(app.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                if (!examRunning) {
                    TextButton(onClick = { onReinstall(app.pkg) }) { Text("Reinstall") }
                    IconButton(onClick = { onForget(app.pkg) }) { Icon(Icons.Outlined.Close, contentDescription = "Remove ${app.label} from the vault") }
                }
            }
        }
        if (!examRunning) TextButton(onClick = onClear) { Text("Clear the vault") }
    }
}

@Composable
private fun PreinstalledRow(pkg: String, label: String, onOpenAppInfo: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppIcon(pkg, label, 32.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text("Preinstalled · stays blocked", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = { onOpenAppInfo(pkg) }) { Text("App info") }
    }
}

@Composable
private fun ColumnScope.CheckRow(title: String, subtitle: String?, checked: Boolean, pkg: String? = null, note: String? = null, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Checkbox, onClick = onToggle).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Spacer(Modifier.width(10.dp))
        if (pkg != null) {
            AppIcon(pkg, title, 32.dp)
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = LocalExtraColors.current.warn) }
        }
    }
}
