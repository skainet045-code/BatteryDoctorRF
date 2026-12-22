package ru.doctorakb

import android.os.BatteryManager
import org.junit.Assert.assertEquals
import org.junit.Test

class BatteryTelemetryReaderTest {
    private fun reading(rawCurrent: Long?, charging: Boolean, recordedAt: Long = 1L) = BatteryReading(
        recordedAt = recordedAt,
        percent = 50,
        temperatureC = 25f,
        voltageMilliVolts = 4_000,
        currentMicroAmps = rawCurrent,
        chargeCounterMicroAh = null,
        plugged = charging,
        plugType = 0,
        batteryHealth = BatteryManager.BATTERY_HEALTH_GOOD,
        technology = null,
        status = if (charging) BatteryManager.BATTERY_STATUS_CHARGING else BatteryManager.BATTERY_STATUS_DISCHARGING
    )

    @Test
    fun fallsBackToAverageWhenNowIsZeroOrUnavailable() {
        assertEquals(420L, BatteryTelemetryReader.selectCurrentProperty(0L, 420L))
        assertEquals(-520L, BatteryTelemetryReader.selectCurrentProperty(Long.MIN_VALUE, -520L))
        assertEquals(null, BatteryTelemetryReader.selectCurrentProperty(0L, 0L))
        assertEquals(null, BatteryTelemetryReader.selectCurrentProperty(1L, Long.MIN_VALUE))
        assertEquals(300L, BatteryTelemetryReader.selectCurrentProperty(300L, 500L))
    }

    @Test
    fun smoothsLastFiveSamplesAndPreservesOemPolarity() {
        BatteryTelemetryReader.resetSmoothing()
        assertEquals(1_000.0, BatteryTelemetryReader.smooth(reading(1_000L, true)).normalizedCurrentMilliAmps!!, 0.001)
        assertEquals(1_500.0, BatteryTelemetryReader.smooth(reading(2_000L, true)).normalizedCurrentMilliAmps!!, 0.001)
        assertEquals(2_000.0, BatteryTelemetryReader.smooth(reading(3_000L, true)).normalizedCurrentMilliAmps!!, 0.001)
        assertEquals(2_500.0, BatteryTelemetryReader.smooth(reading(4_000L, true)).normalizedCurrentMilliAmps!!, 0.001)
        assertEquals(3_000.0, BatteryTelemetryReader.smooth(reading(5_000L, true)).normalizedCurrentMilliAmps!!, 0.001)
        assertEquals(4_000.0, BatteryTelemetryReader.smooth(reading(6_000L, true)).normalizedCurrentMilliAmps!!, 0.001)
        assertEquals(-6_000.0, BatteryTelemetryReader.smooth(reading(-6_000L, false)).normalizedCurrentMilliAmps!!, 0.001)
    }

    @Test
    fun calculatesPowerFromMilliampMagnitude() {
        BatteryTelemetryReader.resetSmoothing()
        val value = BatteryTelemetryReader.smooth(reading(3_000L, true))
        assertEquals(12.0, value.powerWatts!!, 0.001)
    }
    @Test
    fun unavailableCurrentClearsSmoothingWindow() {
        BatteryTelemetryReader.resetSmoothing()
        BatteryTelemetryReader.smooth(reading(1_000L, true, recordedAt = 1_000L))
        BatteryTelemetryReader.smooth(reading(null, true, recordedAt = 2_000L))
        val recovered = BatteryTelemetryReader.smooth(reading(3_000L, true, recordedAt = 3_000L))
        assertEquals(3_000.0, recovered.normalizedCurrentMilliAmps!!, 0.001)
    }

    @Test
    fun longGapClearsOldCurrentSamples() {
        BatteryTelemetryReader.resetSmoothing()
        BatteryTelemetryReader.smooth(reading(1_000L, true, recordedAt = 1_000L))
        val afterGap = BatteryTelemetryReader.smooth(
            reading(3_000L, true, recordedAt = 1_000L + 5 * 60_000L + 1L)
        )
        assertEquals(3_000.0, afterGap.normalizedCurrentMilliAmps!!, 0.001)
    }

    @Test
    fun skipsImplausibleCurrentNowAndUsesValidAverageFallback() {
        assertEquals(420L, BatteryTelemetryReader.selectCurrentProperty(Long.MAX_VALUE, 420L))
        assertEquals(null, BatteryTelemetryReader.selectCurrentProperty(Long.MAX_VALUE, null))
    }

}
