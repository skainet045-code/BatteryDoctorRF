package ru.doctorakb

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/**
 * Converts the raw CURRENT_NOW/CURRENT_AVERAGE value to signed mA.
 * Android documents µA, but some Samsung firmware builds expose mA in this property.
 * AUTO therefore treats |raw| <= 15,000 as mA and larger values as µA.
 */
object BatteryTelemetryManager {
    const val AUTO_MILLIAMP_LIMIT = 15_000L
    const val MAX_RAW_CURRENT = 20_000_000L

    fun isSupportedCurrentUnitName(value: String): Boolean =
        CurrentUnit.values().any { it.name == value }
    private const val BATTERY_STATUS_CHARGING = 2
    private const val BATTERY_STATUS_DISCHARGING = 3

    fun toMilliAmps(rawCurrent: Long?, unit: CurrentUnit = CurrentUnit.AUTO): Double? {
        if (rawCurrent == null || rawCurrent == Long.MIN_VALUE ||
            abs(rawCurrent.toDouble()) > MAX_RAW_CURRENT.toDouble()
        ) return null
        val magnitude = abs(rawCurrent.toDouble())
        val result = when (unit) {
            CurrentUnit.AUTO -> if (magnitude <= AUTO_MILLIAMP_LIMIT) rawCurrent.toDouble()
                else rawCurrent.toDouble() / 1_000.0
            CurrentUnit.MICROAMPS -> rawCurrent.toDouble() / 1_000.0
            CurrentUnit.MILLIAMPS -> rawCurrent.toDouble()
            CurrentUnit.DIVIDE_BY_TEN -> rawCurrent.toDouble() / 10.0
        }
        return result.takeIf { it.isFinite() }
    }

    fun normalizeCurrentMilliAmps(
        rawCurrent: Long?,
        charging: Boolean,
        invertSign: Boolean = false,
        unit: CurrentUnit = CurrentUnit.AUTO,
        status: Int? = null
    ): Double? {
        val rawMilliAmps = toMilliAmps(rawCurrent, unit) ?: return null
        val statusAligned = when (status) {
            BATTERY_STATUS_CHARGING -> abs(rawMilliAmps)
            BATTERY_STATUS_DISCHARGING -> -abs(rawMilliAmps)
            // Some OEM/property paths do not provide a usable status code.
            // In that case, retain the caller's charging-state fallback.
            else -> if (charging) abs(rawMilliAmps) else -abs(rawMilliAmps)
        }
        // Manual inversion remains the last, explicit override.
        return if (invertSign) -statusAligned else statusAligned
    }

    /** Positive raw charging current for averages; rejects transients, discharging and FULL. */
    fun positiveChargingCurrentMilliAmps(
        rawCurrent: Long?,
        status: Int,
        unit: CurrentUnit,
        invertSign: Boolean = false
    ): Double? {
        if (status != BATTERY_STATUS_CHARGING) return null
        val signedCurrentMa = toMilliAmps(rawCurrent, unit) ?: return null
        val effectiveCurrentMa = if (invertSign) -signedCurrentMa else signedCurrentMa
        return effectiveCurrentMa.takeIf { it > 50.0 }
    }

    /** Only a positive, meaningful raw charging sample may contribute to session peak power. */
    fun chargingPowerMilliWatts(
        rawCurrent: Long?,
        status: Int,
        unit: CurrentUnit,
        voltageMilliVolts: Int?,
        invertSign: Boolean = false
    ): Long? {
        if (voltageMilliVolts == null || voltageMilliVolts <= 0) return null
        val effectiveCurrentMa = positiveChargingCurrentMilliAmps(rawCurrent, status, unit, invertSign)
            ?: return null
        val power = effectiveCurrentMa * voltageMilliVolts / 1_000.0
        return power.takeIf { it.isFinite() && it > 0.0 }?.toLong()
    }

    fun isMilliampHistory(samples: JSONArray): Boolean {
        var maxMagnitude = 0.0
        for (i in 0 until samples.length()) {
            val row = samples.optJSONObject(i) ?: continue
            if (row.isNull("current_ua") || !row.has("current_ua")) continue
            val raw = row.optLong("current_ua", Long.MIN_VALUE)
            if (raw == Long.MIN_VALUE || raw == 0L) continue
            maxMagnitude = maxOf(maxMagnitude, abs(raw.toDouble()))
        }
        return maxMagnitude >= 1.0 && maxMagnitude < AUTO_MILLIAMP_LIMIT.toDouble()
    }

    /** Values above the former 10,000 AUTO threshold were incorrectly divided by 1,000. */
    fun hasLegacyAutoScaledSamples(samples: JSONArray): Boolean {
        for (i in 0 until samples.length()) {
            val row = samples.optJSONObject(i) ?: continue
            val raw = row.optLong("current_ua", Long.MIN_VALUE)
            if (raw != Long.MIN_VALUE && abs(raw.toDouble()) > 10_000.0 &&
                abs(raw.toDouble()) <= AUTO_MILLIAMP_LIMIT.toDouble()
            ) return true
        }
        return false
    }

    fun hasSamsungPolarity(samples: JSONArray): Boolean {
        var chargingPositive = 0
        var dischargingNegative = 0
        for (i in 0 until samples.length()) {
            val row = samples.optJSONObject(i) ?: continue
            val raw = row.optLong("current_ua", Long.MIN_VALUE)
            when (row.optInt("status", -1)) {
                BATTERY_STATUS_CHARGING -> if (raw > 0L) chargingPositive++
                BATTERY_STATUS_DISCHARGING -> if (raw < 0L) dischargingNegative++
            }
        }
        return chargingPositive > 0 && dischargingNegative > 0
    }

    /**
     * Migrates v1 JSON without changing raw current_ua or charge_counter_uah values.
     * Derived peak power and old cable-test aggregates are corrected only when
     * the batterySamples history proves the small-value Samsung mA convention.
     */
    fun migrateBackup(source: JSONObject): JSONObject {
        val root = JSONObject(source.toString())
        val database = root.optJSONObject("database") ?: return root
        val samples = database.optJSONArray("batterySamples") ?: return root
        if (!isMilliampHistory(samples)) return root

        val preferences = root.optJSONObject("preferences") ?: JSONObject().also {
            root.put("preferences", it)
        }
        val settings = preferences.optJSONObject("doctor_akb_settings") ?: JSONObject().also {
            preferences.put("doctor_akb_settings", it)
        }
        if (!settings.has("battery_current_unit")) settings.put("battery_current_unit", CurrentUnit.AUTO.name)
        if (!settings.has("battery_current_sign_inverted")) settings.put("battery_current_sign_inverted", false)
        val oldUnit = settings.optString("battery_current_unit", CurrentUnit.AUTO.name)
        if (oldUnit == CurrentUnit.MICROAMPS.name) {
            settings.put("battery_current_unit", CurrentUnit.AUTO.name)
            settings.put("battery_current_sign_inverted", false)
        }
        settings.put("battery_current_migration_v2", true)

        database.optJSONArray("chargeSessions")?.let { sessions ->
            for (i in 0 until sessions.length()) {
                val session = sessions.optJSONObject(i) ?: continue
                val peak = calculateSessionPeakPowerMilliWatts(
                    samples,
                    session.optLong("started_at", -1L),
                    if (session.isNull("ended_at")) null else session.optLong("ended_at")
                )
                if (peak == null) session.put("peak_power_mw", JSONObject.NULL)
                else session.put("peak_power_mw", peak)
            }
        }

        val cablePreferences = preferences.optJSONObject("doctor_akb_cable_tests")
        val rawRecords = cablePreferences?.optString("records_json", null)
        val correctCableDerivedValues = oldUnit == CurrentUnit.MICROAMPS.name ||
            (oldUnit == CurrentUnit.AUTO.name && hasLegacyAutoScaledSamples(samples))
        if (correctCableDerivedValues && !rawRecords.isNullOrBlank()) {
            val records = runCatching { JSONArray(rawRecords) }.getOrNull()
            if (records != null) {
                for (i in 0 until records.length()) {
                    val record = records.optJSONObject(i) ?: continue
                    val current = record.optDouble("averageCurrentMa", Double.NaN)
                    if (current.isFinite() && current > 0.0 && current < 15.0) {
                        record.put("averageCurrentMa", current * 1_000.0)
                        if (!record.isNull("averagePowerWatts")) {
                            val power = record.optDouble("averagePowerWatts", Double.NaN)
                            if (power.isFinite() && power >= 0.0) {
                                record.put("averagePowerWatts", power * 1_000.0)
                            }
                        }
                    }
                }
                cablePreferences.put("records_json", records.toString())
            }
        }
        return root
    }

    fun calculateSessionPeakPowerMilliWatts(
        samples: JSONArray,
        startedAt: Long,
        endedAt: Long?
    ): Long? {
        if (startedAt <= 0L) return null
        var peak: Long? = null
        for (i in 0 until samples.length()) {
            val row = samples.optJSONObject(i) ?: continue
            val time = row.optLong("recorded_at", -1L)
            if (time < startedAt || (endedAt != null && time > endedAt)) continue
            val power = chargingPowerMilliWatts(
                rawCurrent = if (row.isNull("current_ua")) null else row.optLong("current_ua"),
                status = row.optInt("status", -1),
                unit = CurrentUnit.AUTO,
                voltageMilliVolts = row.optInt("voltage_mv", -1)
            )
            if (power != null) peak = maxOf(peak ?: 0L, power)
        }
        return peak
    }

    /** One-time migration of already stored local Samsung telemetry and derived values. */
    fun migrateLocalData(context: Context) {
        val settingsPrefs = context.getSharedPreferences(BatteryAlertSettings.PREFERENCES, Context.MODE_PRIVATE)
        if (settingsPrefs.getBoolean("battery_current_migration_v2", false)) return
        val dbFile = context.getDatabasePath("doctor-akb.db")
        if (!dbFile.exists()) return

        runCatching {
            val db = SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE)
            db.use {
                val samples = JSONArray()
                db.rawQuery(
                    "SELECT recorded_at, current_ua, voltage_mv, status FROM battery_samples ORDER BY recorded_at DESC LIMIT 20000",
                    null
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        samples.put(JSONObject()
                            .put("recorded_at", cursor.getLong(0))
                            .put("current_ua", if (cursor.isNull(1)) JSONObject.NULL else cursor.getLong(1))
                            .put("voltage_mv", if (cursor.isNull(2)) JSONObject.NULL else cursor.getInt(2))
                            .put("status", cursor.getInt(3)))
                    }
                }
                if (samples.length() == 0) return@use
                val hasNonZeroCurrent = (0 until samples.length()).any { index ->
                    val row = samples.optJSONObject(index)
                    row != null && !row.isNull("current_ua") && row.optLong("current_ua") != 0L
                }
                if (!hasNonZeroCurrent) return@use
                val earliestSampleAt = (0 until samples.length()).mapNotNull { index ->
                    samples.optJSONObject(index)?.optLong("recorded_at")?.takeIf { it > 0L }
                }.minOrNull() ?: return@use
                val sessions = JSONArray()
                db.rawQuery(
                    "SELECT started_at, ended_at, peak_power_mw FROM charge_sessions WHERE started_at >= ? ORDER BY started_at ASC",
                    arrayOf(earliestSampleAt.toString())
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        sessions.put(JSONObject()
                            .put("started_at", cursor.getLong(0))
                            .put("ended_at", if (cursor.isNull(1)) JSONObject.NULL else cursor.getLong(1))
                            .put("peak_power_mw", if (cursor.isNull(2)) JSONObject.NULL else cursor.getLong(2)))
                    }
                }
                val cablePrefs = context.getSharedPreferences("doctor_akb_cable_tests", Context.MODE_PRIVATE)
                val settings = JSONObject()
                    .put("battery_current_unit", settingsPrefs.getString("battery_current_unit", CurrentUnit.AUTO.name))
                    .put("battery_current_sign_inverted", settingsPrefs.getBoolean("battery_current_sign_inverted", false))
                val cable = JSONObject()
                cablePrefs.getString("records_json", null)?.let { cable.put("records_json", it) }
                val root = JSONObject()
                    .put("database", JSONObject().put("batterySamples", samples).put("chargeSessions", sessions))
                    .put("preferences", JSONObject()
                        .put("doctor_akb_settings", settings)
                        .put("doctor_akb_cable_tests", cable))
                val migrated = migrateBackup(root)
                val oldUnit = settings.optString("battery_current_unit")
                val isSamsung = isMilliampHistory(samples)
                val correctCableDerivedValues = oldUnit == CurrentUnit.MICROAMPS.name ||
                    (oldUnit == CurrentUnit.AUTO.name && hasLegacyAutoScaledSamples(samples))
                val editor = settingsPrefs.edit().putBoolean("battery_current_migration_v2", true)
                if (isSamsung && oldUnit == CurrentUnit.MICROAMPS.name) {
                    editor.putString("battery_current_unit", CurrentUnit.AUTO.name)
                    editor.putBoolean("battery_current_sign_inverted", false)
                }
                if (isSamsung) {
                    val migratedSessions = migrated.getJSONObject("database").getJSONArray("chargeSessions")
                    db.beginTransaction()
                    try {
                        for (i in 0 until migratedSessions.length()) {
                            val row = migratedSessions.getJSONObject(i)
                            val values = ContentValues()
                            if (row.isNull("peak_power_mw")) values.putNull("peak_power_mw")
                            else values.put("peak_power_mw", row.getLong("peak_power_mw"))
                            val started = row.getLong("started_at")
                            if (row.isNull("ended_at")) {
                                db.update("charge_sessions", values, "started_at = ? AND ended_at IS NULL", arrayOf(started.toString()))
                            } else {
                                db.update("charge_sessions", values, "started_at = ? AND ended_at = ?", arrayOf(started.toString(), row.getLong("ended_at").toString()))
                            }
                        }
                        db.setTransactionSuccessful()
                    } finally {
                        db.endTransaction()
                    }
                    if (correctCableDerivedValues) {
                        val migratedCable = migrated.getJSONObject("preferences").getJSONObject("doctor_akb_cable_tests")
                        val raw = migratedCable.optString("records_json", null)
                        if (raw != null) check(cablePrefs.edit().putString("records_json", raw).commit()) {
                            "Не удалось сохранить миграцию истории тестов кабеля."
                        }
                    }
                }
                check(editor.commit()) { "Не удалось сохранить миграцию единиц тока." }
            }
        }
    }
}
