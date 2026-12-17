package ru.doctorakb

import android.os.BatteryManager

data class ObservedCycleSample(val recordedAt: Long, val percent: Int, val plugged: Boolean, val status: Int)

object ObservedCycleMath {
    fun estimate(readings: List<ObservedCycleSample>, maxGapMillis: Long = 5L * 60L * 1_000L): Double {
        if (maxGapMillis <= 0L) return 0.0
        val ordered = readings.sortedBy { it.recordedAt }
        var observedDropPercent = 0.0
        ordered.zipWithNext().forEach { (previous, current) ->
            val gap = current.recordedAt - previous.recordedAt
            if (gap !in 1L..maxGapMillis) return@forEach
            if (previous.percent !in 0..100 || current.percent !in 0..100) return@forEach
            if (previous.plugged || current.plugged) return@forEach
            if (previous.status != BatteryManager.BATTERY_STATUS_DISCHARGING ||
                current.status != BatteryManager.BATTERY_STATUS_DISCHARGING) return@forEach
            val drop = previous.percent - current.percent
            if (drop > 0) observedDropPercent += drop.toDouble()
        }
        return observedDropPercent / 100.0
    }
}
