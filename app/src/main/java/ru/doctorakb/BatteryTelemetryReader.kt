package ru.doctorakb

import android.content.Context
import android.os.BatteryManager
import java.util.ArrayDeque

/**
 * Normalizes raw battery current and smooths the last five samples. The legacy
 * current_ua database column stores the original property value for backup
 * compatibility; conversion occurs when the value is interpreted.
 */
object BatteryTelemetryReader {
    private val recentCurrentMa = ArrayDeque<Double>(5)

    @Synchronized
    fun smooth(reading: BatteryReading): BatteryReading {
        val normalized = BatteryDiagnostics.normalizeCurrentMilliAmps(
            reading.currentMicroAmps,
            reading.charging
        ) ?: return reading.copy(smoothedCurrentMilliAmps = null)
        if (!normalized.isFinite()) return reading
        recentCurrentMa.addLast(normalized)
        while (recentCurrentMa.size > 5) recentCurrentMa.removeFirst()
        return reading.copy(smoothedCurrentMilliAmps = recentCurrentMa.average())
    }

    @Synchronized
    fun resetSmoothing() {
        recentCurrentMa.clear()
    }
}

/** Optional OEM capacity hint. The editable manual setting remains authoritative. */
object BatteryCapacityProvider {
    fun getBatteryCapacityMah(context: Context): Int? = runCatching {
        val profileClass = Class.forName("com.android.internal.os.PowerProfile")
        val constructor = profileClass.getDeclaredConstructor(Context::class.java).apply { isAccessible = true }
        val profile = constructor.newInstance(context.applicationContext)
        val method = profileClass.getDeclaredMethod("getBatteryCapacity").apply { isAccessible = true }
        val value = (method.invoke(profile) as? Number)?.toDouble() ?: return null
        value.takeIf { it.isFinite() && it in 1_000.0..15_000.0 }?.toInt()
    }.getOrNull()
}
