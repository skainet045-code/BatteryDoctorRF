package ru.doctorakb

object CableTestMath {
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

    fun rank(records: List<CableTestRecord>): List<CableTestRecord> =
        records.sortedWith(
            compareByDescending<CableTestRecord> { it.stabilityPercent }
                .thenByDescending { it.averageCurrentMa }
                .thenBy { it.name.lowercase() }
                .thenBy { it.recordedAt }
        )
}
