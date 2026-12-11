package com.focusguard.core.time

import kotlin.test.Test
import kotlin.test.assertEquals

class TrustedClockTest {
    private val minute = 60_000L
    private val start = 1_796_558_400_000L

    private fun read(anchor: ClockAnchor?, wall: Long, elapsed: Long, boot: Int = 1, auto: Boolean = true, network: Long? = null, networkClock: Boolean = false) =
        TrustedClock.read(anchor, ClockSample(wall, elapsed, boot, auto, network, networkClock))

    @Test fun theFirstReadingTrustsTheWallClock() {
        val t = read(null, start, 5 * minute)
        assertEquals(start, t.now)
        assertEquals(ClockAnchor(start, 5 * minute, 1), t.anchor)
    }

    @Test fun manualJumpsInTheSameBootAreIgnored() {
        val anchor = ClockAnchor(start, 0, 1)
        assertEquals(start + 10 * minute, read(anchor, start + 3 * 60 * minute, 10 * minute, auto = false).now)
        assertEquals(start + 10 * minute, read(anchor, start + 3 * 60 * minute, 10 * minute, auto = true).now)
        assertEquals(start + 10 * minute, read(anchor, start - 60 * minute, 10 * minute, auto = false).now)
    }

    @Test fun networkTimeCorrectsSmallDriftButNeverGoesBack() {
        val anchor = ClockAnchor(start, 0, 1)
        assertEquals(start + 10 * minute + 30_000, read(anchor, start + 10 * minute + 30_000, 10 * minute).now)
        assertEquals(start + 10 * minute - 30_000, read(anchor, start + 10 * minute - 30_000, 10 * minute).now)
        assertEquals(start, read(ClockAnchor(start, 10 * minute, 1), start - 30_000, 10 * minute).now)
    }

    @Test fun afterARebootNetworkTimeIsClampedToTheLastTrustedTime() {
        val anchor = ClockAnchor(start, 50 * minute, 1)
        assertEquals(start + 120 * minute, read(anchor, start + 120 * minute, minute, boot = 2).now)
        assertEquals(start, read(anchor, start - 300 * minute, minute, boot = 2).now)
    }

    @Test fun networkTimeHealsTheClockOnceItArrives() {
        val anchor = ClockAnchor(start, 0, 2)
        val real = start + 6 * 60 * minute
        assertEquals(start + 10 * minute, read(anchor, real, 10 * minute, boot = 2).now)
        assertEquals(real, read(anchor, real, 10 * minute, boot = 2, network = real, networkClock = true).now)
        assertEquals(start + 10 * minute, read(anchor, start + 7 * 24 * 60 * minute, 10 * minute, boot = 2, network = start + 10 * minute, networkClock = true).now)
        assertEquals(start, read(anchor, start, 10 * minute, boot = 2, network = start - 60 * minute, networkClock = true).now)
    }

    @Test fun afterARebootAPhoneWithNetworkTimeWaitsForItInsteadOfTrustingTheWallClock() {
        val anchor = ClockAnchor(start, 50 * minute, 1)
        val faked = start + 7 * 24 * 60 * minute
        assertEquals(start + 3 * minute, read(anchor, faked, 3 * minute, boot = 2, auto = true, networkClock = true).now)
        assertEquals(start + 5 * 60 * minute, read(anchor, faked, 3 * minute, boot = 2, auto = true, network = start + 5 * 60 * minute, networkClock = true).now)
        assertEquals(faked, read(anchor, faked, 3 * minute, boot = 2, auto = true).now)
    }

    @Test fun afterARebootWithoutNetworkTimeTheOffTimeIsNotCounted() {
        val anchor = ClockAnchor(start, 50 * minute, 1)
        val t = read(anchor, start + 2 * 24 * 60 * minute, 3 * minute, boot = 2, auto = false)
        assertEquals(start + 3 * minute, t.now)
        assertEquals(ClockAnchor(start + 3 * minute, 3 * minute, 2), t.anchor)
        assertEquals(start + 3 * minute, read(anchor, start, 3 * minute, boot = 1, auto = false).now)
    }
}
