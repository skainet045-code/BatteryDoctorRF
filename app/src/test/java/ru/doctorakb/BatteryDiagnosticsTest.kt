package ru.doctorakb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryDiagnosticsTest {
    @Test
    fun normalizesMicroampsToMilliampsAndChargingPolarity() {
        assertEquals(2_450.0, BatteryDiagnostics.normalizeCurrentMilliAmps(2_450_000L, true)!!, 0.001)
        assertEquals(-2_450.0, BatteryDiagnostics.normalizeCurrentMilliAmps(-2_450_000L, false)!!, 0.001)
    }

    @Test
    fun interpretsSmallMagnitudeAsMilliAmpsAndLargeMagnitudeAsMicroAmps() {
        assertEquals(3_000.0, BatteryDiagnostics.normalizeCurrentMilliAmps(3_000L, true)!!, 0.001)
        assertEquals(-3_000.0, BatteryDiagnostics.normalizeCurrentMilliAmps(-3_000L, false)!!, 0.001)
        assertEquals(2_450.0, BatteryDiagnostics.normalizeCurrentMilliAmps(2_450_000L, true)!!, 0.001)
    }

    @Test
    fun autoUsesFifteenThousandBoundaryForMilliampVsMicroamp() {
        assertEquals(15_000.0, BatteryTelemetryManager.toMilliAmps(15_000L, CurrentUnit.AUTO)!!, 0.001)
        assertEquals(15_000.0, BatteryDiagnostics.normalizeCurrentMilliAmps(15_000L, true, unit = CurrentUnit.AUTO)!!, 0.001)
        assertEquals(15.001, BatteryDiagnostics.normalizeCurrentMilliAmps(15_001L, true, unit = CurrentUnit.AUTO)!!, 0.001)
        assertEquals(-1_362.0, BatteryDiagnostics.normalizeCurrentMilliAmps(-1_362L, false)!!, 0.001)
    }

    @Test
    fun samsungCurrentAndVoltageProduceElevenWatts() {
        val currentMa = BatteryDiagnostics.normalizeCurrentMilliAmps(2_636L, true)!!
        assertEquals(11.218344, BatteryDiagnostics.powerWatts(currentMa, 4_256)!!, 0.001)
    }

    @Test
    fun manualPolarityInversionIsAppliedAfterNormalization() {
        assertEquals(-1_000.0, BatteryDiagnostics.normalizeCurrentMilliAmps(1_000_000L, true, true)!!, 0.001)
        assertEquals(1_000.0, BatteryDiagnostics.normalizeCurrentMilliAmps(-1_000_000L, false, true)!!, 0.001)
    }

    @Test
    fun manualCurrentUnitsOverrideAutomaticMagnitudeHeuristic() {
        assertEquals(3.0, BatteryDiagnostics.normalizeCurrentMilliAmps(3_000L, true, unit = CurrentUnit.MICROAMPS)!!, 0.001)
        assertEquals(3_000.0, BatteryDiagnostics.normalizeCurrentMilliAmps(3_000L, true, unit = CurrentUnit.MILLIAMPS)!!, 0.001)
        assertEquals(3_000.0, BatteryDiagnostics.normalizeCurrentMilliAmps(3_000L, true, unit = CurrentUnit.AUTO)!!, 0.001)
        assertEquals(2.45, BatteryDiagnostics.normalizeCurrentMilliAmps(2_450L, true, unit = CurrentUnit.MICROAMPS)!!, 0.001)
    }

    @Test
    fun unavailableCurrentRemainsUnavailable() {
        assertNull(BatteryDiagnostics.normalizeCurrentMilliAmps(null, true))
        assertNull(BatteryDiagnostics.normalizeCurrentMilliAmps(Long.MIN_VALUE, true))
    }

    @Test
    fun averagesValidMicroampSamplesInMilliamps() {
        assertEquals(1_500.0, BatteryDiagnostics.averageCurrentMilliAmps(listOf(1_000_000L, 2_000_000L, Long.MIN_VALUE))!!, 0.001)
        assertNull(BatteryDiagnostics.averageCurrentMilliAmps(listOf(Long.MIN_VALUE)))
    }

    @Test
    fun calculatesBatterySideWatts() {
        assertEquals(7.8, BatteryDiagnostics.powerWatts(2_000.0, 3_900)!!, 0.001)
        assertNull(BatteryDiagnostics.powerWatts(null, 3_900))
        assertNull(BatteryDiagnostics.powerWatts(2_000.0, 0))
    }

    @Test
    fun zeroOrNearZeroCurrentDoesNotPretendToMeasureZeroWatts() {
        assertNull(BatteryDiagnostics.powerWatts(0.0, 4_200))
        assertNull(BatteryDiagnostics.powerWatts(0.5, 4_200))
        assertEquals(0.0042, BatteryDiagnostics.powerWatts(1.0, 4_200)!!, 0.0001)
    }

    @Test
    fun signedPowerUsesCurrentDirectionAndRejectsZeroSensorValue() {
        assertEquals(11.218344, BatteryDiagnostics.signedPowerWatts(2_636.0, 4_256)!!, 0.001)
        assertEquals(-1.391385, BatteryDiagnostics.signedPowerWatts(-327.0, 4_255)!!, 0.001)
        assertNull(BatteryDiagnostics.signedPowerWatts(0.0, 4_255))
        assertNull(BatteryDiagnostics.signedPowerWatts(null, 4_255))
    }

    @Test
    fun dualCellModeDoublesOnlyAValidCapacity() {
        assertEquals(10_000.0, BatteryDiagnostics.effectiveCapacityMah(5_000.0, true)!!, 0.001)
        assertEquals(5_000.0, BatteryDiagnostics.effectiveCapacityMah(5_000.0, false)!!, 0.001)
        assertNull(BatteryDiagnostics.effectiveCapacityMah(null, true))
    }

    @Test
    fun estimatesTimeToEightyAndOneHundredPercent() {
        assertEquals(60L, BatteryDiagnostics.minutesToTarget(60, 80, 5_000.0, 1_000.0))
        assertEquals(120L, BatteryDiagnostics.minutesToTarget(60, 100, 5_000.0, 1_000.0))
    }

    @Test
    fun timeEstimateIsUnavailableWithoutChargingCurrentOrValidTarget() {
        assertNull(BatteryDiagnostics.minutesToTarget(80, 100, 5_000.0, null))
        assertNull(BatteryDiagnostics.minutesToTarget(80, 80, 5_000.0, 1_000.0))
        assertNull(BatteryDiagnostics.minutesToTarget(80, 100, 5_000.0, -1.0))
    }

    @Test
    fun stabilityScoreRewardsConsistentCurrent() {
        assertEquals(100, BatteryDiagnostics.currentStabilityPercent(listOf(1_000.0, 1_000.0, 1_000.0)))
        assertEquals(0, BatteryDiagnostics.currentStabilityPercent(listOf(1_000.0, 3_000.0)))
        assertEquals(50, BatteryDiagnostics.currentStabilityPercent(listOf(1_500.0, 2_500.0)))
        assertNull(BatteryDiagnostics.currentStabilityPercent(listOf(1_000.0)))
    }
    @Test
    fun rejectsImplausibleRawCurrentSensorValues() {
        assertNull(BatteryTelemetryManager.toMilliAmps(Long.MAX_VALUE))
        assertNull(BatteryTelemetryManager.toMilliAmps(20_000_001L))
        assertEquals(20_000.0, BatteryTelemetryManager.toMilliAmps(20_000_000L)!!, 0.001)
    }

}
