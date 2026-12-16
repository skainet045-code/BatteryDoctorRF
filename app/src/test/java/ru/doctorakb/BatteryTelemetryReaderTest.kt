package ru.doctorakb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryTelemetryReaderTest {
    @Test
    fun treatsSamsungMilliampReadingAsMilliamp() {
        assertEquals(
            3_000.0,
            BatteryTelemetryReader.normalizeCurrentMilliAmps(3_000L, charging = true)!!,
            0.001
        )
    }

    @Test
    fun convertsMicroampReadingToMilliamp() {
        assertEquals(
            3_000.0,
            BatteryTelemetryReader.normalizeCurrentMilliAmps(3_000_000L, charging = true)!!,
            0.001
        )
    }

    @Test
    fun normalizesCurrentDirectionFromBatteryStatus() {
        assertEquals(1_800.0, BatteryTelemetryReader.normalizeCurrentMilliAmps(-1_800L, true)!!, 0.001)
        assertEquals(-1_800.0, BatteryTelemetryReader.normalizeCurrentMilliAmps(1_800L, false)!!, 0.001)
    }

    @Test
    fun explicitMicroampConfirmationOverridesMagnitudeHeuristic() {
        assertEquals(
            3.0,
            BatteryTelemetryReader.normalizeCurrentMilliAmps(
                3_000L,
                charging = true,
                forceMicroAmps = true
            )!!,
            0.001
        )
    }

    @Test
    fun computesBatterySidePowerInWatts() {
        assertEquals(
            12.0,
            BatteryTelemetryReader.powerWatts(3_000.0, 4_000),
            0.001
        )
    }

    @Test
    fun movingAverageUsesOnlyMostRecentFiveSamples() {
        assertEquals(
            4.0,
            BatteryTelemetryReader.movingAverageCurrentMilliAmps(
                listOf(100.0, 2.0, 3.0, 4.0, 5.0, 6.0)
            )!!,
            0.001
        )
    }

    @Test
    fun rejectsUnrealisticPowerProfileCapacity() {
        assertNull(BatteryCapacityProvider.validateCapacityMah(999.0))
        assertEquals(4_500, BatteryCapacityProvider.validateCapacityMah(4_500.0))
        assertNull(BatteryCapacityProvider.validateCapacityMah(15_001.0))
    }
}
