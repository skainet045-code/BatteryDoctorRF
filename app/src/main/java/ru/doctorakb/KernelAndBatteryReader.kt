package ru.doctorakb

import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Build
import java.io.File
import kotlin.math.abs

enum class BatteryManufacturerProfile(val title: String) {
    AUTO_DETECT("Автоопределение"),
    SAMSUNG_ONE_UI("Samsung One UI"),
    XIAOMI_POCO("Xiaomi / POCO"),
    REALME_OPPO_ONEPLUS("Realme / OPPO / OnePlus"),
    GOOGLE_PIXEL("Google Pixel"),
    HUAWEI_HONOR("Huawei / Honor")
}

data class KernelBatterySnapshot(
    val currentNowRaw: Long? = null,
    val currentAverageRaw: Long? = null,
    val voltageMilliVolts: Int? = null,
    val temperatureC: Float? = null,
    val fullCapacityMah: Int? = null,
    val designCapacityMah: Int? = null,
    val cycleCount: Int? = null
)

/** Read optional kernel metrics and preserve BatteryManager fallback data when nodes are hidden. */
object KernelAndBatteryReader {
    private const val BATTERY_ROOT = "/sys/class/power_supply/battery"
    private const val MAX_CURRENT_RAW = BatteryTelemetryManager.MAX_RAW_CURRENT
    private val defaultCurrentNowPaths = listOf(
        "$BATTERY_ROOT/current_now", "$BATTERY_ROOT/batt_current_now",
        "/sys/class/power_supply/bms/current_now", "/sys/class/power_supply/main/current_now"
    )
    private val defaultCurrentAveragePaths = listOf(
        "$BATTERY_ROOT/current_avg", "/sys/class/power_supply/bms/current_avg",
        "/sys/class/power_supply/main/current_avg"
    )

    /** Vendor presets only change candidate order; they never guess a unit or fabricate a reading. */
    internal fun currentNowCandidates(profile: BatteryManufacturerProfile): List<String> {
        val preferred = when (profile) {
            BatteryManufacturerProfile.SAMSUNG_ONE_UI ->
                listOf("$BATTERY_ROOT/current_now", "$BATTERY_ROOT/batt_current_now")
            BatteryManufacturerProfile.XIAOMI_POCO ->
                listOf("/sys/class/power_supply/bms/current_now", "$BATTERY_ROOT/current_now")
            BatteryManufacturerProfile.REALME_OPPO_ONEPLUS ->
                listOf("$BATTERY_ROOT/batt_current_now", "$BATTERY_ROOT/current_now")
            BatteryManufacturerProfile.GOOGLE_PIXEL ->
                listOf("/sys/class/power_supply/main/current_now", "$BATTERY_ROOT/current_now")
            BatteryManufacturerProfile.HUAWEI_HONOR ->
                listOf("$BATTERY_ROOT/current_now", "/sys/class/power_supply/bms/current_now")
            BatteryManufacturerProfile.AUTO_DETECT -> emptyList()
        }
        return preferred + defaultCurrentNowPaths.filterNot(preferred::contains)
    }

    internal fun currentAverageCandidates(profile: BatteryManufacturerProfile): List<String> {
        val preferred = when (profile) {
            BatteryManufacturerProfile.XIAOMI_POCO ->
                listOf("/sys/class/power_supply/bms/current_avg", "$BATTERY_ROOT/current_avg")
            BatteryManufacturerProfile.SAMSUNG_ONE_UI,
            BatteryManufacturerProfile.REALME_OPPO_ONEPLUS,
            BatteryManufacturerProfile.GOOGLE_PIXEL,
            BatteryManufacturerProfile.HUAWEI_HONOR ->
                listOf("$BATTERY_ROOT/current_avg", "/sys/class/power_supply/bms/current_avg")
            BatteryManufacturerProfile.AUTO_DETECT -> emptyList()
        }
        return preferred + defaultCurrentAveragePaths.filterNot(preferred::contains)
    }
    private val voltagePaths = listOf("$BATTERY_ROOT/voltage_now", "/sys/class/power_supply/bms/voltage_now")
    private val temperaturePaths = listOf("$BATTERY_ROOT/temp", "/sys/class/power_supply/bms/temp")
    private val fullCapacityPaths = listOf("$BATTERY_ROOT/charge_full", "/sys/class/power_supply/bms/charge_full")
    private val designCapacityPaths = listOf("$BATTERY_ROOT/charge_full_design", "/sys/class/power_supply/bms/charge_full_design")
    private val cycleCountPaths = listOf("$BATTERY_ROOT/cycle_count", "/sys/class/power_supply/bms/cycle_count")

    fun detectProfile(manufacturer: String, brand: String, model: String): BatteryManufacturerProfile {
        val identity = "$manufacturer $brand $model".lowercase()
        return when {
            listOf("samsung", "sm-").any(identity::contains) -> BatteryManufacturerProfile.SAMSUNG_ONE_UI
            listOf("xiaomi", "poco", "redmi").any(identity::contains) -> BatteryManufacturerProfile.XIAOMI_POCO
            listOf("realme", "oppo", "oneplus").any(identity::contains) -> BatteryManufacturerProfile.REALME_OPPO_ONEPLUS
            listOf("google", "pixel").any(identity::contains) -> BatteryManufacturerProfile.GOOGLE_PIXEL
            listOf("huawei", "honor").any(identity::contains) -> BatteryManufacturerProfile.HUAWEI_HONOR
            else -> BatteryManufacturerProfile.AUTO_DETECT
        }
    }

    @Suppress("UNUSED_PARAMETER")
    fun read(
        context: Context,
        manager: BatteryManager,
        intent: Intent,
        settings: BatteryAlertSettings,
        recordedAt: Long = System.currentTimeMillis()
    ): BatteryReading {
        val detectedProfile = detectProfile(Build.MANUFACTURER.orEmpty(), Build.BRAND.orEmpty(), Build.MODEL.orEmpty())
        val effectiveProfile = settings.manufacturerProfile.takeUnless {
            it == BatteryManufacturerProfile.AUTO_DETECT
        } ?: detectedProfile
        val snapshot = parseSysfsSnapshot(::readSysfsNode, effectiveProfile)

        return BatteryReading.fromBatteryIntent(
            batteryManager = manager,
            intent = intent,
            recordedAt = recordedAt,
            currentUnit = settings.currentUnit,
            invertCurrentSign = settings.invertCurrentSign,
            manufacturerProfile = effectiveProfile,
            kernelSnapshot = snapshot
        )
    }

    internal fun parseSysfsSnapshot(
        readText: (String) -> String?,
        profile: BatteryManufacturerProfile = BatteryManufacturerProfile.AUTO_DETECT
    ): KernelBatterySnapshot {
        fun readLong(paths: List<String>): Long? = paths.firstNotNullOfOrNull { path ->
            runCatching { readText(path)?.trim()?.takeIf(String::isNotEmpty)?.toLong() }.getOrNull()
        }
        val currentNow = readLong(currentNowCandidates(profile))?.takeIf { abs(it.toDouble()) <= MAX_CURRENT_RAW.toDouble() }
        val currentAverage = readLong(currentAverageCandidates(profile))?.takeIf { abs(it.toDouble()) <= MAX_CURRENT_RAW.toDouble() }
        val voltageRaw = readLong(voltagePaths)
        val voltageMilliVolts = voltageRaw?.let { raw ->
            val converted = if (raw >= 100_000L) raw / 1_000L else raw
            converted.takeIf { it in 2_000L..20_000L }?.toInt()
        }
        // Sysfs temperature nodes may report tenths of a degree on either side of zero.
        // -1 is commonly used by vendor nodes as an unavailable sentinel.
        val temperatureRaw = readLong(temperaturePaths)?.takeIf { it != -1L }
        val temperatureC = temperatureRaw?.let { raw ->
            val converted = if (raw < 0L || raw > 100L) raw / 10.0 else raw.toDouble()
            converted.takeIf { it in -30.0..100.0 }?.toFloat()
        }
        fun capacityMah(paths: List<String>): Int? = readLong(paths)?.let { raw ->
            val converted = if (raw >= 100_000L) raw / 1_000L else raw
            converted.takeIf { it in 500L..20_000L }?.toInt()
        }
        val cycles = readLong(cycleCountPaths)?.takeIf { it in 0L..20_000L }?.toInt()
        return KernelBatterySnapshot(
            currentNowRaw = currentNow,
            currentAverageRaw = currentAverage,
            voltageMilliVolts = voltageMilliVolts,
            temperatureC = temperatureC,
            fullCapacityMah = capacityMah(fullCapacityPaths),
            designCapacityMah = capacityMah(designCapacityPaths),
            cycleCount = cycles
        )
    }

    private fun readSysfsNode(path: String): String? = runCatching {
        val file = File(path)
        if (file.isFile && file.canRead()) file.readText().take(64) else null
    }.getOrNull()
}
