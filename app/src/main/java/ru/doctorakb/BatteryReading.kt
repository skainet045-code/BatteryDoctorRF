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
    val plugType: Int,
    val batteryHealth: Int,
    val technology: String?,
    val status: Int,
    val smoothedCurrentMilliAmps: Double? = null,
    val currentUnit: CurrentUnit = CurrentUnit.AUTO,
    val invertCurrentSign: Boolean = false,
    val manufacturerProfile: BatteryManufacturerProfile = BatteryManufacturerProfile.AUTO_DETECT,
    val hardwareCycleCount: Int? = null,
    val hardwareFullCapacityMah: Int? = null,
    val hardwareDesignCapacityMah: Int? = null
) {
    val charging: Boolean
        get() = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

    val powerMilliWatts: Long?
        get() = powerWatts?.let { (it * 1_000.0).toLong() }

    val normalizedCurrentMilliAmps: Double?
        get() = smoothedCurrentMilliAmps ?: BatteryTelemetryManager.normalizeCurrentMilliAmps(
            currentMicroAmps, charging, invertCurrentSign, currentUnit, status
        )

    val positiveChargingCurrentMilliAmps: Double?
        get() = BatteryTelemetryManager.positiveChargingCurrentMilliAmps(
            currentMicroAmps, status, currentUnit, invertCurrentSign
        )

    val chargingPowerMilliWatts: Long?
        get() = BatteryTelemetryManager.chargingPowerMilliWatts(
            currentMicroAmps, status, currentUnit, voltageMilliVolts, invertCurrentSign
        )

    val powerWatts: Double?
        get() = BatteryDiagnostics.powerWatts(normalizedCurrentMilliAmps, voltageMilliVolts)

    val signedPowerWatts: Double?
        get() = BatteryDiagnostics.signedPowerWatts(normalizedCurrentMilliAmps, voltageMilliVolts)

    val chargerTypeLabel: String
        get() = when (plugType) {
            BatteryManager.BATTERY_PLUGGED_AC -> "Сетевой адаптер"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Беспроводная зарядка"
            BatteryManager.BATTERY_PLUGGED_DOCK -> "Док-станция"
            else -> if (plugged) "Другой источник" else "Не подключено"
        }

    val batteryHealthLabel: String
        get() = when (batteryHealth) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Норма"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Перегрев"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Неисправность"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Перенапряжение"
            BatteryManager.BATTERY_HEALTH_COLD -> "Слишком низкая температура"
            else -> "Нет данных"
        }

    companion object {
        fun fromBatteryIntent(
            batteryManager: BatteryManager,
            intent: Intent,
            recordedAt: Long = System.currentTimeMillis(),
            currentUnit: CurrentUnit = CurrentUnit.AUTO,
            invertCurrentSign: Boolean = false,
            manufacturerProfile: BatteryManufacturerProfile = BatteryManufacturerProfile.AUTO_DETECT,
            kernelSnapshot: KernelBatterySnapshot? = null
        ): BatteryReading {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            val tempTenthsC = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)
            val voltage = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
            val currentNowLong = batteryManager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            val currentNow = if (currentNowLong != Long.MIN_VALUE) currentNowLong else {
                batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
                    .takeIf { it != Int.MIN_VALUE }?.toLong()
            }
            val currentAverageLong = batteryManager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
            val currentAverage = if (currentAverageLong != Long.MIN_VALUE) currentAverageLong else {
                batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
                    .takeIf { it != Int.MIN_VALUE }?.toLong()
            }
            // CURRENT_AVERAGE is the fallback when CURRENT_NOW is stale or near zero.
            val sysfsCurrent = kernelSnapshot?.let {
                BatteryTelemetryReader.selectCurrentProperty(it.currentNowRaw, it.currentAverageRaw)
            }
            val current = sysfsCurrent
                ?: BatteryTelemetryReader.selectCurrentProperty(currentNow, currentAverage)
                ?: Long.MIN_VALUE
            val chargeCounterLong = batteryManager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
            val chargeCounter = if (chargeCounterLong != Long.MIN_VALUE) chargeCounterLong else batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER).toLong()
            val plugType = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)

            return BatteryReading(
                recordedAt = recordedAt,
                percent = if (level >= 0 && scale > 0) {
                    (level * 100 / scale).coerceIn(0, 100)
                } else {
                    null
                },
                temperatureC = kernelSnapshot?.temperatureC
                    ?: temperatureCFromBatteryExtra(tempTenthsC, intent.hasExtra(BatteryManager.EXTRA_TEMPERATURE)),
                voltageMilliVolts = kernelSnapshot?.voltageMilliVolts ?: voltage.takeIf { it > 0 },
                currentMicroAmps = current.takeIf { it != Long.MIN_VALUE && it != Int.MIN_VALUE.toLong() },
                chargeCounterMicroAh = chargeCounter.takeIf { it != Long.MIN_VALUE && it != Int.MIN_VALUE.toLong() && it > 0L },
                plugged = plugType != 0,
                plugType = plugType,
                batteryHealth = intent.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN),
                technology = intent.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY),
                status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN),
                currentUnit = currentUnit,
                invertCurrentSign = invertCurrentSign,
                manufacturerProfile = manufacturerProfile,
                hardwareCycleCount = kernelSnapshot?.cycleCount
                    ?: intent.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1).takeIf { it >= 0 },
                hardwareFullCapacityMah = kernelSnapshot?.fullCapacityMah,
                hardwareDesignCapacityMah = kernelSnapshot?.designCapacityMah
            ).let(BatteryTelemetryReader::smooth)
        }
    }
}


internal fun temperatureCFromBatteryExtra(tempTenthsC: Int, hasExtra: Boolean): Float? =
    if (hasExtra && tempTenthsC != -1 && tempTenthsC in -300..1_000) tempTenthsC / 10f else null
