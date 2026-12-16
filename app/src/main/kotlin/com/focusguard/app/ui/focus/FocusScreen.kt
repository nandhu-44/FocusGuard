package com.focusguard.app.ui.focus

import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material.icons.outlined.Delete
import java.util.UUID
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import com.focusguard.core.model.FocusPreset
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockClock
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.focusguard.app.data.StoreJson
import com.focusguard.app.system.AppInfo
import com.focusguard.app.ui.blocks.AppPickerDialog
import com.focusguard.app.ui.blocks.targetsSummary
import com.focusguard.app.ui.components.AppIcon
import com.focusguard.app.ui.components.CardShape
import com.focusguard.app.ui.components.FocusApp
import com.focusguard.app.ui.components.FocusHomeGrid
import com.focusguard.app.ui.components.Mascot
import com.focusguard.app.ui.components.MascotPose
import com.focusguard.app.ui.components.NavRow
import com.focusguard.app.ui.components.PromiseRow
import com.focusguard.app.ui.components.ScreenHeader
import com.focusguard.app.ui.components.SectionCard
import com.focusguard.app.ui.format.TimeText
import com.focusguard.app.ui.lock.guardianAskText
import com.focusguard.app.ui.nav.LocalIs24Hour
import com.focusguard.app.ui.theme.LocalExtraColors
import com.focusguard.app.ui.theme.TimerStyle
import com.focusguard.core.model.Config
import com.focusguard.core.model.FocusPrefs
import com.focusguard.core.model.FocusSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.ZoneId

val LocalFixedNow = staticCompositionLocalOf<Long?> { null }

val LocalClock = staticCompositionLocalOf<() -> Long> { System::currentTimeMillis }

private val PrefsSaver: Saver<FocusPrefs, String> = Saver(
    save = { StoreJson.encodeToString(FocusPrefs.serializer(), it) },
    restore = { StoreJson.decodeFromString(FocusPrefs.serializer(), it) },
)

private val presets = listOf(15, 25, 45, 60, 90)
private const val STEP_MINUTES = 5
private const val HOLD_MS = 2_000
private const val HOUR_MS = 3_600_000L
private val RING_SIZE = 220.dp

@Composable
fun FocusScreen(
    config: Config,
    session: FocusSession?,
    apps: List<AppInfo>,
    appsLoaded: Boolean,
    essentials: Set<String>,
    focusApps: List<FocusApp>,
    labels: Map<String, String>,
    onLoadApps: () -> Unit,
    onStart: (FocusPrefs, String) -> Unit,
    onStop: () -> Unit,
    onExtend: (Int) -> Unit,
    onLaunch: (String) -> Unit,
    sessionLocked: Boolean = false,
    hasGuardian: Boolean = false,
    onAskGuardian: (String) -> Unit = {},
    onLocks: () -> Unit = {},
    onExam: () -> Unit = {},
    examRunning: Boolean = false,
    onSavePreset: (FocusPreset) -> Unit = {},
    onRenamePreset: (String, String) -> Unit = { _, _ -> },
    onDeletePreset: (String) -> Unit = {},
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenHeader("Focus", subtitle = "Sessions and exam locks")
        if (session != null) {
            ActiveSession(session, focusApps, onStop, onExtend, onLaunch, sessionLocked, hasGuardian, onAskGuardian, onLocks)
        } else {
            SessionSetup(config, apps, appsLoaded, essentials, labels, onLoadApps, onStart, hasGuardian, onSavePreset, onRenamePreset, onDeletePreset)
        }
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Mascot(MascotPose.EXAM, 72.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Exam mode", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "A lock that runs until your last exam. Only your guardian's code or an emergency wait can end it early.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            PromiseRow(Icons.Outlined.LockClock, "Lock your distractions until a date.")
            PromiseRow(Icons.Outlined.DeleteSweep, "Uninstall apps now if you like, with one confirm each.")
            PromiseRow(Icons.Outlined.Inventory2, "Get them back from the Exam Vault afterwards.")
            Button(onClick = onExam, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(if (examRunning) "See your exam lock" else "Set up exam mode") }
        }
    }
}

fun Config.listsBlocking(): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    blocklists.filter { it.enabled }.forEach { list -> list.packages.forEach { pkg -> out.putIfAbsent(pkg, list.name) } }
    return out
}

@Composable
fun rememberNow(): Long {
    val fixed = LocalFixedNow.current
    val clock = LocalClock.current
    var now by remember { mutableLongStateOf(fixed ?: clock()) }
    if (fixed != null) return fixed
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, clock) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = clock()
                delay(1_000 - now % 1_000)
            }
        }
    }
    return now
}

@Composable
private fun ActiveSession(
    session: FocusSession,
    focusApps: List<FocusApp>,
    onStop: () -> Unit,
    onExtend: (Int) -> Unit,
    onLaunch: (String) -> Unit,
    locked: Boolean,
    hasGuardian: Boolean,
    onAskGuardian: (String) -> Unit,
    onLocks: () -> Unit,
) {
    val now = rememberNow()
    val is24h = LocalIs24Hour.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = CardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Mascot(MascotPose.EXAM, 72.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(session.goal.ifBlank { "Focus session" }, style = MaterialTheme.typography.titleLarge)
                    Text(
                        if (session.allowOnly) "Only your focus apps work" else "Your chosen lists are blocked",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            val remaining = session.remainingMs(now)
            val fraction = if (session.lengthMs > 0) (remaining.toFloat() / session.lengthMs).coerceIn(0f, 1f) else 0f
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(Modifier.size(RING_SIZE), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxSize(),
                        strokeWidth = 10.dp,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                    Text(
                        TimeText.countdown(remaining),
                        style = if (remaining >= HOUR_MS) TimerStyle.copy(fontSize = 40.sp) else TimerStyle,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.semantics { contentDescription = "${TimeText.durationMs(remaining)} left" },
                    )
                }
            }
            Text(
                "Ends ${TimeText.until(session.endsAt, now, ZoneId.systemDefault(), is24h)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            if (session.allowOnly && focusApps.isNotEmpty()) {
                Text("Your focus apps", style = MaterialTheme.typography.titleSmall)
                FocusHomeGrid(focusApps, onLaunch)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { onExtend(10) }, modifier = Modifier.height(52.dp)) {
                    Icon(Icons.Outlined.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("10 min")
                }
                if (locked) {
                    Button(onClick = if (hasGuardian) onStop else onLocks, modifier = Modifier.weight(1f).height(52.dp)) {
                        Icon(Icons.Outlined.Lock, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (hasGuardian) "Guardian code" else "Locked")
                    }
                } else {
                    HoldToStopButton(onStop, Modifier.weight(1f))
                }
            }
            if (locked && hasGuardian) {
                TextButton(onClick = { onAskGuardian(guardianAskText("end my focus session early")) }) { Text("Ask your guardian for a code") }
            }
        }
    }
    SectionCard {
        PromiseRow(Icons.Outlined.PhoneAndroid, "Phone, messages, camera and Settings keep working.")
        PromiseRow(
            Icons.Outlined.Lock,
            if (locked) "This session is locked. It ends on time, or early with your guardian's code." else "Next time, lock the session so it can't be stopped early.",
        )
    }
}

@Composable
private fun SavePresetDialog(suggestion: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(suggestion) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.padding(horizontal = 24.dp).widthIn(max = 560.dp),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text("Save as preset") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(FocusPreset.MAX_NAME) },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onSave(name) }, enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun EditPresetsDialog(presets: List<FocusPreset>, onRename: (String, String) -> Unit, onDelete: (String) -> Unit, onDone: () -> Unit) {
    val names = remember { mutableStateMapOf<String, String>().apply { presets.forEach { put(it.id, it.name) } } }
    AlertDialog(
        onDismissRequest = onDone,
        modifier = Modifier.padding(horizontal = 24.dp).widthIn(max = 560.dp),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text("Your presets") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.forEach { preset ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = names[preset.id].orEmpty(),
                            onValueChange = { names[preset.id] = it.take(FocusPreset.MAX_NAME) },
                            label = { Text(TimeText.duration(preset.minutes)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = {
                            names.remove(preset.id)
                            onDelete(preset.id)
                        }) { Icon(Icons.Outlined.Delete, contentDescription = "Delete ${preset.name}") }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                presets.forEach { preset -> names[preset.id]?.let { if (it.isNotBlank() && it != preset.name) onRename(preset.id, it) } }
                onDone()
            }) { Text("Done") }
        },
    )
}

@Composable
fun HoldToStopButton(onStop: () -> Unit, modifier: Modifier = Modifier) {
    val progress = remember { Animatable(0f) }
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    val track = MaterialTheme.colorScheme.errorContainer
    val fill = MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
    Surface(
        shape = RoundedCornerShape(50),
        color = track,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = modifier
            .height(52.dp)
            .clip(RoundedCornerShape(50))
            .semantics {
                role = Role.Button
                contentDescription = "Stop session"
                onClick(label = "Stop session") {
                    confirm = true
                    true
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    val hold = scope.launch {
                        progress.animateTo(1f, tween(HOLD_MS, easing = LinearEasing))
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        onStop()
                    }
                    tryAwaitRelease()
                    if (progress.value < 1f) {
                        hold.cancel()
                        scope.launch { progress.animateTo(0f, tween(200)) }
                    }
                })
            },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                Modifier.fillMaxHeight().fillMaxWidth(progress.value).align(Alignment.CenterStart).background(fill),
            )
            Text("Hold to stop", style = MaterialTheme.typography.labelLarge)
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Stop your focus session?") },
            text = { Text("Your apps open again right away.") },
            confirmButton = { TextButton(onClick = { confirm = false; onStop() }) { Text("Stop") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Keep focusing") } },
        )
    }
}

@Composable
private fun SessionSetup(
    config: Config,
    apps: List<AppInfo>,
    appsLoaded: Boolean,
    essentials: Set<String>,
    labels: Map<String, String>,
    onLoadApps: () -> Unit,
    onStart: (FocusPrefs, String) -> Unit,
    hasGuardian: Boolean,
    onSavePreset: (FocusPreset) -> Unit,
    onRenamePreset: (String, String) -> Unit,
    onDeletePreset: (String) -> Unit,
) {
    var prefs by rememberSaveable(stateSaver = PrefsSaver) { mutableStateOf(config.focus) }
    var saving by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val saved = config.focus.presets
    var goal by rememberSaveable { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    val names = remember(apps, labels) { labels + apps.associate { it.pkg to it.label } }
    val blockedBy = remember(config) { config.listsBlocking() }
    SectionCard(title = "Start a focus session", subtitle = "Block your distractions, or allow only the apps you need, for a set time.") {
        if (saved.isNotEmpty()) {
            Text("Your presets", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                saved.forEach { preset ->
                    FilterChip(
                        selected = preset.matches(prefs),
                        onClick = {
                            prefs = prefs.apply(preset)
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        },
                        label = { Text(preset.name) },
                    )
                }
            }
        }
        Text("How long", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            presets.forEach { minutes ->
                FilterChip(
                    selected = prefs.minutes == minutes,
                    onClick = { prefs = prefs.copy(minutes = minutes) },
                    label = { Text(TimeText.duration(minutes)) },
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = { prefs = prefs.copy(minutes = (prefs.minutes - STEP_MINUTES).coerceAtLeast(FocusSession.MIN_MINUTES)) },
                enabled = prefs.minutes > FocusSession.MIN_MINUTES,
            ) { Icon(Icons.Outlined.Remove, contentDescription = "5 minutes less") }
            Text(
                TimeText.duration(prefs.minutes),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = { prefs = prefs.copy(minutes = (prefs.minutes + STEP_MINUTES).coerceAtMost(FocusSession.MAX_MINUTES)) },
                enabled = prefs.minutes < FocusSession.MAX_MINUTES,
            ) { Icon(Icons.Outlined.Add, contentDescription = "5 minutes more") }
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = !prefs.allowOnly,
                onClick = { prefs = prefs.copy(allowOnly = false) },
                shape = SegmentedButtonDefaults.itemShape(0, 2),
            ) { Text("Block my lists") }
            SegmentedButton(
                selected = prefs.allowOnly,
                onClick = { prefs = prefs.copy(allowOnly = true) },
                shape = SegmentedButtonDefaults.itemShape(1, 2),
            ) { Text("Allow only…") }
        }
        if (prefs.allowOnly) {
            Text(
                "Every other app waits until the session ends. Your lists' websites stay blocked too.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                prefs.allowedApps.sortedBy { (names[it] ?: it).lowercase() }.forEach { pkg ->
                    val label = names[pkg] ?: pkg
                    InputChip(
                        selected = false,
                        onClick = { prefs = prefs.copy(allowedApps = prefs.allowedApps - pkg) },
                        label = { Text(label) },
                        avatar = { AppIcon(pkg, label, 24.dp) },
                        trailingIcon = { Icon(Icons.Outlined.Close, contentDescription = "Remove $label") },
                    )
                }
            }
            prefs.allowedApps.filter { it in blockedBy }.sortedBy { (names[it] ?: it).lowercase() }.forEach { pkg ->
                Text(
                    "${names[pkg] ?: pkg} stays blocked by \"${blockedBy.getValue(pkg)}\" during the session.",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalExtraColors.current.warn,
                )
            }
            OutlinedButton(onClick = { onLoadApps(); picking = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (prefs.allowedApps.isEmpty()) "Choose focus apps" else "Change focus apps")
            }
        } else {
            val lists = config.blocklists.filter { !it.isEmpty }
            if (lists.isEmpty()) {
                Text(
                    "You have no block lists yet. Make one in Blocks, or choose \"Allow only\".",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val chosen = prefs.sessionLists(config)
            lists.forEach { list ->
                val checked = list.id in chosen
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .toggleable(value = checked, role = Role.Checkbox) { on ->
                            prefs = prefs.copy(listIds = if (on) chosen + list.id else chosen - list.id)
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = checked, onCheckedChange = null)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(list.name, style = MaterialTheme.typography.bodyLarge)
                        Text(list.targetsSummary(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!list.enabled) {
                            Text("Paused now. Ticking it blocks it for this session only.", style = MaterialTheme.typography.bodySmall, color = LocalExtraColors.current.warn)
                        }
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Switch) {
                prefs = prefs.copy(locked = !prefs.locked)
                haptics.performHapticFeedback(if (prefs.locked) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Lock this session", style = MaterialTheme.typography.titleSmall)
                Text(
                    (if (hasGuardian) "Runs to the end unless your guardian's code ends it early." else "Runs to the end. With no guardian, nothing can stop it early.") +
                        " Strict mode stays on until then.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = prefs.locked, onCheckedChange = null)
        }
        OutlinedTextField(
            value = goal,
            onValueChange = { goal = it.take(FocusSession.MAX_GOAL) },
            label = { Text("What will you work on? (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = {
                if (prefs.locked) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                onStart(prefs, goal)
            },
            enabled = prefs.canStart(config),
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("Start ${TimeText.duration(prefs.minutes)} session") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { saving = true }, enabled = saved.size < FocusPrefs.MAX_PRESETS) { Text("Save as preset") }
            if (saved.isNotEmpty()) TextButton(onClick = { editing = true }) { Text("Edit presets") }
        }
        Text(
            when {
                !prefs.locked -> "You can stop early by holding the stop button for 2 seconds."
                hasGuardian -> "A locked session runs to the end unless your guardian's code ends it."
                else -> "A locked session runs to the end. Nobody can stop it early."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Normal,
        )
    }
    if (saving) {
        SavePresetDialog(
            suggestion = TimeText.duration(prefs.minutes) + if (prefs.allowOnly) " allow only" else " focus",
            onSave = { name ->
                saving = false
                onSavePreset(FocusPreset.from(UUID.randomUUID().toString(), name, prefs))
            },
            onDismiss = { saving = false },
        )
    }
    if (editing) {
        EditPresetsDialog(saved, onRename = onRenamePreset, onDelete = onDeletePreset, onDone = { editing = false })
    }
    if (picking) {
        AppPickerDialog(
            apps = apps,
            loaded = appsLoaded,
            excluded = essentials,
            selected = prefs.allowedApps,
            onDone = { prefs = prefs.copy(allowedApps = it); picking = false },
            onDismiss = { picking = false },
            notes = blockedBy.mapValues { "Blocked by \"${it.value}\"" },
        )
    }
}
