package ru.doctorakb

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject

/** Explicit user-triggered, local-only JSON backup and validated restore. */
class AppBackupManager(private val context: Context) {
    fun exportJson(): String = exportSnapshot(limitRows = true)

    /** Full internal snapshot: rollback must never truncate older local history. */
    private fun exportRollbackSnapshot(): String = exportSnapshot(limitRows = false)

    private fun exportSnapshot(limitRows: Boolean): String {
        val store = BatteryStore(context)
        try {
            return JSONObject().apply {
                put("format", FORMAT)
                put("version", VERSION)
                put("createdAt", System.currentTimeMillis())
                put("database", JSONObject().apply {
                    put("batterySamples", exportTable(
                        store.readableDatabase, "battery_samples", SAMPLE_COLUMNS,
                        if (limitRows) MAX_SAMPLES else null
                    ))
                    put("chargeSessions", exportTable(
                        store.readableDatabase, "charge_sessions", SESSION_COLUMNS,
                        if (limitRows) MAX_SESSIONS else null
                    ))
                })
                put("preferences", exportPreferences())
            }.toString(2)
        } finally {
            store.close()
        }
    }

    fun importJson(raw: String) {
        check(!BatteryAlertSettings.isMonitoringEnabled(context)) {
            "Перед импортом резервной копии остановите мониторинг аккумулятора."
        }
        validateBackup(raw)
        val journal = BackupRestoreJournal(context.filesDir)
        journal.prepare(exportRollbackSnapshot())
        try {
            applyBackup(raw)
            journal.clear()
        } catch (failure: Exception) {
            // Keep the journal if rollback fails; startup recovery will retry it.
            runCatching { journal.recover { snapshot -> applyBackup(snapshot, allowInternalSnapshot = true) } }
            throw failure
        }
    }

    /** Call before opening app stores or starting services. */
    fun recoverInterruptedImport() {
        BackupRestoreJournal(context.filesDir).recover { snapshot -> applyBackup(snapshot, allowInternalSnapshot = true) }
    }

    private fun validateBackup(raw: String, allowInternalSnapshot: Boolean = false) {
        if (!allowInternalSnapshot) {
            require(raw.length <= MAX_BACKUP_CHARS) { "Файл резервной копии слишком большой." }
        }
        val root = JSONObject(raw)
        require(root.optString("format") == FORMAT) { "Неизвестный формат резервной копии." }
        require(root.optInt("version", -1) == VERSION) { "Версия резервной копии не поддерживается." }
        val database = root.getJSONObject("database")
        validateRows(database.getJSONArray("batterySamples"), SAMPLE_COLUMNS, if (allowInternalSnapshot) Int.MAX_VALUE else MAX_SAMPLES)
        validateRows(database.getJSONArray("chargeSessions"), SESSION_COLUMNS, if (allowInternalSnapshot) Int.MAX_VALUE else MAX_SESSIONS)
        validatePreferences(root.getJSONObject("preferences"))
    }

    private fun applyBackup(raw: String, allowInternalSnapshot: Boolean = false) {
        validateBackup(raw, allowInternalSnapshot)
        val root = BatteryTelemetryManager.migrateBackup(JSONObject(raw))
        val database = root.getJSONObject("database")
        val samples = database.getJSONArray("batterySamples")
        val sessions = database.getJSONArray("chargeSessions")
        val preferences = root.getJSONObject("preferences")

        val store = BatteryStore(context)
        try {
            val db = store.writableDatabase
            db.beginTransaction()
            try {
                db.delete("battery_samples", null, null)
                db.delete("charge_sessions", null, null)
                insertRows(db, "battery_samples", samples, SAMPLE_COLUMNS)
                insertRows(db, "charge_sessions", sessions, SESSION_COLUMNS)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } finally {
            store.close()
        }
        restorePreferences(preferences)
    }

    private fun exportTable(db: SQLiteDatabase, table: String, columns: List<String>, limit: Int?): JSONArray {
        val result = JSONArray()
        val limitClause = limit?.let { " LIMIT $it" } ?: ""
        db.rawQuery("SELECT ${columns.joinToString(",")} FROM $table ORDER BY 1 DESC$limitClause", null).use { cursor ->
            while (cursor.moveToNext()) {
                val row = JSONObject()
                columns.forEachIndexed { index, name ->
                    if (cursor.isNull(index)) row.put(name, JSONObject.NULL)
                    else when (cursor.getType(index)) {
                        Cursor.FIELD_TYPE_INTEGER -> row.put(name, cursor.getLong(index))
                        Cursor.FIELD_TYPE_FLOAT -> row.put(name, cursor.getDouble(index))
                        Cursor.FIELD_TYPE_STRING -> row.put(name, cursor.getString(index))
                        else -> row.put(name, JSONObject.NULL)
                    }
                }
                result.put(row)
            }
        }
        return result
    }

    private fun validateRows(rows: JSONArray, columns: List<String>, limit: Int) {
        require(rows.length() <= limit) { "В резервной копии слишком много записей." }
        val textColumns = if (columns == SAMPLE_COLUMNS) setOf("technology") else emptySet()
        val realColumns = if (columns == SAMPLE_COLUMNS) setOf("temperature_c") else setOf("max_temperature_c")
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            require(row.keys().asSequence().all { it in columns }) { "В записи найдены неизвестные поля." }
            columns.forEach { key ->
                require(row.has(key)) { "В записи отсутствует поле $key." }
                if (row.isNull(key)) return@forEach
                val value = row.get(key)
                when {
                    key in textColumns -> require(value is String) { "Неверный тип поля $key." }
                    key in realColumns -> require(value is Number && value.toDouble().isFinite()) {
                        "Неверный тип поля $key."
                    }
                    else -> require(value is Number && value.toDouble().isFinite() &&
                        value.toDouble() % 1.0 == 0.0
                    ) { "Неверный тип поля $key." }
                }
            }
            if (columns == SAMPLE_COLUMNS) {
                require(row.getLong("recorded_at") > 0L)
                require(row.isNull("percent") || row.getInt("percent") in 0..100)
                require(row.getInt("plugged") in 0..1)
                require(row.getInt("plug_type") >= 0)
                require(row.getInt("battery_health") >= 0)
                require(row.getInt("status") >= 0)
            } else {
                val started = row.getLong("started_at")
                require(started > 0L)
                require(row.isNull("ended_at") || row.getLong("ended_at") >= started)
                require(row.getInt("start_percent") in 0..100)
                require(row.getInt("last_percent") in 0..100)
                require(row.isNull("end_percent") || row.getInt("end_percent") in 0..100)
            }
        }
    }

    private fun insertRows(db: SQLiteDatabase, table: String, rows: JSONArray, columns: List<String>) {
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            val values = android.content.ContentValues()
            columns.forEach { key ->
                val value = row.get(key)
                when {
                    value == JSONObject.NULL -> values.putNull(key)
                    value is Number -> {
                        if (value.toDouble() % 1.0 == 0.0) values.put(key, value.toLong())
                        else values.put(key, value.toDouble())
                    }
                    value is String -> values.put(key, value)
                    value is Boolean -> values.put(key, value)
                }
            }
            db.insertOrThrow(table, null, values)
        }
    }

    private fun exportPreferences(): JSONObject {
        val root = JSONObject()
        PREFERENCE_FILES.forEach { name ->
            val values = JSONObject()
            context.getSharedPreferences(name, Context.MODE_PRIVATE).all.forEach { (key, value) ->
                when (value) {
                    is String, is Boolean, is Int, is Long, is Float, is Double -> values.put(key, value)
                    is Set<*> -> values.put(key, JSONArray(value.filterIsInstance<String>()))
                }
            }
            root.put(name, values)
        }
        return root
    }

    private fun validatePreferences(root: JSONObject) {
        require(root.keys().asSequence().all { it in PREFERENCE_FILES }) { "В резервной копии найдены неизвестные разделы." }
        PREFERENCE_FILES.forEach { section ->
            if (!root.has(section)) return@forEach
            val values = root.get(section)
            require(values is JSONObject) { "Неверный формат раздела настроек." }
            require(values.length() <= 1000)
            values.keys().forEach { key ->
                val value = values.get(key)
                when (value) {
                    JSONObject.NULL, is String, is Boolean, is Number -> Unit
                    is JSONArray -> require((0 until value.length()).all { value.opt(it) is String }) {
                        "Неверный формат списка настроек."
                    }
                    else -> throw IllegalArgumentException("Неверный формат настройки.")
                }
                val expectedKind = BackupPreferenceSchema.kindFor(section, key)
                if (value !== JSONObject.NULL && expectedKind != null) {
                    require(BackupPreferenceSchema.isValid(expectedKind, value)) {
                        "Неверный тип настройки $key."
                    }
                }
                if (section == "doctor_akb_cable_tests" && key == "records_json") {
                    require(values.get(key) is String) { "Неверный формат истории тестов кабеля." }
                    CableTestBackupValidator.validate(values.getString(key))
                }
                if (section == "doctor_akb_cable_tests" && key == "usb_records_json") {
                    require(values.get(key) is String) { "Неверный формат истории USB-тестера." }
                    UsbTesterBackupValidator.validate(values.getString(key))
                }
            }
        }

        val settings = root.optJSONObject("doctor_akb_settings") ?: JSONObject()
        val integerRanges = mapOf(
            "alert_low_percent" to (5..50),
            "alert_high_percent" to (50..100),
            "alert_high_temp" to (35..60)
        )
        integerRanges.forEach { (key, range) ->
            if (settings.has(key)) {
                val value = settings.get(key)
                require(value is Number && value.toDouble() % 1.0 == 0.0 && value.toInt() in range) {
                    "Недопустимое значение настройки $key."
                }
            }
        }
        if (settings.has("battery_manufacturer_profile")) {
            val value = settings.get("battery_manufacturer_profile")
            require(value is String && runCatching {
                BatteryManufacturerProfile.valueOf(value)
            }.isSuccess) { "Недопустимый профиль производителя батареи." }
        }
        if (settings.has("design_capacity_mah")) {
            val value = settings.get("design_capacity_mah")
            require(value is Number && value.toDouble() % 1.0 == 0.0) {
                "Недопустимое значение проектной ёмкости."
            }
            require(value.toInt() == 0 || value.toInt() in 500..20_000) {
                "Проектная ёмкость должна быть от 500 до 20 000 мА·ч."
            }
        }
        if (settings.has("battery_current_unit")) {
            require(settings.get("battery_current_unit") is String &&
                BatteryTelemetryManager.isSupportedCurrentUnitName(settings.getString("battery_current_unit"))) {
                "Недопустимая единица измерения тока батареи."
            }
        }
        listOf("battery_current_sign_inverted", "battery_current_migration_v2").forEach { key ->
            if (settings.has(key)) require(settings.get(key) is Boolean) {
                "Недопустимый тип настройки $key."
            }
        }
        val booleanKeys = listOf(
            "alert_low_enabled", "alert_high_enabled", "alert_temp_enabled",
            "alert_full_enabled", "voice_alerts_enabled", "battery_dual_cell_enabled",
            "monitoring_enabled", "battery_alarm_screen_enabled"
        )
        booleanKeys.forEach { key ->
            if (settings.has(key)) require(settings.get(key) is Boolean) {
                "Недопустимый тип настройки $key."
            }
        }
    }

    private fun restorePreferences(root: JSONObject) {
        PREFERENCE_FILES.forEach { name ->
            val editor = context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear()
            val values = root.optJSONObject(name) ?: JSONObject()
            values.keys().forEach { key ->
                // Monitoring is a live service state, not a portable user preference.
                // Never resurrect it without an explicit start action after restore.
                if (name == "doctor_akb_settings" && key == "monitoring_enabled") return@forEach
                // An in-progress interval belongs to the old device/runtime timeline.
                // Completed idle-drain sessions remain restorable.
                if (name == "doctor_akb_idle_drain" && key == "active_interval") return@forEach
                when (val value = values.get(key)) {
                    JSONObject.NULL -> Unit
                    else -> {
                        when (BackupPreferenceSchema.kindFor(name, key)) {
                            BackupPreferenceSchema.Kind.BOOLEAN -> editor.putBoolean(key, value as Boolean)
                            BackupPreferenceSchema.Kind.INTEGER -> editor.putInt(key, (value as Number).toInt())
                            BackupPreferenceSchema.Kind.LONG -> editor.putLong(key, (value as Number).toLong())
                            BackupPreferenceSchema.Kind.STRING -> editor.putString(key, value as String)
                            null -> when (value) {
                                is String -> editor.putString(key, value)
                                is Boolean -> editor.putBoolean(key, value)
                                is Int -> editor.putInt(key, value)
                                is Long -> editor.putLong(key, value)
                                is Double -> editor.putFloat(key, value.toFloat())
                                is JSONArray -> editor.putStringSet(key, (0 until value.length()).map { value.getString(it) }.toSet())
                            }
                        }
                    }
                }
            }
            if (name == "doctor_akb_settings") editor.putBoolean("monitoring_enabled", false)
            check(editor.commit()) { "Не удалось сохранить настройки из резервной копии." }
        }
    }

    companion object {
        private const val FORMAT = "doctor-akb-backup"
        private const val VERSION = 1
        private const val MAX_SAMPLES = 20_000
        private const val MAX_SESSIONS = 2_000
        private const val MAX_BACKUP_CHARS = 20_000_000
        private val PREFERENCE_FILES = listOf(
            "doctor_akb_settings", "doctor_akb_cable_tests", "doctor_akb_idle_drain"
        )
        private val SAMPLE_COLUMNS = listOf(
            "recorded_at", "percent", "temperature_c", "voltage_mv", "current_ua",
            "charge_counter_uah", "plugged", "plug_type", "battery_health", "technology", "status"
        )
        private val SESSION_COLUMNS = listOf(
            "started_at", "ended_at", "start_percent", "last_percent", "end_percent",
            "start_counter_uah", "last_counter_uah", "end_counter_uah", "max_temperature_c", "peak_power_mw"
        )
    }
}
