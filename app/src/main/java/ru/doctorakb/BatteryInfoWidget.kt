package ru.doctorakb

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class BatteryInfoWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val reading = withContext(Dispatchers.IO) {
            BatteryStore(context).use { it.latestReading() }
        }
        provideContent {
            Column(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(ColorProvider(Color(0xFF141E30)))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalAlignment = Alignment.Start
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = reading?.percent?.let { "$it%" } ?: "—",
                        style = TextStyle(
                            color = ColorProvider(Color(0xFFFFFFFF)),
                            fontWeight = FontWeight.Bold,
                            fontSize = 25.sp
                        )
                    )
                    Text(
                        text = when {
                            reading?.status == android.os.BatteryManager.BATTERY_STATUS_FULL -> "  Заряжен"
                            reading?.charging == true -> "  Заряжается"
                            else -> "  Аккумулятор"
                        },
                        style = TextStyle(
                            color = ColorProvider(Color(0xFFD0D5DD)),
                            fontSize = 13.sp
                        )
                    )
                }
                val details = buildString {
                    append(reading?.temperatureC?.let { "Температура: ${it} °C" } ?: "Температура: нет данных")
                    if (reading?.plugged == true) append("  ·  " + reading.chargerTypeLabel)
                    reading?.normalizedCurrentMilliAmps?.let {
                        append("  ·  Ток: ${String.format(java.util.Locale.getDefault(), "%+.0f", it)} мА")
                    }
                    reading?.powerWatts?.let { power ->
                        val signedPower = if ((reading.normalizedCurrentMilliAmps ?: 0.0) < 0.0) -power else power
                        append("  ·  ${String.format(java.util.Locale.getDefault(), "%+.1f", signedPower)} Вт")
                    }
                }
                Text(
                    text = details,
                    style = TextStyle(
                        color = ColorProvider(Color(0xFFD0D5DD)),
                        fontSize = 11.sp
                    )
                )
            }
        }
    }
}

class BatteryInfoWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BatteryInfoWidget()
}
