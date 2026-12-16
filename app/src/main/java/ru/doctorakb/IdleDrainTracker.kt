package ru.doctorakb

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class IdleDrainSession(
    val startedAt: Long,
    val endedAt: Long,
    val startPercent: Int,
    val endPercent: Int,
    val sampleCount: Int
) {
    val durationMinutes: Long get() = ((endedAt - startedAt) / 60_000L).coerceAtLeast(0)
    val drainedPercent: Int get() = (startPercent - endPercent).coerceAtLeast(0)
    val percentPerHour: Double
        get() = if (durationMinutes > 0) drainedPercent * 60.0 / durationMinutes else 0.0
}

/** Local tracker for measured screen-off, unplugged battery intervals. */
class IdleDrainTracker(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("doctor_akb_idle_drain", Context.MODE_PRIVATE)

    @Synchronized
    fun record(reading: BatteryReading, screenOff: Boolean) {
        val active = readActive()
        if (!screenOff || reading.plugged || reading.percent == null) {
            finish(reading.recordedAt, reading.percent)
            return
        }
        if (active == null) {
            writeActive(JSONObject().apply {
                put("startedAt", reading.recordedAt)
                put("lastAt", reading.recordedAt)
                put("startPercent", reading.percent)
                put("lastPercent", reading.percent)
                put("sampleCount", 1)
            })
            return
        }
        val lastAt = active.optLong("lastAt", 0L)
        if (reading.recordedAt - lastAt > MAX_SAMPLE_GAP_MS || reading.recordedAt < lastAt) {
            finish(lastAt, active.optInt("lastPercent"))
            record(reading, screenOff)
            return
        }
        active.put("lastAt", reading.recordedAt)
        active.put("lastPercent", reading.percent)
        active.put("sampleCount", active.optInt("sampleCount", 1) + 1)
        writeActive(active)
    }

    @Synchronized
    fun finish(at: Long = System.currentTimeMillis(), endPercent: Int? = null) {
        val active = readActive() ?: return
        val startedAt = active.optLong("startedAt", 0L)
        val endedAt = minOf(at, active.optLong("lastAt", at))
        val start = active.optInt("startPercent", -1)
        val end = endPercent ?: active.optInt("lastPercent", -1)
        val count = active.optInt("sampleCount", 0)
        if (startedAt > 0 && endedAt - startedAt >= MIN_SESSION_MS &&
            start in 0..100 && end in 0..100 && count >= MIN_SAMPLES
        ) {
            val array = JSONArray()
            (load() + IdleDrainSession(startedAt, endedAt, start, end, count))
                .takeLast(MAX_SESSIONS).forEach { session ->
                    array.put(JSONObject().apply {
                        put("startedAt", session.startedAt)
                        put("endedAt", session.endedAt)
                        put("startPercent", session.startPercent)
                        put("endPercent", session.endPercent)
                        put("sampleCount", session.sampleCount)
                    })
                }
            prefs.edit().putString(KEY_SESSIONS, array.toString()).apply()
        }
        prefs.edit().remove(KEY_ACTIVE).apply()
    }

    fun load(): List<IdleDrainSession> = runCatching {
        val array = JSONArray(prefs.getString(KEY_SESSIONS, "[]"))
        buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val session = IdleDrainSession(
                    item.optLong("startedAt"), item.optLong("endedAt"),
                    item.optInt("startPercent", -1), item.optInt("endPercent", -1),
                    item.optInt("sampleCount")
                )
                if (session.startedAt > 0 && session.endedAt >= session.startedAt &&
                    session.startPercent in 0..100 && session.endPercent in 0..100 &&
                    session.sampleCount >= MIN_SAMPLES
                ) add(session)
            }
        }
    }.getOrDefault(emptyList())

    private fun readActive(): JSONObject? = runCatching {
        prefs.getString(KEY_ACTIVE, null)?.let(::JSONObject)
    }.getOrNull()

    private fun writeActive(value: JSONObject) {
        prefs.edit().putString(KEY_ACTIVE, value.toString()).apply()
    }

    companion object {
        private const val KEY_ACTIVE = "active_interval"
        private const val KEY_SESSIONS = "completed_intervals"
        private const val MIN_SESSION_MS = 30 * 60_000L
        private const val MAX_SAMPLE_GAP_MS = 5 * 60_000L
        private const val MIN_SAMPLES = 2
        private const val MAX_SESSIONS = 100
    }
}
