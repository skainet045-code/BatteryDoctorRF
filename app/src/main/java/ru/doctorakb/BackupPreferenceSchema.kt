package ru.doctorakb

/** Known SharedPreferences keys and their storage types, used to validate and restore backups safely. */
internal object BackupPreferenceSchema {
    enum class Kind { BOOLEAN, INTEGER, LONG, STRING }

    private val settingsKinds = mapOf(
        "alert_low_percent" to Kind.INTEGER,
        "alert_high_percent" to Kind.INTEGER,
        "alert_high_temp" to Kind.INTEGER,
        "alert_low_enabled" to Kind.BOOLEAN,
        "alert_high_enabled" to Kind.BOOLEAN,
        "alert_temp_enabled" to Kind.BOOLEAN,
        "alert_full_enabled" to Kind.BOOLEAN,
        "voice_alerts_enabled" to Kind.BOOLEAN,
        "voice_alerts_migration_version" to Kind.INTEGER,
        "battery_dual_cell_enabled" to Kind.BOOLEAN,
        "battery_current_unit" to Kind.STRING,
        "battery_current_sign_inverted" to Kind.BOOLEAN,
        "battery_manufacturer_profile" to Kind.STRING,
        "battery_alarm_screen_enabled" to Kind.BOOLEAN,
        "monitoring_enabled" to Kind.BOOLEAN,
        "design_capacity_mah" to Kind.INTEGER,
        "auto_start_on_power" to Kind.BOOLEAN,
        "battery_current_migration_v2" to Kind.BOOLEAN,
        "session_metrics_reset_at" to Kind.LONG,
        "onboarding_completed" to Kind.BOOLEAN,
        "notification_permission_requested" to Kind.BOOLEAN
    )

    fun kindFor(section: String, key: String): Kind? = when (section) {
        "doctor_akb_settings" -> settingsKinds[key]
        "doctor_akb_cable_tests" -> if (key == "records_json" || key == "usb_records_json") Kind.STRING else null
        "doctor_akb_idle_drain" -> if (key == "active_interval" || key == "completed_intervals") Kind.STRING else null
        else -> null
    }

    fun isValid(kind: Kind, value: Any): Boolean = when (kind) {
        Kind.BOOLEAN -> value is Boolean
        Kind.INTEGER -> value is Number && value.toDouble().isFinite() &&
            value.toDouble() % 1.0 == 0.0 &&
            value.toDouble() in Int.MIN_VALUE.toDouble()..Int.MAX_VALUE.toDouble()
        Kind.LONG -> value is Number && value.toDouble().isFinite() &&
            value.toDouble() % 1.0 == 0.0 &&
            value.toDouble() >= 0.0 && value.toDouble() < Long.MAX_VALUE.toDouble()
        Kind.STRING -> value is String
    }
}
