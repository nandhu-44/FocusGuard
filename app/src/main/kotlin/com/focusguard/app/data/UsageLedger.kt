package com.focusguard.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import com.focusguard.core.model.DayUsage
import com.focusguard.core.model.UsageHistory
import com.focusguard.core.model.UsageState
import com.focusguard.core.time.DayMath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.io.File
import java.time.ZoneId

@Serializable
data class TodayFile(val schemaVersion: Int = 1, val usage: DayUsage? = null)

class UsageLedger(
    private val historyStore: DataStore<UsageHistory>,
    private val todayStore: DataStore<TodayFile>,
    private val scope: CoroutineScope,
    private val zone: () -> ZoneId,
    private val clock: () -> Long = System::currentTimeMillis,
    private val debounceMs: Long = DEBOUNCE_MS,
) {
    private val lock = Any()
    private val pending = ArrayList<(UsageState) -> UsageState>()
    private val _state = MutableStateFlow<UsageState?>(null)
    private var saveJob: Job? = null

    val state: StateFlow<UsageState?> = _state.asStateFlow()
    val visiting = MutableStateFlow<Set<String>>(emptySet())

    fun load(): Job = scope.launch {
        val history = historyStore.data.first().normalized()
        val saved = todayStore.data.first().usage
        val day = DayMath.epochDay(clock(), zone())
        val loaded = (saved?.let { UsageState(it, history.without(it.day)) } ?: UsageState(DayUsage(day), history)).rollTo(day)
        val result = synchronized(lock) {
            val applied = pending.fold(loaded) { state, change -> change(state) }
            pending.clear()
            _state.value = applied
            applied
        }
        if (result.history !== history) historyStore.updateData { result.history }
        if (result.today != saved) saveToday(result)
    }

    fun currentDay(): Long = DayMath.epochDay(clock(), zone())

    fun today(): DayUsage? = _state.value?.day(currentDay())

    fun rollToNow() = update { it.rollTo(currentDay()) }

    suspend fun persist(change: (UsageState) -> UsageState) {
        val loaded = withTimeoutOrNull(LOAD_TIMEOUT_MS) { state.filterNotNull().first() }
        update(change)
        if (loaded != null) flush()?.join()
    }

    fun update(change: (UsageState) -> UsageState) {
        val (before, after) = synchronized(lock) {
            val current = _state.value
            if (current == null) {
                pending += change
                return
            }
            val next = change(current)
            _state.value = next
            current to next
        }
        if (after.history !== before.history) scope.launch { historyStore.updateData { after.history } }
        if (after.today != before.today) scheduleSave()
    }

    fun recordTime(pkg: String, fromMs: Long, toMs: Long) = update { it.addTime(pkg, fromMs, toMs, zone()) }

    fun recordOpen(pkg: String, atMs: Long) = update { it.addOpen(pkg, atMs, zone()) }

    fun recordBlock(atMs: Long, pkg: String? = null) = update { it.addBlock(atMs, zone(), pkg) }

    fun recordFocus(fromMs: Long, toMs: Long) = update { it.addFocus(fromMs, toMs, zone()) }

    internal val pendingSave: Job? get() = synchronized(lock) { saveJob }

    fun flush(): Job? {
        synchronized(lock) {
            saveJob?.cancel()
            saveJob = null
        }
        val current = _state.value ?: return null
        return scope.launch { saveToday(current) }
    }

    private fun scheduleSave() {
        synchronized(lock) {
            if (saveJob?.isActive == true) return
            saveJob = scope.launch {
                delay(debounceMs)
                val self = coroutineContext[Job]
                synchronized(lock) { if (saveJob === self) saveJob = null }
                _state.value?.let { saveToday(it) }
            }
        }
    }

    private suspend fun saveToday(state: UsageState) {
        todayStore.updateData { TodayFile(usage = state.today) }
    }

    companion object {
        const val HISTORY_FILE = "usage.json"
        const val TODAY_FILE = "today.json"
        const val DEBOUNCE_MS = 15_000L
        private const val LOAD_TIMEOUT_MS = 5_000L

        fun create(context: Context, scope: CoroutineScope, zone: () -> ZoneId, clock: () -> Long): UsageLedger {
            val dir = File(context.filesDir, "datastore")
            return UsageLedger(historyStore(File(dir, HISTORY_FILE), scope), todayStore(File(dir, TODAY_FILE), scope), scope, zone, clock)
        }

        fun historyStore(file: File, scope: CoroutineScope): DataStore<UsageHistory> = DataStoreFactory.create(
            serializer = JsonFileSerializer(UsageHistory.serializer(), UsageHistory()),
            corruptionHandler = ReplaceFileCorruptionHandler { UsageHistory() },
            scope = scope,
            produceFile = { file },
        )

        fun todayStore(file: File, scope: CoroutineScope): DataStore<TodayFile> = DataStoreFactory.create(
            serializer = JsonFileSerializer(TodayFile.serializer(), TodayFile()),
            corruptionHandler = ReplaceFileCorruptionHandler { TodayFile() },
            scope = scope,
            produceFile = { file },
        )
    }
}
