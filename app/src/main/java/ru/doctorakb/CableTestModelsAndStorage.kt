package ru.doctorakb

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class CableTestEvaluation(
    val averageCurrentMa: Double,
    val stabilityPercent: Int,
    val sampleCount: Int,
    val averagePowerWatts: Double? = null,
    val batteryPercent: Int? = null,
    val temperatureC: Double? = null
)

data class CableTestRecord(
    val id: String,
    val name: String,
    val averageCurrentMa: Double,
    val stabilityPercent: Int,
    val sampleCount: Int,
    val recordedAt: Long,
    val averagePowerWatts: Double? = null,
    val batteryPercent: Int? = null,
    val temperatureC: Double? = null
)

/** Local-only cable-test storage. The JSON preference is included in app backups. */
class CableTestRepository(context: Context) {
    private val preferences = context.applicationContext
        .getSharedPreferences("doctor_akb_cable_tests", Context.MODE_PRIVATE)

    fun load(): List<CableTestRecord> {
        val raw = preferences.getString(KEY_RECORDS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val record = CableTestMath.createRecord(
                        name = item.optString("name"),
                        averageCurrentMa = item.optDouble("averageCurrentMa", Double.NaN),
                        stabilityPercent = item.optInt("stabilityPercent", -1),
                        sampleCount = item.optInt("sampleCount", 0),
                        recordedAt = item.optLong("recordedAt", -1L),
                        id = item.optString("id", UUID.randomUUID().toString()),
                        averagePowerWatts = if (item.isNull("averagePowerWatts")) null else item.optDouble("averagePowerWatts", Double.NaN),
                        batteryPercent = if (item.isNull("batteryPercent")) null else item.optInt("batteryPercent", -1),
                        temperatureC = if (item.isNull("temperatureC")) null else item.optDouble("temperatureC", Double.NaN)
                    )
                    if (record != null) add(record)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun save(record: CableTestRecord): List<CableTestRecord> =
        persist((load().filterNot { it.id == record.id } + record).take(50))

    fun delete(id: String): List<CableTestRecord> = persist(load().filterNot { it.id == id })

    fun loadUsbMeasurements(): List<UsbTesterRecord> {
        val raw = preferences.getString(KEY_USB_RECORDS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val record = UsbTesterMeasurement.create(
                        adapterName = item.optString("adapterName"),
                        cableName = item.optString("cableName"),
                        voltageV = item.optDouble("voltageV", Double.NaN),
                        currentA = item.optDouble("currentA", Double.NaN),
                        recordedAt = item.optLong("recordedAt", -1L),
                        id = item.optString("id")
                    )
                    if (record != null) add(record)
                }
            }.sortedByDescending { it.recordedAt }
        }.getOrDefault(emptyList())
    }

    fun saveUsbMeasurement(record: UsbTesterRecord): List<UsbTesterRecord> {
        val ranked = (loadUsbMeasurements().filterNot { it.id == record.id } + record)
            .sortedByDescending { it.recordedAt }.take(50)
        val array = JSONArray()
        ranked.forEach { item ->
            array.put(JSONObject().apply {
                put("id", item.id)
                put("adapterName", item.adapterName)
                put("cableName", item.cableName)
                put("voltageV", item.voltageV)
                put("currentA", item.currentA)
                put("recordedAt", item.recordedAt)
            })
        }
        preferences.edit().putString(KEY_USB_RECORDS, array.toString()).apply()
        return ranked
    }

    fun deleteUsbMeasurement(id: String): List<UsbTesterRecord> {
        val remaining = loadUsbMeasurements().filterNot { it.id == id }
        val array = JSONArray()
        remaining.forEach { item ->
            array.put(JSONObject().apply {
                put("id", item.id)
                put("adapterName", item.adapterName)
                put("cableName", item.cableName)
                put("voltageV", item.voltageV)
                put("currentA", item.currentA)
                put("recordedAt", item.recordedAt)
            })
        }
        preferences.edit().putString(KEY_USB_RECORDS, array.toString()).apply()
        return remaining
    }

    private fun persist(records: List<CableTestRecord>): List<CableTestRecord> {
        val ranked = CableTestMath.rank(records)
        val array = JSONArray()
        ranked.forEach { record ->
            array.put(JSONObject().apply {
                put("id", record.id)
                put("name", record.name)
                put("averageCurrentMa", record.averageCurrentMa)
                put("stabilityPercent", record.stabilityPercent)
                put("sampleCount", record.sampleCount)
                put("recordedAt", record.recordedAt)
                put("averagePowerWatts", record.averagePowerWatts ?: JSONObject.NULL)
                put("batteryPercent", record.batteryPercent ?: JSONObject.NULL)
                put("temperatureC", record.temperatureC ?: JSONObject.NULL)
            })
        }
        preferences.edit().putString(KEY_RECORDS, array.toString()).apply()
        return ranked
    }

    companion object {
        private const val KEY_RECORDS = "records_json"
        private const val KEY_USB_RECORDS = "usb_records_json"
    }
}


/** Strictly validates the cable-test JSON before a backup can replace local data. */
internal object CableTestBackupValidator {
    private val requiredKeys = setOf(
        "name", "averageCurrentMa", "stabilityPercent", "sampleCount", "recordedAt"
    )
    private val optionalKeys = setOf("id", "averagePowerWatts", "batteryPercent", "temperatureC")

    fun validate(raw: String) {
        require(raw.length <= 1_000_000) { "История тестов кабеля слишком велика." }
        val records = JSONArray(raw)
        require(records.length() <= 50) { "В истории тестов кабеля слишком много записей." }
        val ids = mutableSetOf<String>()
        for (index in 0 until records.length()) {
            val item = records.optJSONObject(index)
                ?: throw IllegalArgumentException("Неверная запись теста кабеля.")
            val keys = item.keys().asSequence().toSet()
            require(keys.containsAll(requiredKeys) && keys.all { it in requiredKeys || it in optionalKeys }) {
                "В записи теста кабеля отсутствуют обязательные или найдены неизвестные поля."
            }

            val id = if (item.has("id")) item.get("id") as? String
                ?: throw IllegalArgumentException("Неверный идентификатор теста кабеля.")
            else "legacy-$index"
            val name = item.get("name") as? String
                ?: throw IllegalArgumentException("Неверное имя теста кабеля.")
            require(id.isNotBlank() && id.length <= 128 && ids.add(id)) {
                "Идентификаторы тестов кабеля должны быть уникальными."
            }
            require(name.isNotBlank() && name.length <= 40) { "Неверное имя теста кабеля." }

            val average = item.get("averageCurrentMa").strictNumber("averageCurrentMa")
            val stability = item.get("stabilityPercent").strictInteger("stabilityPercent")
            val count = item.get("sampleCount").strictInteger("sampleCount")
            val recordedAt = item.get("recordedAt").strictInteger("recordedAt")
            val power = item.optionalNumber("averagePowerWatts")
            val percent = item.optionalInteger("batteryPercent")
            val temperature = item.optionalNumber("temperatureC")
            require((percent == null || percent in 0L..100L) && CableTestMath.createRecord(
                name = name,
                averageCurrentMa = average,
                stabilityPercent = stability.toInt(),
                sampleCount = count.toInt(),
                recordedAt = recordedAt,
                id = id,
                averagePowerWatts = power,
                batteryPercent = percent?.toInt(),
                temperatureC = temperature
            ) != null && stability in 0L..100L && count in 2L..1_000_000L) {
                "Недопустимые значения в истории тестов кабеля."
            }
        }
    }

    private fun Any.strictNumber(field: String): Double {
        require(this is Number) { "Неверный тип поля $field." }
        return toDouble().also {
            require(it.isFinite()) { "Недопустимое значение поля $field." }
        }
    }

    private fun Any.strictInteger(field: String): Long {
        val number = strictNumber(field)
        require(number % 1.0 == 0.0 && number >= Long.MIN_VALUE.toDouble() &&
            number <= Long.MAX_VALUE.toDouble()) { "Поле $field должно быть целым числом." }
        return number.toLong()
    }

    private fun JSONObject.optionalNumber(field: String): Double? {
        if (!has(field) || isNull(field)) return null
        return get(field).strictNumber(field)
    }

    private fun JSONObject.optionalInteger(field: String): Long? {
        if (!has(field) || isNull(field)) return null
        return get(field).strictInteger(field)
    }
}


/** A manual reading taken directly from an external USB power meter. */
data class UsbTesterRecord(
    val id: String,
    val adapterName: String,
    val cableName: String,
    val voltageV: Double,
    val currentA: Double,
    val powerW: Double,
    val recordedAt: Long
)

internal object UsbTesterMeasurement {
    fun create(
        adapterName: String,
        cableName: String,
        voltageV: Double,
        currentA: Double,
        recordedAt: Long,
        id: String = UUID.randomUUID().toString()
    ): UsbTesterRecord? {
        val adapter = adapterName.trim()
        val cable = cableName.trim()
        if (adapter.isBlank() || adapter.length > 40 || cable.isBlank() || cable.length > 40) return null
        if (!voltageV.isFinite() || voltageV !in 1.0..50.0) return null
        if (!currentA.isFinite() || currentA !in 0.001..20.0) return null
        if (recordedAt <= 0L || id.isBlank() || id.length > 128) return null
        val power = voltageV * currentA
        if (!power.isFinite() || power > 1_000.0) return null
        return UsbTesterRecord(id, adapter, cable, voltageV, currentA, power, recordedAt)
    }
}


/** Strictly validates manually entered external USB meter readings in backups. */
internal object UsbTesterBackupValidator {
    private val required = setOf("id", "adapterName", "cableName", "voltageV", "currentA", "recordedAt")
    fun validate(raw: String) {
        require(raw.length <= 1_000_000) { "История USB-тестера слишком велика." }
        val array = JSONArray(raw)
        require(array.length() <= 50) { "В истории USB-тестера слишком много записей." }
        val ids = mutableSetOf<String>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: throw IllegalArgumentException("Неверная запись USB-тестера.")
            require(item.keys().asSequence().toSet() == required) { "Неверные поля записи USB-тестера." }
            val id = item.get("id") as? String ?: throw IllegalArgumentException("Неверный ID USB-тестера.")
            val adapter = item.get("adapterName") as? String ?: throw IllegalArgumentException("Неверное имя адаптера.")
            val cable = item.get("cableName") as? String ?: throw IllegalArgumentException("Неверное имя кабеля.")
            val voltage = item.get("voltageV") as? Number ?: throw IllegalArgumentException("Неверное напряжение.")
            val current = item.get("currentA") as? Number ?: throw IllegalArgumentException("Неверный ток.")
            val time = item.get("recordedAt") as? Number ?: throw IllegalArgumentException("Неверное время.")
            // Convert exactly: Number.toLong() silently saturates for values outside Long range.
            val timestamp = runCatching { time.toString().toBigDecimal().longValueExact() }.getOrNull()
            require(timestamp != null &&
                UsbTesterMeasurement.create(adapter, cable, voltage.toDouble(), current.toDouble(), timestamp, id) != null &&
                ids.add(id)) { "Недопустимые или повторяющиеся данные USB-тестера." }
        }
    }
}
