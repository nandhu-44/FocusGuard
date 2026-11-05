package com.focusguard

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * A pop-up list of apps with a search box. The action buttons are pinned at the bottom, so you never
 * have to scroll a long list to find them. [multi] lets you tick several apps; otherwise one tap picks one.
 */
@Composable
internal fun AppPicker(
    title: String,
    apps: List<AppRow>,
    multi: Boolean,
    initial: Set<String> = emptySet(),
    onDismiss: () -> Unit,
    onDone: (Set<String>) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf(initial) }
    val shown = remember(apps, query) { filterApps(apps, query) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.82f),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(
                    query, { query = it }, singleLine = true,
                    placeholder = { Text("Search apps") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                LazyColumn(Modifier.weight(1f)) {
                    items(shown, key = { it.pkg }) { a ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable { if (multi) picked = if (a.pkg in picked) picked - a.pkg else picked + a.pkg else onDone(setOf(a.pkg)) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (multi) { Checkbox(a.pkg in picked, null); Spacer(Modifier.width(8.dp)) }
                            AppIcon(a.pkg, 36.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(a.label)
                        }
                    }
                    if (shown.isEmpty()) item { EmptyState("No apps match \"$query\".") }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (multi) Text("${picked.size} selected", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    else Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    if (multi) Button(onClick = { onDone(picked) }) { Text("Done") }
                }
            }
        }
    }
}
