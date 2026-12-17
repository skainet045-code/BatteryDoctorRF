package ru.doctorakb

import android.os.BatteryManager

enum class TemperatureTrendDirection(val label: String) {
    WARMING("Нагревается"),
    STABLE("Примерно стабильно"),
    COOLING("Остывает")
}

data class TemperatureTrend(
    val direction: TemperatureTrendDirection,
    val sampleCount: Int,
    val firstTemperatureC: Double,
    val lastTemperatureC: Double,
    val changeC: Double,
    val degreesPerMinute: Double
)

/** Conservative trend from real samples only; no interpolation across long gaps. */
object TemperatureTrendMath {
    private const val WINDOW_MS = 3 * 60 * 1_000L
    private const val MIN_COVERAGE_MS = 150_000L
    private const val MAX_GAP_MS = 90_000L
    private const val MIN_SAMPLES = 4
    private const val TREND_THRESHOLD_C_PER_MINUTE = 0.30

    fun evaluate(readings: List<BatteryReading>, nowMillis: Long): TemperatureTrend? {
        val samples = readings.asSequence()
            .filter { it.recordedAt in (nowMillis - WINDOW_MS)..nowMillis }
            .mapNotNull { reading ->
                reading.temperatureC?.toDouble()?.takeIf { it.isFinite() && it in -30.0..100.0 }
                    ?.let { reading.recordedAt to it }
            }
            .groupBy { it.first }
            .mapNotNull { (_, values) -> values.lastOrNull() }
            .sortedBy { it.first }
        if (samples.size < MIN_SAMPLES) return null
        val firstTime = samples.first().first
        val lastTime = samples.last().first
        val coverage = lastTime - firstTime
        if (coverage < MIN_COVERAGE_MS) return null
        if (samples.zipWithNext().any { (a, b) -> b.first - a.first > MAX_GAP_MS }) return null

        val edgeBandMs = 30_000L
        val firstBand = samples.filter { it.first <= firstTime + edgeBandMs }.map { it.second }.sorted()
        val lastBand = samples.filter { it.first >= lastTime - edgeBandMs }.map { it.second }.sorted()
        if (firstBand.isEmpty() || lastBand.isEmpty()) return null
        val firstMedian = median(firstBand)
        val lastMedian = median(lastBand)
        val change = lastMedian - firstMedian
        val rate = change / (coverage / 60_000.0)
        if (!rate.isFinite()) return null
        val direction = when {
            rate > TREND_THRESHOLD_C_PER_MINUTE -> TemperatureTrendDirection.WARMING
            rate < -TREND_THRESHOLD_C_PER_MINUTE -> TemperatureTrendDirection.COOLING
            else -> TemperatureTrendDirection.STABLE
        }
        return TemperatureTrend(direction, samples.size, firstMedian, lastMedian, change, rate)
    }

    private fun median(values: List<Double>): Double =
        if (values.size % 2 == 1) values[values.size / 2]
        else (values[values.size / 2 - 1] + values[values.size / 2]) / 2.0
}

data class ObservedCycleEstimate(
    val lowerBoundCycles: Double,
    val observedDischargePercent: Double,
    val sampleCount: Int,
    val firstObservedAt: Long,
    val lastObservedAt: Long
)

/**
 * Lower-bound equivalent cycles from observed discharge-only SOC drops.
 * Charging intervals and gaps longer than ten minutes break continuity.
 */
object ObservedCycleMath {
    private const val MAX_GAP_MS = 10 * 60 * 1_000L
    private const val WINDOW_MS = 7L * 24L * 60L * 60L * 1_000L
    private const val MIN_SAMPLES = 3
    private const val MIN_DISCHARGE_PERCENT = 1.0

    fun estimate(readings: List<BatteryReading>, nowMillis: Long): ObservedCycleEstimate? {
        val samples = readings.asSequence()
            .filter { it.recordedAt in (nowMillis - WINDOW_MS)..nowMillis }
            .filter { it.percent != null && it.percent in 0..100 }
            .distinctBy { it.recordedAt }
            .sortedBy { it.recordedAt }
            .toList()
        if (samples.size < MIN_SAMPLES) return null

        var previous: BatteryReading? = null
        var dischargePercent = 0.0
        var countedSamples = 0
        var firstCountedAt: Long? = null
        var lastCountedAt: Long? = null

        for (sample in samples) {
            val isDischarging = !sample.plugged && sample.status == BatteryManager.BATTERY_STATUS_DISCHARGING
            if (!isDischarging) {
                previous = null
                continue
            }
            val before = previous
            if (before != null) {
                val gap = sample.recordedAt - before.recordedAt
                if (gap in 1..MAX_GAP_MS) {
                    val drop = (before.percent!! - sample.percent!!).coerceAtLeast(0)
                    if (drop > 0) {
                        dischargePercent += drop
                        countedSamples++
                        if (firstCountedAt == null) firstCountedAt = before.recordedAt
                        lastCountedAt = sample.recordedAt
                    }
                }
            }
            previous = sample
        }
        if (dischargePercent < MIN_DISCHARGE_PERCENT || countedSamples < 2) return null
        return ObservedCycleEstimate(
            lowerBoundCycles = dischargePercent / 100.0,
            observedDischargePercent = dischargePercent,
            sampleCount = countedSamples + 1,
            firstObservedAt = firstCountedAt ?: return null,
            lastObservedAt = lastCountedAt ?: return null
        )
    }
}

data class BatteryDiagnosticSnapshot(
    val manufacturer: String,
    val model: String,
    val androidRelease: String,
    val sdkInt: Int,
    val appVersion: String,
    val monitoringEnabled: Boolean,
    val batterySensorAvailable: Boolean,
    val currentAvailable: Boolean,
    val voltageAvailable: Boolean,
    val temperatureAvailable: Boolean,
    val chargeCounterAvailable: Boolean
)

/** Explicit allow-list report. No account IDs, device IDs, serials, location or raw history. */
object BatteryDiagnosticReportBuilder {
    fun build(snapshot: BatteryDiagnosticSnapshot): String = buildString {
        appendLine("Диагностический отчёт — Доктор АКБ и Зарядки")
        appendLine("Устройство: ${snapshot.manufacturer} ${snapshot.model}".trim())
        appendLine("Android: ${snapshot.androidRelease} (API ${snapshot.sdkInt})")
        appendLine("Версия приложения: ${snapshot.appVersion}")
        appendLine("Фоновый мониторинг: ${if (snapshot.monitoringEnabled) "включён" else "выключен"}")
        appendLine("Доступность датчиков:")
        appendLine("• События батареи: ${availability(snapshot.batterySensorAvailable)}")
        appendLine("• Ток АКБ: ${availability(snapshot.currentAvailable)}")
        appendLine("• Напряжение АКБ: ${availability(snapshot.voltageAvailable)}")
        appendLine("• Температура АКБ: ${availability(snapshot.temperatureAvailable)}")
        appendLine("• Счётчик заряда: ${availability(snapshot.chargeCounterAvailable)}")
        appendLine()
        appendLine("Отчёт сформирован локально по запросу пользователя.")
        appendLine("Он не содержит серийного номера, IMEI, Android ID, координат или истории измерений.")
        appendLine("Ток и мощность относятся к стороне аккумулятора, а не к USB-входу.")
    }

    private fun availability(value: Boolean) = if (value) "доступен" else "нет данных"
}

enum class BatteryMetricExplanation(val title: String, val description: String) {
    CURRENT("Ток аккумулятора", "Скорость поступления или расхода электрического заряда на стороне АКБ. Положительный знак означает заряд, отрицательный — разряд. Доступность и знак зависят от контроллера и прошивки."),
    VOLTAGE("Напряжение аккумулятора", "Напряжение непосредственно на батарее, а не напряжение USB-порта. Оно меняется вместе с уровнем заряда, нагрузкой и температурой."),
    POWER("Мощность аккумулятора", "Расчётная величина: напряжение АКБ × ток АКБ. Это не измерение мощности адаптера или USB-входа и не показатель поддержки USB-PD/QC."),
    TEMPERATURE("Температура аккумулятора", "Значение, передаваемое контроллером батареи или системным интерфейсом. Датчик может отсутствовать, обновляться редко или отличаться по точности."),
    CAPACITY("Ёмкость", "Оценка доступной ёмкости по данным контроллера и зарядным сессиям. Это не лабораторное измерение и не заводская диагностика."),
    CYCLES("Циклы", "Полный эквивалентный цикл — суммарный расход 100% ёмкости. Наблюдаемая оценка учитывает только интервалы, которые приложение реально записало.")
}
