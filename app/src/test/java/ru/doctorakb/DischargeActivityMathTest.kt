package ru.doctorakb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DischargeActivityMathTest {
    @Test
    fun splitsScreenOnAwakeAndDeepSleep() {
        val result = DischargeActivityMath.addInterval(
            totals = DischargeActivityTotals(),
            previousElapsedRealtime = 1_000L,
            previousUptimeMillis = 800L,
            currentElapsedRealtime = 11_000L,
            currentUptimeMillis = 8_800L,
            screenOff = false
        )
        assertEquals(8_000L, result?.screenOnMillis)
        assertEquals(0L, result?.backgroundAwakeMillis)
        assertEquals(2_000L, result?.deepSleepMillis)
    }

    @Test
    fun splitsScreenOffAwakeFromDeepSleep() {
        val result = DischargeActivityMath.addInterval(
            totals = DischargeActivityTotals(),
            previousElapsedRealtime = 1_000L,
            previousUptimeMillis = 800L,
            currentElapsedRealtime = 11_000L,
            currentUptimeMillis = 8_800L,
            screenOff = true
        )
        assertEquals(0L, result?.screenOnMillis)
        assertEquals(8_000L, result?.backgroundAwakeMillis)
        assertEquals(2_000L, result?.deepSleepMillis)
    }

    @Test
    fun accumulatesOnTopOfPreviousTotals() {
        val result = DischargeActivityMath.addInterval(
            totals = DischargeActivityTotals(1_000L, 2_000L, 500L),
            previousElapsedRealtime = 10_000L,
            previousUptimeMillis = 8_000L,
            currentElapsedRealtime = 15_000L,
            currentUptimeMillis = 11_000L,
            screenOff = true
        )
        assertEquals(1_000L, result?.screenOnMillis)
        assertEquals(5_000L, result?.backgroundAwakeMillis)
        assertEquals(2_500L, result?.deepSleepMillis)
    }

    @Test
    fun rejectsNonMonotonicOrImpossibleClockSamples() {
        assertNull(DischargeActivityMath.addInterval(
            DischargeActivityTotals(), 10L, 10L, 9L, 9L, false
        ))
        assertNull(DischargeActivityMath.addInterval(
            DischargeActivityTotals(), 10L, 10L, 20L, 25L, false
        ))
    }
}
