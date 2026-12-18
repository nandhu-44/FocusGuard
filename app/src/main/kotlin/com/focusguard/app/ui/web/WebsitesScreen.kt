package com.focusguard.app.ui.web

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.GppBad
import androidx.compose.material.icons.outlined.GppGood
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PhonelinkLock
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.focusguard.app.ui.components.CardShape
import com.focusguard.app.ui.components.IconBadge
import com.focusguard.app.ui.components.PromiseRow
import com.focusguard.app.ui.components.SectionCard
import com.focusguard.app.ui.components.SwitchRow
import com.focusguard.app.ui.format.TimeText
import com.focusguard.app.ui.theme.LocalExtraColors
import com.focusguard.app.vpn.WebState
import com.focusguard.app.vpn.WebStatus
import com.focusguard.core.net.BlockedLookup
import com.focusguard.core.model.CustomDns
import com.focusguard.core.model.CustomDnsInput
import com.focusguard.core.model.DotHostInput
import java.time.Instant
import java.time.ZoneId

enum class WebAction { TURN_ON, ALLOW, RETRY, PRIVATE_DNS }

data class WebCopy(val title: String, val body: String, val action: WebAction?, val actionLabel: String?)

fun WebStatus.label(): String = when (state) {
    WebState.NO_RULES -> "No sites"
    WebState.OFF -> "Off"
    WebState.FAILED -> "Stopped"
    WebState.PRIVATE_DNS -> "Paused"
    WebState.NEEDS_PERMISSION -> "Needs permission"
    WebState.WAITING -> "Waiting"
    WebState.STARTING -> "Starting"
    WebState.ON -> "On"
}

fun WebStatus.listsText(): String = when (activeLists.size) {
    0 -> "Your block lists"
    1, 2 -> activeLists.joinToString(" and ")
    else -> "${activeLists.take(2).joinToString(", ")} and ${activeLists.size - 2} more"
}

fun WebStatus.blockingText(): String = when {
    !usesCustomDns -> listsText()
    activeLists.isEmpty() -> "Custom DNS"
    else -> "${listsText()} · Custom DNS"
}

fun WebStatus.describe(now: Long, zone: ZoneId, is24h: Boolean): WebCopy = when (state) {
    WebState.NO_RULES -> WebCopy(
        "No websites to block",
        "Add a service like Instagram, or any site, to a block list. Its websites and app servers are then blocked in every browser and app.",
        null, null,
    )
    WebState.OFF -> if (locked) {
        WebCopy(
            "Website blocking was paused",
            "Android or another VPN app turned it off. A lock is running, so its sites are meant to stay blocked. Resume to block them again.",
            WebAction.TURN_ON, "Resume",
        )
    } else {
        WebCopy("Website blocking is off", "Apps are still blocked, but the sites and services in your lists open on the web.", WebAction.TURN_ON, "Turn on")
    }
    WebState.FAILED -> WebCopy(
        "Website blocking stopped",
        "Something went wrong, so FocusGuard turned it off. Your internet works normally.",
        WebAction.RETRY, "Try again",
    )
    WebState.PRIVATE_DNS -> WebCopy(
        "Private DNS is in the way",
        "Private DNS is set to ${privateDnsHost ?: "a provider"}, which skips FocusGuard's filter. Set Private DNS to Automatic or Off and blocking starts again.",
        WebAction.PRIVATE_DNS, "Open network settings",
    )
    WebState.NEEDS_PERMISSION -> WebCopy(
        "Allow website blocking",
        "Android asks once before FocusGuard can run its on-device filter. It shows up as a VPN, but only DNS lookups go through it.",
        WebAction.ALLOW, "Allow",
    )
    WebState.WAITING -> WebCopy(
        "Waiting for your schedule",
        nextStart?.let { "Starts ${TimeText.until(it, now, zone, is24h)}. Nothing runs until then." } ?: "Nothing runs until a list starts.",
        null, null,
    )
    WebState.STARTING -> WebCopy("Starting website blocking", blockingText(), null, null)
    WebState.ON -> WebCopy("Blocking websites", blockingText() + until?.let { " · until ${TimeText.until(it, now, zone, is24h)}" }.orEmpty(), null, null)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebsitesScreen(
    status: WebStatus,
    webBlocking: Boolean,
    strictDns: Boolean,
    recent: List<BlockedLookup>,
    is24h: Boolean,
    onBack: () -> Unit,
    onAction: (WebAction) -> Unit,
    onSetWebBlocking: (Boolean) -> Unit,
    onSetStrictDns: (Boolean) -> Unit,
    onClearRecent: () -> Unit,
    now: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
    customDns: CustomDns = CustomDns(),
    dnsNotice: Boolean = false,
    onSetCustomDns: (CustomDns) -> Unit = {},
    onDismissDnsNotice: () -> Unit = {},
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Website blocking") },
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
            WebStatusCard(status, status.describe(now, zone, is24h), onAction)
            SectionCard {
                SwitchRow(
                    "Block websites",
                    if (status.locked && webBlocking) "A lock is running, so this stays on until it ends." else "Blocks the sites and app servers in your lists, in every browser and app.",
                    checked = webBlocking,
                    enabled = !(status.locked && webBlocking),
                    onChange = onSetWebBlocking,
                )
                SwitchRow(
                    "Strict mode",
                    if (status.strictLocked) "A lock turned this on until it ends." else "Also stops apps that send DNS straight to public resolvers, and refuses their encrypted DNS, so they fall back to FocusGuard.",
                    checked = strictDns || status.strictLocked,
                    enabled = webBlocking && !status.strictLocked,
                    onChange = onSetStrictDns,
                )
            }
            CustomDnsCard(customDns, dnsNotice, status, onSetCustomDns, onDismissDnsNotice)
            SectionCard(
                title = "Recently blocked",
                subtitle = if (recent.isEmpty()) "Sites FocusGuard stopped show up here." else null,
            ) {
                recent.take(MAX_RECENT_ROWS).forEach { RecentRow(it, zone, is24h) }
                if (recent.isNotEmpty()) TextButton(onClick = onClearRecent) { Text("Clear") }
            }
            SectionCard(title = "Good to know") {
                PromiseRow(
                    Icons.Outlined.PhonelinkLock,
                    if (customDns.isSet) {
                        "Nothing else leaves your phone. Lookups that aren't blocked go to your Custom DNS instead of your network's DNS server."
                    } else {
                        "Nothing leaves your phone. Lookups that aren't blocked go to your network's own DNS server."
                    },
                )
                PromiseRow(Icons.Outlined.Key, "Android shows a key icon while the filter runs. Only one VPN app can run at a time.")
                PromiseRow(Icons.Outlined.Timer, "A site that was already open can keep loading for a minute or two after a block starts.")
                PromiseRow(Icons.Outlined.Dns, "Keep Private DNS on Automatic or Off, and leave browsers' own secure DNS on its default setting.")
            }
        }
    }
}

@Composable
fun WebStatusCard(status: WebStatus, copy: WebCopy, onAction: (WebAction) -> Unit) {
    val warn = status.needsAction
    val tint: Color = if (warn) LocalExtraColors.current.warn else MaterialTheme.colorScheme.primary
    val icon = when (status.state) {
        WebState.ON, WebState.STARTING, WebState.WAITING -> Icons.Outlined.GppGood
        WebState.NO_RULES -> Icons.Outlined.Language
        WebState.OFF -> Icons.Outlined.GppMaybe
        else -> Icons.Outlined.GppBad
    }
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
                IconBadge(icon, tint, MaterialTheme.colorScheme.surface, 48)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(copy.title, style = MaterialTheme.typography.titleMedium)
                    Text(copy.body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (copy.action != null && copy.actionLabel != null) {
                Button(onClick = { onAction(copy.action) }, modifier = Modifier.fillMaxWidth()) { Text(copy.actionLabel) }
            }
        }
    }
}

@Composable
private fun CustomDnsCard(
    custom: CustomDns,
    notice: Boolean,
    status: WebStatus,
    onSave: (CustomDns) -> Unit,
    onDismissNotice: () -> Unit,
) {
    var encrypted by rememberSaveable(custom) { mutableStateOf(custom.encrypted) }
    var host by rememberSaveable(custom) { mutableStateOf(custom.dotHost.orEmpty()) }
    var text by rememberSaveable(custom) { mutableStateOf(custom.servers.joinToString(", ")) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var hostError by rememberSaveable { mutableStateOf<String?>(null) }
    val parsed = CustomDnsInput.parse(text)
    val parsedHost = DotHostInput.parse(host)
    val draft = when {
        parsed !is CustomDnsInput.Valid -> null
        !encrypted -> CustomDns(parsed.servers)
        parsedHost is DotHostInput.Valid -> CustomDns(parsed.servers, parsedHost.host)
        else -> null
    }
    val changed = draft != custom
    SectionCard(
        title = "Custom DNS",
        subtitle = "Optional. FocusGuard blocks your lists first, then sends every other lookup to the DNS server you choose, " +
            "such as your router, a home DNS filter, or a privacy or family filter.",
    ) {
        if (notice) {
            Text(
                "Your family filter now lives here as Custom DNS, with the same servers, so it blocks exactly what it did before.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            TextButton(onClick = onDismissNotice) { Text("Got it") }
        }
        val modes = listOf(false to "Standard", true to "Encrypted")
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            modes.forEachIndexed { index, (value, label) ->
                SegmentedButton(
                    selected = encrypted == value,
                    onClick = {
                        encrypted = value
                        error = null
                        hostError = null
                    },
                    shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                ) { Text(label) }
            }
        }
        if (encrypted) {
            OutlinedTextField(
                value = host,
                onValueChange = {
                    host = it
                    hostError = null
                },
                label = { Text("Server name") },
                placeholder = { Text("dns.example.com") },
                supportingText = { Text(hostError ?: "DNS-over-TLS on port 853. FocusGuard checks the server's certificate, so nobody on the network can read or change your lookups.") },
                isError = hostError != null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        OutlinedTextField(
            value = text,
            onValueChange = {
                text = it
                error = null
            },
            label = { Text(if (encrypted) "Server IP addresses (optional)" else "Server IP addresses") },
            placeholder = { Text("192.168.1.2, 2001:db8::53") },
            supportingText = {
                Text(
                    error ?: if (encrypted) "Skips looking up the server's name. Leave it empty to look it up on your network."
                    else "Up to ${CustomDnsInput.MAX_SERVERS}, separated by commas. Leave it empty to use your network's DNS.",
                )
            },
            isError = error != null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(),
        )
        if (status.encryptedDnsFailing && custom.encrypted) {
            Text(
                "FocusGuard can't reach ${custom.dotHost} on port 853 from this network, so websites won't load until it connects. " +
                    if (status.locked) "Some networks block encrypted DNS. A lock is running, so changing this needs your guardian's code or the emergency exit. Or try another network, such as mobile data."
                    else "Some networks block encrypted DNS. Switch to Standard or use your network's DNS to get back online.",
                style = MaterialTheme.typography.bodySmall,
                color = LocalExtraColors.current.warn,
            )
        }
        if (status.locked && custom.isSet) {
            Text("A lock is running, so changing this needs your guardian's code.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (status.captive && custom.isSet) {
            Text(
                "This Wi-Fi wants you to sign in, so FocusGuard uses its DNS until you do, then switches back.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    if (parsed is CustomDnsInput.Invalid) error = parsed.message
                    if (encrypted && parsedHost is DotHostInput.Invalid) hostError = parsedHost.message
                    draft?.let(onSave)
                },
                enabled = changed,
            ) { Text("Save") }
            if (custom.isSet) {
                OutlinedButton(onClick = { onSave(CustomDns()) }) { Text("Use network DNS") }
            }
        }
    }
}

@Composable
private fun RecentRow(lookup: BlockedLookup, zone: ZoneId, is24h: Boolean) {
    val time = Instant.ofEpochMilli(lookup.at).atZone(zone)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Language, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(lookup.host, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                lookup.listName ?: "Encrypted DNS bypass",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(TimeText.clock(time.hour * 60 + time.minute, is24h), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private const val MAX_RECENT_ROWS = 30
