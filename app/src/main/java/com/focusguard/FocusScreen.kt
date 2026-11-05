package com.focusguard

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Ends a session early: partner PIN if one is set, nothing for strict sessions without a PIN, or a typed phrase. */
@Composable
internal fun EndEarlyButton(ui: UiState, modifier: Modifier = Modifier, onEnded: () -> Unit = {}) {
    val ctx = LocalContext.current
    val store = ui.store
    var askPin by remember { mutableStateOf(false) }
    var askPhrase by remember { mutableStateOf(false) }

    OutlinedButton(modifier = modifier, onClick = {
        when {
            store.hasPin -> askPin = true
            store.sessionStrict -> toast(ctx, "Strict session. Only your partner's PIN can end it early.")
            else -> askPhrase = true
        }
    }) { Text("End early") }

    fun finish() { store.endSession(); ui.tick(); onEnded() }

    if (askPin) PinDialog("Partner PIN to end session", { askPin = false }) {
        if (Pin.verify(it, store.pinHash)) { askPin = false; finish() } else toast(ctx, "Wrong PIN")
    }
    if (askPhrase) {
        var typed by remember { mutableStateOf("") }
        val phrase = "I am choosing distraction"
        AlertDialog(
            onDismissRequest = { askPhrase = false },
            title = { Text("Really quit?") },
            text = { Column { Text("Type exactly:\n$phrase"); OutlinedTextField(typed, { typed = it }, singleLine = true) } },
            confirmButton = { TextButton(enabled = typed == phrase, onClick = { askPhrase = false; finish() }) { Text("End session") } },
            dismissButton = { TextButton(onClick = { askPhrase = false }) { Text("Keep going") } })
    }
}

/** Focus tab: start a session, or see the one that is running. */
@Composable
internal fun FocusTab(ui: UiState, goalSeed: String) {
    if (ui.sessionActive()) ActiveSession(ui) else NewSession(ui, goalSeed)
}

@Composable
private fun ActiveSession(ui: UiState) {
    val ctx = LocalContext.current
    val store = ui.store
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("Deep focus", style = MaterialTheme.typography.titleMedium)
        Text(clock(store.sessionEnd - ui.now), fontSize = 64.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        if (store.sessionGoal.isNotBlank()) Text("Goal: ${store.sessionGoal}", style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
        Muted(if (store.sessionStrict) "Strict: cannot be ended early without the partner PIN." else "Only your allowed apps, Phone and Camera work right now.",
            Modifier.padding(vertical = 8.dp))
        Spacer(Modifier.height(16.dp))
        Button(onClick = { ctx.startActivity(Intent(ctx, FocusHomeActivity::class.java)) }, modifier = Modifier.fillMaxWidth()) { Text("Open Focus Home") }
        EndEarlyButton(ui, Modifier.fillMaxWidth())
    }
}

@Composable
private fun NewSession(ui: UiState, goalSeed: String) {
    val ctx = LocalContext.current
    val store = ui.store
    var minutes by remember { mutableIntStateOf(45) }
    var goal by remember(goalSeed) { mutableStateOf(goalSeed) }
    var strict by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(store.sessionAllowed) }
    var picker by remember { mutableStateOf(false) }
    val usage = remember(ui.now / 30_000) { Usage.today(ctx) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ScreenTitle("Focus")
        if (Usage.hasAccess(ctx)) SectionCard("Screen time today", minutesText(Usage.totalMinutes(usage))) {
            usage.take(3).forEach { Muted("${labelOf(ctx, it.first)}   ${minutesText((it.second / 60000).toInt())}") }
        }
        SectionCard("Start a session", "While it runs, only the apps you pick work. Phone, Camera and your home screen are always allowed.") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(15, 25, 45, 60, 90).forEach { m -> AppChip(minutes == m, { minutes = m }, "${m}m", Modifier.weight(1f)) }
            }
            OutlinedTextField(goal, { goal = it }, label = { Text("What will you work on?") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(strict, { strict = it })
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Strict mode")
                    Muted("Can't be ended early without the partner PIN.")
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Allowed apps")
                    Muted(if (allowed.isEmpty()) "None chosen" else "${allowed.size} chosen")
                }
                OutlinedButton(onClick = { picker = true }) { Text("Choose") }
            }
            Button(
                onClick = {
                    if (!isAccessibilityOn(ctx)) { toast(ctx, "Turn on the FocusGuard accessibility service first (More > Protection)."); return@Button }
                    store.startSession(minutes, allowed, strict, goal.trim())
                    GuardService.instance?.sweep()
                    ui.tick()
                    ctx.startActivity(Intent(ctx, FocusHomeActivity::class.java))
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Start $minutes minute session") }
        }
    }
    if (picker) AppPicker("Apps allowed during focus", remember { launchableApps(ctx) }.filter { it.pkg !in ui.blocked },
        multi = true, initial = allowed, onDismiss = { picker = false }) { allowed = it; picker = false }
}
