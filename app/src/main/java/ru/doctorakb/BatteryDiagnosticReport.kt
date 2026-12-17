package ru.doctorakb

import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Locale
import kotlin.math.abs

object BatteryDiagnosticReport {
    private const val HISTORY_WINDOW_MS = 24L * 60L * 60L * 1_000L

    fun build(
        context: Context,
        reading: BatteryReading?,
        settings: BatteryAlertSettings,
        monitoringEnabled: Boolean,
        history: List<BatteryReading> = emptyList(),
        sessions: List<ChargeSession> = emptyList()
    ): String {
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
        return format(
            Build.MANUFACTURER, Build.MODEL, Build.VERSION.RELEASE, Build.VERSION.SDK_INT,
            version, monitoringEnabled, reading, unitLabel, settings.manufacturerProfile.title,
            settings.invertCurrentSign, history, sessions
        )
    }

    internal fun format(
        manufacturer: String,
        model: String,
        androidVersion: String,
        sdkInt: Int,
        appVersion: String,
        monitoringEnabled: Boolean,
        reading: BatteryReading?,
        currentUnit: String,
        profile: String,
        invertedCurrent: Boolean,
        history: List<BatteryReading> = emptyList(),
        sessions: List<ChargeSession> = emptyList()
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
        appendLine("Ток АКБ: ${reading?.normalizedCurrentMilliAmps?.takeIf { abs(it) >= 1.0 }?.let { String.format(Locale.US, "%+.0f мА", it) } ?: "Нет данных"}")
        appendLine("Мощность на стороне АКБ: ${reading?.signedPowerWatts?.let { String.format(Locale.US, "%+.2f Вт", it) } ?: "Нет данных"}")
        appendLine("Статус батареи: ${reading?.status?.let(::statusLabel) ?: "Нет данных"}")
        appendLine("Тип питания: ${reading?.chargerTypeLabel ?: "Нет данных"}")
        appendLine("Доступность датчиков: SOC=${reading?.percent != null}, температура=${reading?.temperatureC != null}, напряжение=${reading?.voltageMilliVolts != null}, ток=${reading?.normalizedCurrentMilliAmps != null}, счётчик заряда=${reading?.chargeCounterMicroAh != null}")
        appendHistory(history, sessions)
        appendLine()
        appendLine("Отчёт сформирован локально. Он не отправляется автоматически.")
        appendLine("Ток и мощность относятся к батарее, а не к USB-входу.")
    }

    private fun StringBuilder.appendHistory(
        history: List<BatteryReading>,
        sessions: List<ChargeSession>
    ) {
        appendLine()
        appendLine("История измерений (последние 24 часа, не более 1 800 точек)")
        if (history.isEmpty()) {
            appendLine("Исторические замеры: нет данных")
            return
        }

        val ordered = history.sortedBy { it.recordedAt }
        val firstAt = ordered.first().recordedAt
        val lastAt = ordered.last().recordedAt
        val temperatures = ordered.mapNotNull { it.temperatureC?.takeIf(Float::isFinite) }
        val voltages = ordered.mapNotNull { it.voltageMilliVolts?.takeIf { value -> value > 0 } }
        val currents = ordered.mapNotNull { it.normalizedCurrentMilliAmps?.takeIf(Double::isFinite) }
        val gapsOverFiveMinutes = ordered.zipWithNext().count { (a, b) ->
            b.recordedAt - a.recordedAt > 5L * 60L * 1_000L
        }
        val charging = ordered.count { it.status == 2 }
        val notCharging = ordered.count { it.plugged && it.status == 4 }
        val missingCurrent = ordered.count { it.currentMicroAmps == null }
        val negativeRawDuringCharging = ordered.count {
            it.status == 2 && (it.currentMicroAmps ?: 0L) < 0L
        }
        val duplicateTimestamps = ordered.groupingBy { it.recordedAt }.eachCount().count { it.value > 1 }

        appendLine("Количество точек: ${ordered.size}")
        appendLine("Период: ${formatTimestamp(firstAt)} — ${formatTimestamp(lastAt)}")
        appendLine("Статус «заряжается»: $charging; питание подключено, заряд приостановлен: $notCharging")
        appendLine("Нет показания тока: $missingCurrent; повторяющиеся временные метки: $duplicateTimestamps")
        appendLine("Промежутки между замерами более 5 минут: $gapsOverFiveMinutes")
        appendLine("Сырые отрицательные значения тока при статусе «заряжается»: $negativeRawDuringCharging")
        if (temperatures.isNotEmpty()) {
            appendLine("Температура за период: ${String.format(Locale.US, "%.1f–%.1f °C", temperatures.minOrNull(), temperatures.maxOrNull())}")
        }
        if (voltages.isNotEmpty()) {
            appendLine("Напряжение АКБ за период: ${String.format(Locale.US, "%.3f–%.3f В", voltages.minOrNull()!! / 1_000.0, voltages.maxOrNull()!! / 1_000.0)}")
        }
        if (currents.isNotEmpty()) {
            appendLine("Нормализованный ток АКБ: ${String.format(Locale.US, "%+.0f…%+.0f мА", currents.minOrNull(), currents.maxOrNull())}")
        }
        if (negativeRawDuringCharging > 0) {
            appendLine("Примечание: отрицательный сырой ток при статусе зарядки сам по себе не доказывает неисправность; возможны переходные показания датчика или особенности прошивки. Для вывода важна серия замеров.")
        }
        appendLine("Сохранённые зарядные сессии: ${sessions.size}")
        sessions.sortedByDescending { it.startedAt }.take(5).forEachIndexed { index, session ->
            val duration = session.endedAt?.let { (it - session.startedAt).coerceAtLeast(0L) / 60_000L }
            val durationLabel = duration?.let { "$it мин" } ?: "ещё открыта"
            val endPercent = session.endPercent?.let { " → $it%" } ?: ""
            val peak = session.peakPowerMilliWatts?.let { String.format(Locale.US, ", пик на АКБ %.2f Вт", it / 1_000.0) } ?: ""
            appendLine("  ${index + 1}. ${session.startPercent}%$endPercent, $durationLabel$peak")
        }
    }

    private fun formatTimestamp(timestamp: Long): String =
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(java.util.Date(timestamp))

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
