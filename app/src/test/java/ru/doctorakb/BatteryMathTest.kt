package ru.doctorakb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryMathTest {
    @Test
    fun usedCyclesTreatsTwentyPercentChargeAsOneTenthCycle() {
        assertEquals(0.10, BatteryMath.usedCycles(80, 100), 0.0001)
    }

    @Test
    fun weightedWearMatchesArchiveExampleForEightyToOneHundred() {
        assertEquals(0.75, BatteryMath.weightedWear(80, 100), 0.0001)
    }

    @Test
    fun weightedWearUsesAllFourStateOfChargeBands() {
        assertEquals(1.30, BatteryMath.weightedWear(0, 100), 0.0001)
    }

    @Test
    fun partialMiddleBandUsesTwoTimesWeight() {
        assertEquals(0.30, BatteryMath.weightedWear(50, 80), 0.0001)
    }

    @Test
    fun upperStateOfChargeBandsHaveTheirOwnWearWeights() {
        assertEquals(0.25, BatteryMath.weightedWear(80, 90), 0.0001)
        assertEquals(0.50, BatteryMath.weightedWear(90, 100), 0.0001)
    }

    @Test
    fun noChargeAddsNoCyclesOrWear() {
        assertEquals(0.0, BatteryMath.usedCycles(45, 45), 0.0001)
        assertEquals(0.0, BatteryMath.weightedWear(45, 45), 0.0001)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDescendingChargeRange() {
        BatteryMath.weightedWear(80, 40)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPercentAboveOneHundred() {
        BatteryMath.usedCycles(80, 101)
    }

    @Test
    fun calculatesBatterySidePowerFromCurrentAndVoltage() {
        assertEquals(8_000L, BatteryMath.powerMilliWatts(2_000_000L, 4_000))
    }

    @Test
    fun powerIsUnavailableWhenCurrentOrVoltageIsInvalid() {
        assertNull(BatteryMath.powerMilliWatts(Long.MIN_VALUE, 4_000))
        assertNull(BatteryMath.powerMilliWatts(2_000_000L, 0))
    }
}
