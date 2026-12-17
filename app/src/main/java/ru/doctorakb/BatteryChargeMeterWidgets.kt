package ru.doctorakb

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private val widgetBackground = ColorProvider(Color(0xE6141E30))
private val widgetPrimary = TextStyle(color = ColorProvider(Color.White), fontSize = 19.sp)
private val widgetSecondary = TextStyle(color = ColorProvider(Color(0xFFD0D5DD)), fontSize = 12.sp)

class BatteryTemperatureWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val now = System.currentTimeMillis()
        val data = withContext(Dispatchers.IO) {
            BatteryStore(context).use { store ->
                val latest = store.latestReading()
                val samples = store.recentReadingsSince(now - 3L * 60L * 1_000L, 30)
                latest to TemperatureTrendMath.evaluate(samples + listOfNotNull(latest), now)
            }
        }
        provideContent {
            Column(
                modifier = GlanceModifier.fillMaxSize().background(widgetBackground).padding(10.dp)
                    .clickable(actionStartActivity<MainActivity>()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalAlignment = Alignment.Start
            ) {
                Text("Температура АКБ", style = widgetSecondary)
                Text(
                    data.first?.temperatureC?.let { String.format(Locale.getDefault(), "%.1f °C", it) }
                        ?: "Нет данных",
                    style = widgetPrimary
                )
                Text(
                    data.second?.direction?.label ?: "Тренд: нет данных",
                    style = widgetSecondary
                )
            }
        }
    }
}

class BatteryTemperatureWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BatteryTemperatureWidget()
}

class BatteryElectricalWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val reading = withContext(Dispatchers.IO) {
            BatteryStore(context).use { it.latestReading() }
        }
        provideContent {
            Column(
                modifier = GlanceModifier.fillMaxSize().background(widgetBackground).padding(10.dp)
                    .clickable(actionStartActivity<MainActivity>()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalAlignment = Alignment.Start
            ) {
                Text("Показатели АКБ", style = widgetSecondary)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        reading?.normalizedCurrentMilliAmps?.takeIf { kotlin.math.abs(it) >= 1.0 }
                            ?.let { String.format(Locale.getDefault(), "%+.0f мА", it) } ?: "Ток: —",
                        style = widgetPrimary
                    )
                    Text(
                        "  ·  " + (reading?.voltageMilliVolts?.takeIf { it > 0 }
                            ?.let { String.format(Locale.getDefault(), "%.2f В", it / 1_000.0) } ?: "—"),
                        style = widgetSecondary
                    )
                }
                Text(
                    reading?.signedPowerWatts?.let { String.format(Locale.getDefault(), "%+.1f Вт", it) }
                        ?: "Мощность АКБ: нет данных",
                    style = widgetSecondary
                )
            }
        }
    }
}

class BatteryElectricalWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BatteryElectricalWidget()
}
