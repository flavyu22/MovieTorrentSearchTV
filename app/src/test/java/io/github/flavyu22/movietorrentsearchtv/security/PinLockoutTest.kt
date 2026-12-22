package io.github.flavyu22.movietorrentsearchtv.security

import org.junit.Assert.assertEquals
import org.junit.Test

class PinLockoutTest {
    private val lockout = PinLockout(UptimeClock(elapsedMs = 1_000_000, bootCount = 7), durationMs = 60_000)

    @Test
    fun countsDownWithTheUptime() {
        assertEquals(60_000, lockout.remainingMs(UptimeClock(1_000_000, 7)))
        assertEquals(20_000, lockout.remainingMs(UptimeClock(1_040_000, 7)))
        assertEquals(0, lockout.remainingMs(UptimeClock(1_060_000, 7)))
    }

    @Test
    fun aRestartBeginsTheWaitAgainAndNeverMakesItLonger() {
        assertEquals(55_000, lockout.remainingMs(UptimeClock(5_000, 8)))
        assertEquals(0, lockout.remainingMs(UptimeClock(60_000, 8)))
        // Later, when the new uptime passes the old one, it stays open.
        assertEquals(0, lockout.remainingMs(UptimeClock(1_000_000, 8)))
    }

    @Test
    fun withoutALockThereIsNoWait() {
        assertEquals(0, PinLockout(UptimeClock(0, 0), 0).remainingMs(UptimeClock(10, 3)))
    }
}
