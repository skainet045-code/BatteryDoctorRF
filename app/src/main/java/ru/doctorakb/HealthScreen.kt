package ru.doctorakb

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import ru.doctorakb.ui.theme.GlassOutline
import kotlin.math.roundToInt

@Composable
internal fun HealthScreen(
    estimate: BatteryHealthEstimate?,
    designCapacityText: String,
    onDesignCapacityChange: (String) -> Unit,
    onSaveDesignCapacity: () -> Unit,
    designCapacityError: Boolean,
    sessions: List<ChargeSession>,
    dualCellEnabled: Boolean,
    onDualCellChange: (Boolean) -> Unit,
    observedDischargeCycles: Double = 0.0,
    hardwareCycleCount: Int? = null,
    hardwareFullCapacityMah: Int? = null,
    hardwareDesignCapacityMah: Int? = null
) {
    val effectiveEstimatedCapacity = BatteryDiagnostics.effectiveCapacityMah(estimate?.capacityMah, dualCellEnabled)
    val effectiveDesignCapacity = BatteryDiagnostics.effectiveCapacityMah(designCapacityText.toIntOrNull()?.toDouble(), dualCellEnabled)?.toInt()
    val health = BatteryHealthCalculator.healthPercent(effectiveEstimatedCapacity, effectiveDesignCapacity)
    Text("Здоровье аккумулятора", style = MaterialTheme.typography.headlineSmall)
    val qualifiedSessions = estimate?.qualifiedSessions ?: 0
    PremiumScale(
        label = "Оценка износа аккумулятора",
        value = health?.let { (100 - it).toFloat() },
        valueLabel = health?.let { "${100 - it}%" } ?: "Нет данных",
        maximum = 100f,
        warningAt = 20f,
        dangerAt = 40f
    )
    ElevatedCard(Modifier.fillMaxWidth().border(1.dp, GlassOutline, RoundedCornerShape(20.dp))) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Состояние и ресурс АКБ", style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold)
            Text(
                effectiveEstimatedCapacity?.let { "Оценка доступной ёмкости: ${it.roundToInt()} мА·ч" }
                    ?: "Оценка доступной ёмкости пока недоступна",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                health?.let { "Относительная проектная ёмкость: $it%" }
                    ?: "Процент ресурса появится после накопления достаточных данных",
                style = MaterialTheme.typography.bodyMedium
            )
            estimate?.let {
                Text(it.confidenceLabel, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary)
            } ?: Text(
                "Нужны достоверные данные счётчика заряда или одна длинная сессия.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary
            )
            Text("Сессий для высокой точности: $qualifiedSessions из 3",
                style = MaterialTheme.typography.labelMedium)
            LinearProgressIndicator(
                progress = { qualifiedSessions / 3f },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
    AlertSwitch(
        title = "Двухъячеечная батарея (×2)",
        checked = dualCellEnabled,
        onCheckedChange = onDualCellChange
    )
    Text(
        "Включайте вручную, только если значения счётчика и проектной ёмкости указаны для одной ячейки. Автоопределение не выполняется.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )
    OutlinedTextField(
        value = designCapacityText,
        onValueChange = onDesignCapacityChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Проектная ёмкость, мА·ч") },
        supportingText = {
            Text(if (designCapacityError) "Введите значение от 500 до 20 000 мА·ч" else "Укажите ёмкость из характеристик устройства")
        },
        isError = designCapacityError,
        singleLine = true
    )
    Button(onClick = onSaveDesignCapacity) { Text("Сохранить ёмкость") }
    InfoCard("Наблюдаемый расход циклов (нижняя оценка)", formatCycles(observedDischargeCycles))
    Text(
        "Учитываются последние 100 000 сохранённых точек и только реальные последовательные замеры разряда с небольшими интервалами. Пропущенные периоды не восстанавливаются, поэтому это нижняя оценка, а не полный счётчик циклов.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )
    InfoCard(
        "Аппаратные циклы батареи",
        hardwareCycleCount?.toString() ?: "Данные не предоставляются прошивкой"
    )
    var controllerRegistersExpanded by remember { mutableStateOf(false) }
    val controllerRegistersAvailable = hardwareFullCapacityMah != null || hardwareDesignCapacityMah != null
    if (controllerRegistersAvailable) {
        hardwareFullCapacityMah?.let { InfoCard("Аппаратная полная ёмкость", "$it мА·ч") }
        hardwareDesignCapacityMah?.let { InfoCard("Проектная ёмкость из контроллера", "$it мА·ч") }
    } else {
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = { controllerRegistersExpanded = !controllerRegistersExpanded }) {
                    Text(if (controllerRegistersExpanded) "Системные регистры контроллера (не поддерживаются устройством) ⌃"
                    else "Системные регистры контроллера (не поддерживаются устройством) ⌄")
                }
                if (controllerRegistersExpanded) {
                    Text("Аппаратная полная ёмкость: недоступно")
                    Text("Проектная ёмкость из контроллера: недоступно")
                    Text("Прошивка устройства не предоставляет эти регистры. Это не мешает расчёту по доступным данным.")
                }
            }
        }
    }
    InfoCard("Использовано циклов (100 последних сессий)", formatCycles(sessions.sumOf { it.usedCycles }))
    InfoCard("Взвешенный износ (100 последних сессий)", formatCycles(sessions.sumOf { it.weightedWear }))
    Text(
        "Значения циклов и износа рассчитываются по диапазонам уровня заряда. Оценка ёмкости — приблизительная " +
            "и доступна только при наличии счётчика заряда в Android; она не является заводской диагностикой.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )
}

