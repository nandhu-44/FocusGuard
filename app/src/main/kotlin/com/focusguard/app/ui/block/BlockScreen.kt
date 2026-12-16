package com.focusguard.app.ui.block

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.focusguard.app.ui.components.AppIcon
import com.focusguard.app.ui.components.FocusApp
import com.focusguard.app.ui.components.FocusHomeGrid
import com.focusguard.app.ui.components.Mascot
import com.focusguard.app.ui.components.MascotPose
import com.focusguard.app.ui.components.PromiseRow
import com.focusguard.app.ui.components.SectionCard
import com.focusguard.core.policy.BlockKind

data class BlockUi(
    val pkg: String,
    val appLabel: String,
    val listName: String,
    val kind: BlockKind,
    val untilText: String?,
    val limit: Int? = null,
    val focusApps: List<FocusApp> = emptyList(),
    val lockText: String? = null,
    val hasGuardian: Boolean = false,
    val note: String = "",
    val blockedToday: Int = 0,
)

fun BlockUi.blockedTodayText(): String? = when {
    blockedToday <= 0 -> null
    blockedToday == 1 -> "Blocked once today"
    else -> "Blocked $blockedToday times today"
}

fun againPhrase(untilText: String): String = when {
    untilText.startsWith("tomorrow ") -> "tomorrow at ${untilText.removePrefix("tomorrow ")}"
    untilText.firstOrNull()?.isDigit() == true || untilText == "midnight" -> "at $untilText"
    ' ' in untilText -> untilText.replaceFirst(" ", " at ")
    else -> untilText
}

fun BlockUi.reasonText(): String {
    val again = untilText?.let { " It opens again ${againPhrase(it)}." }.orEmpty()
    return when (kind) {
        BlockKind.LIST -> "It is in your \"$listName\" list, so it stays closed."
        BlockKind.SCHEDULE ->
            if (untilText != null) "Your \"$listName\" schedule keeps it closed until $untilText." else "Your \"$listName\" schedule keeps it closed."
        BlockKind.HOURS -> "\"$listName\" apps are only allowed at the times you set.$again"
        BlockKind.TIME_LIMIT -> "You've used today's ${limit?.let { "$it minutes" } ?: "time"} for \"$listName\".$again"
        BlockKind.OPENS_LIMIT -> "You've opened \"$listName\" apps ${limit?.let { "$it times" } ?: "enough"} today, your daily limit.$again"
        BlockKind.FOCUS -> if (untilText != null) "You're in a focus session until $untilText." else "You're in a focus session."
        BlockKind.FOCUS_ONLY ->
            if (untilText != null) "Only your focus apps work until $untilText." else "Only your focus apps work right now."
    }
}

@Composable
fun BlockScreen(
    ui: BlockUi,
    onHome: () -> Unit,
    onOpenApp: () -> Unit,
    onLaunch: (String) -> Unit = {},
    onAskGuardian: () -> Unit = {},
    onOpenLocks: () -> Unit = {},
) {
    val focus = ui.kind == BlockKind.FOCUS || ui.kind == BlockKind.FOCUS_ONLY
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Mascot(if (focus) MascotPose.EXAM else MascotPose.BLOCKED, if (ui.focusApps.isEmpty()) 136.dp else 104.dp)
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AppIcon(ui.pkg, ui.appLabel, 36.dp)
                Text(
                    if (focus) "${ui.appLabel} waits" else "${ui.appLabel} is blocked",
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                ui.reasonText(),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (ui.note.isNotBlank()) {
                Spacer(Modifier.height(14.dp))
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Outlined.FormatQuote, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            ui.note,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.semantics { contentDescription = "Your note: ${ui.note}" },
                        )
                    }
                }
            }
            ui.blockedTodayText()?.let { count ->
                Spacer(Modifier.height(10.dp))
                Text(count, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ui.lockText?.let { lockText ->
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(lockText, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onBackground)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (ui.hasGuardian) TextButton(onClick = onAskGuardian) { Text("Ask guardian") }
                    TextButton(onClick = onOpenLocks) { Text("Lock options") }
                }
            }
            Spacer(Modifier.height(24.dp))
            if (ui.focusApps.isNotEmpty()) {
                SectionCard(title = "Your focus apps") {
                    FocusHomeGrid(ui.focusApps, onLaunch)
                }
            } else {
                SectionCard {
                    PromiseRow(Icons.Outlined.Shield, "You set this up to protect your focus. Take a breath and do the next small thing.")
                    when {
                        focus -> PromiseRow(Icons.Outlined.Timer, "Everything opens again when the session ends.")
                        ui.kind != BlockKind.LIST -> PromiseRow(Icons.Outlined.Schedule, "It opens again by itself, you don't need to do anything.")
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            Button(onClick = onHome, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Go home") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onOpenApp, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(if (focus) "See your session" else "Open FocusGuard")
            }
        }
    }
}
