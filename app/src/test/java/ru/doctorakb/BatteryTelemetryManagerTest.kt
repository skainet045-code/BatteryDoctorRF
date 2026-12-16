package ru.doctorakb

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BatteryTelemetryManagerTest {
    @Test fun autoUsesMilliAmpsThroughFifteenThousand() {
        assertEquals(2636.0, BatteryTelemetryManager.toMilliAmps(2636L, CurrentUnit.AUTO)!!, 0.001)
        assertEquals(-1362.0, BatteryTelemetryManager.toMilliAmps(-1362L, CurrentUnit.AUTO)!!, 0.001)
        assertEquals(15000.0, BatteryTelemetryManager.toMilliAmps(15000L, CurrentUnit.AUTO)!!, 0.001)
        assertEquals(15.001, BatteryTelemetryManager.toMilliAmps(15001L, CurrentUnit.AUTO)!!, 0.001)
        assertEquals(-450.0, BatteryTelemetryManager.toMilliAmps(-450000L, CurrentUnit.AUTO)!!, 0.001)
    }
    @Test fun explicitUnitOverridesAutoDetection() {
        assertEquals(2.636, BatteryTelemetryManager.toMilliAmps(2636L, CurrentUnit.MICROAMPS)!!, 0.001)
        assertEquals(2636.0, BatteryTelemetryManager.toMilliAmps(2636L, CurrentUnit.MILLIAMPS)!!, 0.001)
    }
    @Test fun cableAveragesAcceptOnlyPositiveChargingCurrentAboveFiftyMilliAmps() {
        assertNull(BatteryTelemetryManager.positiveChargingCurrentMilliAmps(-900L, 2, CurrentUnit.AUTO))
        assertNull(BatteryTelemetryManager.positiveChargingCurrentMilliAmps(50L, 2, CurrentUnit.AUTO))
        assertNull(BatteryTelemetryManager.positiveChargingCurrentMilliAmps(900L, 3, CurrentUnit.AUTO))
        assertEquals(51.0, BatteryTelemetryManager.positiveChargingCurrentMilliAmps(51L, 2, CurrentUnit.AUTO)!!, 0.001)
    }

    @Test fun chargingPowerRejectsNegativeTransitionAndNonChargingStatus() {
        assertNull(BatteryTelemetryManager.chargingPowerMilliWatts(-900L, 2, CurrentUnit.AUTO, 4255))
        assertNull(BatteryTelemetryManager.chargingPowerMilliWatts(900L, 3, CurrentUnit.AUTO, 4255))
        assertEquals(3829L, BatteryTelemetryManager.chargingPowerMilliWatts(900L, 2, CurrentUnit.AUTO, 4255))
        assertEquals(3829L, BatteryTelemetryManager.chargingPowerMilliWatts(900000L, 2, CurrentUnit.AUTO, 4255))
    }
    @Test fun statusAlignedDisplayAndTransientPeakFilterRemainSeparate() {
        assertEquals(
            900.0,
            BatteryTelemetryManager.normalizeCurrentMilliAmps(
                rawCurrent = -900L,
                charging = true,
                unit = CurrentUnit.AUTO,
                status = 2
            )!!,
            0.001
        )
        // A brief negative transition sample is not a charging peak. Explicit manual
        // inversion is the opt-in path for devices whose charging polarity is reversed.
        assertNull(BatteryTelemetryManager.chargingPowerMilliWatts(-900L, 2, CurrentUnit.AUTO, 4255))
        assertEquals(
            3829L,
            BatteryTelemetryManager.chargingPowerMilliWatts(-900L, 2, CurrentUnit.AUTO, 4255, invertSign = true)
        )
    }
    @Test fun backupMigrationCorrectsSamsungMilliampHistoryAndDerivedValues() {
        val samples = JSONArray()
            .put(sample(1_000L, 69, 2_792_000L, 2_636L, 4_255, 2, 1))
            .put(sample(2_000L, 70, 2_830_000L, -120L, 4_255, 2, 1))
            .put(sample(3_000L, 95, 3_800_000L, -1_362L, 4_255, 3, 0))
        val cableRecords = JSONArray().put(JSONObject()
            .put("name", "Кабель").put("averageCurrentMa", 2.6)
            .put("stabilityPercent", 90).put("sampleCount", 20)
            .put("recordedAt", 2_000L).put("averagePowerWatts", 0.011))
        val root = JSONObject()
            .put("format", "doctor-akb-backup").put("version", 1)
            .put("database", JSONObject().put("batterySamples", samples)
                .put("chargeSessions", JSONArray().put(JSONObject()
                    .put("started_at", 1_000L).put("ended_at", 3_000L)
                    .put("start_percent", 69).put("last_percent", 95).put("end_percent", 95)
                    .put("start_counter_uah", 2_792_000L).put("last_counter_uah", 3_800_000L)
                    .put("end_counter_uah", 3_800_000L).put("max_temperature_c", 30.0)
                    .put("peak_power_mw", 11L))))
            .put("preferences", JSONObject()
                .put("doctor_akb_settings", JSONObject()
                    .put("battery_current_unit", "MICROAMPS")
                    .put("battery_current_sign_inverted", true))
                .put("doctor_akb_cable_tests", JSONObject().put("records_json", cableRecords.toString())))
        val migrated = BatteryTelemetryManager.migrateBackup(root)
        val settings = migrated.getJSONObject("preferences").getJSONObject("doctor_akb_settings")
        assertEquals("AUTO", settings.getString("battery_current_unit"))
        assertFalse(settings.getBoolean("battery_current_sign_inverted"))
        assertEquals(11216L, migrated.getJSONObject("database").getJSONArray("chargeSessions")
            .getJSONObject(0).getLong("peak_power_mw"))
        val corrected = JSONArray(migrated.getJSONObject("preferences")
            .getJSONObject("doctor_akb_cable_tests").getString("records_json")).getJSONObject(0)
        assertEquals(2600.0, corrected.getDouble("averageCurrentMa"), 0.001)
        assertEquals(11.0, corrected.getDouble("averagePowerWatts"), 0.001)

        val migratedAgain = BatteryTelemetryManager.migrateBackup(migrated)
        val correctedAgain = JSONArray(migratedAgain.getJSONObject("preferences")
            .getJSONObject("doctor_akb_cable_tests").getString("records_json")).getJSONObject(0)
        assertEquals(2600.0, correctedAgain.getDouble("averageCurrentMa"), 0.001)
        assertEquals(11.0, correctedAgain.getDouble("averagePowerWatts"), 0.001)
    }

    @Test fun legacyMicroampSettingAlwaysResetsSignForSmallCurrentHistory() {
        val samples = JSONArray()
            .put(sample(1_000L, 70, 2_800_000L, -2_600L, 4_200, 2, 1))
            .put(sample(2_000L, 71, 2_850_000L, -2_500L, 4_200, 2, 1))
        val backup = JSONObject()
            .put("format", "doctor-akb-backup")
            .put("version", 1)
            .put("database", JSONObject().put("batterySamples", samples))
            .put("preferences", JSONObject().put("doctor_akb_settings", JSONObject()
                .put("battery_current_unit", "MICROAMPS")
                .put("battery_current_sign_inverted", true)))
        val migrated = BatteryTelemetryManager.migrateBackup(backup)
        val settings = migrated.getJSONObject("preferences").getJSONObject("doctor_akb_settings")
        assertEquals("AUTO", settings.getString("battery_current_unit"))
        assertFalse(settings.getBoolean("battery_current_sign_inverted"))
    }

    @Test fun autoMigrationCorrectsCableValuesOnlyWhenLegacyThresholdWouldHaveScaledThem() {
        val records = JSONArray().put(JSONObject()
            .put("averageCurrentMa", 12.0).put("averagePowerWatts", 0.05))
        val root = JSONObject()
            .put("database", JSONObject().put("batterySamples", JSONArray()
                .put(sample(1_000L, 80, 3_000_000L, 12_000L, 4_200, 2, 1))))
            .put("preferences", JSONObject()
                .put("doctor_akb_settings", JSONObject().put("battery_current_unit", "AUTO"))
                .put("doctor_akb_cable_tests", JSONObject().put("records_json", records.toString())))
        val migrated = BatteryTelemetryManager.migrateBackup(root)
        val corrected = JSONArray(migrated.getJSONObject("preferences")
            .getJSONObject("doctor_akb_cable_tests").getString("records_json")).getJSONObject(0)
        assertEquals(12_000.0, corrected.getDouble("averageCurrentMa"), 0.001)
        assertEquals(50.0, corrected.getDouble("averagePowerWatts"), 0.001)
    }

    @Test fun autoMigrationDoesNotRescaleCableValuesWhenOldAutoDidNotScaleRawHistory() {
        val records = JSONArray().put(JSONObject()
            .put("averageCurrentMa", 2.6).put("averagePowerWatts", 0.011))
        val root = JSONObject()
            .put("database", JSONObject().put("batterySamples", JSONArray()
                .put(sample(1_000L, 80, 3_000_000L, 2_600L, 4_200, 2, 1))))
            .put("preferences", JSONObject()
                .put("doctor_akb_settings", JSONObject().put("battery_current_unit", "AUTO"))
                .put("doctor_akb_cable_tests", JSONObject().put("records_json", records.toString())))
        val migrated = BatteryTelemetryManager.migrateBackup(root)
        val corrected = JSONArray(migrated.getJSONObject("preferences")
            .getJSONObject("doctor_akb_cable_tests").getString("records_json")).getJSONObject(0)
        assertEquals(2.6, corrected.getDouble("averageCurrentMa"), 0.001)
        assertEquals(0.011, corrected.getDouble("averagePowerWatts"), 0.001)
    }

    @Test fun migrationPreservesExplicitMilliampUnitAndManualPolarity() {
        val root = JSONObject()
            .put("database", JSONObject().put("batterySamples", JSONArray()
                .put(sample(1_000L, 80, 3_000_000L, 2_600L, 4_200, 2, 1))))
            .put("preferences", JSONObject().put("doctor_akb_settings", JSONObject()
                .put("battery_current_unit", "MILLIAMPS")
                .put("battery_current_sign_inverted", true)))
        val migrated = BatteryTelemetryManager.migrateBackup(root)
        val settings = migrated.getJSONObject("preferences").getJSONObject("doctor_akb_settings")
        assertEquals("MILLIAMPS", settings.getString("battery_current_unit"))
        assertTrue(settings.getBoolean("battery_current_sign_inverted"))
    }

    @Test fun normalizationUsesChargingFlagWhenBatteryStatusIsUnavailable() {
        assertEquals(
            900.0,
            BatteryTelemetryManager.normalizeCurrentMilliAmps(
                rawCurrent = -900L,
                charging = true,
                unit = CurrentUnit.AUTO,
                status = null
            )!!,
            0.001
        )
        assertEquals(
            -900.0,
            BatteryTelemetryManager.normalizeCurrentMilliAmps(
                rawCurrent = 900L,
                charging = false,
                unit = CurrentUnit.AUTO,
                status = null
            )!!,
            0.001
        )
    }

    @Test fun normalizationPreservesSamsungRawPolarityAndHonorsManualInversion() {
        assertEquals(2636.0, BatteryTelemetryManager.normalizeCurrentMilliAmps(2636L, true)!!, 0.001)
        assertEquals(-1362.0, BatteryTelemetryManager.normalizeCurrentMilliAmps(-1362L, false)!!, 0.001)
        assertEquals(-21.0, BatteryTelemetryManager.normalizeCurrentMilliAmps(-21L, false)!!, 0.001)
    }
    @Test fun allPersistedCurrentUnitsAreAcceptedByBackupValidation() {
        CurrentUnit.values().forEach { unit ->
            assertTrue("Backup validator must accept ${unit.name}", BatteryTelemetryManager.isSupportedCurrentUnitName(unit.name))
        }
        assertFalse(BatteryTelemetryManager.isSupportedCurrentUnitName("UNKNOWN"))
    }

    private fun sample(time: Long, percent: Int, counter: Long, current: Long,
        voltage: Int, status: Int, plugged: Int) = JSONObject()
        .put("recorded_at", time).put("percent", percent).put("temperature_c", 30.0)
        .put("voltage_mv", voltage).put("current_ua", current).put("charge_counter_uah", counter)
        .put("plugged", plugged).put("plug_type", if (plugged == 1) 1 else 0)
        .put("battery_health", 2).put("technology", "Li-ion").put("status", status)
}
