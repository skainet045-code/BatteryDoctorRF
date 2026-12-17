package ru.doctorakb

import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Locale

object BatteryDiagnosticReport {
    fun build(context: Context, reading: BatteryReading?, settings: BatteryAlertSettings, monitoringEnabled: Boolean): String {
        val version = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "Нет данных"
        val unitLabel = when (settings.currentUnit) {
            CurrentUnit.AUTO -> "Авто"
            CurrentUnit.MICROAMPS -> "мкА"
            CurrentUnit.MILLIAMPS -> "мА"
            CurrentUnit.DIVIDE_BY_TEN -> "Делить на 10"
        }
        return format(Build.MANUFACTURER, Build.MODEL, Build.VERSION.RELEASE, Build.VERSION.SDK_INT,
            version, monitoringEnabled, reading, unitLabel, settings.manufacturerProfile.title,
            settings.invertCurrentSign)
    }

    internal fun format(
        manufacturer: String, model: String, androidVersion: String, sdkInt: Int, appVersion: String,
        monitoringEnabled: Boolean, reading: BatteryReading?, currentUnit: String, profile: String,
        invertedCurrent: Boolean
    ): String = buildString {
        appendLine("Диагностический отчёт — Доктор АКБ и Зарядки")
        appendLine("Устройство: ${safe(manufacturer)} ${safe(model)}")
        appendLine("Android: ${safe(androidVersion)} (API $sdkInt)")
        appendLine("Версия приложения: ${safe(appVersion)}")
        appendLine("Мониторинг: ${if (monitoringEnabled) "включён" else "выключен"}")
        appendLine("Профиль производителя: ${safe(profile)}")
        appendLine("Единицы датчика тока: ${safe(currentUnit)}; инверсия знака: ${if (invertedCurrent) "да" else "нет"}")
        appendLine("Уровень заряда: ${reading?.percent?.let { "$it%" } ?: "Нет данных"}")
        appendLine("Температура АКБ: ${reading?.temperatureC?.let { String.format(Locale.US, "%.1f °C", it) } ?: "Нет данных"}")
        appendLine("Напряжение АКБ: ${reading?.voltageMilliVolts?.takeIf { it > 0 }?.let { String.format(Locale.US, "%.3f В", it / 1_000.0) } ?: "Нет данных"}")
        appendLine("Ток АКБ: ${reading?.normalizedCurrentMilliAmps?.takeIf { kotlin.math.abs(it) >= 1.0 }?.let { String.format(Locale.US, "%+.0f мА", it) } ?: "Нет данных"}")
        appendLine("Мощность на стороне АКБ: ${reading?.signedPowerWatts?.let { String.format(Locale.US, "%+.2f Вт", it) } ?: "Нет данных"}")
        appendLine("Статус батареи: ${reading?.status?.let(::statusLabel) ?: "Нет данных"}")
        appendLine("Тип питания: ${reading?.chargerTypeLabel ?: "Нет данных"}")
        appendLine("Доступность датчиков: SOC=${reading?.percent != null}, температура=${reading?.temperatureC != null}, напряжение=${reading?.voltageMilliVolts != null}, ток=${reading?.normalizedCurrentMilliAmps != null}, счётчик заряда=${reading?.chargeCounterMicroAh != null}")
        appendLine()
        appendLine("Отчёт сформирован локально. Он не отправляется автоматически.")
        appendLine("Ток и мощность относятся к батарее, а не к USB-входу.")
    }

    fun share(context: Context, report: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Диагностика аккумулятора")
            putExtra(Intent.EXTRA_TEXT, report)
        }
        context.startActivity(Intent.createChooser(send, "Поделиться диагностическим отчётом"))
    }

    private fun safe(value: String?): String =
        value?.replace('\n', ' ')?.replace('\r', ' ')?.takeIf { it.isNotBlank() } ?: "Нет данных"

    private fun statusLabel(status: Int): String = when (status) {
        2 -> "заряжается"
        3 -> "разряжается"
        4 -> "зарядка приостановлена"
        5 -> "полностью заряжен"
        else -> "неизвестен"
    }
}
