package ru.doctorakb

import org.junit.Assert.assertEquals
import org.junit.Test

class IdleDrainSessionTest {
    @Test
    fun durationIsMeasuredInWholeMinutes() {
        val session = IdleDrainSession(
            startedAt = 1_000_000L,
            endedAt = 1_180_000L,
            startPercent = 80,
            endPercent = 77,
            sampleCount = 4
        )

        assertEquals(3L, session.durationMinutes)
    }

    @Test
    fun drainRateUsesPercentagePointsPerHour() {
        val session = IdleDrainSession(
            startedAt = 1_000_000L,
            endedAt = 1_180_000L,
            startPercent = 80,
            endPercent = 77,
            sampleCount = 4
        )

        assertEquals(60.0, session.percentPerHour, 0.001)
    }

    @Test
    fun chargingIncreaseDoesNotCountAsDischarge() {
        val session = IdleDrainSession(
            startedAt = 1_000_000L,
            endedAt = 4_600_000L,
            startPercent = 50,
            endPercent = 55,
            sampleCount = 5
        )

        assertEquals(0, session.drainedPercent)
        assertEquals(0.0, session.percentPerHour, 0.001)
    }

    @Test
    fun zeroDurationHasZeroDrainRate() {
        val session = IdleDrainSession(
            startedAt = 1_000_000L,
            endedAt = 1_000_000L,
            startPercent = 70,
            endPercent = 65,
            sampleCount = 2
        )

        assertEquals(0L, session.durationMinutes)
        assertEquals(0.0, session.percentPerHour, 0.001)
    }
}
