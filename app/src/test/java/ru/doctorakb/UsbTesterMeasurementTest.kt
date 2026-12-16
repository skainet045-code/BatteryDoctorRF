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
    
    @Test
    fun comparesAdapterOutputAndCableEndAtSimilarLoad() {
        val adapter = UsbTesterMeasurement.create(
            "PD adapter", "USB-C cable", 9.0, 2.0, 1_765_000_000_000L,
            measurementPoint = UsbMeasurementPoint.ADAPTER_OUTPUT
        )!!
        val cableEnd = UsbTesterMeasurement.create(
            "PD adapter", "USB-C cable", 8.7, 2.02, 1_765_000_060_000L,
            measurementPoint = UsbMeasurementPoint.CABLE_END
        )!!
        val result = UsbTesterMeasurement.compare(listOf(cableEnd, adapter))!!
        assertEquals(0.3, result.voltageDropV, 0.0001)
        assertEquals(3.3333, result.voltageDropPercent, 0.001)
        assertEquals(149.2537, result.estimatedResistanceMilliOhms!!, 0.001)
        assertEquals(0.603, result.estimatedLossWatts!!, 0.0001)
    }

    @Test
    fun comparisonRequiresSameAdapterCableAndMeasurementsWithinThirtyMinutes() {
        val baseTime = 1_765_000_000_000L
        val adapter = UsbTesterMeasurement.create(
            "PD adapter", "USB-C cable", 9.0, 2.0, baseTime,
            measurementPoint = UsbMeasurementPoint.ADAPTER_OUTPUT
        )!!
        val otherAdapter = UsbTesterMeasurement.create(
            "Other adapter", "USB-C cable", 8.8, 2.0, baseTime + 60_000,
            measurementPoint = UsbMeasurementPoint.CABLE_END
        )!!
        val otherCable = UsbTesterMeasurement.create(
            "PD adapter", "Other cable", 8.8, 2.0, baseTime + 60_000,
            measurementPoint = UsbMeasurementPoint.CABLE_END
        )!!
        val tooLate = UsbTesterMeasurement.create(
            "PD adapter", "USB-C cable", 8.8, 2.0, baseTime + 30 * 60 * 1000L + 1,
            measurementPoint = UsbMeasurementPoint.CABLE_END
        )!!
        assertNull(UsbTesterMeasurement.compare(listOf(adapter, otherAdapter)))
        assertNull(UsbTesterMeasurement.compare(listOf(adapter, otherCable)))
        assertNull(UsbTesterMeasurement.compare(listOf(adapter, tooLate)))
    }

    @Test
    fun preservesNegativeVoltageDifferenceForUnexpectedReadings() {
        val adapter = UsbTesterMeasurement.create(
            "PD adapter", "USB-C cable", 8.8, 2.0, 1_765_000_000_000L,
            measurementPoint = UsbMeasurementPoint.ADAPTER_OUTPUT
        )!!
        val cableEnd = UsbTesterMeasurement.create(
            "PD adapter", "USB-C cable", 9.0, 2.0, 1_765_000_060_000L,
            measurementPoint = UsbMeasurementPoint.CABLE_END
        )!!
        val result = UsbTesterMeasurement.compare(listOf(adapter, cableEnd))!!
        assertEquals(-0.2, result.voltageDropV, 0.0001)
        assertNull(result.estimatedResistanceMilliOhms)
        assertNull(result.estimatedLossWatts)
    }

    @Test
    fun doesNotCompareDifferentLoadsOrUnspecifiedPoints() {
        val adapter = UsbTesterMeasurement.create(
            "PD adapter", "USB-C cable", 9.0, 2.0, 1_765_000_000_000L,
            measurementPoint = UsbMeasurementPoint.ADAPTER_OUTPUT
        )!!
        val mismatchedLoad = UsbTesterMeasurement.create(
            "PD adapter", "USB-C cable", 8.7, 3.0, 1_765_000_060_000L,
            measurementPoint = UsbMeasurementPoint.CABLE_END
        )!!
        val unspecified = UsbTesterMeasurement.create(
            "PD adapter", "USB-C cable", 8.7, 2.0, 1_765_000_060_000L
        )!!
        assertNull(UsbTesterMeasurement.compare(listOf(adapter, mismatchedLoad)))
        assertNull(UsbTesterMeasurement.compare(listOf(adapter, unspecified)))
    }
}
