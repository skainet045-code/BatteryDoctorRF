package ru.doctorakb

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.doctorakb.ui.theme.ElectricCyan
import ru.doctorakb.ui.theme.EmeraldGreen
import ru.doctorakb.ui.theme.GlassOutline
import ru.doctorakb.ui.theme.ThermalCoral
import ru.doctorakb.ui.theme.WarningAmber
import kotlin.math.roundToInt

@Composable
internal fun EnergyRing(percent: Int?, charging: Boolean, powerWatts: Double?) {
    val target = (percent ?: 0).coerceIn(0, 100) / 100f
    val animated by animateFloatAsState(target, tween(850, easing = FastOutSlowInEasing), label = "battery-level")
    val intensity = ((powerWatts ?: 0.0).toFloat().coerceAtLeast(0f) / 25f).coerceIn(0f, 1f)
    val pulseDuration = (1700 - intensity * 1100).roundToInt().coerceAtLeast(500)
    val transition = rememberInfiniteTransition(label = "energy-pulse")
    val pulse by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(pulseDuration, easing = FastOutSlowInEasing)),
        label = "pulse"
    )
    Box(Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(208.dp)) {
            val stroke = 13.dp.toPx()
            val diameter = size.minDimension - stroke
            val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
            val arcSize = androidx.compose.ui.geometry.Size(diameter, diameter)
            val center = Offset(size.width / 2f, size.height / 2f)
            drawCircle(
                Brush.radialGradient(listOf(ElectricCyan.copy(alpha = 0.16f), Color.Transparent), center, diameter * 0.72f),
                radius = diameter * 0.72f, center = center
            )
            drawArc(Color.White.copy(alpha = 0.07f), -90f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
            drawArc(
                Brush.sweepGradient(listOf(ElectricCyan, EmeraldGreen, ElectricCyan)),
                -90f, 360f * animated, false, topLeft, arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round)
            )
            if (charging && animated > 0.01f) {
                val angle = Math.toRadians((-90.0 + 360.0 * animated * pulse).toDouble())
                val radius = diameter / 2f
                val point = Offset(center.x + kotlin.math.cos(angle).toFloat() * radius, center.y + kotlin.math.sin(angle).toFloat() * radius)
                drawCircle(ElectricCyan.copy(alpha = 0.28f), stroke * 1.35f, point)
                drawCircle(Color.White, stroke * 0.38f, point)
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(percent?.let { "$it%" } ?: "—", fontSize = 48.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Text(if (charging) "ЗАРЯДКА" else "УРОВЕНЬ ЗАРЯДА", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
        }
    }
}

@Composable
internal fun PremiumScale(
    label: String,
    value: Float?,
    valueLabel: String,
    maximum: Float = 100f,
    warningAt: Float = maximum * 0.65f,
    dangerAt: Float = maximum * 0.85f
) {
    val fraction = (value?.div(maximum) ?: 0f).coerceIn(0f, 1f)
    val animated by animateFloatAsState(fraction, tween(500), label = "scale")
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(valueLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
        }
        Canvas(Modifier.fillMaxWidth().height(10.dp)) {
            val h = size.height
            drawRoundRect(Color.White.copy(alpha = 0.08f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2))
            drawRoundRect(
                Brush.horizontalGradient(colorStops = arrayOf(0f to EmeraldGreen, (warningAt / maximum).coerceIn(0f, 1f) to WarningAmber, (dangerAt / maximum).coerceIn(0f, 1f) to ThermalCoral)),
                size = androidx.compose.ui.geometry.Size(size.width * animated, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2)
            )
            val markerX = size.width * animated
            drawLine(Color.White, Offset(markerX, -3.dp.toPx()), Offset(markerX, h + 3.dp.toPx()), 2.dp.toPx())
        }
    }
}
