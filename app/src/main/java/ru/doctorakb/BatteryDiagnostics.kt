package ru.doctorakb

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Pure, unit-testable helpers for interpreting Android battery-side telemetry.
 * They deliberately do not claim to measure power at the USB connector.
 */
object BatteryDiagnostics {
    /**
     * Android documents CURRENT_NOW in microamps, while some OEM interfaces expose
     * milliamp-sized magnitudes. Values below 10,000 are treated as mA; larger
     * values are treated as µA. Polarity follows the reported battery status.
     */
    fun normalizeCurrentMilliAmps(
        currentMicroAmps: Long?,
        charging: Boolean,
        invertSign: Boolean = false,
        unit: CurrentUnit = CurrentUnit.AUTO
    ): Double? {
        if (currentMicroAmps == null || currentMicroAmps == Long.MIN_VALUE) return null
        val rawMagnitude = abs(currentMicroAmps.toDouble())
        val magnitude = when (unit) {
            CurrentUnit.AUTO -> if (rawMagnitude >= 10_000.0) rawMagnitude / 1_000.0 else rawMagnitude
            CurrentUnit.MICROAMPS -> rawMagnitude / 1_000.0
            CurrentUnit.MILLIAMPS -> rawMagnitude
        }
        if (!magnitude.isFinite()) return null
        val expected = if (charging) magnitude else -magnitude
        return if (invertSign) -expected else expected
    }

    fun averageCurrentMilliAmps(samplesMicroAmps: List<Long>): Double? {
        val valid = samplesMicroAmps.filter { it != Long.MIN_VALUE }
        if (valid.isEmpty()) return null
        return valid.map { raw ->
            val magnitude = abs(raw.toDouble())
            if (magnitude >= 10_000.0) magnitude / 1_000.0 else magnitude
        }.average()
    }

    /** Battery-side watts = mA × mV / 1,000,000. */
    fun powerWatts(currentMilliAmps: Double?, voltageMilliVolts: Int?): Double? {
        if (currentMilliAmps == null || voltageMilliVolts == null || voltageMilliVolts <= 0) return null
        val watts = abs(currentMilliAmps) * voltageMilliVolts / 1_000_000.0
        return watts.takeIf { it.isFinite() && it >= 0.0 }
    }

    fun effectiveCapacityMah(capacityMah: Double?, dualCell: Boolean): Double? {
        if (capacityMah == null || !capacityMah.isFinite() || capacityMah <= 0.0) return null
        return if (dualCell) capacityMah * 2.0 else capacityMah
    }

    /**
     * Estimates minutes to a target SOC from remaining capacity and average
     * positive charging current. Returns null when a trustworthy estimate is
     * not possible (unsupported sensor, no charge, invalid range).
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
        val neededMah = capacityMah * (targetPercent - currentPercent) / 100.0
        val minutes = neededMah / averageChargingCurrentMa * 60.0
        if (!minutes.isFinite() || minutes > Long.MAX_VALUE.toDouble()) return null
        return minutes.roundToLong().coerceAtLeast(1)
    }

    /**
     * Descriptive stability metric for a 30-second cable test. The score is
     * based on peak-to-peak spread relative to mean current; it is not a USB
     * protocol certification or a universal cable-quality benchmark.
     */
    fun currentStabilityPercent(samplesMilliAmps: List<Double>): Int? {
        val valid = samplesMilliAmps.filter { it.isFinite() && it > 0.0 }
        if (valid.size < 2) return null
        val mean = valid.average()
        if (mean <= 0.0) return null
        val relativeSpread = (valid.maxOrNull()!! - valid.minOrNull()!!) / mean
        return ((1.0 - relativeSpread).coerceIn(0.0, 1.0) * 100.0).roundToLong().toInt()
    }
}
