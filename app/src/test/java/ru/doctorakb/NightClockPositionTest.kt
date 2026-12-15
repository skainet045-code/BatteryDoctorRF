package ru.doctorakb

import org.junit.Assert.assertEquals
import org.junit.Test

class NightClockPositionTest {
    @Test fun offsetsCycleThroughNearbyPositions() {
        assertEquals(0 to 0, NightClockPosition.offsetForStep(0))
        assertEquals(3 to 0, NightClockPosition.offsetForStep(1))
        assertEquals(0 to -3, NightClockPosition.offsetForStep(7))
        assertEquals(0 to 0, NightClockPosition.offsetForStep(8))
    }
    @Test fun negativeStepsAreHandledSafely() {
        assertEquals(0 to -3, NightClockPosition.offsetForStep(-1))
    }
}
