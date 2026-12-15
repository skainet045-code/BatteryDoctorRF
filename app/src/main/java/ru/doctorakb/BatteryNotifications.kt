package ru.doctorakb

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Build

object BatteryNotifications {
    const val MONITOR_CHANNEL_ID = "battery_monitoring"
    private const val ALERT_CHANNEL_ID = "battery_alerts"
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
    }

    fun buildOngoing(context: Context, reading: BatteryReading? = null): Notification {
        val openIntent = PendingIntent.getActivity(
            context, 501, Intent(context, MainActivity::class.java), pendingIntentFlags()
        )
        val stopIntent = PendingIntent.getService(
            context, 502,
            Intent(context, BatteryMonitorService::class.java).setAction(BatteryMonitorService.ACTION_STOP),
            pendingIntentFlags()
        )
        val status = when {
            reading?.percent == null -> "Сбор данных"
            reading.charging -> "Зарядка · ${reading.percent}%"
            else -> "Разряд · ${reading.percent}%"
        }
        return Notification.Builder(context, MONITOR_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle("Доктор АКБ")
            .setContentText("Мониторинг активен · $status")
            .setContentIntent(openIntent)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(
                android.R.drawable.ic_media_pause, "Остановить", stopIntent
            ).build())
            .build()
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
                postAlert(manager, context, ALERT_HIGH_ID, "Достигнут предел зарядки", "Уровень заряда достиг $percent%.")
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
                    "Температура батареи достигла ${temperature.toInt()} °C."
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
        message: String
    ) {
        val openIntent = PendingIntent.getActivity(
            context, 501 + id, Intent(context, MainActivity::class.java), pendingIntentFlags()
        )
        val notification = Notification.Builder(context, ALERT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle(title)
            .setContentText(message)
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .build()
        manager.notify(id, notification)
    }

    private fun pendingIntentFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else PendingIntent.FLAG_UPDATE_CURRENT
}
