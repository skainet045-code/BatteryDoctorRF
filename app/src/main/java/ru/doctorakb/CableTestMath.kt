package ru.doctorakb

import java.util.Locale

data class ChargeKitComparison(
    val name: String,
    val repetitionCount: Int,
    val medianCurrentMa: Double,
    val minCurrentMa: Double,
    val maxCurrentMa: Double,
    val medianStabilityPercent: Double,
    val medianPowerWatts: Double?,
    val powerSampleCount: Int,
    val medianBatteryPercent: Double,
    val medianTemperatureC: Double
)

/** Pure calculations for phone-side charging comparisons. No USB input measurement is inferred. */
object CableTestMath {
    private const val COMPARISON_WINDOW_MILLIS = 2L * 60L * 60L * 1_000L

    fun evaluate(samplesMilliAmps: List<Double>, minimumSamples: Int = 10): CableTestEvaluation? {
        if (minimumSamples < 1) return null
        val valid = samplesMilliAmps.filter { it.isFinite() && it > 0.0 }
        if (valid.size < minimumSamples) return null
        val average = valid.average()
        val stability = BatteryDiagnostics.currentStabilityPercent(valid) ?: return null
        return CableTestEvaluation(average, stability, valid.size)
    }

    fun createRecord(
        name: String,
        averageCurrentMa: Double,
        stabilityPercent: Int,
        sampleCount: Int,
        recordedAt: Long,
        id: String = java.util.UUID.randomUUID().toString(),
        averagePowerWatts: Double? = null,
        batteryPercent: Int? = null,
        temperatureC: Double? = null
    ): CableTestRecord? {
        val cleanName = name.trim().take(40).ifBlank {
            "Замер от " + java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date(recordedAt))
        }
        if (!averageCurrentMa.isFinite() || averageCurrentMa <= 0.0 ||
            stabilityPercent !in 0..100 || sampleCount < 2 || recordedAt <= 0 || id.isBlank() ||
            (averagePowerWatts != null && (!averagePowerWatts.isFinite() || averagePowerWatts < 0.0)) ||
            (batteryPercent != null && batteryPercent !in 0..100) ||
            (temperatureC != null && (!temperatureC.isFinite() || temperatureC !in -30.0..100.0))
        ) return null
        return CableTestRecord(id, cleanName, averageCurrentMa, stabilityPercent, sampleCount,
            recordedAt, averagePowerWatts, batteryPercent, temperatureC)
    }

    /**
     * Compares at least two named kits, each with at least two saved repetitions.
     * Only the latest two-hour window is considered. SOC and battery temperature must
     * be present on every record and comparable across the entire set.
     */
    fun compareChargeKits(
        records: List<CableTestRecord>,
        nowMillis: Long
    ): List<ChargeKitComparison>? {
        if (nowMillis <= 0L) return null
        val cutoff = nowMillis - COMPARISON_WINDOW_MILLIS
        val candidates = records.filter {
            it.recordedAt in cutoff..nowMillis &&
                it.averageCurrentMa.isFinite() && it.averageCurrentMa > 0.0
        }
        if (candidates.isEmpty()) return null
        // Never silently drop a recent repetition: that could make unlike measurements
        // appear comparable after filtering out missing SOC or temperature metadata.
        if (candidates.any {
                it.batteryPercent == null || it.batteryPercent !in 0..100 ||
                    it.temperatureC == null || !it.temperatureC.isFinite() ||
                    it.temperatureC !in -30.0..100.0
            }) return null
        val recent = candidates

        val groups = recent.groupBy { it.name.trim().lowercase(Locale.ROOT) }
            .filterValues { it.isNotEmpty() }
        if (groups.size < 2 || groups.values.any { it.isEmpty() }) return null

        val allSoc = recent.map { it.batteryPercent!!.toDouble() }
        val allTemperatures = recent.map { it.temperatureC!! }
        if ((allSoc.maxOrNull()!! - allSoc.minOrNull()!!) > 5.0) return null
        if ((allTemperatures.maxOrNull()!! - allTemperatures.minOrNull()!!) > 3.0) return null

        return groups.map { (_, kitRecords) ->
            val currents = kitRecords.map { it.averageCurrentMa }
            val powers = kitRecords.mapNotNull { it.averagePowerWatts?.takeIf { value -> value.isFinite() && value >= 0.0 } }
            ChargeKitComparison(
                name = kitRecords.first().name.trim(),
                repetitionCount = kitRecords.size,
                medianCurrentMa = median(currents)!!,
                minCurrentMa = currents.minOrNull()!!,
                maxCurrentMa = currents.maxOrNull()!!,
                medianStabilityPercent = median(kitRecords.map { it.stabilityPercent.toDouble() })!!,
                medianPowerWatts = median(powers),
                powerSampleCount = powers.size,
                medianBatteryPercent = median(kitRecords.map { it.batteryPercent!!.toDouble() })!!,
                medianTemperatureC = median(kitRecords.map { it.temperatureC!! })!!
            )
        }.sortedWith(
            compareByDescending<ChargeKitComparison> { it.medianCurrentMa }
                .thenBy { it.name.lowercase(Locale.ROOT) }
        )
    }

    fun median(values: List<Double>): Double? {
        val sorted = values.filter { it.isFinite() }.sorted()
        if (sorted.isEmpty()) return null
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[middle]
        else (sorted[middle - 1] + sorted[middle]) / 2.0
    }

    /** Legacy list ordering now follows measured battery current; stability is a separate metric. */
    fun rank(records: List<CableTestRecord>): List<CableTestRecord> =
        records.sortedWith(
            compareByDescending<CableTestRecord> { it.averageCurrentMa }
                .thenByDescending { it.stabilityPercent }
                .thenBy { it.name.lowercase() }
                .thenBy { it.recordedAt }
        )
}
