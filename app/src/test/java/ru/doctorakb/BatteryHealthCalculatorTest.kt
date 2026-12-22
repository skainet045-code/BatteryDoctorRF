package ru.doctorakb

import org.junit.Assert.*
import org.junit.Test

class BatteryHealthCalculatorTest {
    private val longSession = BatteryChargeSessionSample(69, 95, 2_792_000L, 3_800_000L)

    @Test fun oneLongSessionProducesPreliminaryEstimate() {
        val result = BatteryHealthCalculator.estimate(listOf(longSession), null, null)!!
        assertEquals(3_876.923, result.capacityMah, 0.01)
        assertEquals(1, result.qualifiedSessions)
        assertTrue(result.isPreliminary)
    }
    @Test fun counterAndCurrentPercentProvideFallbackEstimate() {
        val result = BatteryHealthCalculator.estimate(emptyList(), 3_800_000L, 95)!!
        assertEquals(4_000.0, result.capacityMah, 0.001)
        assertEquals(0, result.qualifiedSessions)
        assertTrue(result.isPreliminary)
    }
    @Test fun threeQualifiedSessionsMarkEstimateAsHighConfidence() {
        val result = BatteryHealthCalculator.estimate(listOf(longSession, longSession, longSession), null, null)!!
        assertEquals(3, result.qualifiedSessions)
        assertFalse(result.isPreliminary)
    }
    @Test fun sessionBelowTwentyPercentDoesNotQualify() {
        assertNull(BatteryHealthCalculator.estimate(listOf(longSession.copy(endPercent = 88)), null, null))
    }
    @Test fun invalidCounterAndPercentAreRejected() {
        assertNull(BatteryHealthCalculator.estimate(emptyList(), 0L, 95))
        assertNull(BatteryHealthCalculator.estimate(emptyList(), 3_800_000L, 0))
        assertNull(BatteryHealthCalculator.estimate(emptyList(), 3_800_000L, 101))
    }
    @Test fun sessionCapacityRejectsNonPositiveOrOverflowingCounters() {
        assertNull(BatteryHealthCalculator.estimateSessionCapacityMah(
            longSession.copy(startCounterMicroAh = 0L)
        ))
        assertNull(BatteryHealthCalculator.estimateSessionCapacityMah(
            longSession.copy(startCounterMicroAh = -1L)
        ))
        assertNull(BatteryHealthCalculator.estimateSessionCapacityMah(
            longSession.copy(startCounterMicroAh = Long.MIN_VALUE, endCounterMicroAh = Long.MAX_VALUE)
        ))
    }

}
