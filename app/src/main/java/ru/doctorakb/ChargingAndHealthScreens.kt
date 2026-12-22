package ru.doctorakb

import android.os.BatteryManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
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
            it.recordedAt >= resetAfter && it.plugged &&
                (it.status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    it.status == BatteryManager.BATTERY_STATUS_FULL)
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
    var graphRange by remember { mutableStateOf(ChargingGraphRange.MINUTES_15) }
    val graphSource = if (graphRange == ChargingGraphRange.SESSION) sessionReadings else liveGraphSamples
    val graph = remember(liveGraphSamples, sessionReadings, graphRange) {
        val latestTime = graphSource.lastOrNull()?.recordedAt ?: System.currentTimeMillis()
        val cutoff = when (graphRange) {
            ChargingGraphRange.MINUTES_5 -> latestTime - 5L * 60_000L
            ChargingGraphRange.MINUTES_15 -> latestTime - 15L * 60_000L
            ChargingGraphRange.HOUR -> latestTime - 60L * 60_000L
            ChargingGraphRange.SESSION -> graphSource.firstOrNull()?.recordedAt ?: latestTime
        }
        downsampleChargingGraph(BatteryHealthAndHistoryLogic.graphPoints(graphSource, cutoff), 1_200)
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
            Text(graphRange.title, style = MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ChargingGraphRange.entries.forEach { range ->
                    FilterChip(
                        selected = graphRange == range,
                        onClick = { graphRange = range },
                        label = { Text(range.label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
            if (graph.size < 2) {
                Text(
                    "График появится после накопления нескольких реальных замеров при включённом мониторинге.",
                    color = MaterialTheme.colorScheme.secondary
                )
            } else {
                ChargingHistoryChart(graph, graphRange, Modifier.fillMaxWidth())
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
private fun ChargingHistoryChart(points: List<ChargingGraphPoint>, range: ChargingGraphRange, modifier: Modifier = Modifier) {
    val currentColor = Color(0xFF35D07F)
    val temperatureColor = Color(0xFFFFA24A)
    val rawCurrentValues = points.mapNotNull { it.currentMa?.takeIf(Double::isFinite) }
    val temperatureValues = points.mapNotNull { it.temperatureC?.takeIf(Double::isFinite) }
    val dischargeOnly = rawCurrentValues.isNotEmpty() && rawCurrentValues.all { it <= 0.0 }
    val currentValues = if (dischargeOnly) rawCurrentValues.map(::abs) else rawCurrentValues
    val currentRange = chartAxisRange(currentValues, 100.0)
    val temperatureRange = chartAxisRange(temperatureValues, 4.0)
    val latestCurrent = rawCurrentValues.lastOrNull()
    val latestTemperature = temperatureValues.lastOrNull()
    // Keep the plotted time scale equal to the selected range even when history is sparse.
    val windowEnd = points.last().recordedAt
    val windowStart = when (range) {
        ChargingGraphRange.MINUTES_5 -> windowEnd - 5L * 60_000L
        ChargingGraphRange.MINUTES_15 -> windowEnd - 15L * 60_000L
        ChargingGraphRange.HOUR -> windowEnd - 60L * 60_000L
        ChargingGraphRange.SESSION -> points.first().recordedAt
    }
    val windowDuration = (windowEnd - windowStart).coerceAtLeast(1L).toFloat()
    val mixedCurrent = rawCurrentValues.any { it < 0.0 } && rawCurrentValues.any { it > 0.0 }
    val currentTopLabel = if (dischargeOnly) "Пик расхода" else "Макс"
    val currentBottomLabel = when {
        dischargeOnly -> "Мин. расход"
        mixedCurrent -> "Пик разряда"
        else -> "Мин"
    }
    val currentTopValue = if (dischargeOnly) currentValues.maxOrNull() else rawCurrentValues.maxOrNull()
    val currentBottomValue = if (dischargeOnly) currentValues.minOrNull() else rawCurrentValues.minOrNull()
    val xLabels = when (range) {
        ChargingGraphRange.MINUTES_5 -> listOf("-5 мин", "-2 мин", "Сейчас")
        ChargingGraphRange.MINUTES_15 -> listOf("-15 мин", "-7 мин", "Сейчас")
        ChargingGraphRange.HOUR -> listOf("-60 мин", "-30 мин", "Сейчас")
        ChargingGraphRange.SESSION -> listOf("Начало", "Середина", "Сейчас")
    }
    var selectedTimestamp by remember(points) { mutableStateOf<Long?>(null) }
    val selectedPoint = selectedTimestamp?.let { target -> points.minByOrNull { abs(it.recordedAt - target) } }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("• Ток: ${latestCurrent?.let { signedChartValue(it) + " мА" } ?: "—"}", color = currentColor, style = MaterialTheme.typography.labelLarge)
            Text("• Температура: ${latestTemperature?.let { chartDecimal(it) + " °C" } ?: "—"}", color = temperatureColor, style = MaterialTheme.typography.labelLarge)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(58.dp).height(184.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text("$currentTopLabel\n${currentTopValue?.let { if (dischargeOnly) chartInteger(it) else signedChartValue(it) } ?: "—"} мА", fontSize = 10.sp, lineHeight = 12.sp)
                Text("$currentBottomLabel\n${currentBottomValue?.let { if (dischargeOnly) chartInteger(it) else signedChartValue(it) } ?: "—"} мА", fontSize = 10.sp, lineHeight = 12.sp)
            }
            Box(Modifier.weight(1f)) {
                Canvas(Modifier.fillMaxWidth().height(184.dp).pointerInput(points) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        fun selectAt(x: Float) {
                            val fraction = (x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                            selectedTimestamp = windowStart + (fraction * windowDuration).toLong()
                        }
                        selectAt(down.position.x)
                        do {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: break
                            selectAt(change.position.x)
                        } while (event.changes.any { it.pressed })
                        selectedTimestamp = null
                    }
                }) {
                    if (points.size < 2) return@Canvas
                    val top = 10.dp.toPx()
                    val bottom = size.height - 10.dp.toPx()
                    val height = (bottom - top).coerceAtLeast(1f)
                    for (i in 1..3) {
                        val y = top + height * i / 4f
                        drawLine(Color.White.copy(alpha = 0.12f), Offset(0f, y), Offset(size.width, y),
                            1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())))
                    }
                    fun xy(time: Long, value: Double, range: Pair<Double, Double>): Offset {
                        val x = ((time - windowStart).toFloat() / windowDuration).coerceIn(0f, 1f) * size.width
                        val ratio = ((value - range.first) / (range.second - range.first)).toFloat().coerceIn(0f, 1f)
                        return Offset(x, bottom - ratio * height)
                    }
                    fun series(values: List<Pair<Long, Double>>, color: Color, range: Pair<Double, Double>, fill: Boolean) {
                        if (values.size < 2) return
                        val coords = values.map { xy(it.first, it.second, range) }
                        val line = Path().apply {
                            moveTo(coords.first().x, coords.first().y)
                            for (i in 1 until coords.size) {
                                val a = coords[i - 1]; val b = coords[i]; val dx = b.x - a.x
                                cubicTo(a.x + dx / 3f, a.y, b.x - dx / 3f, b.y, b.x, b.y)
                            }
                        }
                        if (fill) {
                            val area = Path().apply { addPath(line); lineTo(coords.last().x, bottom); lineTo(coords.first().x, bottom); close() }
                            drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.22f), color.copy(alpha = 0f)), top, bottom))
                        }
                        drawPath(line, color, style = Stroke(width = 2.5.dp.toPx()))
                        val end = coords.last()
                        drawCircle(color.copy(alpha = 0.16f), 9.dp.toPx(), end)
                        drawCircle(color, 3.dp.toPx(), end)
                    }
                    series(points.mapNotNull { p -> p.currentMa?.takeIf(Double::isFinite)?.let { p.recordedAt to (if (dischargeOnly) abs(it) else it) } }, currentColor, currentRange, true)
                    series(points.mapNotNull { p -> p.temperatureC?.takeIf(Double::isFinite)?.let { p.recordedAt to it } }, temperatureColor, temperatureRange, false)
                    selectedTimestamp?.let { time ->
                        val x = ((time - windowStart).toFloat() / windowDuration).coerceIn(0f, 1f) * size.width
                        drawLine(Color.White.copy(alpha = 0.7f), Offset(x, top), Offset(x, bottom), 1.dp.toPx())
                    }
                }
                selectedPoint?.let { p ->
                    Surface(Modifier.align(Alignment.TopCenter).padding(top = 3.dp), color = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface, shadowElevation = 4.dp, shape = MaterialTheme.shapes.small) {
                        Text("Ток: ${p.currentMa?.let { signedChartValue(it) + " мА" } ?: "—"} · Темп.: ${p.temperatureC?.let { chartDecimal(it) + " °C" } ?: "—"} · " +
                            SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(p.recordedAt)),
                            Modifier.padding(horizontal = 8.dp, vertical = 5.dp), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Column(Modifier.width(58.dp).height(184.dp), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.End) {
                Text("Макс\n${if (temperatureValues.isEmpty()) "—" else chartDecimal(temperatureRange.second)} °C", fontSize = 10.sp, lineHeight = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.End)
                Text("Мин\n${if (temperatureValues.isEmpty()) "—" else chartDecimal(temperatureRange.first)} °C", fontSize = 10.sp, lineHeight = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.End)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            xLabels.forEach { label ->
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
            }
        }
    }
}

private enum class ChargingGraphRange(val label: String, val title: String) {
    MINUTES_5("5 мин", "Ток и температура за 5 минут"),
    MINUTES_15("15 мин", "Ток и температура за 15 минут"),
    HOUR("1 час", "Ток и температура за 1 час"),
    SESSION("Сессия", "Ток и температура за текущую сессию")
}

/** Retains endpoints and per-bucket extrema to keep long-session charts responsive. */
private fun downsampleChargingGraph(points: List<ChargingGraphPoint>, maxPoints: Int): List<ChargingGraphPoint> {
    if (points.size <= maxPoints || maxPoints < 8) return points
    val bucketCount = (maxPoints / 5).coerceAtLeast(1)
    val firstTime = points.first().recordedAt
    val span = (points.last().recordedAt - firstTime).coerceAtLeast(1L)
    val buckets = Array(bucketCount) { mutableListOf<ChargingGraphPoint>() }
    points.forEach { point ->
        val index = (((point.recordedAt - firstTime).toDouble() / span) * bucketCount)
            .toInt().coerceIn(0, bucketCount - 1)
        buckets[index].add(point)
    }
    return buildList {
        add(points.first())
        buckets.forEach { bucket ->
            if (bucket.isEmpty()) return@forEach
            val candidates = buildList {
                add(bucket.first())
                bucket.minByOrNull { it.currentMa ?: Double.POSITIVE_INFINITY }?.let(::add)
                bucket.maxByOrNull { it.currentMa ?: Double.NEGATIVE_INFINITY }?.let(::add)
                bucket.minByOrNull { it.temperatureC ?: Double.POSITIVE_INFINITY }?.let(::add)
                bucket.maxByOrNull { it.temperatureC ?: Double.NEGATIVE_INFINITY }?.let(::add)
                add(bucket.last())
            }
            candidates.distinctBy { it.recordedAt }.sortedBy { it.recordedAt }.forEach { candidate ->
                if (lastOrNull()?.recordedAt != candidate.recordedAt) add(candidate)
            }
        }
        if (lastOrNull()?.recordedAt != points.last().recordedAt) add(points.last())
    }
}

private fun chartAxisRange(values: List<Double>, minimumSpan: Double): Pair<Double, Double> {
    if (values.isEmpty()) return 0.0 to minimumSpan
    val low = values.minOrNull() ?: 0.0
    val high = values.maxOrNull() ?: minimumSpan
    val span = (high - low).coerceAtLeast(minimumSpan)
    val center = (low + high) / 2.0
    return (center - span / 2.0) to (center + span / 2.0)
}

private fun chartInteger(value: Double) = String.format(Locale.getDefault(), "%.0f", value)
private fun chartDecimal(value: Double) = String.format(Locale("ru", "RU"), "%.1f", value)
private fun signedChartValue(value: Double) = (if (value > 0) "+" else "") + chartInteger(value)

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
