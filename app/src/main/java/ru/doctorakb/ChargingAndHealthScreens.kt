package ru.doctorakb

import android.os.BatteryManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs

@Composable
internal fun ChargingAndHealthDetails(
    reading: BatteryReading?,
    sessionReadings: List<BatteryReading>,
    graphReadings: List<BatteryReading>,
    estimatedCapacityMah: Double?
) {
    val context = LocalContext.current
    var dischargeActivity by remember { mutableStateOf(DischargeActivityTracker(context).snapshot()) }
    LaunchedEffect(reading?.recordedAt) {
        dischargeActivity = DischargeActivityTracker(context).snapshot()
    }
    val preferences = remember(context) {
        context.getSharedPreferences(BatteryAlertSettings.PREFERENCES, android.content.Context.MODE_PRIVATE)
    }
    var resetAfter by remember {
        mutableLongStateOf(preferences.getLong(BatteryMonitorService.KEY_METRICS_RESET_AT, 0L))
    }
    LaunchedEffect(reading?.recordedAt) {
        val externalReset = preferences.getLong(BatteryMonitorService.KEY_METRICS_RESET_AT, 0L)
        if (externalReset > resetAfter) resetAfter = externalReset
    }
    val session = remember(sessionReadings, resetAfter) {
        sessionReadings.filter {
            it.recordedAt >= resetAfter && it.status == BatteryManager.BATTERY_STATUS_CHARGING
        }
    }
    val extrema = remember(session) { BatteryHealthAndHistoryLogic.sessionExtrema(session) }
    val chargingCurrents = session.mapNotNull { sample ->
        sample.positiveChargingCurrentMilliAmps?.takeIf { it.isFinite() && it > 50.0 }
    }
    val averageChargingCurrent = chargingCurrents.takeIf { it.isNotEmpty() }?.average()
        ?: reading?.takeIf { it.status == BatteryManager.BATTERY_STATUS_CHARGING }
            ?.positiveChargingCurrentMilliAmps?.takeIf { it > 50.0 }
    val dischargeSamples = graphReadings.asSequence()
        .filter { it.status == BatteryManager.BATTERY_STATUS_DISCHARGING }
        .mapNotNull { it.normalizedCurrentMilliAmps?.takeIf { current -> current < -50.0 } }
        .toList()
    val averageDischargeCurrent = dischargeSamples.takeIf { it.isNotEmpty() }?.average()
        ?: reading?.takeIf { it.status == BatteryManager.BATTERY_STATUS_DISCHARGING }
            ?.normalizedCurrentMilliAmps?.takeIf { it < -50.0 }
    val forecast80 = BatteryHealthAndHistoryLogic.minutesToTarget(
        reading?.percent, 80, estimatedCapacityMah, averageChargingCurrent
    )
    val forecast100 = BatteryHealthAndHistoryLogic.minutesToTarget(
        reading?.percent, 100, estimatedCapacityMah, averageChargingCurrent
    )
    val runtime = BatteryHealthAndHistoryLogic.minutesRemaining(
        reading?.chargeCounterMicroAh, averageDischargeCurrent
    )
    val liveGraphSamples = (graphReadings + listOfNotNull(reading))
        .distinctBy { it.recordedAt }
        .sortedBy { it.recordedAt }
    val graph = remember(liveGraphSamples) {
        BatteryHealthAndHistoryLogic.graphPoints(
            liveGraphSamples,
            System.currentTimeMillis() - 15L * 60L * 1_000L
        )
    }

    if (reading?.charging == true) {
        if ((reading.percent ?: 0) >= 80) {
            InfoCard("Оценка времени до 80%", "Порог 80% достигнут")
        } else {
            InfoCard("Оценка времени до 80%", forecast80?.let(::formatBatteryDuration) ?: "Недостаточно данных")
        }
        InfoCard(
            "Оценка времени до 100%",
            forecast100?.let(::formatBatteryDuration) ?: "Недостаточно данных; выше 80% заряд обычно замедляется"
        )
    } else {
        InfoCard("Осталось работы от АКБ", runtime?.let(::formatBatteryDuration) ?: "Недостаточно данных")
    if (reading?.status == BatteryManager.BATTERY_STATUS_DISCHARGING &&
        !reading.plugged && dischargeActivity?.active == true
    ) {
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Статистика текущего разряда", style = MaterialTheme.typography.titleMedium)
                DischargeTimeRow("Экран включён", dischargeActivity.totals.screenOnMillis)
                DischargeTimeRow("Фоновая активность", dischargeActivity.totals.backgroundAwakeMillis)
                DischargeTimeRow("Глубокий сон (Deep Sleep)", dischargeActivity.totals.deepSleepMillis)
                Text(
                    "Время считается по системным монотонным часам. Неизвестные интервалы при перезапуске службы не добавляются.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }
    }

        val currentWhileDischarging = reading?.normalizedCurrentMilliAmps
        if (reading?.status == BatteryManager.BATTERY_STATUS_DISCHARGING &&
            (currentWhileDischarging == null || abs(currentWhileDischarging) < 1.0)
        ) {
            Text(
                "Контроллер на разряде не передаёт достоверный ток. Нулевую мощность не показываем как измерение.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary
            )
        }
    }

    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Мин / Макс за сессию", style = MaterialTheme.typography.titleMedium)
            if (session.isEmpty()) {
                Text(
                    "Показатели появятся после поступления замеров текущей сессии.",
                    color = MaterialTheme.colorScheme.secondary
                )
            } else {
                InfoCard("Ток, мА", metricRange(extrema.minCurrentMa, extrema.maxCurrentMa, 0))
                InfoCard("Напряжение, В", metricRange(extrema.minVoltageV, extrema.maxVoltageV, 2))
                InfoCard("Температура, °C", metricRange(extrema.minTemperatureC, extrema.maxTemperatureC, 1))
            }
            Button(onClick = {
                resetAfter = System.currentTimeMillis()
                preferences.edit().putLong(BatteryMonitorService.KEY_METRICS_RESET_AT, resetAfter).apply()
            }) {
                Text("Сбросить Мин / Макс")
            }
        }
    }

    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Ток и температура за 15 минут", style = MaterialTheme.typography.titleMedium)
            if (graph.size < 2) {
                Text(
                    "График появится после накопления нескольких реальных замеров при включённом мониторинге.",
                    color = MaterialTheme.colorScheme.secondary
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("Ток, мА", color = MaterialTheme.colorScheme.primary)
                    Text("Температура, °C", color = MaterialTheme.colorScheme.tertiary)
                }
                ChargingHistoryChart(graph, Modifier.fillMaxWidth().height(160.dp))
                Text(
                    "Линии нормированы независимо, чтобы показать динамику каждого показателя. Пропущенные датчики не заменяются нулями.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }
    }

    val temperatureTrend = remember(graphReadings, reading?.recordedAt) {
        BatteryTemperatureTrend.assess(graphReadings + listOfNotNull(reading), System.currentTimeMillis())
    }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Температура за последние 3 минуты", style = MaterialTheme.typography.titleMedium)
            if (temperatureTrend == null) {
                Text(
                    "Для оценки нужны минимум 3 реальных замера с интервалом не менее минуты. Включите мониторинг; пропущенные показания не заменяются.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            } else {
                Text(temperatureTrend.label, style = MaterialTheme.typography.titleSmall)
                Text(
                    "${BatteryFormatters.temperature(temperatureTrend.startC)} → ${BatteryFormatters.temperature(temperatureTrend.endC)} (${BatteryFormatters.number(temperatureTrend.deltaC, 1, true)} °C)"
                )
                Text(
                    "Замеров: ${temperatureTrend.sampleCount} · период: ${temperatureTrend.spanMillis / 1_000L} с",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }
    }

}

@Composable
private fun DischargeTimeRow(label: String, milliseconds: Long) {
    val totalMinutes = milliseconds.coerceAtLeast(0L) / 60_000L
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    val formatted = if (hours > 0L) "$hours ч $minutes мин" else "$minutes мин"
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        Text(formatted, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun formatActivityDuration(milliseconds: Long): String {
    val totalMinutes = milliseconds.coerceAtLeast(0L) / 60_000L
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return if (hours > 0L) "${hours} ч ${minutes} мин" else "${minutes} мин"
}

@Composable
private fun ChargingHistoryChart(
    points: List<ChargingGraphPoint>,
    modifier: Modifier = Modifier
) {
    val currentColor = MaterialTheme.colorScheme.primary
    val temperatureColor = MaterialTheme.colorScheme.tertiary
    Canvas(modifier) {
        if (points.size < 2) return@Canvas
        val firstTime = points.first().recordedAt
        val lastTime = points.last().recordedAt
        val duration = (lastTime - firstTime).coerceAtLeast(1L).toFloat()

        fun drawSeries(values: List<Pair<Long, Double>>, color: androidx.compose.ui.graphics.Color) {
            if (values.size < 2) return
            val minimum = values.minOf { it.second }
            val maximum = values.maxOf { it.second }
            val span = (maximum - minimum).takeIf { it > 0.0001 } ?: 1.0
            val path = Path()
            values.forEachIndexed { index, (timestamp, value) ->
                val x = ((timestamp - firstTime) / duration * size.width).toFloat()
                val y = size.height - (
                    ((value - minimum) / span).toFloat() * size.height * 0.72f + size.height * 0.14f
                )
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color, style = Stroke(width = 3.dp.toPx()))
            values.forEach { (timestamp, value) ->
                val x = ((timestamp - firstTime) / duration * size.width).toFloat()
                val y = size.height - (
                    ((value - minimum) / span).toFloat() * size.height * 0.72f + size.height * 0.14f
                )
                drawCircle(color, radius = 3.dp.toPx(), center = Offset(x, y))
            }
        }

        drawSeries(points.mapNotNull { p -> p.currentMa?.let { p.recordedAt to it } }, currentColor)
        drawSeries(points.mapNotNull { p -> p.temperatureC?.let { p.recordedAt to it } }, temperatureColor)
    }
}

private fun metricRange(minimum: Double?, maximum: Double?, decimals: Int): String {
    if (minimum == null || maximum == null) return "Нет данных"
    val pattern = when (decimals) {
        0 -> "%.0f"
        1 -> "%.1f"
        else -> "%.2f"
    }
    return "${BatteryFormatters.number(minimum, decimals)} — ${BatteryFormatters.number(maximum, decimals)}"
}

private fun formatBatteryDuration(minutes: Long): String {
    val hours = minutes / 60
    val remaining = minutes % 60
    return if (hours > 0) "$hours ч $remaining мин" else "$remaining мин"
}
