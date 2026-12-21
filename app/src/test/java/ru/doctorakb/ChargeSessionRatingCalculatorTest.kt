package ru.doctorakb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChargeSessionRatingCalculatorTest {
    @Test
    fun coolSessionEndingAtEightyGetsTopScore() {
        val rating = ChargeSessionRatingCalculator.assess(34.0, 80)
        assertEquals(100, rating?.score)
        assertEquals("Отлично: без перегрева", rating?.explanation)
    }

    @Test
    fun heatAboveFortyIsExplicitlyReported() {
        val rating = ChargeSessionRatingCalculator.assess(41.0, 100)
        assertEquals(65, rating?.score)
        assertEquals("Был нагрев выше 40 °C", rating?.explanation)
    }

    @Test
    fun chargingAboveEightyHasSmallTransparentPenalty() {
        val rating = ChargeSessionRatingCalculator.assess(38.0, 90)
        assertEquals(90, rating?.score)
        assertEquals("Температура в норме; заряд выше 80% немного снизил оценку", rating?.explanation)
    }

    @Test
    fun missingOrInvalidInputsDoNotProduceSyntheticScore() {
        assertNull(ChargeSessionRatingCalculator.assess(null, 80))
        assertNull(ChargeSessionRatingCalculator.assess(35.0, null))
        assertNull(ChargeSessionRatingCalculator.assess(Double.NaN, 80))
        assertNull(ChargeSessionRatingCalculator.assess(101.0, 80))
        assertNull(ChargeSessionRatingCalculator.assess(35.0, 101))
    }
}
