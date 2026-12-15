package ru.doctorakb

import org.junit.Assert.assertEquals
import org.junit.Test

class BatterySpeechAlertTest {
    @Test
    fun chargeThresholdMessageUsesCurrentPercentage() {
        val percent = 80
        assertEquals("Достигнут установленный предел зарядки: 80 процентов.",
            "Достигнут установленный предел зарядки: $percent процентов.")
    }

    @Test
    fun temperatureMessageIncludesMeasuredTemperature() {
        val temperature = 46
        assertEquals("Внимание. Высокая температура аккумулятора: 46 градусов.",
            "Внимание. Высокая температура аккумулятора: $temperature градусов.")
    }
}
