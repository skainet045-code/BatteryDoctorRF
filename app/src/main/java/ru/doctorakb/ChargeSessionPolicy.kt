package ru.doctorakb

import android.os.BatteryManager

/**
 * A power source being connected is not proof that the battery is charging.
 * Only Android's CHARGING/FULL states belong to a charge session.
 */
internal object ChargeSessionPolicy {
    fun isActive(plugged: Boolean, batteryStatus: Int): Boolean =
        plugged && (
            batteryStatus == BatteryManager.BATTERY_STATUS_CHARGING ||
                batteryStatus == BatteryManager.BATTERY_STATUS_FULL
            )
    fun shouldCloseSession(hasActiveSession: Boolean, plugged: Boolean, batteryStatus: Int): Boolean =
        hasActiveSession && !isActive(plugged, batteryStatus)
}