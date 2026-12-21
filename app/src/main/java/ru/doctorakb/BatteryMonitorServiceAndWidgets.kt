package ru.doctorakb

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import androidx.glance.appwidget.updateAll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

object WidgetMetricMode {
    const val ALL = "all"
    const val CHARGE = "charge"
    const val CURRENT = "current"
    const val VOLTAGE = "voltage"
    const val TEMPERATURE = "temperature"
    const val POWER = "power"
}

class BatteryWideWidgetReceiver : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val reading = BatteryStore(context).use { it.latestReading() }
                withContext(Dispatchers.Main) {
                    appWidgetIds.forEach { id ->
                        val prefs = context.getSharedPreferences(WidgetConfigureActivity.PREFERENCES, Context.MODE_PRIVATE)
                        val base = prefs.getInt(WidgetConfigureActivity.backgroundKey(id), android.graphics.Color.rgb(20, 30, 48))
                        val alpha = prefs.getInt(WidgetConfigureActivity.alphaKey(id), 230).coerceIn(40, 255)
                        val metricMode = prefs.getString(WidgetConfigureActivity.metricModeKey(id), WidgetMetricMode.ALL) ?: WidgetMetricMode.ALL
                        val background = android.graphics.Color.argb(
                            alpha, android.graphics.Color.red(base),
                            android.graphics.Color.green(base), android.graphics.Color.blue(base)
                        )
                        val views = RemoteViews(context.packageName, R.layout.widget_battery_wide).apply {
                            setInt(R.id.widget_wide_root, "setBackgroundColor", background)
                            setViewVisibility(R.id.widget_wide_charge_group, if (metricMode == WidgetMetricMode.ALL || metricMode == WidgetMetricMode.CHARGE || metricMode == WidgetMetricMode.POWER) android.view.View.VISIBLE else android.view.View.GONE)
                            setViewVisibility(R.id.widget_wide_current_group, if (metricMode == WidgetMetricMode.ALL || metricMode == WidgetMetricMode.CURRENT) android.view.View.VISIBLE else android.view.View.GONE)
                            setViewVisibility(R.id.widget_wide_voltage_group, if (metricMode == WidgetMetricMode.ALL || metricMode == WidgetMetricMode.VOLTAGE) android.view.View.VISIBLE else android.view.View.GONE)
                            setViewVisibility(R.id.widget_wide_temperature_group, if (metricMode == WidgetMetricMode.ALL || metricMode == WidgetMetricMode.TEMPERATURE) android.view.View.VISIBLE else android.view.View.GONE)
                            if (metricMode == WidgetMetricMode.POWER) {
                                setTextViewText(R.id.widget_wide_charge_label, "Мощность АКБ")
                                setTextViewText(
                                    R.id.widget_wide_charge,
                                    reading?.signedPowerWatts?.takeIf { it.isFinite() }?.let {
                                        String.format(Locale.getDefault(), "%+.1f Вт", it)
                                    } ?: "—"
                                )
                            } else {
                                setTextViewText(R.id.widget_wide_charge_label, "Заряд")
                                setTextViewText(R.id.widget_wide_charge, reading?.percent?.let { "$it%" } ?: "—")
                            }
                            setTextViewText(
                                R.id.widget_wide_current,
                                reading?.normalizedCurrentMilliAmps?.takeIf { kotlin.math.abs(it) >= 1.0 }?.let {
                                    String.format(Locale.getDefault(), "%+.0f мА", it)
                                } ?: "—"
                            )
                            setTextViewText(
                                R.id.widget_wide_voltage,
                                reading?.voltageMilliVolts?.takeIf { it > 0 }?.let {
                                    String.format(Locale.getDefault(), "%.2f В", it / 1_000.0)
                                } ?: "—"
                            )
                            setTextViewText(
                                R.id.widget_wide_temperature,
                                reading?.temperatureC?.let {
                                    String.format(Locale.getDefault(), "%.1f °C", it)
                                } ?: "—"
                            )
                            val open = PendingIntent.getActivity(
                                context, id,
                                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                            )
                            setOnClickPendingIntent(R.id.widget_wide_root, open)
                        }
                        manager.updateAppWidget(id, views)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        fun requestUpdate(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, BatteryWideWidgetReceiver::class.java))
            if (ids.isNotEmpty()) {
                context.sendBroadcast(
                    Intent(context, BatteryWideWidgetReceiver::class.java)
                        .setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                )
            }
        }
    }
}

class WidgetConfigureActivity : ComponentActivity() {
    private var widgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        widgetId = intent?.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val prefs = getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val initialColor = prefs.getInt(backgroundKey(widgetId), android.graphics.Color.rgb(20, 30, 48))
        val initialAlpha = prefs.getInt(alphaKey(widgetId), 230)
        val initialMetricMode = prefs.getString(metricModeKey(widgetId), WidgetMetricMode.ALL) ?: WidgetMetricMode.ALL
        setContent {
            MaterialTheme {
                WidgetConfigureScreen(
                    initialColor = initialColor,
                    initialAlpha = initialAlpha,
                    initialMetricMode = initialMetricMode,
                    onSave = { color, alpha, metricMode ->
                        prefs.edit()
                            .putInt(backgroundKey(widgetId), color)
                            .putInt(alphaKey(widgetId), alpha.coerceIn(40, 255))
                            .putString(metricModeKey(widgetId), metricMode)
                            .apply()
                        lifecycleScope.launch {
                            val updateResult = runCatching {
                                BatteryInfoWidget().updateAll(this@WidgetConfigureActivity)
                                BatteryWideWidgetReceiver.requestUpdate(this@WidgetConfigureActivity)
                            }
                            updateResult.onSuccess {
                                setResult(
                                    RESULT_OK,
                                    Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                                )
                                finish()
                            }.onFailure {
                                android.widget.Toast.makeText(
                                    this@WidgetConfigureActivity,
                                    "Не удалось обновить виджет. Повторите сохранение.",
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    onCancel = { finish() }
                )
            }
        }
    }

    companion object {
        const val PREFERENCES = "battery_widget_configuration"
        fun backgroundKey(id: Int) = "background_$id"
        fun alphaKey(id: Int) = "alpha_$id"
        fun metricModeKey(id: Int) = "metric_mode_$id"
    }
}

@Composable
private fun WidgetConfigureScreen(
    initialColor: Int,
    initialAlpha: Int,
    initialMetricMode: String,
    onSave: (Int, Int, String) -> Unit,
    onCancel: () -> Unit
) {
    var selectedColor by remember { mutableIntStateOf(initialColor) }
    var alpha by remember { mutableFloatStateOf(initialAlpha.toFloat()) }
    var metricMode by remember { mutableStateOf(initialMetricMode) }
    Column(
        Modifier.fillMaxWidth().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Оформление виджета", style = MaterialTheme.typography.titleLarge)
        Text("Цвет фона", style = MaterialTheme.typography.titleMedium)
        Text("Отображение показателей", style = MaterialTheme.typography.titleMedium)
        listOf(
            WidgetMetricMode.ALL to "Все показатели",
            WidgetMetricMode.CHARGE to "Только заряд",
            WidgetMetricMode.CURRENT to "Только ток",
            WidgetMetricMode.VOLTAGE to "Только напряжение",
            WidgetMetricMode.TEMPERATURE to "Только температура",
            WidgetMetricMode.POWER to "Мощность на стороне АКБ"
        ).forEach { (mode, title) ->
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                RadioButton(selected = metricMode == mode, onClick = { metricMode = mode })
                Text(title)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                android.graphics.Color.rgb(20, 30, 48),
                android.graphics.Color.rgb(24, 24, 27),
                android.graphics.Color.rgb(0, 0, 0)
            ).forEach { color ->
                Button(
                    onClick = { selectedColor = color },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = Color(color)
                    )
                ) {
                    Text(if (selectedColor == color) "✓" else " ")
                }
            }
        }
        Text("Непрозрачность: ${(alpha / 255f * 100).toInt()}%")
        Slider(
            value = alpha,
            onValueChange = { alpha = it },
            valueRange = 40f..255f
        )
        Text("Настройка сохраняется отдельно для каждого размещённого виджета.", fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onSave(selectedColor, alpha.toInt(), metricMode) }) { Text("Сохранить") }
            Button(onClick = onCancel) { Text("Отмена") }
        }
    }
}
