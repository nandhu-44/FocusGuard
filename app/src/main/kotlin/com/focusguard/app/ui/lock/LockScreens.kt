package com.focusguard.app.ui.lock

import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.widthIn
import com.focusguard.app.ui.focus.LocalFixedNow
import com.focusguard.app.ui.focus.LocalClock
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockClock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.focusguard.app.lock.GuardianAction
import com.focusguard.app.ui.GuardianRequest
import com.focusguard.app.ui.GuardianUi
import com.focusguard.app.ui.LockDraft
import com.focusguard.app.ui.blocks.TimePickerDialog
import com.focusguard.app.ui.blocks.targetsSummary
import com.focusguard.app.ui.components.CardShape
import com.focusguard.app.ui.components.Mascot
import com.focusguard.app.ui.components.MascotPose
import com.focusguard.app.ui.components.PromiseRow
import com.focusguard.app.ui.components.SectionCard
import com.focusguard.app.ui.focus.rememberNow
import com.focusguard.app.ui.format.TimeText
import com.focusguard.app.ui.nav.LocalIs24Hour
import com.focusguard.app.ui.theme.LocalExtraColors
import com.focusguard.core.lock.Lock
import com.focusguard.core.lock.LockBreak
import com.focusguard.core.model.Blocklist
import com.focusguard.core.time.DayMath
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

fun lockExtrasText(strict: Boolean, guard: Boolean, usageEngine: Boolean = false): String {
    val extras = listOfNotNull(
        "Strict mode stays on".takeIf { strict },
        when {
            !guard -> null
            usageEngine -> "the uninstall shield stays on"
            else -> "FocusGuard Protection covers FocusGuard's own settings once you switch it on"
        },
    )
    return if (extras.isEmpty()) "" else "\n\nUntil it ends: " + extras.joinToString(", and ") + "."
}

fun cooldownText(hours: Int): String = when {
    hours < 24 -> "$hours hours"
    hours == 24 -> "1 day"
    else -> "${hours / 24} days"
}

fun Lock.untilText(now: Long, zone: ZoneId, is24h: Boolean): String =
    endsAt?.let { "until ${TimeText.until(it, now, zone, is24h)}" } ?: "until your guardian ends it"

fun Lock.scopeText(lists: List<Blocklist>): String {
    val names = lists.filter { it.id in listIds }.map { it.name }
    return when {
        sessionId != null -> "Focus session"
        names.isEmpty() -> "No lists"
        else -> names.joinToString(", ")
    }
}

fun guardianAskText(action: String): String =
    "Hi! Could you open your authenticator app and send me the FocusGuard code? I'd like to $action."

enum class EndChoice(val label: String) { HOUR("1 hour"), MORNING("Until 8 tomorrow"), DAY("1 day"), WEEK("1 week"), DATE("Pick a date"), GUARDIAN("Until my guardian ends it") }

fun EndChoice.label(is24h: Boolean): String = if (this == EndChoice.MORNING) "Until ${TimeText.clock(MORNING_MINUTE, is24h)} tomorrow" else label

private const val MORNING_MINUTE = 8 * 60

fun EndChoice.endsAt(now: Long, zone: ZoneId, picked: Long?): Long? = when (this) {
    EndChoice.HOUR -> now + Lock.HOUR_MS
    EndChoice.MORNING -> DayMath.at(DayMath.epochDay(now, zone) + 1, MORNING_MINUTE, zone)
    EndChoice.DAY -> now + 24 * Lock.HOUR_MS
    EndChoice.WEEK -> now + 7 * 24 * Lock.HOUR_MS
    EndChoice.DATE -> picked
    EndChoice.GUARDIAN -> null
}

@Composable
fun LockSummaryCard(locks: List<Lock>, lists: List<Blocklist>, now: Long, onOpen: () -> Unit) {
    val lock = locks.maxByOrNull { it.endsAt ?: Long.MAX_VALUE } ?: return
    val is24h = LocalIs24Hour.current
    Card(
        modifier = Modifier.fillMaxWidth().clip(CardShape).clickable(role = Role.Button, onClickLabel = "Manage locks", onClick = onOpen),
        shape = CardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface),
    ) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Locked ${lock.untilText(now, ZoneId.systemDefault(), is24h)}", style = MaterialTheme.typography.titleMedium)
                val more = if (locks.size > 1) " · ${locks.size - 1} more" else ""
                Text(lock.scopeText(lists) + more, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onOpen) { Text("Lock options") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocksScreen(
    locks: List<Lock>,
    breaks: List<LockBreak>,
    lists: List<Blocklist>,
    hasGuardian: Boolean,
    onBack: () -> Unit,
    onNewLock: () -> Unit,
    onAddGuardian: () -> Unit,
    onAskGuardian: (String) -> Unit,
    onGuardian: (GuardianRequest) -> Unit,
    onRequestEmergency: (String) -> Unit,
    onCancelEmergency: (String) -> Unit,
    onUseEmergency: (String) -> Unit,
    usageEngine: Boolean = false,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Locks") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (locks.isEmpty()) {
                SectionCard(title = "No lock is running", subtitle = "A lock keeps lists from being paused, deleted or loosened until it ends.") {
                    Button(onClick = onNewLock, modifier = Modifier.fillMaxWidth()) { Text("Lock lists") }
                }
            }
            locks.forEach { lock ->
                LockCard(lock, breaks.filter { it.lockId == lock.id }, lists, hasGuardian, onAskGuardian, onGuardian, onRequestEmergency, onCancelEmergency, onUseEmergency, usageEngine)
            }
            if (locks.isNotEmpty()) OutlinedButton(onClick = onNewLock, modifier = Modifier.fillMaxWidth()) { Text("Lock more lists") }
            SectionCard(title = "You stay in control") {
                PromiseRow(Icons.Outlined.LockClock, "Every lock has an emergency exit. Ask for it, wait out the time you chose, then end the lock yourself.")
                PromiseRow(Icons.Outlined.Lock, "Phone, messages, camera and Settings keep working during a lock.")
                if (!hasGuardian) {
                    TextButton(onClick = onAddGuardian) { Text("Add a guardian who can unlock with a code") }
                }
            }
        }
    }
}

@Composable
private fun LockCard(
    lock: Lock,
    breaks: List<LockBreak>,
    lists: List<Blocklist>,
    hasGuardian: Boolean,
    onAskGuardian: (String) -> Unit,
    onGuardian: (GuardianRequest) -> Unit,
    onRequestEmergency: (String) -> Unit,
    onCancelEmergency: (String) -> Unit,
    onUseEmergency: (String) -> Unit,
    usageEngine: Boolean = false,
) {
    val now = rememberNow()
    val zone = ZoneId.systemDefault()
    val is24h = LocalIs24Hour.current
    var choosing by remember { mutableStateOf(false) }
    var confirmEmergency by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = CardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest, contentColor = MaterialTheme.colorScheme.onSurface),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Mascot(MascotPose.SHIELD, 64.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Locked ${lock.untilText(now, zone, is24h)}", style = MaterialTheme.typography.titleMedium)
                    Text(lock.scopeText(lists), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            breaks.filter { it.isActiveAt(now) }.maxByOrNull { it.endsAt }?.let {
                Text("On a break until ${TimeText.until(it.endsAt, now, zone, is24h)}", style = MaterialTheme.typography.bodyMedium, color = LocalExtraColors.current.warn)
            }
            if (lock.strictDns) Text("Strict mode stays on until this lock ends", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (lock.guard) Text(if (usageEngine) "The uninstall shield stays on during this lock" else "FocusGuard is protected during this lock", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (hasGuardian) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { onAskGuardian(guardianAskText("end my lock or take a short break")) }, modifier = Modifier.weight(1f)) { Text("Ask guardian") }
                    Button(onClick = { choosing = true }, modifier = Modifier.weight(1f)) { Text("Guardian code") }
                }
            } else {
                Text(
                    "No guardian, so only the emergency exit ends this lock early.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val readyAt = lock.emergencyReadyAt
            when {
                readyAt == null -> TextButton(onClick = { confirmEmergency = true }) { Text("Emergency exit (wait ${cooldownText(lock.cooldownHours)})") }
                now < readyAt -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Emergency exit ready ${TimeText.until(readyAt, now, zone, is24h)}",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = { onCancelEmergency(lock.id) }) { Text("Cancel") }
                }
                else -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { onUseEmergency(lock.id) }, modifier = Modifier.weight(1f)) { Text("End lock now") }
                    OutlinedButton(onClick = { onCancelEmergency(lock.id) }, modifier = Modifier.weight(1f)) { Text("Keep the lock") }
                }
            }
        }
    }
    if (choosing) {
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text("What should the code do?") },
            text = {
                Column {
                    val options = if (lock.sessionId != null) {
                        listOf("End focus session" to GuardianAction.StopSession)
                    } else {
                        listOf(
                            "End the lock" to GuardianAction.EndLock(lock.id),
                            "15-minute break" to GuardianAction.Break(lock.id, emptySet(), 15),
                            "30-minute break" to GuardianAction.Break(lock.id, emptySet(), 30),
                        )
                    }
                    options.forEach { (label, action) ->
                        TextButton(onClick = {
                            choosing = false
                            onGuardian(GuardianRequest(label, "Enter the code your guardian's app shows, or their in-person PIN.", action))
                        }, modifier = Modifier.fillMaxWidth()) { Text(label) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { choosing = false }) { Text("Cancel") } },
        )
    }
    if (confirmEmergency) {
        AlertDialog(
            onDismissRequest = { confirmEmergency = false },
            title = { Text("Start the emergency exit?") },
            text = { Text("After a wait of ${cooldownText(lock.cooldownHours)} you can end this lock yourself. You can cancel any time. It's noted in Lock activity.") },
            confirmButton = { TextButton(onClick = { confirmEmergency = false; onRequestEmergency(lock.id) }) { Text("Start the wait") } },
            dismissButton = { TextButton(onClick = { confirmEmergency = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun ProtectRow(checked: Boolean, usageEngine: Boolean = false, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).toggleable(value = checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Protect FocusGuard during this lock", style = MaterialTheme.typography.titleSmall)
            Text(
                if (usageEngine) {
                    "Keeps FocusGuard's uninstall shield on until it ends, and notes any try to turn it off. Payment-app friendly blocking can't cover FocusGuard's own settings pages."
                } else {
                    "Pauses FocusGuard's own uninstall, App info and Accessibility pages until it ends. After the lock starts, switch on FocusGuard Protection in Accessibility. Some payment apps, like Google Pay, may refuse payments while it's on."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
fun GuardianDialog(ui: GuardianUi, onCode: (String) -> Unit, onDismiss: () -> Unit, onLocks: () -> Unit = {}) {
    val request = ui.request ?: return
    if (ui.noGuardian) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(request.title) },
            text = { Text(request.body) },
            confirmButton = { TextButton(onClick = { onDismiss(); onLocks() }) { Text("Lock options") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Keep it locked") } },
        )
        return
    }
    var code by rememberSaveable(request.title) { mutableStateOf("") }
    var recovery by rememberSaveable(request.title) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!ui.busy) onDismiss() },
        modifier = Modifier.padding(horizontal = 24.dp).widthIn(max = DIALOG_MAX_WIDTH),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text(request.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(request.body)
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.take(MAX_CODE) },
                    label = { Text(if (recovery) "Recovery code" else "Guardian code or PIN") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = if (recovery) KeyboardType.Ascii else KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = { recovery = !recovery; code = "" }) { Text(if (recovery) "Use a guardian code instead" else "I have the recovery code") }
                ui.message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = { onCode(code) }, enabled = code.isNotBlank() && !ui.busy) { Text("Unlock") } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !ui.busy) { Text("Cancel") } },
    )
}

private const val MAX_CODE = 24
private val DIALOG_MAX_WIDTH = 560.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LockSetupScreen(
    lists: List<Blocklist>,
    preselected: Set<String>,
    hasGuardian: Boolean,
    onBack: () -> Unit,
    onCreate: (LockDraft) -> Unit,
    deviceAdmin: Boolean = true,
    onEnableDeviceAdmin: () -> Unit = {},
    usageEngine: Boolean = false,
) {
    val now = rememberNow()
    val clock = LocalClock.current
    val fixedNow = LocalFixedNow.current
    val zone = ZoneId.systemDefault()
    val is24h = LocalIs24Hour.current
    val candidates = lists.filter { !it.isEmpty }
    var chosen by rememberSaveable { mutableStateOf(preselected.ifEmpty { candidates.filter { it.enabled }.mapTo(LinkedHashSet()) { it.id } }.toList()) }
    var end by rememberSaveable { mutableStateOf(EndChoice.DAY) }
    var picked by rememberSaveable { mutableLongStateOf(0L) }
    var cooldown by rememberSaveable { mutableIntStateOf(Lock.DEFAULT_COOLDOWN_HOURS) }
    var strict by rememberSaveable { mutableStateOf(true) }
    var guard by rememberSaveable { mutableStateOf(true) }
    var pickingDate by remember { mutableStateOf(false) }
    var pickingTime by remember { mutableStateOf<Long?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val endsAt = end.endsAt(now, zone, picked.takeIf { it > now })
    val ready = chosen.isNotEmpty() && (end == EndChoice.GUARDIAN || (endsAt != null && endsAt > now))
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Lock lists") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SectionCard(title = "Lists", subtitle = "While locked you can still add to them, but not pause, delete or loosen them.") {
                if (candidates.isEmpty()) Text("Make a block list first.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                candidates.forEach { list ->
                    val checked = list.id in chosen
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .toggleable(value = checked, role = Role.Checkbox) { chosen = if (it) chosen + list.id else chosen - list.id }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = checked, onCheckedChange = null)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(list.name, style = MaterialTheme.typography.bodyLarge)
                            Text(list.targetsSummary(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (!list.enabled) Text("Paused now. Locking turns it on.", style = MaterialTheme.typography.bodySmall, color = LocalExtraColors.current.warn)
                        }
                    }
                }
            }
            SectionCard(title = "Until") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EndChoice.entries.filter { it != EndChoice.GUARDIAN || hasGuardian }.forEach { choice ->
                        FilterChip(
                            selected = end == choice,
                            onClick = {
                                end = choice
                                if (choice == EndChoice.DATE) pickingDate = true
                            },
                            label = { Text(choice.label(is24h)) },
                        )
                    }
                }
                Text(
                    when {
                        end == EndChoice.GUARDIAN -> "Only your guardian's code or the emergency exit ends it."
                        endsAt != null && endsAt > now -> "Ends ${TimeText.until(endsAt, now, zone, is24h)}."
                        else -> "Pick a date and time in the future."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SectionCard(title = "Emergency exit wait", subtitle = "You can always end the lock yourself after this wait. Choose it now; it can't be shortened later.") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Lock.COOLDOWNS.forEach { hours ->
                        FilterChip(selected = cooldown == hours, onClick = { cooldown = hours }, label = { Text(cooldownText(hours)) })
                    }
                }
            }
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Strict mode during this lock", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Keeps Strict mode on until the lock ends, so apps can't get around blocked sites with their own DNS.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = strict, onCheckedChange = { strict = it })
                }
                ProtectRow(guard, usageEngine) { guard = it }
                if (guard && !deviceAdmin) {
                    Text(
                        if (usageEngine) "Turn on the uninstall shield so this lock can keep FocusGuard installed. It turns off automatically when the lock ends."
                        else "For home-screen uninstall protection too, turn on the uninstall shield. It turns off automatically when the lock ends.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = onEnableDeviceAdmin) { Text("Turn on uninstall shield") }
                }
            }
            Button(onClick = { confirm = true }, enabled = ready, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Start lock") }
            Spacer(Modifier.height(8.dp))
        }
    }
    if (pickingDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = LocalDate.ofEpochDay(DayMath.epochDay(now, zone) + 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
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
            initialMinute = 18 * 60,
            is24h = is24h,
            onDismiss = { pickingTime = null },
            onConfirm = { minute ->
                picked = DayMath.at(day, minute, zone)
                pickingTime = null
            },
        )
    }
    if (confirm) {
        val names = candidates.filter { it.id in chosen }.joinToString(", ") { "\"${it.name}\"" }
        val until = if (end == EndChoice.GUARDIAN) "until your guardian ends it" else "until ${endsAt?.let { TimeText.until(it, now, zone, is24h) }}"
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Start this lock?") },
            text = {
                Text(
                    "$names stay locked $until. You can add to them, but pausing, deleting or loosening them needs " +
                        (if (hasGuardian) "your guardian's code or " else "") + "the emergency exit (a ${cooldownText(cooldown)} wait)." +
                        lockExtrasText(strict, guard, usageEngine),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    val at = fixedNow ?: clock()
                    val fresh = end.endsAt(at, zone, picked.takeIf { it > at })
                    if (end == EndChoice.GUARDIAN || (fresh != null && fresh > at)) {
                        onCreate(LockDraft(chosen.toSet(), if (end == EndChoice.GUARDIAN) null else fresh, cooldown, strict, guard))
                    }
                }) { Text("Lock") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}
