package ru.doctorakb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsbTesterMeasurementTest {
    @Test
    fun calculatesUsbPowerFromExternalMeterReadings() {
        val record = UsbTesterMeasurement.create(
            adapterName = "PD adapter",
            cableName = "USB-C cable",
            voltageV = 9.0,
            currentA = 2.0,
            recordedAt = 1_765_000_000_000L
        )!!
        assertEquals(18.0, record.powerW, 0.0001)
        assertEquals("PD adapter", record.adapterName)
        assertEquals("USB-C cable", record.cableName)
    }

    @Test
    fun rejectsMissingNamesAndOutOfRangeMeasurements() {
        val time = 1_765_000_000_000L
        assertNull(UsbTesterMeasurement.create("", "Cable", 5.0, 1.0, time))
        assertNull(UsbTesterMeasurement.create("Adapter", " ", 5.0, 1.0, time))
        assertNull(UsbTesterMeasurement.create("Adapter", "Cable", 0.0, 1.0, time))
        assertNull(UsbTesterMeasurement.create("Adapter", "Cable", 51.0, 1.0, time))
        assertNull(UsbTesterMeasurement.create("Adapter", "Cable", 5.0, 0.0, time))
        assertNull(UsbTesterMeasurement.create("Adapter", "Cable", 5.0, 20.1, time))
        assertNull(UsbTesterMeasurement.create("Adapter", "Cable", Double.NaN, 1.0, time))
    }
}
