package com.focusguard

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_TAB = "tab"
        const val EXTRA_SEG = "seg"
        const val TAB_HOME = 0
        const val TAB_TASKS = 1
        const val TAB_FOCUS = 2
        const val TAB_APPS = 3
        const val TAB_MORE = 4
    }

    private val tab = mutableIntStateOf(TAB_HOME)
    private val seg = mutableIntStateOf(0)
    private lateinit var ui: UiState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = UiState(this)
        tab.intValue = intent.getIntExtra(EXTRA_TAB, TAB_HOME)
        seg.intValue = intent.getIntExtra(EXTRA_SEG, 0)
        setContent { App(ui, tab, seg) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        tab.intValue = intent.getIntExtra(EXTRA_TAB, tab.intValue)
        if (intent.hasExtra(EXTRA_SEG)) seg.intValue = intent.getIntExtra(EXTRA_SEG, 0)
    }

    override fun onResume() {
        super.onResume()
        ui.reload()   // the service may have changed things while the app was in the background
    }
}

private val TABS = listOf("Home", "Tasks", "Focus", "Apps", "More")

@Composable
private fun App(ui: UiState, tab: MutableIntState, seg: MutableIntState) {
    LaunchedEffect(Unit) { while (true) { delay(1000); ui.tick() } }
    AppContent(ui, tab, seg)
}

/** The whole UI without the one-second clock, so it can also be rendered in screenshot tests. */
@Composable
internal fun AppContent(ui: UiState, tab: MutableIntState, seg: MutableIntState, moreOpen: MutableState<String?> = remember { mutableStateOf(null) }, appsSeg: Int = 0) {
    var goalSeed by remember { mutableStateOf("") }

    FocusTheme(ui.theme) {
        ApplyWindow(ui.theme)
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    val icons = listOf(Icons.Default.Home, Icons.Default.Checklist, Icons.Default.Timer, Icons.Default.Apps, Icons.Default.MoreHoriz)
                    TABS.forEachIndexed { i, label ->
                        NavigationBarItem(
                            selected = tab.intValue == i, onClick = { tab.intValue = i },
                            icon = { Icon(icons[i], null) }, label = { Text(label) })
                    }
                }
            },
        ) { pad ->
            androidx.compose.foundation.layout.Box(Modifier.padding(pad)) {
                when (tab.intValue) {
                    MainActivity.TAB_HOME -> HomeScreen(ui,
                        goTasks = { seg.intValue = 0; tab.intValue = MainActivity.TAB_TASKS },
                        goGuide = { moreOpen.value = "GUIDE"; tab.intValue = MainActivity.TAB_MORE },
                        goProgress = { moreOpen.value = "PROGRESS"; tab.intValue = MainActivity.TAB_MORE })
                    MainActivity.TAB_TASKS -> TasksTab(ui, seg) { title -> goalSeed = title; tab.intValue = MainActivity.TAB_FOCUS }
                    MainActivity.TAB_FOCUS -> FocusTab(ui, goalSeed)
                    MainActivity.TAB_APPS -> AppsTab(ui, appsSeg)
                    else -> MoreTab(ui, moreOpen)
                }
            }
        }
    }
}
