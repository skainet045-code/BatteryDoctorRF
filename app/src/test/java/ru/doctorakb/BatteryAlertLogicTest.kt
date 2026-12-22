package ru.doctorakb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryAlertLogicTest {
    @Test
    fun lowBatteryNotifiesOnlyWhenThresholdIsFirstCrossed() {
        val first = BatteryAlertLogic.transition(isTriggered = true, shouldReset = false, wasActive = false)
        val repeated = BatteryAlertLogic.transition(isTriggered = true, shouldReset = false, wasActive = first.nextActive)
        assertTrue(first.shouldNotify)
        assertFalse(repeated.shouldNotify)
    }

    @Test
    fun lowBatteryLatchResetsOnlyAfterHysteresisMargin() {
        val held = BatteryAlertLogic.transition(isTriggered = false, shouldReset = false, wasActive = true)
        val reset = BatteryAlertLogic.transition(isTriggered = false, shouldReset = true, wasActive = true)
        assertTrue(held.nextActive)
        assertFalse(reset.nextActive)
    }

    @Test
    fun temperatureAlertCanTriggerAgainAfterCooling() {
        val first = BatteryAlertLogic.transition(isTriggered = true, shouldReset = false, wasActive = false)
        val cooled = BatteryAlertLogic.transition(isTriggered = false, shouldReset = true, wasActive = first.nextActive)
        val second = BatteryAlertLogic.transition(isTriggered = true, shouldReset = false, wasActive = cooled.nextActive)
        assertTrue(first.shouldNotify)
        assertTrue(second.shouldNotify)
    }

    @Test
    fun lowBatterySpeechMessageIncludesTheCurrentPercentage() {
        assertEquals(
            "Низкий заряд аккумулятора: осталось 15 процентов.",
            BatteryAlertLogic.lowBatterySpokenMessage(15)
        )
    }

    @Test
    fun lowBatterySpeechMessageIsAbsentWhenPercentageIsUnavailable() {
        assertNull(BatteryAlertLogic.lowBatterySpokenMessage(null))
    }
}
