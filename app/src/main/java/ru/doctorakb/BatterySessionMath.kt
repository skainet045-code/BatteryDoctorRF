package ru.doctorakb

import kotlin.math.roundToInt

/**
 * Conservative capacity estimation from Android's remaining charge counter.
 * A session is useful only when the battery percentage changes by at least
 * twenty points and the charge counter moves in the expected direction.
 */
object BatterySessionMath {
    private const val MIN_SOC_DELTA_PERCENT = 20

    fun estimateCapacityMah(
        startChargeCounterMicroAh: Long?,
        endChargeCounterMicroAh: Long?,
        startPercent: Int,
        endPercent: Int
    ): Double? {
        if (startChargeCounterMicroAh == null || endChargeCounterMicroAh == null) return null
        if (startChargeCounterMicroAh <= 0L || endChargeCounterMicroAh <= startChargeCounterMicroAh) return null
        if (startPercent !in 0..100 || endPercent !in 0..100) return null

        val stateOfChargeDelta = endPercent - startPercent
        if (stateOfChargeDelta < MIN_SOC_DELTA_PERCENT) return null

        val counterDeltaMicroAh = endChargeCounterMicroAh - startChargeCounterMicroAh
        if (counterDeltaMicroAh <= 0L) return null

        val deltaMah = counterDeltaMicroAh / 1_000.0
        val capacity = deltaMah / (stateOfChargeDelta / 100.0)
        return capacity.takeIf { it.isFinite() && it in 500.0..20_000.0 }
    }

    fun healthPercent(estimatedCapacityMah: Double?, designCapacityMah: Int?): Int? {
        if (estimatedCapacityMah == null || !estimatedCapacityMah.isFinite() ||
            estimatedCapacityMah <= 0.0 || designCapacityMah == null || designCapacityMah <= 0
        ) return null

        return (estimatedCapacityMah / designCapacityMah * 100.0)
            .roundToInt()
            .coerceIn(0, 100)
    }
}
