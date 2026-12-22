package ru.doctorakb

import android.content.Context

data class BatteryAlertSettings(
    val lowBatteryPercent: Int = 20,
    val highChargePercent: Int = 80,
    val highTemperatureC: Int = 45,
    val lowBatteryEnabled: Boolean = true,
    val highChargeEnabled: Boolean = true,
    val highTemperatureEnabled: Boolean = true,
    val fullChargeEnabled: Boolean = true,
    val voiceAlertsEnabled: Boolean = true,
    val dualCellEnabled: Boolean = false,
    val currentUnit: CurrentUnit = CurrentUnit.AUTO,
    val invertCurrentSign: Boolean = false,
    val manufacturerProfile: BatteryManufacturerProfile = BatteryManufacturerProfile.AUTO_DETECT,
    val alarmScreenEnabled: Boolean = false,
    val autoStartOnPower: Boolean = false
) {
    fun save(context: Context) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
            .putInt(KEY_LOW_PERCENT, lowBatteryPercent.coerceIn(5, 50))
            .putInt(KEY_HIGH_PERCENT, highChargePercent.coerceIn(50, 100))
            .putInt(KEY_HIGH_TEMP, highTemperatureC.coerceIn(35, 60))
            .putBoolean(KEY_LOW_ENABLED, lowBatteryEnabled)
            .putBoolean(KEY_HIGH_ENABLED, highChargeEnabled)
            .putBoolean(KEY_TEMP_ENABLED, highTemperatureEnabled)
            .putBoolean(KEY_FULL_ENABLED, fullChargeEnabled)
            .putBoolean(KEY_VOICE_ENABLED, voiceAlertsEnabled)
            .putBoolean(KEY_DUAL_CELL, dualCellEnabled)
            .putString(KEY_CURRENT_UNIT, currentUnit.name)
            .putBoolean(KEY_INVERT_CURRENT_SIGN, invertCurrentSign)
            .putString(KEY_MANUFACTURER_PROFILE, manufacturerProfile.name)
            .putBoolean(KEY_ALARM_SCREEN, alarmScreenEnabled)
            .putBoolean(KEY_AUTO_START_POWER, autoStartOnPower)
            .apply()
    }

    companion object {
        internal const val PREFERENCES = "doctor_akb_settings"
        private const val KEY_LOW_PERCENT = "alert_low_percent"
        private const val KEY_HIGH_PERCENT = "alert_high_percent"
        private const val KEY_HIGH_TEMP = "alert_high_temp"
        private const val KEY_LOW_ENABLED = "alert_low_enabled"
        private const val KEY_HIGH_ENABLED = "alert_high_enabled"
        private const val KEY_TEMP_ENABLED = "alert_temp_enabled"
        private const val KEY_FULL_ENABLED = "alert_full_enabled"
        private const val KEY_VOICE_ENABLED = "voice_alerts_enabled"
        private const val KEY_VOICE_MIGRATION_VERSION = "voice_alerts_migration_version"
        private const val KEY_DUAL_CELL = "battery_dual_cell_enabled"
        private const val KEY_CURRENT_UNIT = "battery_current_unit"
        private const val KEY_INVERT_CURRENT_SIGN = "battery_current_sign_inverted"
        private const val KEY_MANUFACTURER_PROFILE = "battery_manufacturer_profile"
        private const val KEY_ALARM_SCREEN = "battery_alarm_screen_enabled"
        private const val KEY_MONITORING = "monitoring_enabled"
        private const val KEY_DESIGN_CAPACITY = "design_capacity_mah"
        private const val KEY_AUTO_START_POWER = "auto_start_on_power"

        fun load(context: Context): BatteryAlertSettings {
            val prefs = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            // Enable spoken alerts once for existing installations; later user changes are preserved.
            if (prefs.getInt(KEY_VOICE_MIGRATION_VERSION, 0) < 1) {
                prefs.edit().putBoolean(KEY_VOICE_ENABLED, true)
                    .putInt(KEY_VOICE_MIGRATION_VERSION, 1).apply()
            }
            return BatteryAlertSettings(
                lowBatteryPercent = prefs.getInt(KEY_LOW_PERCENT, 20).coerceIn(5, 50),
                highChargePercent = prefs.getInt(KEY_HIGH_PERCENT, 80).coerceIn(50, 100),
                highTemperatureC = prefs.getInt(KEY_HIGH_TEMP, 45).coerceIn(35, 60),
                lowBatteryEnabled = prefs.getBoolean(KEY_LOW_ENABLED, true),
                highChargeEnabled = prefs.getBoolean(KEY_HIGH_ENABLED, true),
                highTemperatureEnabled = prefs.getBoolean(KEY_TEMP_ENABLED, true),
                fullChargeEnabled = prefs.getBoolean(KEY_FULL_ENABLED, true),
                voiceAlertsEnabled = prefs.getBoolean(KEY_VOICE_ENABLED, true),
                dualCellEnabled = prefs.getBoolean(KEY_DUAL_CELL, false),
                currentUnit = runCatching {
                    CurrentUnit.valueOf(prefs.getString(KEY_CURRENT_UNIT, CurrentUnit.AUTO.name) ?: CurrentUnit.AUTO.name)
                }.getOrDefault(CurrentUnit.AUTO),
                invertCurrentSign = prefs.getBoolean(KEY_INVERT_CURRENT_SIGN, false),
                manufacturerProfile = runCatching {
                    BatteryManufacturerProfile.valueOf(
                        prefs.getString(KEY_MANUFACTURER_PROFILE, BatteryManufacturerProfile.AUTO_DETECT.name)
                            ?: BatteryManufacturerProfile.AUTO_DETECT.name
                    )
                }.getOrDefault(BatteryManufacturerProfile.AUTO_DETECT),
                alarmScreenEnabled = prefs.getBoolean(KEY_ALARM_SCREEN, false),
                autoStartOnPower = prefs.getBoolean(KEY_AUTO_START_POWER, false)
            )
        }

        fun isMonitoringEnabled(context: Context): Boolean =
            context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .getBoolean(KEY_MONITORING, false)

        fun setMonitoringEnabled(context: Context, enabled: Boolean) {
            context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_MONITORING, enabled)
                .apply()
        }

        fun designCapacityMah(context: Context): Int? {
            val value = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .getInt(KEY_DESIGN_CAPACITY, 0)
            return value.takeIf { it in 500..20_000 }
        }

        fun setDesignCapacityMah(context: Context, capacityMah: Int?) {
            context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putInt(KEY_DESIGN_CAPACITY, capacityMah?.coerceIn(500, 20_000) ?: 0)
                .apply()
        }
    }
}
