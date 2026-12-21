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
            minimumSamples = 4
        )!!
        assertEquals(1_000.0, result.averageCurrentMa, 0.001)
        assertEquals(80, result.stabilityPercent)
        assertEquals(4, result.sampleCount)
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
    fun ranksByBatteryCurrentBeforeStabilityAndKeepsTiesDeterministic() {
        val stableButSlower = CableTestRecord("A", "Stable", 1_800.0, 98, 30, 1L)
        val fasterButLessStable = CableTestRecord("B", "Fast", 2_000.0, 70, 30, 2L)
        val equalCurrentMoreStable = CableTestRecord("C", "Stable Fast", 2_000.0, 90, 30, 3L)
        assertEquals(
            listOf("C", "B", "A"),
            CableTestMath.rank(listOf(stableButSlower, fasterButLessStable, equalCurrentMoreStable)).map { it.id }
        )
    }

    @Test
    fun comparesTwoOrMoreRepetitionsUsingMedianAndCurrentOrdering() {
        val now = 1_765_000_000_000L
        val records = listOf(
            record("Alpha", 1_800.0, 95, 50, 25.0, now - 60_000),
            record("Alpha", 1_900.0, 85, 51, 26.0, now - 30_000),
            record("Alpha", 5_000.0, 70, 52, 26.5, now - 10_000),
            record("Beta", 2_000.0, 80, 50, 25.5, now - 50_000),
            record("Beta", 2_100.0, 90, 51, 26.0, now - 20_000),
            record("Beta", 2_050.0, 85, 52, 26.5, now - 5_000)
        )
        val result = CableTestMath.compareChargeKits(records, now)!!
        assertEquals(listOf("Beta", "Alpha"), result.map { it.name })
        assertEquals(2_050.0, result.first().medianCurrentMa, 0.001)
        assertEquals(1_900.0, result.last().medianCurrentMa, 0.001)
        assertEquals(1_800.0, result.last().minCurrentMa, 0.001)
        assertEquals(5_000.0, result.last().maxCurrentMa, 0.001)
        assertEquals(3, result.first().repetitionCount)
    }

    @Test
    fun rejectsIncomparableSocOrTemperature() {
        val now = 1_765_000_000_000L
        val base = listOf(
            record("Alpha", 1_800.0, 95, 40, 25.0, now - 40_000),
            record("Alpha", 1_900.0, 95, 41, 25.5, now - 30_000),
            record("Beta", 2_000.0, 95, 50, 26.0, now - 20_000),
            record("Beta", 2_100.0, 95, 51, 26.5, now - 10_000)
        )
        assertNull(CableTestMath.compareChargeKits(base, now))
        val hot = base.map { it.copy(batteryPercent = 45) }
            .mapIndexed { index, item -> if (index == 3) item.copy(temperatureC = 29.0) else item }
        assertNull(CableTestMath.compareChargeKits(hot, now))
    }

    @Test
    fun allowsOneSavedMeasurementPerKitButRejectsSingleKitAndOldRecords() {
        val now = 1_765_000_000_000L
        val alpha1 = record("Alpha", 1_800.0, 95, 50, 25.0, now - 30_000)
        val alpha2 = record("Alpha", 1_900.0, 95, 50, 25.0, now - 20_000)
        val beta1 = record("Beta", 2_000.0, 95, 50, 25.0, now - 10_000)
        assertNull(CableTestMath.compareChargeKits(listOf(alpha1, alpha2), now))
        val oneEach = CableTestMath.compareChargeKits(listOf(alpha1, beta1), now)!!
        assertEquals(2, oneEach.size)
        assertEquals(listOf(1, 1), oneEach.map { it.repetitionCount })
        assertNull(CableTestMath.compareChargeKits(listOf(
            alpha1.copy(recordedAt = now - 3L * 60L * 60L * 1_000L),
            alpha2.copy(recordedAt = now - 3L * 60L * 60L * 1_000L),
            beta1.copy(recordedAt = now - 3L * 60L * 60L * 1_000L),
            beta1.copy(id = "B2", recordedAt = now - 3L * 60L * 60L * 1_000L + 1_000L)
        ), now))
    }

    @Test
    fun requiresComparableBatteryMetadataForEveryRepetition() {
        val now = 1_765_000_000_000L
        val records = listOf(
            record("Alpha", 1_800.0, 95, 50, 25.0, now - 40_000),
            record("Alpha", 1_900.0, 95, 50, 25.0, now - 30_000),
            record("Beta", 2_000.0, 95, 50, 25.0, now - 20_000),
            record("Beta", 2_100.0, 95, 50, 25.0, now - 10_000).copy(batteryPercent = null)
        )
        assertNull(CableTestMath.compareChargeKits(records, now))
    }

    @Test
    fun suppliesDefaultNameForEmptyNameAndRejectsInvalidResults() {
        assertEquals("Замер от ", CableTestMath.createRecord("", 1_000.0, 90, 30, 1_765_000_000_000L)?.name?.take(9))
        assertNull(CableTestMath.createRecord("Cable", 0.0, 90, 30, 1L))
        assertNull(CableTestMath.createRecord("Cable", 1_000.0, 101, 30, 1L))
        assertEquals("Cable", CableTestMath.createRecord(" Cable ", 1_000.0, 90, 30, 1L)!!.name)
    }

    private fun record(
        name: String,
        current: Double,
        stability: Int,
        soc: Int,
        temperature: Double,
        timestamp: Long
    ) = CableTestMath.createRecord(
        name, current, stability, 30, timestamp,
        id = "$name-$timestamp",
        averagePowerWatts = current / 1_000.0 * 4.0,
        batteryPercent = soc,
        temperatureC = temperature
    )!!
}
