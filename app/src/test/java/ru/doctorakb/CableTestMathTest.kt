package ru.doctorakb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CableTestMathTest {
    @Test
    fun evaluatesOnlyWhenEnoughUsableSamplesExist() {
        assertNull(CableTestMath.evaluate(listOf(900.0, 1_000.0, 1_100.0), minimumSamples = 4))
        val result = CableTestMath.evaluate(
            listOf(900.0, 1_000.0, 1_100.0, 1_000.0),
            minimumSamples = 4,
            samplesPowerWatts = listOf(8.0, 9.0, 10.0, 11.0)
        )!!
        assertEquals(1_000.0, result.averageCurrentMa, 0.001)
        assertEquals(80, result.stabilityPercent)
        assertEquals(4, result.sampleCount)
        assertEquals(9.5, result.averagePowerWatts!!, 0.001)
    }

    @Test
    fun ignoresMissingAndNonPositiveSamples() {
        val result = CableTestMath.evaluate(
            listOf(Double.NaN, -1.0, 1_000.0, 1_000.0, 1_000.0),
            minimumSamples = 3
        )!!
        assertEquals(100, result.stabilityPercent)
        assertNull(CableTestMath.evaluate(listOf(Double.NaN, -1.0), minimumSamples = 1))
    }

    @Test
    fun ranksMoreStableResultsFirstAndKeepsTiesDeterministic() {
        val stable = CableTestRecord("A", "Stable", 1_800.0, 98, 30, 1L)
        val unstable = CableTestRecord("B", "Unstable", 2_000.0, 70, 30, 2L)
        val equalStabilityHigherCurrent = CableTestRecord("C", "Fast", 2_100.0, 98, 30, 3L)
        assertEquals(
            listOf("C", "A", "B"),
            CableTestMath.rank(listOf(stable, unstable, equalStabilityHigherCurrent)).map { it.id }
        )
    }

    @Test
    fun createsFallbackNameAndRetainsBatterySnapshotWhenNameIsEmpty() {
        val record = CableTestMath.createRecord(
            name = " ",
            averageCurrentMa = 1_800.0,
            stabilityPercent = 95,
            sampleCount = 30,
            recordedAt = 1_700_000_000_000L,
            averagePowerWatts = 7.2,
            batteryPercent = 63,
            batteryTemperatureC = 32.5f
        )!!
        assertEquals(true, record.name.startsWith("Замер от "))
        assertEquals(7.2, record.averagePowerWatts!!, 0.001)
        assertEquals(63, record.batteryPercent)
        assertEquals(32.5f, record.batteryTemperatureC!!, 0.001f)
    }

    @Test
    fun rejectsInvalidMeasurementValues() {
        assertNull(CableTestMath.createRecord("Cable", 0.0, 90, 30, 1L))
        assertNull(CableTestMath.createRecord("Cable", 1_000.0, 101, 30, 1L))
        assertNull(CableTestMath.createRecord("Cable", 1_000.0, 90, 30, 1L, averagePowerWatts = -1.0))
    }

    @Test
    fun keepsUserProvidedName() {
        assertEquals(
            "Cable",
            CableTestMath.createRecord(" Cable ", 1_000.0, 90, 30, 1L)!!.name
        )
    }
}
