package ru.doctorakb

import org.junit.Assert.assertEquals
import org.junit.Test

class ObservedCycleMathTest {
    private fun sample(time: Long, percent: Int, plugged: Boolean = false, status: Int = 3) =
        ObservedCycleSample(time, percent, plugged, status)

    @Test fun sumsOnlyAdjacentObservedDischargeDrops() {
        val result = ObservedCycleMath.estimate(listOf(
            sample(60_000L, 80), sample(120_000L, 79), sample(180_000L, 77),
            sample(240_000L, 76)
        ))
        assertEquals(0.04, result, 0.0001)
    }

    @Test fun ignoresChargingRiseAndLongGaps() {
        val result = ObservedCycleMath.estimate(listOf(
            sample(60_000L, 60), sample(120_000L, 59),
            sample(180_000L, 80, plugged = true, status = 2),
            sample(240_000L, 81, plugged = true, status = 2),
            sample(600_000L, 50)
        ))
        assertEquals(0.01, result, 0.0001)
    }

    @Test fun ignoresInvalidAndRepeatedSoc() {
        val result = ObservedCycleMath.estimate(listOf(
            sample(60_000L, 50), sample(120_000L, 50),
            sample(180_000L, -1), sample(240_000L, 49),
            sample(300_000L, 101), sample(360_000L, 48)
        ))
        assertEquals(0.01, result, 0.0001)
    }
}
