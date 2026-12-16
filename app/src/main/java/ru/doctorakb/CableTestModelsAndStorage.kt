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
    }
}
