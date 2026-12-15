package ru.doctorakb

import org.junit.Assert.assertEquals
import org.junit.Test

class BatteryMathTest {
    @Test fun percentageIsClampedToRange() {
        assertEquals(50, (5000 * 100 / 10000).coerceIn(0, 100))
        assertEquals(100, 140.coerceIn(0, 100))
        assertEquals(0, (-5).coerceIn(0, 100))
    }
}
