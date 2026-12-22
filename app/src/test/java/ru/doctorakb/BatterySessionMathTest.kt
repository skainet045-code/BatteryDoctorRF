package ru.doctorakb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatterySessionMathTest {
    @Test
    fun estimatesFullCapacityFromCounterDeltaAndSocDelta() {
        assertEquals(
            3_000.0,
            BatterySessionMath.estimateCapacityMah(
                startChargeCounterMicroAh = 1_000_000L,
                endChargeCounterMicroAh = 1_600_000L,
                startPercent = 50,
                endPercent = 70
            )!!,
            0.001
        )
    }

    @Test
    fun refusesSmallSocChanges() {
        assertNull(
            BatterySessionMath.estimateCapacityMah(1_000_000L, 1_190_000L, 50, 69)
        )
    }

    @Test
    fun estimatesCapacityFromTwentySixPointLongSession() {
        assertEquals(3_876.9230769, BatterySessionMath.estimateCapacityMah(2_792_000L, 3_800_000L, 69, 95)!!, 0.001)
    }

    @Test
    fun refusesMissingOrDecreasingChargeCounter() {
        assertNull(BatterySessionMath.estimateCapacityMah(null, 1_300_000L, 50, 60))
        assertNull(BatterySessionMath.estimateCapacityMah(1_300_000L, 1_000_000L, 50, 60))
    }

    @Test
    fun healthPercentUsesConfiguredDesignCapacityAndClampsToOneHundred() {
        assertEquals(90, BatterySessionMath.healthPercent(4_500.0, 5_000))
        assertEquals(100, BatterySessionMath.healthPercent(5_500.0, 5_000))
        assertNull(BatterySessionMath.healthPercent(4_500.0, null))
    }
    @Test
    fun rejectsNonPositiveAndImplausibleChargeCounters() {
        assertNull(BatterySessionMath.estimateCapacityMah(0L, 1_000_000L, 50, 80))
        assertNull(BatterySessionMath.estimateCapacityMah(-1L, 1_000_000L, 50, 80))
        assertNull(BatterySessionMath.estimateCapacityMah(1_000_000L, Long.MAX_VALUE, 50, 80))
    }

}
