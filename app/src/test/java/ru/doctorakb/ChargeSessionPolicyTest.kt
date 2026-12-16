package ru.doctorakb

import android.os.BatteryManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeSessionPolicyTest {
    @Test
    fun startsSessionOnlyWhenPowerIsConnectedAndBatteryIsCharging() {
        assertTrue(ChargeSessionPolicy.isActive(true, BatteryManager.BATTERY_STATUS_CHARGING))
        assertFalse(ChargeSessionPolicy.isActive(false, BatteryManager.BATTERY_STATUS_CHARGING))
        assertFalse(ChargeSessionPolicy.isActive(true, BatteryManager.BATTERY_STATUS_NOT_CHARGING))
        assertFalse(ChargeSessionPolicy.isActive(true, BatteryManager.BATTERY_STATUS_DISCHARGING))
        assertFalse(ChargeSessionPolicy.isActive(true, BatteryManager.BATTERY_STATUS_UNKNOWN))
    }

    @Test
    fun fullBatteryRemainsPartOfConnectedChargeSession() {
        assertTrue(ChargeSessionPolicy.isActive(true, BatteryManager.BATTERY_STATUS_FULL))
        assertFalse(ChargeSessionPolicy.isActive(false, BatteryManager.BATTERY_STATUS_FULL))
    }
}
