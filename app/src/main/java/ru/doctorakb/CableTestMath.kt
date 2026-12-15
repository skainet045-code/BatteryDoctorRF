package ru.doctorakb

data class CableTestEvaluation(
    val averageCurrentMa: Double,
    val stabilityPercent: Int,
    val sampleCount: Int
)

data class CableTestRecord(
    val id: String,
    val name: String,
    val averageCurrentMa: Double,
    val stabilityPercent: Int,
    val sampleCount: Int,
    val recordedAt: Long
)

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
        id: String = recordedAt.toString()
    ): CableTestRecord? {
        val cleanName = name.trim().take(40)
        if (cleanName.isBlank() || !averageCurrentMa.isFinite() || averageCurrentMa <= 0.0 ||
            stabilityPercent !in 0..100 || sampleCount < 2 || recordedAt < 0 || id.isBlank()
        ) return null
        return CableTestRecord(id, cleanName, averageCurrentMa, stabilityPercent, sampleCount, recordedAt)
    }

    fun rank(records: List<CableTestRecord>): List<CableTestRecord> =
        records.sortedWith(
            compareByDescending<CableTestRecord> { it.stabilityPercent }
                .thenByDescending { it.averageCurrentMa }
                .thenBy { it.name.lowercase() }
                .thenBy { it.recordedAt }
        )
}
