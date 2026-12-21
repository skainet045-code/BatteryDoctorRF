package ru.doctorakb

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

@Composable
internal fun PremiumTelemetryCharts(
    points: List<ChargingGraphPoint>,
    modifier: Modifier = Modifier
) {
    val current = points.mapNotNull { p -> p.currentMa?.takeIf { it.isFinite() }?.let { p.recordedAt to it } }
    val temperature = points.mapNotNull { p -> p.temperatureC?.takeIf { it.isFinite() }?.let { p.recordedAt to it } }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        if (current.size >= 2) {
            TelemetryMetricChart(
                title = "Ток аккумулятора",
                value = current.last().second,
                unit = "мА",
                values = current,
                color = MaterialTheme.colorScheme.primary,
                decimals = 0
            )
        }
        if (temperature.size >= 2) {
            TelemetryMetricChart(
                title = "Температура батареи",
                value = temperature.last().second,
                unit = "°C",
                values = temperature,
                color = MaterialTheme.colorScheme.tertiary,
                decimals = 1
            )
        }
        val first = points.minOfOrNull { it.recordedAt }
        val last = points.maxOfOrNull { it.recordedAt }
        if (first != null && last != null) {
            val formatter = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatter.format(Date(first)), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Время измерений", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(formatter.format(Date(last)), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun TelemetryMetricChart(
    title: String,
    value: Double,
    unit: String,
    values: List<Pair<Long, Double>>,
    color: androidx.compose.ui.graphics.Color,
    decimals: Int
) {
    val formatter = if (decimals == 0) "%.0f" else "%.1f"
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface)
            Text(String.format(Locale.getDefault(), formatter, value) + " $unit",
                style = MaterialTheme.typography.titleSmall, color = color)
        }
        val minimum = values.minOf { it.second }
        val maximum = values.maxOf { it.second }
        val spread = max(maximum - minimum, if (decimals == 0) 20.0 else 1.0)
        val lower = minimum - spread * 0.12
        val upper = maximum + spread * 0.12
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(String.format(Locale.getDefault(), formatter, minimum) + " $unit",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(String.format(Locale.getDefault(), formatter, maximum) + " $unit",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Canvas(Modifier.fillMaxWidth().height(92.dp)) {
            val left = 2.dp.toPx()
            val right = size.width - 2.dp.toPx()
            val top = 7.dp.toPx()
            val bottom = size.height - 7.dp.toPx()
            val width = right - left
            val height = bottom - top
            val firstTime = values.first().first
            val lastTime = values.last().first
            val duration = (lastTime - firstTime).coerceAtLeast(1L).toFloat()
            fun x(time: Long) = left + ((time - firstTime) / duration) * width
            fun y(sample: Double) = bottom - (((sample - lower) / (upper - lower)).toFloat() * height)
            for (i in 0..3) {
                val gy = top + height * i / 3f
                drawLine(
                    color.copy(alpha = 0.13f),
                    Offset(left, gy), Offset(right, gy),
                    strokeWidth = 1.dp.toPx()
                )
            }
            val line = Path()
            values.forEachIndexed { index, sample ->
                val px = x(sample.first)
                val py = y(sample.second)
                if (index == 0) line.moveTo(px, py)
                else {
                    val previous = values[index - 1]
                    val previousX = x(previous.first)
                    val previousY = y(previous.second)
                    val midX = (previousX + px) / 2f
                    line.cubicTo(midX, previousY, midX, py, px, py)
                }
            }
            val area = Path().apply {
                addPath(line)
                lineTo(x(values.last().first), bottom)
                lineTo(x(values.first().first), bottom)
                close()
            }
            drawPath(area, Brush.verticalGradient(
                colors = listOf(color.copy(alpha = 0.24f), color.copy(alpha = 0.015f)),
                startY = top, endY = bottom
            ))
            drawPath(line, color, style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round))
            val last = values.last()
            val marker = Offset(x(last.first), y(last.second))
            drawCircle(color.copy(alpha = 0.18f), radius = 7.dp.toPx(), center = marker)
            drawCircle(color, radius = 3.5.dp.toPx(), center = marker)
        }
    }
}
