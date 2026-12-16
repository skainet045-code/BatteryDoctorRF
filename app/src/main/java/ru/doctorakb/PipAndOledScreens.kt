package ru.doctorakb

import android.app.Activity
import android.os.BatteryManager
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun NightClockScreen(reading: BatteryReading?, onExit: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var clockText by remember { mutableStateOf(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())) }
    var shiftStep by remember { mutableStateOf(0) }
    BackHandler(onBack = onExit)
    DisposableEffect(context) {
        val activity = context as? Activity
        val window = activity?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val controller = window?.let { androidx.core.view.WindowInsetsControllerCompat(it, it.decorView) }
        controller?.systemBarsBehavior =
            androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    LaunchedEffect(Unit) {
        var seconds = 0
        while (true) {
            clockText = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            delay(1_000)
            seconds += 1
            if (seconds % 60 == 0) shiftStep += 1
        }
    }
    val shift = NightClockPosition.offsetForStep(shiftStep)
    val animatedX by animateDpAsState(targetValue = shift.first.dp, animationSpec = tween(1_200), label = "oledShiftX")
    val animatedY by animateDpAsState(targetValue = shift.second.dp, animationSpec = tween(1_200), label = "oledShiftY")
    Box(modifier.fillMaxSize().background(Color(0xFF000000)).clickable(onClick = onExit), contentAlignment = Alignment.Center) {
        Column(Modifier.offset(x = animatedX, y = animatedY), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(clockText, color = Color(0xFF477A58), fontSize = 76.sp, fontWeight = FontWeight.Light, textAlign = TextAlign.Center)
            Text("АКБ " + (reading?.percent?.let { "$it%" } ?: "—"), color = Color(0xFF355C43), style = MaterialTheme.typography.titleLarge)
            Text(reading?.temperatureC?.let { String.format(Locale.getDefault(), "%.1f °C", it) } ?: "— °C", color = Color(0xFF355C43), style = MaterialTheme.typography.bodyLarge)
            val status = when {
                reading == null -> "Нет данных о зарядке"
                reading.status == BatteryManager.BATTERY_STATUS_FULL -> "Заряжен"
                reading.charging -> "Заряжается"
                reading.plugged -> "Питание подключено"
                else -> "Разряд"
            }
            Text(status, color = Color(0xFF355C43), style = MaterialTheme.typography.bodyMedium)
            Text(
                reading?.let { sample ->
                    val signedCurrent = sample.normalizedCurrentMilliAmps
                    val watts = sample.powerWatts
                    when {
                        watts != null && signedCurrent != null ->
                            String.format(Locale.getDefault(), "%+.2f Вт", if (signedCurrent >= 0.0) watts else -watts)
                        signedCurrent != null -> String.format(Locale.getDefault(), "%+.0f мА", signedCurrent)
                        else -> null
                    }
                } ?: "Контроллер АКБ не передаёт ток — подключите зарядное устройство для проверки",
                color = Color(0xFF355C43), style = MaterialTheme.typography.bodyLarge
            )
            Text("Коснитесь экрана, чтобы выйти", color = Color(0xFF294633), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun PictureInPictureBatteryOverlay(reading: BatteryReading?) {
    val percent = reading?.percent?.let { "$it%" } ?: "—"
    val temperature = reading?.temperatureC
        ?.let { String.format(Locale.getDefault(), "%.1f°C", it) } ?: "—"
    val power = reading?.signedPowerWatts
        ?.let { String.format(Locale.getDefault(), "%+.1f Вт", it) } ?: "—"
    Row(
        modifier = Modifier.fillMaxSize().background(Color.Black)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        @Composable
        fun Metric(label: String, value: String, modifier: Modifier = Modifier) {
            Column(modifier = modifier, verticalArrangement = Arrangement.Center) {
                Text(label, fontSize = 10.sp, color = Color.LightGray,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                Text(value, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
        }
        Metric("Заряд", percent, Modifier.weight(1f))
        Metric("Темп.", temperature, Modifier.weight(1f))
        Metric("Мощность", power, Modifier.weight(1.15f))
    }
}

