package ru.doctorakb

import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { DoctorApp() }
    }
}

private enum class Screen(val title: String) {
    CHARGE("Зарядка"), HEALTH("Здоровье АКБ"), CONTROL("Контроль"), HISTORY("История")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DoctorApp() {
    var selected by remember { mutableStateOf(Screen.CHARGE) }
    val context = LocalContext.current
    val battery = remember {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val temp = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        BatterySnapshot(if (level >= 0 && scale > 0) level * 100 / scale else 0, temp / 10f,
            status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL)
    }
    MaterialTheme(colorScheme = darkColorScheme(primary = MaterialTheme.colorScheme.primary)) {
        Scaffold(
            topBar = { TopAppBar(title = { Text("Доктор АКБ и Зарядки") }) },
            bottomBar = {
                NavigationBar {
                    Screen.entries.forEach { screen ->
                        NavigationBarItem(selected == screen, onClick = { selected = screen },
                            icon = { Icon(when(screen) {
                                Screen.CHARGE -> Icons.Default.Bolt
                                Screen.HEALTH -> Icons.Default.Favorite
                                Screen.CONTROL -> Icons.Default.Tune
                                Screen.HISTORY -> Icons.Default.History
                            }, contentDescription = screen.title) }, label = { Text(screen.title) })
                    }
                }
            }
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                when (selected) {
                    Screen.CHARGE -> {
                        Text("Текущий заряд", style = MaterialTheme.typography.titleLarge)
                        Text("${battery.percent}%", style = MaterialTheme.typography.displayLarge, color = MaterialTheme.colorScheme.primary)
                        LinearProgressIndicator(progress = { battery.percent / 100f }, modifier = Modifier.fillMaxWidth())
                        InfoCard("Состояние", if (battery.charging) "Идёт зарядка" else "Не заряжается")
                        InfoCard("Температура АКБ", if (battery.temperature >= 0) "${battery.temperature} °C" else "Нет данных")
                        InfoCard("Мощность", "Нет достоверного показания")
                        Text("Мощность USB не измеряется напрямую Android. Значение зависит от доступных датчиков устройства.")
                    }
                    Screen.HEALTH -> {
                        Text("Здоровье аккумулятора", style = MaterialTheme.typography.headlineSmall)
                        InfoCard("Оценка ёмкости", "Недостаточно данных для расчёта")
                        Text("Для оценки износа требуется сравнение счётчика заряда с проектной ёмкостью. Доступность зависит от производителя.")
                    }
                    Screen.CONTROL -> {
                        Text("Контроль и уведомления", style = MaterialTheme.typography.headlineSmall)
                        InfoCard("Мониторинг", "Пока не запущен")
                        Text("Фоновый мониторинг и уведомления будут доступны в следующем этапе реализации.")
                    }
                    Screen.HISTORY -> {
                        Text("История зарядок", style = MaterialTheme.typography.headlineSmall)
                        InfoCard("Сессии", "История пока пуста")
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoCard(title: String, value: String) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
            Text(value, style = MaterialTheme.typography.titleMedium)
        }
    }
}

private data class BatterySnapshot(val percent: Int, val temperature: Float, val charging: Boolean)
