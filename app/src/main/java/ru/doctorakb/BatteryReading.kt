package ru.doctorakb

import android.content.Intent
import android.os.BatteryManager

data class BatteryReading(
    val recordedAt: Long,
    val percent: Int?,
    val temperatureC: Float?,
    val voltageMilliVolts: Int?,
    val currentMicroAmps: Long?,
    val chargeCounterMicroAh: Long?,
    val plugged: Boolean,
    val status: Int
) {
    val charging: Boolean
        get() = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

    val powerMilliWatts: Long?
        get() = BatteryMath.powerMilliWatts(
            currentMicroAmps ?: Long.MIN_VALUE,
            voltageMilliVolts ?: 0
        )

    companion object {
        fun fromBatteryIntent(
            batteryManager: BatteryManager,
            intent: Intent,
            recordedAt: Long = System.currentTimeMillis()
        ): BatteryReading {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            val tempTenthsC = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)
            val voltage = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
            val current = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            val chargeCounter = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)

            return BatteryReading(
                recordedAt = recordedAt,
                percent = if (level >= 0 && scale > 0) {
                    (level * 100 / scale).coerceIn(0, 100)
                } else {
                    null
                },
                temperatureC = if (tempTenthsC >= 0) tempTenthsC / 10f else null,
                voltageMilliVolts = voltage.takeIf { it > 0 },
                currentMicroAmps = current.takeIf { it != Int.MIN_VALUE }?.toLong(),
                chargeCounterMicroAh = chargeCounter.takeIf { it != Int.MIN_VALUE && it > 0 }?.toLong(),
                plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0,
                status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            )
        }
    }
}
