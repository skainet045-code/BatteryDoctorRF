package ru.doctorakb

import android.os.Build

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.provider.Settings
import android.os.BatteryManager

object BatteryNotifications {
    const val MONITOR_CHANNEL_ID = "battery_monitoring"
    private const val ALERT_CHANNEL_ID = "battery_alerts"
    private const val ALARM_CHANNEL_ID = "battery_alarm_sound"
    const val MONITOR_NOTIFICATION_ID = 41
    private const val ALERT_LOW_ID = 101
    private const val ALERT_HIGH_ID = 102
    private const val ALERT_TEMPERATURE_ID = 103
    private const val ALERT_FULL_ID = 104

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(
            MONITOR_CHANNEL_ID, "Мониторинг аккумулятора", NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Постоянное уведомление о включённом мониторинге АКБ"
            setShowBadge(false)
        })
        manager.createNotificationChannel(NotificationChannel(
            ALERT_CHANNEL_ID, "Оповещения аккумулятора", NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Оповещения о заряде, температуре и завершении зарядки"
            enableVibration(true)
        })
        manager.createNotificationChannel(NotificationChannel(
            ALARM_CHANNEL_ID, "Звуковая тревога аккумулятора", NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Усиленный звуковой сигнал при высокой температуре АКБ"
            enableVibration(true)
            setSound(
                Settings.System.DEFAULT_ALARM_ALERT_URI,
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
        })
    }

    fun buildOngoing(context: Context, reading: BatteryReading? = null): Notification {
        val openIntent = PendingIntent.getActivity(
            context, 501, Intent(context, MainActivity::class.java), pendingIntentFlags()
        )
        val resetIntent = PendingIntent.getService(
            context, 503,
            Intent(context, BatteryMonitorService::class.java).setAction(BatteryMonitorService.ACTION_RESET_EXTREMA),
            pendingIntentFlags()
        )
        val stopIntent = PendingIntent.getService(
            context, 502,
            Intent(context, BatteryMonitorService::class.java).setAction(BatteryMonitorService.ACTION_STOP),
            pendingIntentFlags()
        )
        // If the user dismisses the ongoing notification, ask the foreground service
        // to post it again. This does not restart monitoring after an explicit stop.
        val restoreIntent = PendingIntent.getForegroundService(
            context, 504,
            Intent(context, BatteryMonitorService::class.java)
                .setAction(BatteryMonitorService.ACTION_RESTORE_NOTIFICATION),
            pendingIntentFlags()
        )
        val storedData = runCatching {
            BatteryStore(context).use { store ->
                store.recentReadingsSince(System.currentTimeMillis() - 15L * 60L * 1_000L) to
                    store.estimatedCapacityMah(reading)?.capacityMah
            }
        }.getOrDefault(emptyList<BatteryReading>() to null)
        val history = storedData.first
        val samples = (history + listOfNotNull(reading)).distinctBy { it.recordedAt }
        val chargingAverage = samples.asSequence()
            .filter { it.status == BatteryManager.BATTERY_STATUS_CHARGING }
            .mapNotNull { it.positiveChargingCurrentMilliAmps?.takeIf { value -> value > 50.0 } }
            .toList().takeIf { it.isNotEmpty() }?.average()
        val dischargeAverage = samples.asSequence()
            .filter { it.status == BatteryManager.BATTERY_STATUS_DISCHARGING }
            .mapNotNull { it.normalizedCurrentMilliAmps?.takeIf { value -> value < -50.0 } }
            .toList().takeIf { it.isNotEmpty() }?.average()
        val designCapacity = storedData.second
            ?: BatteryAlertSettings.designCapacityMah(context)?.toDouble()
        val eta = reading?.takeIf { it.charging }?.let {
            BatteryHealthAndHistoryLogic.minutesToTarget(it.percent, 100, designCapacity, chargingAverage)
        }
        val runtime = reading?.takeIf {
            it.status == BatteryManager.BATTERY_STATUS_DISCHARGING
        }?.let {
            BatteryHealthAndHistoryLogic.minutesRemaining(it.chargeCounterMicroAh, dischargeAverage)
        }
        val percent = reading?.percent?.let { "$it%" } ?: "Заряд —"
        val watts = reading?.signedPowerWatts?.takeIf { it.isFinite() }?.let {
            BatteryFormatters.power(it, signed = true)
        }
        val kind = reading?.let { BatteryHealthAndHistoryLogic.chargerKind(it) }
        val state = when {
            reading == null -> "Мониторинг"
            reading.status == BatteryManager.BATTERY_STATUS_DISCHARGING -> "Разряд"
            reading.charging && kind == ChargerKind.FAST -> "Быстрая зарядка"
            reading.charging && kind == ChargerKind.WIRELESS -> "Qi"
            reading.charging && kind == ChargerKind.SLOW_USB -> "Медленная USB"
            reading.charging -> "Зарядка AC"
            else -> "Ожидание"
        }
        val title = buildString {
            append(percent).append(" • ").append(state)
            watts?.let { append(" (").append(it).append(')') }
        }
        val current = reading?.normalizedCurrentMilliAmps?.takeIf { it.isFinite() && kotlin.math.abs(it) >= 1.0 }
            ?.let { BatteryFormatters.current(it, signed = true) } ?: "нет данных"
        val voltage = reading?.voltageMilliVolts?.takeIf { it > 0 }
            ?.let { BatteryFormatters.voltageVolts(it) } ?: "нет данных"
        val temperature = reading?.temperatureC?.takeIf { it.isFinite() }
            ?.let { BatteryFormatters.temperature(it.toDouble()) } ?: "нет данных"
        val estimateText = when {
            eta != null -> "До 100%: ~${formatMinutes(eta)}"
            runtime != null -> "Осталось: ~${formatMinutes(runtime)}"
            reading?.charging == true -> "До 100%: нет данных"
            else -> "Осталось: нет данных"
        }
        val body = "Ток: $current | Напр.: $voltage | Темп.: $temperature | $estimateText"
        return Notification.Builder(context, MONITOR_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(openIntent)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setDeleteIntent(restoreIntent)
            .addAction(Notification.Action.Builder(
                android.R.drawable.ic_menu_revert, "Сброс Мин/Макс", resetIntent
            ).build())
            .addAction(Notification.Action.Builder(
                android.R.drawable.ic_media_pause, "Остановить", stopIntent
            ).build())
            .build()
    }

    private fun formatMinutes(minutes: Long): String {
        val hours = minutes / 60
        val rest = minutes % 60
        return if (hours > 0) "$hours ч $rest мин" else "$rest мин"
    }

    fun evaluate(context: Context, reading: BatteryReading, settings: BatteryAlertSettings): List<String> {
        val spokenMessages = mutableListOf<String>()
        val prefs = context.getSharedPreferences(BatteryAlertSettings.PREFERENCES, Context.MODE_PRIVATE)
        val manager = context.getSystemService(NotificationManager::class.java)
        val percent = reading.percent

        if (percent != null) {
            val low = transition(
                prefs, "latch_low",
                triggered = settings.lowBatteryEnabled && percent <= settings.lowBatteryPercent,
                reset = !settings.lowBatteryEnabled || percent >= settings.lowBatteryPercent + 2
            )
            if (low) postAlert(manager, context, ALERT_LOW_ID, "Низкий заряд батареи", "Осталось $percent% заряда.")

            val high = transition(
                prefs, "latch_high",
                triggered = settings.highChargeEnabled && reading.plugged && percent >= settings.highChargePercent,
                reset = !settings.highChargeEnabled || !reading.plugged || percent <= settings.highChargePercent - 2
            )
            if (high) {
                postAlert(
                    manager, context, ALERT_HIGH_ID,
                    "Достигнут предел зарядки", "Уровень заряда достиг $percent%."
                    // Use the ordinary notification channel here: the alarm channel can
                    // play a system alarm tone that is too persistent for a charge threshold.
                )
                spokenMessages += "Достигнут установленный предел зарядки: $percent процентов."
            }
        } else {
            clearLatchIfDisabled(prefs, "latch_low", settings.lowBatteryEnabled)
            clearLatchIfDisabled(prefs, "latch_high", settings.highChargeEnabled)
        }

        val temperature = reading.temperatureC
        if (temperature != null) {
            val hot = transition(
                prefs, "latch_hot",
                triggered = settings.highTemperatureEnabled && temperature >= settings.highTemperatureC,
                reset = !settings.highTemperatureEnabled || temperature <= settings.highTemperatureC - 2
            )
            if (hot) {
                postAlert(
                    manager, context, ALERT_TEMPERATURE_ID,
                    "Повышенная температура АКБ",
                    "Температура батареи достигла ${temperature.toInt()} °C.",
                    alarmSound = settings.alarmScreenEnabled
                )
                spokenMessages += "Внимание. Высокая температура аккумулятора: ${temperature.toInt()} градусов."
            }
        } else clearLatchIfDisabled(prefs, "latch_hot", settings.highTemperatureEnabled)

        val full = transition(
            prefs, "latch_full",
            triggered = settings.fullChargeEnabled && reading.plugged &&
                reading.status == BatteryManager.BATTERY_STATUS_FULL,
            reset = !settings.fullChargeEnabled || !reading.plugged ||
                reading.status != BatteryManager.BATTERY_STATUS_FULL
        )
        if (full) postAlert(
            manager, context, ALERT_FULL_ID,
            "Батарея полностью заряжена",
            "Устройство сообщило о завершении зарядки."
        )
        return spokenMessages
    }

    private fun transition(
        prefs: android.content.SharedPreferences,
        key: String,
        triggered: Boolean,
        reset: Boolean
    ): Boolean {
        val result = BatteryAlertLogic.transition(triggered, reset, prefs.getBoolean(key, false))
        prefs.edit().putBoolean(key, result.nextActive).apply()
        return result.shouldNotify
    }

    private fun clearLatchIfDisabled(
        prefs: android.content.SharedPreferences,
        key: String,
        enabled: Boolean
    ) {
        if (!enabled) prefs.edit().putBoolean(key, false).apply()
    }

    private fun postAlert(
        manager: NotificationManager,
        context: Context,
        id: Int,
        title: String,
        message: String,
        alarmSound: Boolean = false
    ) {
        val alarmIntent = PendingIntent.getActivity(
            context, 701 + id,
            Intent(context, AlarmAlertActivity::class.java)
                .putExtra(AlarmAlertActivity.EXTRA_TITLE, title)
                .putExtra(AlarmAlertActivity.EXTRA_MESSAGE, message)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            pendingIntentFlags()
        )
        val builder = Notification.Builder(context, if (alarmSound) ALARM_CHANNEL_ID else ALERT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle(title)
            .setContentText(message)
            .setContentIntent(alarmIntent)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_ALARM)
        manager.notify(id, builder.build())
    }

    private fun pendingIntentFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else PendingIntent.FLAG_UPDATE_CURRENT
}
