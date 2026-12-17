package ru.doctorakb

import android.os.BatteryManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeMeterParityMathTest {
    private fun sample(
        at: Long,
        percent: Int = 50,
        temperature: Float? = 30f,
        status: Int = BatteryManager.BATTERY_STATUS_DISCHARGING,
        plugged: Boolean = false
    ) = BatteryReading(
        recordedAt = at,
        percent = percent,
        temperatureC = temperature,
        voltageMilliVolts = 3_900,
        currentMicroAmps = -500_000L,
        chargeCounterMicroAh = 2_000_000L,
        plugged = plugged,
        plugType = 0,
        batteryHealth = BatteryManager.BATTERY_HEALTH_GOOD,
        technology = "Li-ion",
        status = status
    )

    @Test
    fun temperatureTrendDetectsWarmingAcrossThreeMinuteWindow() {
        val now = 1_000_000L
        val readings = listOf(
            sample(now - 150_000, temperature = 30f),
            sample(now - 100_000, temperature = 30.5f),
            sample(now - 50_000, temperature = 31f),
            sample(now, temperature = 31.5f)
        )
        val result = TemperatureTrendMath.evaluate(readings, now)!!
        assertEquals(TemperatureTrendDirection.WARMING, result.direction)
        assertTrue(result.changeC > 1.0)
    }

    @Test
    fun temperatureTrendDetectsCoolingAndStableValues() {
        val now = 1_000_000L
        val cooling = listOf(
            sample(now - 150_000, temperature = 34f),
            sample(now - 100_000, temperature = 33.5f),
            sample(now - 50_000, temperature = 33f),
            sample(now, temperature = 32.5f)
        )
        assertEquals(TemperatureTrendDirection.COOLING, TemperatureTrendMath.evaluate(cooling, now)!!.direction)
        val stable = cooling.map { it.copy(temperatureC = 33f) }
        assertEquals(TemperatureTrendDirection.STABLE, TemperatureTrendMath.evaluate(stable, now)!!.direction)
    }

    @Test
    fun temperatureTrendRejectsSparseCoverageAndMissingSensors() {
        val now = 1_000_000L
        assertNull(TemperatureTrendMath.evaluate(listOf(
            sample(now - 30_000), sample(now)
        ), now))
        assertNull(TemperatureTrendMath.evaluate(listOf(
            sample(now - 150_000), sample(now - 100_000, temperature = null),
            sample(now - 50_000), sample(now)
        ), now))
        assertNull(TemperatureTrendMath.evaluate(listOf(
            sample(now - 150_000), sample(now - 10_000), sample(now)
        ), now))
    }

    @Test
    fun observedCyclesCountOnlyRealDischargeDropsWithoutInterpolation() {
        val now = 1_000_000L
        val readings = listOf(
            sample(now - 180_000, percent = 80),
            sample(now - 120_000, percent = 75),
            sample(now - 60_000, percent = 70),
            sample(now, percent = 65)
        )
        val result = ObservedCycleMath.estimate(readings, now)!!
        assertEquals(0.15, result.lowerBoundCycles, 0.0001)
        assertEquals(15.0, result.observedDischargePercent, 0.001)
        assertTrue(result.sampleCount >= 4)
    }

    @Test
    fun observedCyclesIgnoreChargingIntervalsAndLongGaps() {
        val now = 1_000_000L
        val readings = listOf(
            sample(now - 300_000, percent = 80),
            sample(now - 240_000, percent = 70),
            sample(now - 180_000, percent = 60, status = BatteryManager.BATTERY_STATUS_CHARGING, plugged = true),
            sample(now - 120_000, percent = 50),
            sample(now - 10_000, percent = 40)
        )
        val result = ObservedCycleMath.estimate(readings, now)!!
        assertEquals(0.2, result.lowerBoundCycles, 0.0001)
    }

    @Test
    fun observedCyclesRejectInvalidOrInsufficientSamples() {
        val now = 1_000_000L
        assertNull(ObservedCycleMath.estimate(listOf(
            sample(now - 60_000, percent = 80), sample(now, percent = 79)
        ), now))
        assertNull(ObservedCycleMath.estimate(listOf(
            sample(now - 300_000, percent = 80), sample(now, percent = 60)
        ), now))
    }

    @Test
    fun chargerKindDoesNotCallIdleOrFullBatteryFastCharging() {
        val base = sample(10_000L, status = BatteryManager.BATTERY_STATUS_CHARGING, plugged = true)
            .copy(plugType = BatteryManager.BATTERY_PLUGGED_AC, currentMicroAmps = 5_000_000L)
        assertEquals(ChargerKind.FAST, BatteryHealthAndHistoryLogic.chargerKind(base))
        assertEquals(
            ChargerKind.FULL,
            BatteryHealthAndHistoryLogic.chargerKind(base.copy(status = BatteryManager.BATTERY_STATUS_FULL))
        )
        assertEquals(
            ChargerKind.CONNECTED_IDLE,
            BatteryHealthAndHistoryLogic.chargerKind(base.copy(status = BatteryManager.BATTERY_STATUS_NOT_CHARGING))
        )
        assertEquals(
            ChargerKind.DISCHARGING,
            BatteryHealthAndHistoryLogic.chargerKind(base.copy(plugged = false, plugType = 0, status = BatteryManager.BATTERY_STATUS_DISCHARGING))
        )
    }

    @Test
    fun diagnosticReportContainsOnlyExplicitlyApprovedFields() {
        val report = BatteryDiagnosticReportBuilder.build(
            BatteryDiagnosticSnapshot(
                manufacturer = "Samsung",
                model = "SM-A155F",
                androidRelease = "15",
                sdkInt = 35,
                appVersion = "1.0.0",
                monitoringEnabled = true,
                batterySensorAvailable = true,
                currentAvailable = false,
                voltageAvailable = true,
                temperatureAvailable = true,
                chargeCounterAvailable = false
            )
        )
        assertTrue(report.contains("Samsung"))
        assertTrue(report.contains("SM-A155F"))
        assertTrue(report.contains("Мониторинг включён"))
        assertFalse(report.contains("ANDROID_ID"))
        assertFalse(report.contains("serial"))
        assertFalse(report.contains("latitude"))
        assertFalse(report.contains("IMEI"))
    }
}
