package ru.doctorakb

import android.os.BatteryManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KernelAndBatteryReaderTest {
    @Test
    fun detectsSupportedManufacturerProfilesFromBuildIdentity() {
        assertEquals(
            BatteryManufacturerProfile.SAMSUNG_ONE_UI,
            KernelAndBatteryReader.detectProfile("samsung", "samsung", "SM-A155F")
        )
        assertEquals(
            BatteryManufacturerProfile.XIAOMI_POCO,
            KernelAndBatteryReader.detectProfile("Xiaomi", "POCO", "2311DRK48G")
        )
        assertEquals(
            BatteryManufacturerProfile.REALME_OPPO_ONEPLUS,
            KernelAndBatteryReader.detectProfile("OnePlus", "OnePlus", "CPH")
        )
        assertEquals(
            BatteryManufacturerProfile.GOOGLE_PIXEL,
            KernelAndBatteryReader.detectProfile("Google", "google", "Pixel 8")
        )
        assertEquals(
            BatteryManufacturerProfile.HUAWEI_HONOR,
            KernelAndBatteryReader.detectProfile("HUAWEI", "HONOR", "ANY")
        )
        assertEquals(
            BatteryManufacturerProfile.AUTO_DETECT,
            KernelAndBatteryReader.detectProfile("unknown", "unknown", "device")
        )
    }

    @Test
    fun manufacturerProfilesPrioritizeTheirKnownSysfsNodeFamilies() {
        assertEquals(
            "/sys/class/power_supply/battery/current_now",
            KernelAndBatteryReader.currentNowCandidates(BatteryManufacturerProfile.SAMSUNG_ONE_UI).first()
        )
        assertEquals(
            "/sys/class/power_supply/bms/current_now",
            KernelAndBatteryReader.currentNowCandidates(BatteryManufacturerProfile.XIAOMI_POCO).first()
        )
        assertEquals(
            "/sys/class/power_supply/battery/batt_current_now",
            KernelAndBatteryReader.currentNowCandidates(BatteryManufacturerProfile.REALME_OPPO_ONEPLUS).first()
        )
        assertEquals(
            "/sys/class/power_supply/main/current_now",
            KernelAndBatteryReader.currentNowCandidates(BatteryManufacturerProfile.GOOGLE_PIXEL).first()
        )
    }

    @Test
    fun parsesSysfsValuesAndConvertsUnitsWithoutInventingMissingMetrics() {
        val values = mapOf(
            "/sys/class/power_supply/battery/current_now" to "2636\n",
            "/sys/class/power_supply/battery/current_avg" to "2410",
            "/sys/class/power_supply/battery/voltage_now" to "4260000",
            "/sys/class/power_supply/battery/temp" to "307",
            "/sys/class/power_supply/battery/charge_full" to "4000000",
            "/sys/class/power_supply/battery/charge_full_design" to "4900000",
            "/sys/class/power_supply/battery/cycle_count" to "450"
        )

        val snapshot = KernelAndBatteryReader.parseSysfsSnapshot(readText = { values[it] })

        assertEquals(2636L, snapshot.currentNowRaw)
        assertEquals(2410L, snapshot.currentAverageRaw)
        assertEquals(4260, snapshot.voltageMilliVolts)
        assertEquals(30.7f, snapshot.temperatureC!!, 0.001f)
        assertEquals(4000, snapshot.fullCapacityMah)
        assertEquals(4900, snapshot.designCapacityMah)
        assertEquals(450, snapshot.cycleCount)
    }

    @Test
    fun batteryIntentTemperatureRejectsUnavailableSentinelAndAcceptsSubZeroValues() {
        assertEquals(-8.5f, temperatureCFromBatteryExtra(-85, true)!!, 0.001f)
        assertEquals(0f, temperatureCFromBatteryExtra(0, true)!!, 0.001f)
        assertEquals(null, temperatureCFromBatteryExtra(-1, true))
        assertEquals(null, temperatureCFromBatteryExtra(250, false))
        assertEquals(null, temperatureCFromBatteryExtra(1_001, true))
    }

    @Test
    fun parsesNegativeBatteryTemperatureInTenthsOfADegree() {
        val snapshot = KernelAndBatteryReader.parseSysfsSnapshot(readText = { path ->
            if (path.endsWith("/temp")) "-85" else null
        })
        assertEquals(-8.5f, snapshot.temperatureC!!, 0.001f)
    }

    @Test
    fun inaccessibleAndMalformedSysfsNodesRemainUnavailable() {
        val snapshot = KernelAndBatteryReader.parseSysfsSnapshot(readText = { path ->
            when {
                path.endsWith("/current_now") -> "not-a-number"
                path.endsWith("/voltage_now") -> ""
                path.endsWith("/temp") -> "-1"
                path.endsWith("/cycle_count") -> "999999999999999999999999"
                else -> null
            }
        })

        assertNull(snapshot.currentNowRaw)
        assertNull(snapshot.voltageMilliVolts)
        assertNull(snapshot.temperatureC)
        assertNull(snapshot.cycleCount)
        assertNull(snapshot.fullCapacityMah)
        assertNull(snapshot.designCapacityMah)
    }

    @Test
    fun autoModeUsesRequestedThresholdAndAlignsDirectionWithBatteryStatus() {
        assertEquals(
            2636.0,
            BatteryTelemetryManager.normalizeCurrentMilliAmps(
                rawCurrent = -2636L,
                charging = true,
                unit = CurrentUnit.AUTO,
                status = BatteryManager.BATTERY_STATUS_CHARGING
            )!!,
            0.001
        )
        assertEquals(
            -1362.0,
            BatteryTelemetryManager.normalizeCurrentMilliAmps(
                rawCurrent = 1362L,
                charging = false,
                unit = CurrentUnit.AUTO,
                status = BatteryManager.BATTERY_STATUS_DISCHARGING
            )!!,
            0.001
        )
        assertEquals(15_000.0, BatteryTelemetryManager.toMilliAmps(15_000L)!!, 0.001)
        assertEquals(15.001, BatteryTelemetryManager.toMilliAmps(15_001L)!!, 0.001)
        assertEquals(450.0, BatteryTelemetryManager.toMilliAmps(450_000L)!!, 0.001)
    }

    @Test
    fun manualUnitsAndInversionRemainAvailable() {
        assertEquals(263.6, BatteryTelemetryManager.toMilliAmps(2636L, CurrentUnit.DIVIDE_BY_TEN)!!, 0.001)
        assertEquals(-2636.0, BatteryTelemetryManager.normalizeCurrentMilliAmps(
            rawCurrent = 2636L,
            charging = true,
            invertSign = true,
            unit = CurrentUnit.AUTO,
            status = BatteryManager.BATTERY_STATUS_CHARGING
        )!!, 0.001)
    }
}
