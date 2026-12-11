package com.focusguard.app.data

import androidx.datastore.core.DataStore
import com.focusguard.core.model.DayUsage
import com.focusguard.core.model.UsageHistory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class UsageLedgerTest {
    @get:Rule val tmp = TemporaryFolder()

    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(day: Int, h: Int, m: Int = 0) = ZonedDateTime.of(LocalDateTime.of(2026, 12, day, h, m), zone).toInstant().toEpochMilli()
    private val day7 = java.time.LocalDate.of(2026, 12, 7).toEpochDay()
    private val minute = 60_000L
    private var clock = at(7, 12)

    private fun TestScope.ledger(scope: CoroutineScope = backgroundScope): UsageLedger = UsageLedger(
        UsageLedger.historyStore(File(tmp.root, UsageLedger.HISTORY_FILE), scope),
        UsageLedger.todayStore(File(tmp.root, UsageLedger.TODAY_FILE), scope),
        scope,
        { zone },
        { clock },
    )

    private fun todayFile() = File(tmp.root, UsageLedger.TODAY_FILE)

    @Test fun recordsMadeBeforeLoadingAreKept() = runTest {
        val ledger = ledger()
        ledger.recordTime("a", at(7, 11), at(7, 11, 30))
        assertNull(ledger.today())
        ledger.load().join()
        assertEquals(30 * minute, ledger.today()?.ms?.get("a"))
        assertTrue(todayFile().readText().contains("\"a\":1800000"))
    }

    @Test fun todayIsSavedAfterAQuietPeriodOrRightAwayOnFlush() = runTest {
        val ledger = ledger()
        ledger.load().join()
        ledger.recordOpen("a", at(7, 12))
        val pending = assertNotNull(ledger.pendingSave)
        assertFalse(todayFile().readText().contains("\"a\":1"))
        ledger.recordOpen("b", at(7, 12))
        assertSame(pending, ledger.pendingSave)
        pending.join()
        assertTrue(todayFile().readText().contains("\"opens\":{\"a\":1,\"b\":1}"))
        ledger.recordBlock(at(7, 12, 1))
        assertNotNull(ledger.flush()).join()
        assertTrue(todayFile().readText().contains("\"blocks\":1"))
        assertNull(ledger.pendingSave)
    }

    @Test fun aNewDayMovesYesterdayIntoHistory() = runTest {
        val firstScope = CoroutineScope(backgroundScope.coroutineContext + Job())
        val first = ledger(firstScope)
        first.load().join()
        first.recordTime("a", at(7, 23, 0), at(7, 23, 40))
        first.flush()?.join()
        firstScope.coroutineContext.job.cancelAndJoin()
        clock = at(8, 9)
        val next = ledger()
        next.load().join()
        assertEquals(day7 + 1, next.today()?.day)
        assertTrue(next.today()?.isEmpty == true)
        assertEquals(40 * minute, next.state.value?.history?.day(day7)?.ms?.get("a"))
        val saved = StoreJson.decodeFromString(UsageHistory.serializer(), File(tmp.root, UsageLedger.HISTORY_FILE).readText())
        assertEquals(40 * minute, saved.day(day7).ms["a"])
    }

    @Test fun oldBlockCountsAreMigrated() = runTest {
        File(tmp.root, UsageLedger.HISTORY_FILE).writeText("""{"schemaVersion":1,"blocksByDay":{"${day7 - 1}":3}}""")
        val ledger = ledger()
        ledger.load().join()
        assertEquals(3, ledger.state.value?.history?.day(day7 - 1)?.blocks)
        ledger.recordFocus(at(7, 10), at(7, 10, 25))
        assertEquals(25 * minute, ledger.today()?.focusMs)
        assertEquals(DayUsage(day7, focusMs = 25 * minute), ledger.today())
    }

    @Test fun aClockMovedBackShowsThatDaysUsage() = runTest {
        val ledger = ledger()
        ledger.load().join()
        ledger.recordTime("a", at(7, 11), at(7, 11, 30))
        clock = at(8, 9)
        ledger.recordOpen("b", at(8, 9))
        assertEquals(day7 + 1, ledger.today()?.day)
        clock = at(7, 13)
        assertEquals(day7, ledger.today()?.day)
        assertEquals(30 * minute, ledger.today()?.ms?.get("a"))
        ledger.rollToNow()
        assertEquals(day7, ledger.state.value?.today?.day)
        assertEquals(1, ledger.state.value?.history?.day(day7 + 1)?.opens?.get("b"))
    }

    private class GatedStore<T>(initial: T) : DataStore<T> {
        private val flow = MutableStateFlow(initial)
        var gate: CompletableDeferred<Unit>? = null
        val writes = mutableListOf<T>()
        override val data: Flow<T> = flow
        override suspend fun updateData(transform: suspend (t: T) -> T): T {
            gate?.await()
            val next = transform(flow.value)
            writes += next
            flow.value = next
            return next
        }
    }

    @Test fun anUpdateDuringASaveGetsItsOwnSave() = runTest {
        val today = GatedStore(TodayFile())
        val ledger = UsageLedger(GatedStore(UsageHistory()), today, backgroundScope, { zone }, { clock })
        ledger.load().join()
        val gate = CompletableDeferred<Unit>()
        today.gate = gate
        ledger.recordOpen("a", at(7, 12))
        val first = assertNotNull(ledger.pendingSave)
        advanceTimeBy(UsageLedger.DEBOUNCE_MS + 1)
        runCurrent()
        ledger.recordOpen("b", at(7, 12))
        val second = assertNotNull(ledger.pendingSave)
        assertNotSame(first, second)
        gate.complete(Unit)
        second.join()
        assertEquals(mapOf("a" to 1, "b" to 1), today.writes.last().usage?.opens)
    }
}
