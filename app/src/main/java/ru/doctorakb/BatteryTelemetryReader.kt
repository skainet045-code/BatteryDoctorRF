package ru.doctorakb

import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import java.util.ArrayDeque

/**
 * Normalizes raw battery current and smooths the last five samples. The legacy
 * current_ua database column stores the original property value for backup
 * compatibility; conversion occurs when the value is interpreted.
 */
object BatteryTelemetryReader {
    private val recentCurrentMa = ArrayDeque<Double>(5)
    private var lastChargingState: Boolean? = null
    private var lastCurrentUnit: CurrentUnit? = null
    private var lastInvertCurrentSign: Boolean? = null
    private var lastManufacturerProfile: BatteryManufacturerProfile? = null

    fun read(
        manager: BatteryManager,
        intent: Intent,
        recordedAt: Long = System.currentTimeMillis(),
        currentUnit: CurrentUnit = CurrentUnit.AUTO,
        invertCurrentSign: Boolean = false
    ): BatteryReading = BatteryReading.fromBatteryIntent(
        manager, intent, recordedAt, currentUnit, invertCurrentSign
    )

    /** Select a usable NOW sample, falling back to AVERAGE for stale/near-zero OEM readings. */
    fun selectCurrentProperty(currentNow: Long?, currentAverage: Long?): Long? {
        fun usable(value: Long?): Long? = value?.takeIf {
            it != Long.MIN_VALUE && kotlin.math.abs(it.toDouble()) > 1.0
        }
        return usable(currentNow) ?: usable(currentAverage)
    }

    @Synchronized
    fun smooth(reading: BatteryReading): BatteryReading {
        if ((lastChargingState != null && lastChargingState != reading.charging) ||
            (lastCurrentUnit != null && lastCurrentUnit != reading.currentUnit) ||
            (lastInvertCurrentSign != null && lastInvertCurrentSign != reading.invertCurrentSign) ||
            (lastManufacturerProfile != null && lastManufacturerProfile != reading.manufacturerProfile)
        ) recentCurrentMa.clear()
        lastChargingState = reading.charging
        lastCurrentUnit = reading.currentUnit
        lastInvertCurrentSign = reading.invertCurrentSign
        lastManufacturerProfile = reading.manufacturerProfile
        val normalized = BatteryTelemetryManager.normalizeCurrentMilliAmps(
            rawCurrent = reading.currentMicroAmps,
            charging = reading.charging,
            invertSign = reading.invertCurrentSign,
            unit = reading.currentUnit,
            status = reading.status
        ) ?: return reading.copy(smoothedCurrentMilliAmps = null)
        if (!normalized.isFinite()) return reading
        recentCurrentMa.addLast(normalized)
        while (recentCurrentMa.size > 5) recentCurrentMa.removeFirst()
        return reading.copy(smoothedCurrentMilliAmps = recentCurrentMa.average())
    }

    @Synchronized
    fun resetSmoothing() {
        recentCurrentMa.clear()
        lastChargingState = null
        lastCurrentUnit = null
        lastInvertCurrentSign = null
        lastManufacturerProfile = null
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
