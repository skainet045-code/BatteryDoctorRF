package ru.doctorakb

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Transparent battery calculations based on readings reported by Android.
 *
 * Cycle values are normalized against a 200 percentage-point charge/discharge
 * throughput: a 20-point charging session is 0.10 used cycles.
 */
object BatteryMath {
    private data class WearBand(
        val lowerInclusive: Int,
        val upperExclusive: Int,
        val weight: Int
    )

    private val wearBands = listOf(
        WearBand(0, 50, 1),
        WearBand(50, 80, 2),
        WearBand(80, 90, 5),
        WearBand(90, 100, 10)
    )

    fun usedCycles(startPercent: Int, endPercent: Int): Double {
        validateChargeRange(startPercent, endPercent)
        return (endPercent - startPercent) / 200.0
    }

    /**
     * Returns weighted equivalent wear cycles for a charging segment.
     * The archive's published example (80% -> 100%) is 0.75 wear cycles.
     */
    fun weightedWear(startPercent: Int, endPercent: Int): Double {
        validateChargeRange(startPercent, endPercent)
        if (startPercent == endPercent) return 0.0

        val weightedPercentagePoints = wearBands.sumOf { band ->
            val overlapStart = max(startPercent, band.lowerInclusive)
            val overlapEnd = min(endPercent, band.upperExclusive)
            max(0, overlapEnd - overlapStart) * band.weight
        }
        return weightedPercentagePoints / 200.0
    }

    /**
     * Converts battery-side current (microamps) and battery voltage (millivolts)
     * into milliwatts. This is not USB input power.
     *
     * Android reports Integer.MIN_VALUE when CURRENT_NOW is unsupported.
     */
    fun powerMilliWatts(currentMicroAmps: Long, voltageMilliVolts: Int): Long? {
        if (currentMicroAmps == Long.MIN_VALUE || voltageMilliVolts <= 0) return null
        val milliWatts = abs(currentMicroAmps.toDouble()) * voltageMilliVolts / 1_000_000.0
        if (!milliWatts.isFinite() || milliWatts > Long.MAX_VALUE.toDouble()) return null
        return milliWatts.roundToLong()
    }

    private fun validateChargeRange(startPercent: Int, endPercent: Int) {
        require(startPercent in 0..100) { "startPercent must be between 0 and 100" }
        require(endPercent in 0..100) { "endPercent must be between 0 and 100" }
        require(endPercent >= startPercent) { "endPercent must not be below startPercent" }
    }
}
