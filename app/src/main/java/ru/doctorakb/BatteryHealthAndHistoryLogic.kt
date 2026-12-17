package ru.doctorakb

import android.os.BatteryManager
import kotlin.math.abs
import kotlin.math.roundToLong

data class SessionExtrema(
    val minCurrentMa: Double?,
    val maxCurrentMa: Double?,
    val minVoltageV: Double?,
    val maxVoltageV: Double?,
    val minTemperatureC: Double?,
    val maxTemperatureC: Double?
)

data class ChargingGraphPoint(
    val recordedAt: Long,
    val currentMa: Double?,
    val temperatureC: Double?
)

enum class ChargerKind(val label: String) {
    FAST("Быстрая зарядка (по мощности АКБ)"),
    AC("Обычная зарядка (AC)"),
    SLOW_USB("Низкий ток зарядки через USB (причина не определена)"),
    WIRELESS("Беспроводная зарядка (Qi)"),
    FULL("Аккумулятор полностью заряжен"),
    CONNECTED_IDLE("Питание подключено, активной зарядки нет"),
    DISCHARGING("Работа от аккумулятора"),
    UNKNOWN("Состояние зарядки не определено")
}

data class UsbCableLossAssessment(
    val voltageDropV: Double,
    val powerLossW: Double,
    val powerLossPercent: Double,
    val verdict: String
)

data class UsbAdapterAssessment(
    val sampleCount: Int,
    val minVoltageV: Double,
    val maxVoltageV: Double,
    val voltageVariationPercent: Double,
    val currentRangeA: Double,
    val verdict: String
)

/** Pure, deterministic calculations for charging sessions and USB meter comparisons. */
object BatteryHealthAndHistoryLogic {
    private const val FAST_CHARGE_WATTS = 12.0
    private const val SLOW_USB_CURRENT_MA = 600.0
    private const val CV_START_PERCENT = 80
    private const val CV_CURRENT_FACTOR = 0.55

    fun sessionExtrema(readings: List<BatteryReading>): SessionExtrema {
        val currents = readings.mapNotNull { it.normalizedCurrentMilliAmps?.takeIf(Double::isFinite) }
        val voltages = readings.mapNotNull { it.voltageMilliVolts?.takeIf { value -> value > 0 } }
            .map { it / 1_000.0 }
        val temperatures = readings.mapNotNull { it.temperatureC?.toDouble()?.takeIf(Double::isFinite) }
        return SessionExtrema(
            minCurrentMa = currents.minOrNull(),
            maxCurrentMa = currents.maxOrNull(),
            minVoltageV = voltages.minOrNull(),
            maxVoltageV = voltages.maxOrNull(),
            minTemperatureC = temperatures.minOrNull(),
            maxTemperatureC = temperatures.maxOrNull()
        )
    }

    fun graphPoints(readings: List<BatteryReading>, afterTimestamp: Long): List<ChargingGraphPoint> =
        readings.asSequence()
            .filter { it.recordedAt >= afterTimestamp }
            .sortedBy { it.recordedAt }
            .map {
                ChargingGraphPoint(
                    recordedAt = it.recordedAt,
                    currentMa = it.normalizedCurrentMilliAmps?.takeIf(Double::isFinite),
                    temperatureC = it.temperatureC?.toDouble()?.takeIf(Double::isFinite)
                )
            }
            .toList()

    fun chargerKind(reading: BatteryReading): ChargerKind {
        when (reading.status) {
            BatteryManager.BATTERY_STATUS_FULL -> return ChargerKind.FULL
            BatteryManager.BATTERY_STATUS_NOT_CHARGING ->
                return if (reading.plugged) ChargerKind.CONNECTED_IDLE else ChargerKind.UNKNOWN
            BatteryManager.BATTERY_STATUS_DISCHARGING ->
                return if (!reading.plugged) ChargerKind.DISCHARGING else ChargerKind.CONNECTED_IDLE
            BatteryManager.BATTERY_STATUS_CHARGING -> Unit
            else -> {
                // OEM fallback: power alone never implies charging; require clear positive battery current.
                val current = reading.normalizedCurrentMilliAmps
                if (!reading.plugged || current == null || current <= 50.0) return ChargerKind.UNKNOWN
            }
        }
        if (!reading.plugged) return ChargerKind.UNKNOWN
        if (reading.plugType == BatteryManager.BATTERY_PLUGGED_WIRELESS) return ChargerKind.WIRELESS
        if ((reading.powerWatts ?: 0.0) > FAST_CHARGE_WATTS) return ChargerKind.FAST
        val current = abs(reading.normalizedCurrentMilliAmps ?: 0.0)
        if (reading.plugType == BatteryManager.BATTERY_PLUGGED_USB && current < SLOW_USB_CURRENT_MA) {
            return ChargerKind.SLOW_USB
        }
        if (reading.plugType == BatteryManager.BATTERY_PLUGGED_AC) return ChargerKind.AC
        return ChargerKind.UNKNOWN
    }

    /**
     * Estimates remaining time. Current is assumed stable below 80%; above 80%,
     * the available current is reduced to 55% to approximate the CV taper.
     */
    fun minutesToTarget(
        currentPercent: Int?,
        targetPercent: Int,
        capacityMah: Double?,
        averageChargingCurrentMa: Double?
    ): Long? {
        if (currentPercent == null || currentPercent !in 0..100 ||
            targetPercent !in 0..100 || targetPercent <= currentPercent ||
            capacityMah == null || !capacityMah.isFinite() || capacityMah <= 0.0 ||
            averageChargingCurrentMa == null || !averageChargingCurrentMa.isFinite() ||
            averageChargingCurrentMa <= 0.0
        ) return null

        val normalPercent = (minOf(targetPercent, CV_START_PERCENT) - currentPercent)
            .coerceAtLeast(0)
        val cvPercent = (targetPercent - maxOf(currentPercent, CV_START_PERCENT))
            .coerceAtLeast(0)
        val normalMinutes = capacityMah * normalPercent / 100.0 / averageChargingCurrentMa * 60.0
        val cvMinutes = capacityMah * cvPercent / 100.0 /
            (averageChargingCurrentMa * CV_CURRENT_FACTOR) * 60.0
        val total = normalMinutes + cvMinutes
        if (!total.isFinite() || total > Long.MAX_VALUE.toDouble()) return null
        return total.roundToLong().coerceAtLeast(1L)
    }

    /** Android CHARGE_COUNTER is remaining charge in µAh; discharge current is signed mA. */
    fun minutesRemaining(chargeCounterMicroAh: Long?, averageDischargeCurrentMa: Double?): Long? {
        if (chargeCounterMicroAh == null || chargeCounterMicroAh <= 0L ||
            averageDischargeCurrentMa == null || !averageDischargeCurrentMa.isFinite()
        ) return null
        val currentMa = abs(averageDischargeCurrentMa)
        if (currentMa <= 0.0) return null
        val remainingMah = chargeCounterMicroAh / 1_000.0
        val minutes = remainingMah / currentMa * 60.0
        if (!minutes.isFinite() || minutes > Long.MAX_VALUE.toDouble()) return null
        return minutes.roundToLong().coerceAtLeast(1L)
    }

    /**
     * Evaluates adapter voltage regulation from external-meter readings at its output.
     * Requires at least three readings across a meaningful load range in one voltage profile.
     * Battery telemetry is deliberately not accepted as a USB-output measurement.
     */
    fun assessUsbAdapter(records: List<UsbTesterRecord>): UsbAdapterAssessment? {
        val candidates = records.filter {
            it.measurementPoint == UsbMeasurementPoint.ADAPTER_OUTPUT &&
                it.currentA.isFinite() && it.currentA > 0.0 &&
                it.voltageV.isFinite() && it.voltageV > 0.0
        }
        if (candidates.size < 3) return null
        val groups = candidates.map { center ->
            candidates.filter { sample ->
                sample.adapterName.equals(center.adapterName, ignoreCase = true) &&
                    abs(sample.recordedAt - center.recordedAt) <= 30 * 60 * 1_000L &&
                    abs(sample.voltageV - center.voltageV) <= center.voltageV * 0.08
            }
        }
        val group = groups.maxByOrNull { it.size } ?: return null
        if (group.size < 3) return null
        val currents = group.map { it.currentA }
        val currentRange = (currents.maxOrNull() ?: return null) - (currents.minOrNull() ?: return null)
        val maxCurrent = currents.maxOrNull() ?: return null
        if (currentRange < maxOf(0.5, maxCurrent * 0.20)) return null
        val voltages = group.map { it.voltageV }
        val minVoltage = voltages.minOrNull() ?: return null
        val maxVoltage = voltages.maxOrNull() ?: return null
        val averageVoltage = voltages.average()
        if (!averageVoltage.isFinite() || averageVoltage <= 0.0) return null
        val variation = (maxVoltage - minVoltage) / averageVoltage * 100.0
        if (!variation.isFinite()) return null
        val verdict = when {
            variation <= 3.0 -> "Стабильное выходное напряжение в проверенном диапазоне нагрузки"
            variation <= 5.0 -> "Заметное изменение напряжения — проверьте блок и повторите тест"
            else -> "Сильная просадка или нестабильность — проверьте блок питания"
        }
        return UsbAdapterAssessment(group.size, minVoltage, maxVoltage, variation, currentRange, verdict)
    }
    /** Only returns an assessment when two USB meter records form a valid same-setup pair. */
    fun assessUsbCable(records: List<UsbTesterRecord>): UsbCableLossAssessment? {
        val comparison = UsbTesterMeasurement.compare(records) ?: return null
        if (comparison.voltageDropV < 0.0 || comparison.adapterVoltageV <= 0.0 ||
            comparison.currentA <= 0.0
        ) return null
        val lossWatts = comparison.estimatedLossWatts ?: return null
        val adapterInputWatts = comparison.adapterVoltageV * comparison.currentA
        if (!lossWatts.isFinite() || !adapterInputWatts.isFinite() || adapterInputWatts <= 0.0) return null
        val lossPercent = (lossWatts / adapterInputWatts * 100.0)
            .takeIf { it.isFinite() && it in 0.0..100.0 } ?: return null
        val verdict = when {
            lossPercent <= 3.0 -> "Небольшие потери — кабель выглядит исправным"
            lossPercent <= 5.0 -> "Умеренные потери — результат приемлемый"
            lossPercent <= 10.0 -> "Повышенные потери — проверьте кабель и контакты"
            else -> "Высокие потери — рекомендуется заменить кабель"
        }
        return UsbCableLossAssessment(
            voltageDropV = comparison.voltageDropV,
            powerLossW = lossWatts,
            powerLossPercent = lossPercent,
            verdict = verdict
        )
    }
}
