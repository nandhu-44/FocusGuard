package com.focusguard

import android.content.Intent
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * The screen shown instead of a blocked app. During a focus session it lists only the allowed apps plus
 * Phone and Camera. Otherwise it shows a short notice (daily limit reached, app outside its time window).
 */
class FocusHomeActivity : ComponentActivity() {
    companion object { const val EXTRA_NOTICE = "notice" }

    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private var notice by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        notice = intent.getStringExtra(EXTRA_NOTICE)
        // Back never returns to the app that was just blocked.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { goHome() }
        })
        setContent {
            val ui = remember { UiState(this) }
            LaunchedEffect(Unit) { while (true) { delay(1000); ui.tick() } }
            FocusTheme(ui.theme) {
                ApplyWindow(ui.theme)
                val active = ui.sessionActive()
                // Nothing to show once the session is over and there is no notice.
                LaunchedEffect(active, notice) { if (!active && notice == null) finish() }
                FocusHomeContent(ui, notice,
                    onOk = { notice = null; goHome(); finish() },
                    onEnded = { if (notice == null) finish() })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        notice = intent.getStringExtra(EXTRA_NOTICE)
    }
}

/** The Focus Home layout: an optional notice card, then (during a session) the timer and allowed apps. */
@Composable
internal fun FocusHomeContent(ui: UiState, notice: String?, onOk: () -> Unit, onEnded: () -> Unit) {
    val ctx = LocalContext.current
    val store = ui.store
    val active = ui.sessionActive()
    fun launch(i: Intent?) { i?.let { runCatching { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(20.dp)) {
            notice?.let { n ->
                SectionCard("Not right now") {
                    Text(n, style = MaterialTheme.typography.titleMedium)
                    if (!active) Button(onClick = onOk, Modifier.fillMaxWidth()) { Text("OK") }
                }
                Spacer(Modifier.height(12.dp))
            }
            if (!active) return@Column
            val allowed = remember(store.sessionAllowed) {
                store.sessionAllowed.filter { pkg -> ctx.packageManager.getLaunchIntentForPackage(pkg) != null }
                    .map { AppRow(it, labelOf(ctx, it)) }.sortedBy { it.label.lowercase() }
            }
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Deep focus", style = MaterialTheme.typography.titleMedium)
                Text(clock(store.sessionEnd - ui.now), fontSize = 56.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                if (store.sessionGoal.isNotBlank()) Text(store.sessionGoal, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(16.dp))
            Muted("Allowed right now")
            LazyVerticalGrid(GridCells.Fixed(3), Modifier.weight(1f).padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { RoundTile("Phone", Icons.Default.Call) { launch(Intent(Intent.ACTION_DIAL)) } }
                item { RoundTile("Camera", Icons.Default.PhotoCamera) { launch(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) } }
                items(allowed, key = { it.pkg }) { a ->
                    Column(Modifier.clickable { launch(ctx.packageManager.getLaunchIntentForPackage(a.pkg)) }.padding(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        AppIcon(a.pkg, 52.dp)
                        Text(a.label, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            if (allowed.isEmpty()) Muted("No other apps were allowed for this session.")
            EndEarlyButton(ui, Modifier.fillMaxWidth(), onEnded)
        }
    }
}

@Composable
private fun RoundTile(label: String, icon: ImageVector, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick).padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = MaterialTheme.colorScheme.onPrimary)
        }
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
    }
}
