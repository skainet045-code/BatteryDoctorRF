package ru.doctorakb

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.actionStartActivity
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
import androidx.glance.unit.dp
import androidx.glance.unit.sp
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
                    .background(ColorProvider(android.graphics.Color.rgb(20, 30, 48)))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalAlignment = Alignment.Start
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = reading?.percent?.let { "$it%" } ?: "—",
                        style = TextStyle(
                            color = ColorProvider(android.graphics.Color.WHITE),
                            fontWeight = FontWeight.Bold,
                            fontSize = 25.sp
                        )
                    )
                    Text(
                        text = if (reading?.charging == true) "  Заряжается" else "  Аккумулятор",
                        style = TextStyle(
                            color = ColorProvider(android.graphics.Color.LTGRAY),
                            fontSize = 13.sp
                        )
                    )
                }
                val details = buildString {
                    append(reading?.temperatureC?.let { "Температура: ${it} °C" } ?: "Температура: нет данных")
                    reading?.currentMicroAmps?.let { append("  ·  Ток: ${it / 1000} мА") }
                }
                Text(
                    text = details,
                    style = TextStyle(
                        color = ColorProvider(android.graphics.Color.LTGRAY),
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
