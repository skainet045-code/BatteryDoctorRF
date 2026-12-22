package ru.doctorakb

import kotlin.math.roundToInt

data class BatteryChargeSessionSample(
    val startPercent: Int,
    val endPercent: Int?,
    val startCounterMicroAh: Long?,
    val endCounterMicroAh: Long?
)

enum class BatteryHealthEstimateSource { CHARGE_SESSIONS, CURRENT_COUNTER }

data class BatteryHealthEstimate(
    val capacityMah: Double,
    val qualifiedSessions: Int,
    val isPreliminary: Boolean,
    val source: BatteryHealthEstimateSource
) {
    val calibrationProgress: Float get() = (qualifiedSessions.coerceIn(0, 3) / 3f)
    val confidenceLabel: String
        get() = when (source) {
            BatteryHealthEstimateSource.CURRENT_COUNTER ->
                "Предварительная (по текущему счётчику заряда; точность повысится после 3 циклов)"
            BatteryHealthEstimateSource.CHARGE_SESSIONS -> if (isPreliminary) {
                "Предварительная (по $qualifiedSessions сессии; точность повысится после 3 циклов)"
            } else {
                "Оценка по трём и более качественным сессиям"
            }
        }
}

/** Conservative, confidence-aware battery capacity estimation. */
object BatteryHealthCalculator {
    private const val MIN_QUALIFYING_SOC_DELTA = 20

    fun estimate(
        sessions: List<BatteryChargeSessionSample>,
        currentChargeCounterMicroAh: Long?,
        currentPercent: Int?
    ): BatteryHealthEstimate? {
        val estimates = sessions.mapNotNull(::estimateSessionCapacityMah)
            .filter { it.isFinite() && it in 500.0..20_000.0 }
            .sorted()
        if (estimates.isNotEmpty()) {
            val robust = if (estimates.size >= 5) estimates.drop(1).dropLast(1) else estimates
            val count = estimates.size.coerceAtMost(3)
            return BatteryHealthEstimate(
                capacityMah = robust.average(),
                qualifiedSessions = count,
                isPreliminary = count < 3,
                source = BatteryHealthEstimateSource.CHARGE_SESSIONS
            )
        }
        val snapshot = estimateFromCounter(currentChargeCounterMicroAh, currentPercent) ?: return null
        return BatteryHealthEstimate(
            capacityMah = snapshot,
            qualifiedSessions = 0,
            isPreliminary = true,
            source = BatteryHealthEstimateSource.CURRENT_COUNTER
        )
    }

    fun estimateSessionCapacityMah(session: BatteryChargeSessionSample): Double? {
        val endPercent = session.endPercent ?: return null
        val startCounter = session.startCounterMicroAh ?: return null
        val endCounter = session.endCounterMicroAh ?: return null
        if (session.startPercent !in 0..100 || endPercent !in 0..100) return null
        if (startCounter <= 0L || endCounter <= startCounter) return null
        val deltaPercent = endPercent - session.startPercent
        if (deltaPercent < MIN_QUALIFYING_SOC_DELTA) return null
        val deltaMicroAh = endCounter - startCounter
        if (deltaMicroAh <= 0L) return null
        val capacity = (deltaMicroAh / 1_000.0) / (deltaPercent / 100.0)
        return capacity.takeIf { it.isFinite() && it in 500.0..20_000.0 }
    }

    fun estimateFromCounter(chargeCounterMicroAh: Long?, percent: Int?): Double? {
        if (chargeCounterMicroAh == null || chargeCounterMicroAh <= 0L ||
            percent == null || percent !in 1..100
        ) return null
        val capacity = (chargeCounterMicroAh / 1_000.0) / (percent / 100.0)
        return capacity.takeIf { it.isFinite() && it in 500.0..20_000.0 }
    }

    fun healthPercent(estimatedCapacityMah: Double?, designCapacityMah: Int?): Int? {
        if (estimatedCapacityMah == null || !estimatedCapacityMah.isFinite() ||
            estimatedCapacityMah <= 0.0 || designCapacityMah == null || designCapacityMah <= 0
        ) return null
        return (estimatedCapacityMah / designCapacityMah * 100.0).roundToInt().coerceIn(0, 100)
    }
}
