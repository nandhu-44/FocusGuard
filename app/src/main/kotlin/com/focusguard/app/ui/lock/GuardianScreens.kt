package com.focusguard.app.ui.lock

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.PhonelinkLock
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.focusguard.app.lock.Pairing
import com.focusguard.app.ui.PairingUi
import com.focusguard.app.ui.components.Mascot
import com.focusguard.app.ui.components.MascotPose
import com.focusguard.app.ui.components.PromiseRow
import com.focusguard.app.ui.components.SectionCard
import com.focusguard.app.ui.format.TimeText
import com.focusguard.app.ui.nav.LocalIs24Hour
import com.focusguard.core.lock.IntegrityEvent
import com.focusguard.core.lock.IntegrityKind
import com.focusguard.core.partner.Secrets
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.time.ZoneId

fun qrBitmap(text: String, size: Int = QR_PIXELS): ImageBitmap {
    val matrix = QRCodeWriter().encode(
        text, BarcodeFormat.QR_CODE, size, size,
        mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
    )
    val pixels = IntArray(size * size) { i -> if (matrix.get(i % size, i / size)) BLACK else WHITE }
    return android.graphics.Bitmap.createBitmap(pixels, size, size, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
}

private const val QR_PIXELS = 512
private const val BLACK = 0xFF000000.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()

private enum class PairStep { INTRO, SCAN, CONFIRM }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PairingScreen(
    ui: PairingUi,
    onNewPairing: () -> Pairing?,
    onConfirm: (Pairing, String, String?) -> Unit,
    onDone: () -> Unit,
    onBack: () -> Unit,
) {
    val activity = LocalActivity.current
    DisposableEffect(activity) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    var step by rememberSaveable { mutableStateOf(PairStep.INTRO) }
    var pairing by remember { mutableStateOf<Pairing?>(null) }
    var code by rememberSaveable { mutableStateOf("") }
    var pin by rememberSaveable { mutableStateOf("") }
    var saved by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = ui.recovery != null) {}
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Add a guardian") },
                navigationIcon = {
                    if (ui.recovery == null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val recovery = ui.recovery
            val current = pairing
            when {
                recovery != null -> RecoveryStep(recovery, saved, { saved = it }, onDone)
                step == PairStep.INTRO || current == null -> {
                    Mascot(MascotPose.SHIELD, 96.dp, Modifier.align(Alignment.CenterHorizontally))
                    SectionCard(title = "A guardian can unlock with a code", subtitle = "A friend or parent keeps the code. You ask them when you need a lock to end early or a short break.") {
                        PromiseRow(Icons.Outlined.QrCode2, "They scan a code with any authenticator app: Google Authenticator, Microsoft Authenticator, Aegis and others.")
                        PromiseRow(Icons.Outlined.Key, "Their app shows a new 6-digit code every 30 seconds. Each code works once.")
                        PromiseRow(Icons.Outlined.PhonelinkLock, "No account and no server. Nothing leaves your phone.")
                    }
                    Button(onClick = { pairing = onNewPairing(); step = PairStep.SCAN }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Start") }
                }
                step == PairStep.SCAN -> {
                    SectionCard(title = "Ask your guardian to scan this", subtitle = "In their authenticator app, they add an account and scan the code.") {
                        val bitmap = remember(current.uri) { qrBitmap(current.uri) }
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Image(
                                bitmap,
                                contentDescription = "QR code for your guardian's authenticator app",
                                filterQuality = FilterQuality.None,
                                modifier = Modifier.size(240.dp).clip(RoundedCornerShape(12.dp)).background(Color.White).padding(8.dp),
                            )
                        }
                        Text("Or they can type this key:", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        SelectionContainer {
                            Text(current.key, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace)
                        }
                    }
                    Button(onClick = { step = PairStep.CONFIRM }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("They've added it") }
                }
                else -> {
                    SectionCard(title = "Check it works", subtitle = "Type the 6-digit code their app shows now.") {
                        OutlinedTextField(
                            value = code,
                            onValueChange = { code = it.filter(Char::isDigit).take(Secrets.PIN_LENGTH) },
                            label = { Text("Code from their app") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = pin,
                            onValueChange = { pin = it.filter(Char::isDigit).take(Secrets.PIN_LENGTH) },
                            label = { Text("In-person PIN (optional)") },
                            supportingText = { Text("6 digits your guardian can type on this phone instead of reading a code.") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                        if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    Button(
                        onClick = { onConfirm(current, code, pin.takeIf { it.isNotEmpty() }) },
                        enabled = code.length == Secrets.PIN_LENGTH && (pin.isEmpty() || Secrets.isValidPin(pin)) && !ui.busy,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) { Text("Confirm") }
                }
            }
        }
    }
}

@Composable
private fun RecoveryStep(recovery: String, saved: Boolean, onSaved: (Boolean) -> Unit, onDone: () -> Unit) {
    SectionCard(title = "Save your recovery code", subtitle = "It ends every lock and removes the guardian. It's shown only this once.") {
        SelectionContainer {
            Text(
                recovery,
                style = MaterialTheme.typography.headlineSmall,
                fontFamily = FontFamily.Monospace,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Recovery code ${recovery.toList().joinToString(" ")}" },
            )
        }
        Text(
            "Write it down and keep it away from this phone, or give it to your guardian.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).toggleable(value = saved, role = Role.Checkbox, onValueChange = onSaved),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = saved, onCheckedChange = null)
            Spacer(Modifier.width(10.dp))
            Text("I saved it somewhere safe")
        }
    }
    Button(onClick = onDone, enabled = saved, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Done") }
}

fun IntegrityEvent.describe(): String = when (kind) {
    IntegrityKind.LOCK_STARTED -> "A lock started"
    IntegrityKind.LOCK_ENDED -> "A lock ended on time"
    IntegrityKind.EMERGENCY_REQUESTED -> "Emergency exit requested"
    IntegrityKind.EMERGENCY_CANCELLED -> "Emergency exit cancelled"
    IntegrityKind.EMERGENCY_USED -> "A lock was ended with the emergency exit"
    IntegrityKind.GUARDIAN_UNLOCKED -> if (detail == "edit") "Guardian code allowed a change to a locked list" else "Guardian code ended a lock"
    IntegrityKind.GUARDIAN_BREAK -> "Guardian code gave a $detail-minute break"
    IntegrityKind.RECOVERY_USED -> "Recovery code used: guardian removed and locks ended"
    IntegrityKind.WRONG_CODES -> "5 wrong codes in a row"
    IntegrityKind.CLOCK_CHANGED -> "The phone's clock was changed during a lock"
    IntegrityKind.WEBSITE_BLOCKING_STOPPED -> "Website blocking was stopped during a lock"
    IntegrityKind.BLOCKER_STOPPED -> "The app blocker was turned off during a lock"
    IntegrityKind.PRIVATE_DNS_CHANGED -> "Private DNS was turned on during a lock"
    IntegrityKind.GUARDIAN_ADDED -> "Guardian added"
    IntegrityKind.GUARDIAN_REMOVED -> "Guardian removed"
    IntegrityKind.EXAM_STARTED -> "An exam lock started"
    IntegrityKind.APP_REINSTALLED -> if (detail.isBlank()) "A locked app was installed again" else "$detail was installed again during a lock"
    IntegrityKind.GUARD_BLOCKED -> when (detail) {
        "UNINSTALL" -> "FocusGuard's uninstall screen was paused during a lock"
        "ACCESSIBILITY" -> "FocusGuard's accessibility page was paused during a lock"
        "DEVICE_ADMIN" -> "FocusGuard's uninstall shield screen was paused during a lock"
        else -> "FocusGuard's App info was paused during a lock"
    }
    IntegrityKind.ADMIN_DISABLED -> "The uninstall shield was turned off during a lock"
    IntegrityKind.WATCHER_STOPPED -> "App blocking stopped running during a lock"
    IntegrityKind.USAGE_ACCESS_OFF -> "Usage access was turned off during a lock"
    IntegrityKind.ENGINE_CHANGED -> if (detail.isEmpty()) "The way FocusGuard closes apps changed" else "FocusGuard now closes apps using $detail"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuardianActivityScreen(events: List<IntegrityEvent>, now: Long, onBack: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val is24h = LocalIs24Hour.current
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Lock activity") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SectionCard(title = "What happened", subtitle = "Kept on this phone so you and your guardian can look back. The last 100 events.") {
                if (events.isEmpty()) Text("Nothing yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                events.asReversed().forEach { event ->
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Outlined.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(event.describe(), style = MaterialTheme.typography.bodyMedium)
                            Text(TimeText.stamp(event.at, now, zone, is24h), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
