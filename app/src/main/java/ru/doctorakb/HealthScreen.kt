package ru.doctorakb

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
    hardwareCycleCount: Int? = null,
    hardwareFullCapacityMah: Int? = null,
    hardwareDesignCapacityMah: Int? = null,
    observedCycleEstimate: ObservedCycleEstimate? = null
) {
    val effectiveEstimatedCapacity = BatteryDiagnostics.effectiveCapacityMah(estimate?.capacityMah, dualCellEnabled)
    val effectiveDesignCapacity = BatteryDiagnostics.effectiveCapacityMah(designCapacityText.toIntOrNull()?.toDouble(), dualCellEnabled)?.toInt()
    val health = BatteryHealthCalculator.healthPercent(effectiveEstimatedCapacity, effectiveDesignCapacity)
    Text("Здоровье аккумулятора", style = MaterialTheme.typography.headlineSmall)
    val qualifiedSessions = estimate?.qualifiedSessions ?: 0
    ElevatedCard(Modifier.fillMaxWidth()) {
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
    InfoCard(
        "Аппаратные циклы батареи",
        hardwareCycleCount?.toString() ?: "Данные не предоставляются прошивкой"
    )
    InfoCard(
        "Аппаратная полная ёмкость",
        hardwareFullCapacityMah?.let { "$it мА·ч" } ?: "Недоступно"
    )
    InfoCard(
        "Проектная ёмкость из контроллера",
        hardwareDesignCapacityMah?.let { "$it мА·ч" } ?: "Недоступно"
    )
    InfoCard("Использовано циклов (100 последних сессий)", formatCycles(sessions.sumOf { it.usedCycles }))
    InfoCard("Взвешенный износ (100 последних сессий)", formatCycles(sessions.sumOf { it.weightedWear }))
    InfoCard(
        "Наблюдаемый расход циклов (нижняя оценка за 7 дней)",
        observedCycleEstimate?.let {
            String.format(
                java.util.Locale.getDefault(),
                "%.2f экв. цикла · %.1f%% наблюдаемого разряда · %d замеров",
                it.lowerBoundCycles, it.observedDischargePercent, it.sampleCount
            )
        } ?: "Недостаточно непрерывных данных разряда"
    )
    Text(
        "Наблюдаемая оценка учитывает только сохранённые интервалы разряда при включённом мониторинге. Она не заменяет аппаратный счётчик и обычно занижает фактический расход.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )
    Text(
        "Значения циклов и износа рассчитываются по диапазонам уровня заряда. Оценка ёмкости — приблизительная " +
            "и доступна только при наличии счётчика заряда в Android; она не является заводской диагностикой.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )
}

