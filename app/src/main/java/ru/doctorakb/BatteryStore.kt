package ru.doctorakb

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class ChargeSession(
    val id: Long,
    val startedAt: Long,
    val endedAt: Long?,
    val startPercent: Int,
    val endPercent: Int?,
    val startChargeCounterMicroAh: Long?,
    val endChargeCounterMicroAh: Long?,
    val maxTemperatureC: Float?,
    val peakPowerMilliWatts: Long?
) {
    val usedCycles: Double
        get() = endPercent?.takeIf { it >= startPercent }
            ?.let { BatteryMath.usedCycles(startPercent, it) } ?: 0.0

    val weightedWear: Double
        get() = endPercent?.takeIf { it >= startPercent }
            ?.let { BatteryMath.weightedWear(startPercent, it) } ?: 0.0

    val estimatedCapacityMah: Double?
        get() = endPercent?.let {
            BatterySessionMath.estimateCapacityMah(
                startChargeCounterMicroAh,
                endChargeCounterMicroAh,
                startPercent,
                it
            )
        }
}

/**
 * Local-only telemetry store. Battery readings and charge sessions never leave
 * the device. All write operations are transactional.
 */
class BatteryStore(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DATABASE_NAME, null, DATABASE_VERSION) {

    private val appContext = context.applicationContext

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE battery_samples (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                recorded_at INTEGER NOT NULL,
                percent INTEGER,
                temperature_c REAL,
                voltage_mv INTEGER,
                current_ua INTEGER,
                charge_counter_uah INTEGER,
                plugged INTEGER NOT NULL,
                plug_type INTEGER NOT NULL DEFAULT 0,
                battery_health INTEGER NOT NULL DEFAULT 0,
                technology TEXT,
                status INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE charge_sessions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                started_at INTEGER NOT NULL,
                ended_at INTEGER,
                start_percent INTEGER NOT NULL,
                last_percent INTEGER NOT NULL,
                end_percent INTEGER,
                start_counter_uah INTEGER,
                last_counter_uah INTEGER,
                end_counter_uah INTEGER,
                max_temperature_c REAL,
                peak_power_mw INTEGER
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_samples_recorded_at ON battery_samples(recorded_at DESC)")
        db.execSQL("CREATE INDEX idx_sessions_started_at ON charge_sessions(started_at DESC)")
        db.execSQL(
            "CREATE UNIQUE INDEX idx_one_open_charge_session ON charge_sessions((ended_at IS NULL)) WHERE ended_at IS NULL"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE battery_samples ADD COLUMN plug_type INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE battery_samples ADD COLUMN battery_health INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE battery_samples ADD COLUMN technology TEXT")
        }
    }

    fun record(reading: BatteryReading) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.insertOrThrow("battery_samples", null, reading.toContentValues())
            val active = findOpenSession(db)

            if (ChargeSessionPolicy.isActive(reading.plugged, reading.status)) {
                if (active == null) {
                    if (reading.percent != null) {
                        db.insertOrThrow("charge_sessions", null, ContentValues().apply {
                            put("started_at", reading.recordedAt)
                            put("start_percent", reading.percent)
                            put("last_percent", reading.percent)
                            putNullableLong("start_counter_uah", reading.chargeCounterMicroAh)
                            putNullableLong("last_counter_uah", reading.chargeCounterMicroAh)
                            putNullableFloat("max_temperature_c", reading.temperatureC)
                            putNullableLong("peak_power_mw", reading.chargingPowerMilliWatts)
                        })
                    }
                } else {
                    val values = ContentValues().apply {
                        reading.percent?.let { put("last_percent", it) }
                        reading.chargeCounterMicroAh?.let { put("last_counter_uah", it) }
                        val maxTemp = listOfNotNull(active.maxTemperatureC, reading.temperatureC).maxOrNull()
                        maxTemp?.let { put("max_temperature_c", it.toDouble()) }
                        val peakPower = listOfNotNull(active.peakPowerMilliWatts, reading.chargingPowerMilliWatts).maxOrNull()
                        peakPower?.let { put("peak_power_mw", it) }
                    }
                    db.update("charge_sessions", values, "id = ?", arrayOf(active.id.toString()))
                }
            } else if (active != null && ChargeSessionPolicy.shouldCloseSession(true, reading.plugged, reading.status)) {
                val values = ContentValues().apply {
                    put("ended_at", reading.recordedAt)
                    put("end_percent", reading.percent ?: active.lastPercent)
                    putNullableLong("end_counter_uah", reading.chargeCounterMicroAh ?: active.lastCounterMicroAh)
                    val maxTemp = listOfNotNull(active.maxTemperatureC, reading.temperatureC).maxOrNull()
                    maxTemp?.let { put("max_temperature_c", it.toDouble()) }
                }
                db.update("charge_sessions", values, "id = ?", arrayOf(active.id.toString()))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun latestReading(): BatteryReading? = readableDatabase.rawQuery(
        """
        SELECT recorded_at, percent, temperature_c, voltage_mv, current_ua,
               charge_counter_uah, plugged, plug_type, battery_health, technology, status
        FROM battery_samples ORDER BY recorded_at DESC LIMIT 1
        """.trimIndent(),
        null
    ).use { cursor ->
        if (!cursor.moveToFirst()) null
        else cursor.toBatteryReading(BatteryAlertSettings.load(appContext))
    }

    fun recentSessions(limit: Int = 50): List<ChargeSession> {
        val safeLimit = limit.coerceIn(1, 500)
        return readableDatabase.rawQuery(
            """
            SELECT id, started_at, ended_at, start_percent, end_percent,
                   start_counter_uah, end_counter_uah, max_temperature_c, peak_power_mw
            FROM charge_sessions ORDER BY started_at DESC LIMIT $safeLimit
            """.trimIndent(),
            null
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.toChargeSession())
            }
        }
    }

    /** Returns only saved sensor samples from the requested time window, oldest first. */
    fun recentReadingsSince(timestamp: Long, limit: Int = 2_000): List<BatteryReading> {
        val safeLimit = limit.coerceIn(1, 20_000)
        val settings = BatteryAlertSettings.load(appContext)
        return readableDatabase.rawQuery(
            """
            SELECT recorded_at, percent, temperature_c, voltage_mv, current_ua,
                   charge_counter_uah, plugged, plug_type, battery_health, technology, status
            FROM battery_samples
            WHERE recorded_at >= ?
            ORDER BY recorded_at DESC
            LIMIT $safeLimit
            """.trimIndent(),
            arrayOf(timestamp.toString())
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.toBatteryReading(settings))
            }.asReversed()
        }
    }

    /** Returns samples belonging to the currently open charge session; no synthetic points. */
    fun currentSessionReadings(limit: Int = 20_000): List<BatteryReading> {
        val start = readableDatabase.rawQuery(
            "SELECT started_at FROM charge_sessions WHERE ended_at IS NULL ORDER BY started_at DESC LIMIT 1",
            null
        ).use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null } ?: return emptyList()
        return recentReadingsSince(start, limit)
    }

    fun totalUsedCycles(): Double = recentSessions(500).sumOf { it.usedCycles }

    fun totalWeightedWear(): Double = recentSessions(500).sumOf { it.weightedWear }

    /** Uses one long, counter-backed session provisionally; three qualified sessions improve confidence. */
    fun estimatedCapacityMah(currentReading: BatteryReading? = null): BatteryHealthEstimate? {
        val sessionSamples = recentSessions(200).map { session ->
            BatteryChargeSessionSample(
                startPercent = session.startPercent,
                endPercent = session.endPercent,
                startCounterMicroAh = session.startChargeCounterMicroAh,
                endCounterMicroAh = session.endChargeCounterMicroAh
            )
        }
        return BatteryHealthCalculator.estimate(
            sessions = sessionSamples,
            currentChargeCounterMicroAh = currentReading?.chargeCounterMicroAh,
            currentPercent = currentReading?.percent
        )
    }

    /** Lower-bound estimate from consecutive, observed discharge samples only. */
    fun observedDischargeCycles(): Double {
        val samples = readableDatabase.rawQuery(
            "SELECT recorded_at, percent, plugged, status FROM battery_samples WHERE percent IS NOT NULL ORDER BY recorded_at DESC LIMIT 100000",
            null
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        ObservedCycleSample(
                            recordedAt = cursor.getLong(0),
                            percent = cursor.getInt(1),
                            plugged = cursor.getInt(2) == 1,
                            status = cursor.getInt(3)
                        )
                    )
                }
            }.asReversed()
        }
        return ObservedCycleMath.estimate(samples)
    }

    private fun findOpenSession(db: SQLiteDatabase): OpenSession? =
        db.rawQuery(
            """
            SELECT id, last_percent, last_counter_uah, max_temperature_c, peak_power_mw
            FROM charge_sessions WHERE ended_at IS NULL ORDER BY started_at DESC LIMIT 1
            """.trimIndent(),
            null
        ).use { cursor ->
            if (!cursor.moveToFirst()) null else OpenSession(
                id = cursor.getLong(0),
                lastPercent = cursor.getInt(1),
                lastCounterMicroAh = cursor.longOrNull(2),
                maxTemperatureC = cursor.floatOrNull(3),
                peakPowerMilliWatts = cursor.longOrNull(4)
            )
        }

    private data class OpenSession(
        val id: Long,
        val lastPercent: Int,
        val lastCounterMicroAh: Long?,
        val maxTemperatureC: Float?,
        val peakPowerMilliWatts: Long?
    )

    private fun BatteryReading.toContentValues() = ContentValues().apply {
        put("recorded_at", recordedAt)
        percent?.let { put("percent", it) }
        putNullableFloat("temperature_c", temperatureC)
        voltageMilliVolts?.let { put("voltage_mv", it) }
        putNullableLong("current_ua", currentMicroAmps)
        putNullableLong("charge_counter_uah", chargeCounterMicroAh)
        put("plugged", if (plugged) 1 else 0)
        put("plug_type", plugType)
        put("battery_health", batteryHealth)
        put("technology", technology)
        put("status", status)
    }

    private fun ContentValues.putNullableFloat(key: String, value: Float?) {
        if (value == null) putNull(key) else put(key, value.toDouble())
    }

    private fun ContentValues.putNullableLong(key: String, value: Long?) {
        if (value == null) putNull(key) else put(key, value)
    }

    private fun Cursor.toBatteryReading(settings: BatteryAlertSettings): BatteryReading {
        return BatteryReading(
            recordedAt = getLong(0),
            percent = intOrNull(1),
            temperatureC = floatOrNull(2),
            voltageMilliVolts = intOrNull(3),
            currentMicroAmps = longOrNull(4),
            chargeCounterMicroAh = longOrNull(5),
            plugged = getInt(6) == 1,
            plugType = getInt(7),
            batteryHealth = getInt(8),
            technology = if (isNull(9)) null else getString(9),
            status = getInt(10),
            currentUnit = settings.currentUnit,
            invertCurrentSign = settings.invertCurrentSign,
            manufacturerProfile = settings.manufacturerProfile
        )
    }

    private fun Cursor.toChargeSession() = ChargeSession(
        id = getLong(0),
        startedAt = getLong(1),
        endedAt = longOrNull(2),
        startPercent = getInt(3),
        endPercent = intOrNull(4),
        startChargeCounterMicroAh = longOrNull(5),
        endChargeCounterMicroAh = longOrNull(6),
        maxTemperatureC = floatOrNull(7),
        peakPowerMilliWatts = longOrNull(8)
    )

    private fun Cursor.intOrNull(index: Int): Int? = if (isNull(index)) null else getInt(index)
    private fun Cursor.longOrNull(index: Int): Long? = if (isNull(index)) null else getLong(index)
    private fun Cursor.floatOrNull(index: Int): Float? = if (isNull(index)) null else getFloat(index)

    companion object {
        private const val DATABASE_NAME = "doctor-akb.db"
        private const val DATABASE_VERSION = 2
        private const val MIN_CAPACITY_SESSIONS = 3
    }
}
