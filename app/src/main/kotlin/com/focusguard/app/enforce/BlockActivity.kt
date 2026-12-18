package com.focusguard.app.enforce

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.focusguard.core.model.ThemeMode
import com.focusguard.app.ui.lock.guardianAskText
import com.focusguard.app.ui.lock.untilText
import com.focusguard.core.lock.LockMachine
import com.focusguard.core.policy.BlockKind
import com.focusguard.core.policy.Verdict
import com.focusguard.app.AppGraph
import com.focusguard.app.FocusGuardApp
import com.focusguard.app.watch.BlockAcks
import com.focusguard.app.system.attempt
import com.focusguard.app.MainActivity
import com.focusguard.app.ui.block.BlockScreen
import com.focusguard.app.ui.block.BlockUi
import com.focusguard.app.ui.block.GuardScreen
import com.focusguard.app.ui.block.GuardUi
import com.focusguard.core.guard.GuardSurface
import com.focusguard.app.ui.components.FocusApp
import com.focusguard.app.ui.components.LocalAppIcons
import com.focusguard.app.ui.format.TimeText
import com.focusguard.app.ui.theme.FocusGuardTheme
import com.focusguard.app.ui.theme.SystemBarsEffect
import com.focusguard.app.ui.theme.isDarkTheme

class BlockActivity : ComponentActivity() {

    private lateinit var graph: AppGraph
    private var ui by mutableStateOf<BlockUi?>(null)
    private var guardUi by mutableStateOf<GuardUi?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        graph = (application as FocusGuardApp).graph
        read(intent)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goHome()
        })
        setContent {
            val config by graph.configStore.config.collectAsStateWithLifecycle(initialValue = null)
            val usage by graph.ledger.state.collectAsStateWithLifecycle()
            val mode = config?.themeMode ?: ThemeMode.DARK
            SystemBarsEffect(this, isDarkTheme(mode))
            FocusGuardTheme(mode, config?.dynamicColor == true) {
                CompositionLocalProvider(LocalAppIcons provides graph.installedApps::icon) {
                    val guard = guardUi
                    if (guard != null) {
                        GuardScreen(guard, onHome = ::goHome, onAskGuardian = ::askGuardian, onOpenLocks = ::openLocks)
                    } else ui?.let {
                        BlockScreen(
                            it.copy(blockedToday = usage?.day(graph.ledger.currentDay())?.blocksOf(it.pkg) ?: 0),
                            onHome = ::goHome,
                            onOpenApp = ::openFocusGuard,
                            onLaunch = ::launch,
                            onAskGuardian = ::askGuardian,
                            onOpenLocks = ::openLocks,
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        read(intent)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) BlockAcks.ack(intent.getLongExtra(EXTRA_TOKEN, 0L))
    }

    override fun onStop() {
        super.onStop()
        val awake = getSystemService(PowerManager::class.java)?.isInteractive != false
        if (!isChangingConfigurations && awake) finish()
    }

    override fun onResume() {
        super.onResume()
        BlockAcks.ack(intent.getLongExtra(EXTRA_TOKEN, 0L))
    }

    private fun read(intent: Intent) {
        val surface = GuardSurface.entries.getOrNull(intent.getIntExtra(EXTRA_GUARD, -1))
        if (surface == null) {
            guardUi = null
            ui = readUi(intent)
        } else {
            ui = null
            guardUi = readGuard(surface)
        }
    }

    private fun readGuard(surface: GuardSurface): GuardUi {
        val now = graph.now()
        val runtime = graph.runtime.value
        val lock = runtime?.let { LockMachine.guarded(it, now) }
        val text = lock?.let { "Locked ${it.untilText(now, graph.policyRepository.policy.value.zone, DateFormat.is24HourFormat(this))}" } ?: "Locked"
        return GuardUi(surface, text, runtime?.partner != null)
    }

    private fun readUi(intent: Intent): BlockUi {
        val pkg = intent.getStringExtra(EXTRA_PACKAGE).orEmpty()
        val until = intent.getLongExtra(EXTRA_UNTIL, -1L).takeIf { it > 0 }
        val zone = graph.policyRepository.policy.value.zone
        val kind = BlockKind.entries.getOrNull(intent.getIntExtra(EXTRA_KIND, -1)) ?: BlockKind.LIST
        val now = graph.now()
        val runtime = graph.runtime.value
        val lock = runtime?.let { state ->
            if (kind == BlockKind.FOCUS || kind == BlockKind.FOCUS_ONLY) LockMachine.sessionLock(state, now)
            else intent.getStringExtra(EXTRA_LIST_ID)?.let { LockMachine.lockOf(state, it, now) }
        }
        val is24h = DateFormat.is24HourFormat(this)
        val focus = kind == BlockKind.FOCUS || kind == BlockKind.FOCUS_ONLY
        val note = if (focus) "" else intent.getStringExtra(EXTRA_LIST_ID)?.let { graph.policyRepository.domain.value?.config?.blocklist(it)?.note }.orEmpty()
        return BlockUi(
            note = note,
            pkg = pkg,
            appLabel = graph.installedApps.label(pkg),
            listName = intent.getStringExtra(EXTRA_LIST_NAME).orEmpty().ifEmpty { "Blocks" },
            kind = kind,
            untilText = until?.let { TimeText.until(it, now, zone, is24h) },
            limit = intent.getIntExtra(EXTRA_LIMIT, -1).takeIf { it > 0 },
            focusApps = if (kind == BlockKind.FOCUS_ONLY) focusApps() else emptyList(),
            lockText = lock?.let { "Locked ${it.untilText(now, zone, is24h)}" },
            hasGuardian = runtime?.partner != null,
        )
    }

    private fun focusApps(): List<FocusApp> {
        val allowed = graph.focusController.session.value?.allowedApps.orEmpty()
            .filter { graph.installedApps.isInstalled(it) }
            .sortedBy { graph.installedApps.label(it).lowercase() }
        return (allowed + graph.essentials.quickApps.value).distinct().map { FocusApp(it, graph.installedApps.label(it)) }
    }

    private fun launch(pkg: String) {
        val launch = graph.installedApps.launchIntent(pkg) ?: return
        attempt { startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        finish()
    }

    private fun goHome() {
        attempt {
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
    }

    private fun askGuardian() {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, guardianAskText("take a short break or end my lock"))
        attempt { startActivity(Intent.createChooser(send, "Ask your guardian").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun openLocks() {
        attempt { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_LOCKS)) }
        finish()
    }

    private fun openFocusGuard() {
        val focus = ui?.kind == BlockKind.FOCUS || ui?.kind == BlockKind.FOCUS_ONLY
        val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (focus) open.putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_FOCUS)
        attempt { startActivity(open) }
        finish()
    }

    companion object {
        private const val EXTRA_PACKAGE = "pkg"
        private const val EXTRA_LIST_NAME = "list"
        private const val EXTRA_LIST_ID = "listId"
        private const val EXTRA_KIND = "kind"
        private const val EXTRA_LIMIT = "limit"
        private const val EXTRA_UNTIL = "until"
        private const val EXTRA_GUARD = "guard"
        const val EXTRA_TOKEN = "token"

        fun guardIntent(context: Context, surface: GuardSurface): Intent =
            Intent(context, BlockActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_GUARD, surface.ordinal)

        fun intent(context: Context, pkg: String, block: Verdict.Block): Intent =
            Intent(context, BlockActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_PACKAGE, pkg)
                .putExtra(EXTRA_LIST_NAME, block.reason.listName)
                .putExtra(EXTRA_LIST_ID, block.reason.listId)
                .putExtra(EXTRA_KIND, block.reason.kind.ordinal)
                .putExtra(EXTRA_LIMIT, block.reason.limit ?: -1)
                .putExtra(EXTRA_UNTIL, block.until ?: -1L)
    }
}
