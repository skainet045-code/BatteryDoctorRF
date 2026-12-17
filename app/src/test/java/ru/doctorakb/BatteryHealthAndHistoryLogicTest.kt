package ru.doctorakb

import android.os.BatteryManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryHealthAndHistoryLogicTest {
    private fun reading(
        currentMa: Long,
        voltageMv: Int = 4_200,
        temperatureC: Float = 30f,
        status: Int = BatteryManager.BATTERY_STATUS_CHARGING,
        plugType: Int = BatteryManager.BATTERY_PLUGGED_AC
    ) = BatteryReading(
        recordedAt = 1_000L,
        percent = 50,
        temperatureC = temperatureC,
        voltageMilliVolts = voltageMv,
        currentMicroAmps = currentMa,
        chargeCounterMicroAh = 2_000_000L,
        plugged = plugType != 0,
        plugType = plugType,
        batteryHealth = BatteryManager.BATTERY_HEALTH_GOOD,
        technology = "Li-ion",
        status = status
    )

    @Test
    fun sessionExtremaUseSignedCurrentAndRealVoltageAndTemperature() {
        val result = BatteryHealthAndHistoryLogic.sessionExtrema(
            listOf(
                reading(1_200L, 4_200, 31f),
                reading(-350L, 3_900, 29f, BatteryManager.BATTERY_STATUS_DISCHARGING, 0),
                reading(900L, 4_300, 34f)
            )
        )
        assertEquals(-350.0, result.minCurrentMa!!, 0.001)
        assertEquals(1_200.0, result.maxCurrentMa!!, 0.001)
        assertEquals(3.9, result.minVoltageV!!, 0.001)
        assertEquals(4.3, result.maxVoltageV!!, 0.001)
        assertEquals(29.0, result.minTemperatureC!!, 0.001)
        assertEquals(34.0, result.maxTemperatureC!!, 0.001)
    }

    @Test
    fun chargerClassificationUsesWirelessAndBatteryPowerThresholds() {
        assertEquals(
            ChargerKind.WIRELESS,
            BatteryHealthAndHistoryLogic.chargerKind(
                reading(2_000L, plugType = BatteryManager.BATTERY_PLUGGED_WIRELESS)
            )
        )
        assertEquals(
            ChargerKind.FAST,
            BatteryHealthAndHistoryLogic.chargerKind(reading(3_000L))
        )
        assertEquals(
            ChargerKind.AC,
            BatteryHealthAndHistoryLogic.chargerKind(reading(1_000L))
        )
        assertEquals(
            ChargerKind.AC,
            BatteryHealthAndHistoryLogic.chargerKind(reading(1_000L).copy(currentMicroAmps = null))
        )
        assertEquals(
            ChargerKind.AC,
            BatteryHealthAndHistoryLogic.chargerKind(reading(-3_000L))
        )
        assertEquals(
            ChargerKind.UNKNOWN,
            BatteryHealthAndHistoryLogic.chargerKind(reading(-3_000L, plugType = BatteryManager.BATTERY_PLUGGED_USB))
        )
        assertEquals(
            ChargerKind.SLOW_USB,
            BatteryHealthAndHistoryLogic.chargerKind(
                reading(500L, plugType = BatteryManager.BATTERY_PLUGGED_USB)
            )
        )
        assertFalse(ChargerKind.SLOW_USB.label.contains("кабель", ignoreCase = true))
    }


    @Test
    fun chargerClassificationRequiresActiveChargingStatus() {
        assertEquals(ChargerKind.FULL, BatteryHealthAndHistoryLogic.chargerKind(
            reading(3_000L, status = BatteryManager.BATTERY_STATUS_FULL)
        ))
        assertEquals(ChargerKind.PAUSED, BatteryHealthAndHistoryLogic.chargerKind(
            reading(3_000L, status = BatteryManager.BATTERY_STATUS_NOT_CHARGING)
        ))
        assertEquals(ChargerKind.UNKNOWN, BatteryHealthAndHistoryLogic.chargerKind(
            reading(3_000L, status = BatteryManager.BATTERY_STATUS_DISCHARGING)
        ))
        assertEquals(ChargerKind.UNKNOWN, BatteryHealthAndHistoryLogic.chargerKind(
            reading(3_000L, status = BatteryManager.BATTERY_STATUS_UNKNOWN)
        ))
    }

    @Test
    fun chargeForecastAppliesCvSlowdownOnlyAboveEightyPercent() {
        assertEquals(
            15L,
            BatteryHealthAndHistoryLogic.minutesToTarget(75, 80, 5_000.0, 1_000.0)
        )
        assertEquals(
            124L,
            BatteryHealthAndHistoryLogic.minutesToTarget(75, 100, 5_000.0, 1_000.0)
        )
        assertEquals(
            55L,
            BatteryHealthAndHistoryLogic.minutesToTarget(90, 100, 5_000.0, 1_000.0)
        )
        assertNull(BatteryHealthAndHistoryLogic.minutesToTarget(80, 80, 5_000.0, 1_000.0))
        assertNull(BatteryHealthAndHistoryLogic.minutesToTarget(50, 100, 5_000.0, null))
    }

    @Test
    fun dischargeForecastUsesChargeCounterAndAbsoluteAverageCurrent() {
        assertEquals(
            240L,
            BatteryHealthAndHistoryLogic.minutesRemaining(2_000_000L, -500.0)
        )
        assertNull(BatteryHealthAndHistoryLogic.minutesRemaining(0L, 500.0))
        assertNull(BatteryHealthAndHistoryLogic.minutesRemaining(2_000_000L, 0.0))
    }

    @Test
    fun adapterAssessmentAcceptsStableOutputAcrossDifferentLoads() {
        val base = 1_765_000_000_000L
        val readings = listOf(
            UsbTesterMeasurement.create("PD 30W", "direct meter", 5.05, 1.0, base, measurementPoint = UsbMeasurementPoint.ADAPTER_OUTPUT)!!,
            UsbTesterMeasurement.create("PD 30W", "direct meter", 5.00, 2.0, base + 60_000, measurementPoint = UsbMeasurementPoint.ADAPTER_OUTPUT)!!,
            UsbTesterMeasurement.create("PD 30W", "direct meter", 4.96, 3.0, base + 120_000, measurementPoint = UsbMeasurementPoint.ADAPTER_OUTPUT)!!
        )
        val result = BatteryHealthAndHistoryLogic.assessUsbAdapter(readings)!!
        assertEquals(3, result.sampleCount)
        assertEquals(4.96, result.minVoltageV, 0.001)
        assertEquals(5.05, result.maxVoltageV, 0.001)
        assertEquals(2.0, result.currentRangeA, 0.001)
        assertTrue(result.verdict.contains("Стабильное"))
    }

    @Test
    fun adapterAssessmentFlagsLargeVoltageVariation() {
        val base = 1_765_000_000_000L
        val readings = listOf(
            UsbTesterMeasurement.create("Adapter", "direct", 5.2, 1.0, base, measurementPoint = UsbMeasurementPoint.ADAPTER_OUTPUT)!!,
            UsbTesterMeasurement.create("Adapter", "direct", 4.9, 2.0, base + 1_000, measurementPoint = UsbMeasurementPoint.ADAPTER_OUTPUT)!!,
            UsbTesterMeasurement.create("Adapter", "direct", 4.6, 3.0, base + 2_000, measurementPoint = UsbMeasurementPoint.ADAPTER_OUTPUT)!!
        )
        val result = BatteryHealthAndHistoryLogic.assessUsbAdapter(readings)!!
        assertTrue(result.voltageVariationPercent > 5.0)
        assertTrue(result.verdict.contains("нестабильность"))
    }

    @Test
    fun adapterAssessmentRequiresThreeReadingsAndMeaningfulLoadRange() {
        val base = 1_765_000_000_000L
        val first = UsbTesterMeasurement.create("Adapter", "direct", 5.0, 1.0, base, measurementPoint = UsbMeasurementPoint.ADAPTER_OUTPUT)!!
        val second = UsbTesterMeasurement.create("Adapter", "direct", 5.0, 1.1, base + 1_000, measurementPoint = UsbMeasurementPoint.ADAPTER_OUTPUT)!!
        val third = UsbTesterMeasurement.create("Adapter", "direct", 5.0, 1.2, base + 2_000, measurementPoint = UsbMeasurementPoint.ADAPTER_OUTPUT)!!
        assertNull(BatteryHealthAndHistoryLogic.assessUsbAdapter(listOf(first, second)))
        assertNull(BatteryHealthAndHistoryLogic.assessUsbAdapter(listOf(first, second, third)))
    }
    @Test
    fun usbAssessmentCalculatesVoltageDropWattsPercentAndVerdict() {
        val adapter = UsbTesterMeasurement.create(
            "Адаптер 20W", "Кабель C-C", 5.0, 2.0, 10_000L,
            measurementPoint = UsbMeasurementPoint.ADAPTER_OUTPUT
        )!!
        val cableEnd = UsbTesterMeasurement.create(
            "Адаптер 20W", "Кабель C-C", 4.8, 2.0, 11_000L,
            measurementPoint = UsbMeasurementPoint.CABLE_END
        )!!
        val result = BatteryHealthAndHistoryLogic.assessUsbCable(listOf(adapter, cableEnd))!!
        assertEquals(0.2, result.voltageDropV, 0.001)
        assertEquals(0.4, result.powerLossW, 0.001)
        assertEquals(4.0, result.powerLossPercent, 0.001)
        assertTrue(result.verdict.isNotBlank())
    }

    @Test
    fun usbAssessmentRejectsIncomparableAndNegativeDropPairs() {
        val adapter = UsbTesterMeasurement.create(
            "A", "C", 4.8, 2.0, 10_000L,
            measurementPoint = UsbMeasurementPoint.ADAPTER_OUTPUT
        )!!
        val cableEnd = UsbTesterMeasurement.create(
            "A", "C", 5.0, 2.0, 11_000L,
            measurementPoint = UsbMeasurementPoint.CABLE_END
        )!!
        assertNull(BatteryHealthAndHistoryLogic.assessUsbCable(listOf(adapter, cableEnd)))
    }
}
