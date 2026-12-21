package ru.doctorakb

import android.content.Context
import android.os.SystemClock

data class DischargeActivityTotals(
    val screenOnMillis: Long = 0L,
    val backgroundAwakeMillis: Long = 0L,
    val deepSleepMillis: Long = 0L
)

data class DischargeActivitySnapshot(
    val totals: DischargeActivityTotals,
    val startedAtMillis: Long,
    val active: Boolean
)

/**
 * Splits monotonic clock deltas without guessing:
 * elapsedRealtime includes deep sleep, while uptimeMillis excludes it.
 */
object DischargeActivityMath {
    fun addInterval(
        totals: DischargeActivityTotals,
        previousElapsedRealtime: Long,
        previousUptimeMillis: Long,
        currentElapsedRealtime: Long,
        currentUptimeMillis: Long,
        screenOff: Boolean
    ): DischargeActivityTotals? {
        val elapsedDelta = currentElapsedRealtime - previousElapsedRealtime
        val uptimeDelta = currentUptimeMillis - previousUptimeMillis
        if (elapsedDelta < 0L || uptimeDelta < 0L || uptimeDelta > elapsedDelta) return null

        val deepSleepDelta = elapsedDelta - uptimeDelta
        return if (screenOff) {
            totals.copy(
                backgroundAwakeMillis = totals.backgroundAwakeMillis + uptimeDelta,
                deepSleepMillis = totals.deepSleepMillis + deepSleepDelta
            )
        } else {
            totals.copy(
                screenOnMillis = totals.screenOnMillis + uptimeDelta,
                deepSleepMillis = totals.deepSleepMillis + deepSleepDelta
            )
        }
    }
}

/**
 * Local, opt-in-session accounting. A service restart resets only the clock
 * baseline, not the accumulated totals, so unknown downtime is not fabricated.
 */
class DischargeActivityTracker(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    @Synchronized
    fun resume(screenOff: Boolean) {
        val state = readState() ?: return
        if (!state.active) return
        writeState(state.copy(
            lastElapsedRealtime = SystemClock.elapsedRealtime(),
            lastUptimeMillis = SystemClock.uptimeMillis(),
            screenOff = screenOff
        ))
    }

    @Synchronized
    fun onScreenStateChanged(screenOff: Boolean) {
        val state = readState() ?: return
        if (!state.active) return
        val updatedTotals = DischargeActivityMath.addInterval(
            state.totals,
            state.lastElapsedRealtime,
            state.lastUptimeMillis,
            SystemClock.elapsedRealtime(),
            SystemClock.uptimeMillis(),
            state.screenOff
        ) ?: state.totals
        writeState(state.copy(
            totals = updatedTotals,
            lastElapsedRealtime = SystemClock.elapsedRealtime(),
            lastUptimeMillis = SystemClock.uptimeMillis(),
            screenOff = screenOff
        ))
    }

    @Synchronized
    fun record(reading: BatteryReading, screenOff: Boolean) {
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowUptime = SystemClock.uptimeMillis()
        val isDischarging = !reading.plugged &&
            reading.status == android.os.BatteryManager.BATTERY_STATUS_DISCHARGING
        val state = readState()

        if (!isDischarging) {
            if (state?.active == true) finishLocked(state, nowElapsed, nowUptime)
            return
        }

        if (state == null || !state.active || nowElapsed < state.lastElapsedRealtime ||
            nowUptime < state.lastUptimeMillis
        ) {
            writeState(State(
                totals = DischargeActivityTotals(),
                startedAtMillis = reading.recordedAt,
                lastElapsedRealtime = nowElapsed,
                lastUptimeMillis = nowUptime,
                screenOff = screenOff,
                active = true
            ))
            return
        }

        val totals = DischargeActivityMath.addInterval(
            state.totals,
            state.lastElapsedRealtime,
            state.lastUptimeMillis,
            nowElapsed,
            nowUptime,
            state.screenOff
        ) ?: state.totals
        writeState(state.copy(
            totals = totals,
            lastElapsedRealtime = nowElapsed,
            lastUptimeMillis = nowUptime,
            screenOff = screenOff
        ))
    }

    @Synchronized
    fun finish() {
        val state = readState() ?: return
        if (state.active) finishLocked(state, SystemClock.elapsedRealtime(), SystemClock.uptimeMillis())
    }

    @Synchronized
    fun snapshot(): DischargeActivitySnapshot? {
        val state = readState() ?: return null
        return DischargeActivitySnapshot(state.totals, state.startedAtMillis, state.active)
    }

    private fun finishLocked(state: State, elapsed: Long, uptime: Long) {
        val totals = DischargeActivityMath.addInterval(
            state.totals,
            state.lastElapsedRealtime,
            state.lastUptimeMillis,
            elapsed,
            uptime,
            state.screenOff
        ) ?: state.totals
        writeState(state.copy(
            totals = totals,
            lastElapsedRealtime = elapsed,
            lastUptimeMillis = uptime,
            active = false
        ))
    }

    private fun readState(): State? {
        if (!prefs.getBoolean(KEY_PRESENT, false)) return null
        return runCatching {
            State(
                totals = DischargeActivityTotals(
                    screenOnMillis = prefs.getLong(KEY_SCREEN_ON, 0L).coerceAtLeast(0L),
                    backgroundAwakeMillis = prefs.getLong(KEY_BACKGROUND_AWAKE, 0L).coerceAtLeast(0L),
                    deepSleepMillis = prefs.getLong(KEY_DEEP_SLEEP, 0L).coerceAtLeast(0L)
                ),
                startedAtMillis = prefs.getLong(KEY_STARTED_AT, 0L),
                lastElapsedRealtime = prefs.getLong(KEY_LAST_ELAPSED, 0L),
                lastUptimeMillis = prefs.getLong(KEY_LAST_UPTIME, 0L),
                screenOff = prefs.getBoolean(KEY_SCREEN_OFF, false),
                active = prefs.getBoolean(KEY_ACTIVE, false)
            ).takeIf { it.startedAtMillis > 0L }
        }.getOrNull()
    }

    private fun writeState(state: State) {
        prefs.edit()
            .putBoolean(KEY_PRESENT, true)
            .putLong(KEY_SCREEN_ON, state.totals.screenOnMillis)
            .putLong(KEY_BACKGROUND_AWAKE, state.totals.backgroundAwakeMillis)
            .putLong(KEY_DEEP_SLEEP, state.totals.deepSleepMillis)
            .putLong(KEY_STARTED_AT, state.startedAtMillis)
            .putLong(KEY_LAST_ELAPSED, state.lastElapsedRealtime)
            .putLong(KEY_LAST_UPTIME, state.lastUptimeMillis)
            .putBoolean(KEY_SCREEN_OFF, state.screenOff)
            .putBoolean(KEY_ACTIVE, state.active)
            .apply()
    }

    private data class State(
        val totals: DischargeActivityTotals,
        val startedAtMillis: Long,
        val lastElapsedRealtime: Long,
        val lastUptimeMillis: Long,
        val screenOff: Boolean,
        val active: Boolean
    )

    companion object {
        private const val PREFERENCES = "doctor_akb_discharge_activity"
        private const val KEY_PRESENT = "present"
        private const val KEY_SCREEN_ON = "screen_on_ms"
        private const val KEY_BACKGROUND_AWAKE = "background_awake_ms"
        private const val KEY_DEEP_SLEEP = "deep_sleep_ms"
        private const val KEY_STARTED_AT = "started_at"
        private const val KEY_LAST_ELAPSED = "last_elapsed"
        private const val KEY_LAST_UPTIME = "last_uptime"
        private const val KEY_SCREEN_OFF = "screen_off"
        private const val KEY_ACTIVE = "active"
    }
}
