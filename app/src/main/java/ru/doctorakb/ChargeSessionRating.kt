package ru.doctorakb

/**
 * Heuristic session-quality indicator, not a manufacturer degradation model.
 * It uses only the recorded peak battery temperature and final state of charge.
 */
data class ChargeSessionRating(
    val score: Int,
    val explanation: String
)

object ChargeSessionRatingCalculator {
    fun assess(maxTemperatureC: Double?, endPercent: Int?): ChargeSessionRating? {
        if (maxTemperatureC == null || !maxTemperatureC.isFinite() ||
            maxTemperatureC !in -30.0..100.0 || endPercent == null || endPercent !in 0..100
        ) return null

        val temperaturePenalty = when {
            maxTemperatureC <= 35.0 -> 0
            maxTemperatureC <= 40.0 -> 5
            maxTemperatureC <= 45.0 -> 20
            maxTemperatureC <= 50.0 -> 35
            else -> 50
        }
        val highChargePenalty = when {
            endPercent <= 80 -> 0
            endPercent <= 90 -> 5
            endPercent <= 95 -> 10
            else -> 15
        }
        val score = (100 - temperaturePenalty - highChargePenalty).coerceIn(0, 100)
        val explanation = when {
            maxTemperatureC > 40.0 -> "Был нагрев выше 40 °C"
            endPercent <= 80 -> "Отлично: без перегрева"
            else -> "Температура в норме; заряд выше 80% немного снизил оценку"
        }
        return ChargeSessionRating(score, explanation)
    }
}
