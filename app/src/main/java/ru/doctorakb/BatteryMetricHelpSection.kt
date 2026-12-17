package ru.doctorakb

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun BatteryMetricHelpSection() {
    val explanations = listOf(
        "Ток батареи" to "Ток измеряется контроллером аккумулятора. Знак показывает направление: положительное значение — заряд, отрицательное — разряд. На отдельных прошивках датчик может быть недоступен или иметь особенности единиц.",
        "Напряжение батареи" to "Это напряжение непосредственно на аккумуляторе, а не напряжение на USB-разъёме. Оно меняется вместе с уровнем заряда, нагрузкой и температурой.",
        "Температура АКБ" to "Показывается температура, сообщённая системой или доступным датчиком батареи. Это не температура корпуса зарядного устройства или кабеля.",
        "Мощность на стороне АКБ" to "Оценка рассчитывается как ток батареи × напряжение батареи. Она не равна мощности на входе USB и не определяет поддержку USB-PD или Quick Charge.",
        "Здоровье и ёмкость" to "Это расчётная оценка по доступным счётчикам заряда и проектной ёмкости. Она не является заводским тестом и становится надёжнее после нескольких качественных сессий."
    )
    var selected by remember { mutableStateOf<Pair<String, String>?>(null) }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Пояснения показателей", style = MaterialTheme.typography.titleMedium)
            explanations.forEach { (title, body) ->
                Button(onClick = { selected = title to body }, modifier = Modifier.fillMaxWidth()) { Text(title) }
            }
        }
    }
    selected?.let { (title, body) ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(title) },
            text = { Text(body) },
            confirmButton = { TextButton(onClick = { selected = null }) { Text("Понятно") } }
        )
    }
}
