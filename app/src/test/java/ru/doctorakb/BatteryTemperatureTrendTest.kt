package ru.doctorakb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryTemperatureTrendTest {
    private fun sample(time: Long, temperature: Float?) = BatteryReading(
        recordedAt = time, percent = 50, temperatureC = temperature,
        voltageMilliVolts = 4_000, currentMicroAmps = 1_000_000L,
        chargeCounterMicroAh = 2_000_000L, plugged = true, plugType = 1,
        batteryHealth = 2, technology = "Li-ion",
        status = android.os.BatteryManager.BATTERY_STATUS_CHARGING
    )

    @Test fun reportsRisingTemperatureFromRealSamples() {
        val result = BatteryTemperatureTrend.assess(
            listOf(sample(60_000L, 30f), sample(120_000L, 31f), sample(180_000L, 32f)),
            180_000L
        )!!
        assertEquals(2.0, result.deltaC, 0.001)
        assertEquals("Нагревается", result.label)
        assertEquals(3, result.sampleCount)
    }

    @Test fun reportsCoolingAndStableTrends() {
        val cooling = BatteryTemperatureTrend.assess(
            listOf(sample(60_000L, 34f), sample(120_000L, 33f), sample(180_000L, 32f)), 180_000L
        )!!
        assertEquals("Остывает", cooling.label)
        val stable = BatteryTemperatureTrend.assess(
            listOf(sample(60_000L, 32f), sample(120_000L, 32.2f), sample(180_000L, 32.1f)), 180_000L
        )!!
        assertEquals("Почти без изменений", stable.label)
    }

    @Test fun rejectsSparseStaleDuplicateAndMissingSamples() {
        assertNull(BatteryTemperatureTrend.assess(listOf(sample(10L, 30f), sample(20L, 31f)), 20L))
        assertNull(BatteryTemperatureTrend.assess(listOf(sample(1L, 30f), sample(60_001L, 31f), sample(120_001L, 32f)), 300_000L))
        assertNull(BatteryTemperatureTrend.assess(listOf(sample(60_000L, 30f), sample(60_000L, 31f), sample(60_000L, 32f)), 60_000L))
        assertNull(BatteryTemperatureTrend.assess(listOf(sample(60_000L, null), sample(120_000L, 31f), sample(180_000L, 32f)), 180_000L))
    }
}
