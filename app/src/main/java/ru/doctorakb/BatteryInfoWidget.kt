package ru.doctorakb

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.GlanceAppWidgetManager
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
import java.util.Locale

class BatteryInfoWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val values = withContext(Dispatchers.IO) {
            BatteryStore(context).use { it.latestReading() }
        }
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val prefs = context.getSharedPreferences(WidgetConfigureActivity.PREFERENCES, Context.MODE_PRIVATE)
        val baseArgb = prefs.getInt(
            WidgetConfigureActivity.backgroundKey(appWidgetId),
            android.graphics.Color.rgb(20, 30, 48)
        )
        val alpha = prefs.getInt(WidgetConfigureActivity.alphaKey(appWidgetId), 230).coerceIn(40, 255)
        val backgroundArgb = android.graphics.Color.argb(
            alpha,
            android.graphics.Color.red(baseArgb),
            android.graphics.Color.green(baseArgb),
            android.graphics.Color.blue(baseArgb)
        )
        provideContent {
            val current = values?.normalizedCurrentMilliAmps?.let {
                String.format(Locale.getDefault(), "%+.0f мА", it)
            } ?: "Ток: нет данных"
            val power = values?.let { reading ->
                val validCurrent = reading.normalizedCurrentMilliAmps?.let { kotlin.math.abs(it) >= 1.0 } == true
                reading.powerWatts?.takeIf { validCurrent && it.isFinite() }?.let {
                    String.format(Locale.getDefault(), "%+.1f Вт", it)
                }
            } ?: "Мощность: —"
            val status = when {
                values?.status == android.os.BatteryManager.BATTERY_STATUS_FULL -> "Полностью заряжен"
                values?.charging == true -> "Зарядка"
                values?.status == android.os.BatteryManager.BATTERY_STATUS_DISCHARGING -> "Разряд"
                else -> "Ожидание"
            }
            Column(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(ColorProvider(Color(backgroundArgb)))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalAlignment = Alignment.Start
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = values?.percent?.let { "$it%" } ?: "—",
                        style = TextStyle(
                            color = ColorProvider(Color.White),
                            fontWeight = FontWeight.Bold,
                            fontSize = 23.sp
                        )
                    )
                    Text(
                        text = "  $status",
                        style = TextStyle(color = ColorProvider(Color(0xFFD0D5DD)), fontSize = 12.sp)
                    )
                }
                Text(
                    text = "$current  ·  $power",
                    style = TextStyle(color = ColorProvider(Color.White), fontSize = 13.sp)
                )
            }
        }
    }
}

class BatteryInfoWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BatteryInfoWidget()
}
