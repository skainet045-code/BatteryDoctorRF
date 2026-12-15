package ru.doctorakb

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Local-only storage for user-named cable/charger test results. */
class CableTestRepository(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("doctor_akb_cable_tests", Context.MODE_PRIVATE)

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
                        id = item.optString("id")
                    )
                    if (record != null) add(record)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun save(record: CableTestRecord): List<CableTestRecord> {
        val updated = CableTestMath.rank((load().filterNot { it.id == record.id } + record).take(50))
        val array = JSONArray()
        updated.forEach { item ->
            array.put(JSONObject().apply {
                put("id", item.id)
                put("name", item.name)
                put("averageCurrentMa", item.averageCurrentMa)
                put("stabilityPercent", item.stabilityPercent)
                put("sampleCount", item.sampleCount)
                put("recordedAt", item.recordedAt)
            })
        }
        preferences.edit().putString(KEY_RECORDS, array.toString()).apply()
        return updated
    }

    companion object {
        private const val KEY_RECORDS = "records_json"
    }
}
