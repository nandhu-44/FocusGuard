package com.focusguard.app.ui.block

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
import androidx.compose.material.icons.outlined.Search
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
import com.focusguard.app.ui.components.Mascot
import com.focusguard.app.ui.components.MascotPose
import com.focusguard.app.ui.components.PromiseRow
import com.focusguard.app.ui.components.SectionCard
import com.focusguard.core.guard.GuardSurface

data class GuardUi(val surface: GuardSurface, val lockText: String, val hasGuardian: Boolean)

fun GuardSurface.guardText(): String = when (this) {
    GuardSurface.UNINSTALL -> "Uninstalling FocusGuard is paused until your lock ends."
    GuardSurface.APP_INFO -> "FocusGuard's App info is paused until your lock ends, so it can't be stopped or cleared."
    GuardSurface.ACCESSIBILITY -> "Turning off FocusGuard's blocker is paused until your lock ends."
    GuardSurface.DEVICE_ADMIN -> "Turning off FocusGuard's uninstall shield is paused until your lock ends."
}

@Composable
fun GuardScreen(ui: GuardUi, onHome: () -> Unit, onAskGuardian: () -> Unit, onOpenLocks: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Mascot(MascotPose.SHIELD, 136.dp)
            Spacer(Modifier.height(14.dp))
            Text(
                "FocusGuard is protected",
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(8.dp))
            Text(ui.surface.guardText(), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(ui.lockText, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onBackground)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ui.hasGuardian) TextButton(onClick = onAskGuardian) { Text("Ask guardian") }
                TextButton(onClick = onOpenLocks) { Text("Lock options") }
            }
            Spacer(Modifier.height(24.dp))
            SectionCard {
                PromiseRow(Icons.Outlined.Search, "Everything else in Settings keeps working: search, other apps, permissions and uninstalling other apps.")
                PromiseRow(Icons.Outlined.Timer, "Protection ends with the lock. The emergency exit in Lock options always works.")
            }
            Spacer(Modifier.height(24.dp))
            Button(onClick = onHome, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Go home") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onOpenLocks, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("See your locks") }
        }
    }
}
