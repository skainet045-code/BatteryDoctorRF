package ru.doctorakb

data class TemperatureTrend(val startC: Double, val endC: Double, val deltaC: Double, val sampleCount: Int, val spanMillis: Long, val label: String)

object BatteryTemperatureTrend {
    private const val WINDOW_MILLIS = 3L * 60L * 1_000L
    private const val MIN_SPAN_MILLIS = 60_000L
    private const val MAX_SAMPLE_AGE_MILLIS = 90_000L

    fun assess(readings: List<BatteryReading>, nowMillis: Long): TemperatureTrend? {
        if (nowMillis <= 0L) return null
        val valid = readings.asSequence()
            .filter { it.recordedAt in (nowMillis - WINDOW_MILLIS)..nowMillis }
            .mapNotNull { reading ->
                reading.temperatureC?.takeIf { it.isFinite() && it in -30f..100f }?.let { reading.recordedAt to it.toDouble() }
            }
            .distinctBy { it.first }
            .sortedBy { it.first }
            .toList()
        if (valid.size < 3) return null
        val span = valid.last().first - valid.first().first
        if (span < MIN_SPAN_MILLIS || nowMillis - valid.last().first > MAX_SAMPLE_AGE_MILLIS) return null
        val groupSize = (valid.size / 3).coerceAtLeast(1)
        val start = median(valid.take(groupSize).map { it.second })
        val end = median(valid.takeLast(groupSize).map { it.second })
        val delta = end - start
        val label = when {
            delta >= 0.5 -> "Нагревается"
            delta <= -0.5 -> "Остывает"
            else -> "Почти без изменений"
        }
        return TemperatureTrend(start, end, delta, valid.size, span, label)
    }

    private fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2.0 else sorted[middle]
    }
}
