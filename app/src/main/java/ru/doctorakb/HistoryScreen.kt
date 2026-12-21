package ru.doctorakb

import android.os.BatteryManager
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
private fun CableTestPanel(
    records: List<CableTestRecord>,
    onSave: (CableTestRecord) -> Unit,
    onDelete: (String) -> Unit,
    usbTesterRecords: List<UsbTesterRecord>,
    onSaveUsbTester: (UsbTesterRecord) -> Unit,
    onDeleteUsbTester: (String) -> Unit,
    showCableTests: Boolean = true,
    showUsbTester: Boolean = true
) {
    val context = LocalContext.current
    var adapterName by remember { mutableStateOf("") }
    var usbCableName by remember { mutableStateOf("") }
    var usbVoltageText by remember { mutableStateOf("") }
    var usbCurrentText by remember { mutableStateOf("") }
    var usbMeasurementPoint by remember { mutableStateOf(UsbMeasurementPoint.CABLE_END) }
    var usbInputError by remember { mutableStateOf<String?>(null) }
    var usbFormExpanded by remember { mutableStateOf(false) }
    var testName by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var secondsLeft by remember { mutableStateOf(30) }
    var samples by remember { mutableStateOf(emptyList<Double>()) }
    var evaluation by remember { mutableStateOf<CableTestEvaluation?>(null) }
    var selectedComparisonFirst by remember { mutableStateOf<String?>(null) }
    var selectedComparisonSecond by remember { mutableStateOf<String?>(null) }
    var firstComparisonExpanded by remember { mutableStateOf(false) }
    var secondComparisonExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(running) {
        if (running) {
            val collected = mutableListOf<Double>()
            val readings = mutableListOf<BatteryReading>()
            samples = emptyList()
            evaluation = null
            secondsLeft = 30
            repeat(30) { second ->
                val sample = readCurrentBattery(context)
                val current = sample?.positiveChargingCurrentMilliAmps
                if (sample != null && current != null) {
                    collected.add(current)
                    readings.add(sample)
                    samples = collected.toList()
                }
                delay(1_000)
                secondsLeft = 29 - second
            }
            evaluation = CableTestMath.evaluate(collected, minimumSamples = 10)?.copy(
                averagePowerWatts = CableTestMath.median(readings.mapNotNull { it.powerWatts }),
                batteryPercent = readings.mapNotNull { it.percent?.toDouble() }
                    .takeIf { it.size >= maxOf(10, (readings.size + 1) / 2) }
                    ?.let { CableTestMath.median(it) }
                    ?.let { Math.round(it).toInt() },
                temperatureC = readings.mapNotNull { it.temperatureC?.toDouble() }
                    .takeIf { it.size >= maxOf(10, (readings.size + 1) / 2) }
                    ?.let { CableTestMath.median(it) }
            )
            running = false
        }
    }

    if (showCableTests) {
    Text("Сравнение зарядных комплектов по данным АКБ", style = MaterialTheme.typography.titleLarge)
    Text(
        "USB-тестер не нужен. Телефон за 30 секунд записывает ток и мощность на стороне АКБ. Для честного сравнения проверяйте каждый комплект на одном телефоне: экран выключен, одинаковые приложения закрыты, заряд примерно в одном диапазоне (например, 30–60%), температура АКБ отличается не более чем на 3 °C. Назовите каждый комплект и сохраните результат. Повторите замеры 2–3 раза. Это сравнение поведения зарядки на стороне батареи, а не прямой диагноз кабеля или блока.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )
    OutlinedTextField(
        value = testName,
        onValueChange = { testName = it.take(40) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Название кабеля / адаптера") },
        singleLine = true,
        enabled = !running
    )
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("Сетевой блок", "Авто-зарядка (АЗУ)", "PowerBank", "Беспроводная").forEach { preset ->
            AssistChip(onClick = { testName = preset }, label = { Text(preset, maxLines = 1) }, enabled = !running)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { running = true }, enabled = !running) { Text("Начать 30-секундный тест") }
        if (running) Button(onClick = { running = false }) { Text("Остановить") }
    }
    if (running) Text("Осталось: $secondsLeft с · пригодных замеров: ${samples.size}")
    evaluation?.let { result ->
        InfoCard("Средний ток батареи", BatteryFormatters.current(result.averageCurrentMa))
        InfoCard("Стабильность показаний", result.stabilityPercent.toString() + "%")
        result.averagePowerWatts?.let { InfoCard("Средняя мощность АКБ", BatteryFormatters.power(it)) }
        result.batteryPercent?.let { InfoCard("Заряд во время теста", "$it%") }
        result.temperatureC?.let { InfoCard("Температура АКБ", BatteryFormatters.temperature(it.toDouble())) }
        Text("Оценка описывает стабильность тока батареи, а не качество USB-кабеля и не мощность на USB-входе.")
        Button(
            onClick = {
                val record = CableTestMath.createRecord(
                    name = testName.trim().ifBlank {
                        "Замер от " + SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date())
                    },
                    averageCurrentMa = result.averageCurrentMa,
                    stabilityPercent = result.stabilityPercent,
                    sampleCount = result.sampleCount,
                    recordedAt = System.currentTimeMillis(),
                    averagePowerWatts = result.averagePowerWatts,
                    batteryPercent = result.batteryPercent,
                    temperatureC = result.temperatureC
                )
                if (record != null) {
                    onSave(record)
                    evaluation = null
                    testName = ""
                }
            },
            enabled = true
        ) { Text("Сохранить результат") }
    }
    if (!running && samples.isNotEmpty() && evaluation == null) {
        Text(
            "Недостаточно достоверных замеров для результата. Проверьте, что зарядка подключена, и повторите тест.",
            color = MaterialTheme.colorScheme.secondary,
            style = MaterialTheme.typography.bodySmall
        )
    }
    Spacer(Modifier.height(12.dp))
    }

    if (showUsbTester) {
    if (usbTesterRecords.isNotEmpty()) {
        Text("Измерения USB-тестера", style = MaterialTheme.typography.titleMedium)
        usbTesterRecords.forEach { record ->
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(record.adapterName + " · " + record.cableName, fontWeight = FontWeight.SemiBold)
                    Text(String.format(Locale("ru", "RU"), "%.2f В × %.3f А = %.2f Вт", record.voltageV, record.currentA, record.powerW))
                    Text(
                        when (record.measurementPoint) {
                            UsbMeasurementPoint.ADAPTER_OUTPUT -> "Точка: выход адаптера"
                            UsbMeasurementPoint.CABLE_END -> "Точка: конец кабеля"
                            UsbMeasurementPoint.UNSPECIFIED -> "Точка измерения не указана (старая запись)"
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(formatTime(record.recordedAt), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { onDeleteUsbTester(record.id) }) { Text("Удалить замер USB") }
                }
            }
        }
        BatteryHealthAndHistoryLogic.assessUsbAdapter(usbTesterRecords)?.let { assessment ->
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Проверка блока питания по USB-тестеру", fontWeight = FontWeight.SemiBold)
                    Text(String.format(Locale("ru", "RU"), "Изменение напряжения: %.2f%% · диапазон: %.2f–%.2f В", assessment.voltageVariationPercent, assessment.minVoltageV, assessment.maxVoltageV), style = MaterialTheme.typography.titleMedium)
                    Text(String.format(Locale("ru", "RU"), "Разброс нагрузки: %.2f А · точек: %d", assessment.currentRangeA, assessment.sampleCount))
                    Text(assessment.verdict, fontWeight = FontWeight.SemiBold)
                    Text("Оценка относится только к стабильности выхода адаптера в измеренном диапазоне нагрузки. Номинальная мощность, поддержка USB-PD/QC, нагрев и безопасность электрической изоляции этим тестом не подтверждаются.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                }
            }
        } ?: Text(
            "Для оценки блока питания добавьте минимум три замера USB-тестером непосредственно на выходе адаптера, при разных уровнях нагрузки и в одном режиме напряжения. Измерения телефона для этого не подходят.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )
        UsbTesterMeasurement.compare(usbTesterRecords)?.let { comparison ->
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Разница напряжения до и после кабеля", fontWeight = FontWeight.SemiBold)
                    Text(String.format(
                        Locale.getDefault(),
                        "%+.3f В (%+.1f%%)",
                        comparison.voltageDropV,
                        comparison.voltageDropPercent
                    ), style = MaterialTheme.typography.titleLarge)
                    Text(String.format(
                        Locale.getDefault(),
                        "Адаптер: %.2f В · конец кабеля: %.2f В · ток: %.2f А",
                        comparison.adapterVoltageV,
                        comparison.cableEndVoltageV,
                        comparison.currentA
                    ))
                    Text(
                        if (comparison.voltageDropV >= 0.0)
                            "Положительное значение означает, что на конце кабеля напряжение ниже."
                        else
                            "Отрицательное значение означает, что на конце кабеля измерено напряжение выше; перепроверьте точки и условия измерения."
                    )
                    comparison.estimatedResistanceMilliOhms?.let { resistance ->
                        Text(String.format(
                            Locale.getDefault(),
                            "Оценка сопротивления кабеля и контактов: %.1f мОм",
                            resistance
                        ))
                    }
                    comparison.estimatedLossWatts?.let { loss ->
                        Text(String.format(
                            Locale.getDefault(),
                            "Расчётные потери мощности: %.2f Вт",
                            loss
                        ))
                    }
                    BatteryHealthAndHistoryLogic.assessUsbCable(usbTesterRecords)?.let { assessment ->
                        Text(String.format(
                            Locale.getDefault(),
                            "Потери на кабеле: %.2f Вт · %.1f%%",
                            assessment.powerLossW,
                            assessment.powerLossPercent
                        ))
                        Text(assessment.verdict, fontWeight = FontWeight.SemiBold)
                    }
                    Text("Сопротивление и потери рассчитаны по разнице напряжения и среднему току; это оценка всего участка вместе с контактами, а не лабораторное измерение кабеля. Пара подобрана для одного адаптера и кабеля, при близком токе (разница не более 5% или 0,05 А) и интервале до 30 минут. Режим USB-PD и нагрузка должны оставаться одинаковыми.")
                }
            }
        }
    }
    TextButton(onClick = { usbFormExpanded = !usbFormExpanded }) {
        Text(if (usbFormExpanded) "Скрыть ручной замер USB-тестером" else "Добавить ручной замер USB-тестером")
    }
    if (usbFormExpanded) {
        Text("Ручной замер USB-тестером", style = MaterialTheme.typography.titleMedium)
        Text(
            "Перенесите показания внешнего USB-тестера. Это данные прибора, не датчики телефона. Для сравнения сохраните один замер на выходе адаптера и второй на конце кабеля при одинаковом режиме зарядки и близкой нагрузке.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )
        OutlinedTextField(
            value = adapterName, onValueChange = { adapterName = it.take(40) },
            modifier = Modifier.fillMaxWidth(), label = { Text("Адаптер (название / модель)") }, singleLine = true
        )
        OutlinedTextField(
            value = usbCableName, onValueChange = { usbCableName = it.take(40) },
            modifier = Modifier.fillMaxWidth(), label = { Text("Кабель (название)") }, singleLine = true
        )
        OutlinedTextField(
            value = usbVoltageText, onValueChange = { usbVoltageText = it.take(12).replace(',', '.') },
            modifier = Modifier.fillMaxWidth(), label = { Text("Напряжение USB, В") }, singleLine = true
        )
        OutlinedTextField(
            value = usbCurrentText, onValueChange = { usbCurrentText = it.take(12).replace(',', '.') },
            modifier = Modifier.fillMaxWidth(), label = { Text("Ток USB, А") }, singleLine = true
        )
        Text("Точка измерения", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { usbMeasurementPoint = UsbMeasurementPoint.ADAPTER_OUTPUT },
                enabled = usbMeasurementPoint != UsbMeasurementPoint.ADAPTER_OUTPUT
            ) { Text("Выход адаптера") }
            Button(
                onClick = { usbMeasurementPoint = UsbMeasurementPoint.CABLE_END },
                enabled = usbMeasurementPoint != UsbMeasurementPoint.CABLE_END
            ) { Text("Конец кабеля") }
        }
        Button(onClick = {
            val voltage = usbVoltageText.toDoubleOrNull()
            val current = usbCurrentText.toDoubleOrNull()
            val record = if (voltage != null && current != null) UsbTesterMeasurement.create(
                adapterName, usbCableName, voltage, current, System.currentTimeMillis(),
                measurementPoint = usbMeasurementPoint
            ) else null
            if (record == null) {
                usbInputError = "Проверьте названия и значения: напряжение 1–50 В, ток больше 0 и не выше 20 А."
            } else {
                onSaveUsbTester(record)
                adapterName = ""
                usbCableName = ""
                usbVoltageText = ""
                usbCurrentText = ""
                usbInputError = null
            }
        }) { Text("Сохранить показания USB") }
        usbInputError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
    }

    if (records.isNotEmpty()) {
        val comparison = CableTestMath.compareChargeKits(records, System.currentTimeMillis())
        Text("Автоматическое сравнение", style = MaterialTheme.typography.titleMedium)
        if (comparison == null) {
            Text(
                "Автоматическое сравнение появится, когда для двух или более комплектов будет сохранено минимум по два результата за последние 2 часа. Для всех замеров нужны данные заряда и температуры АКБ; общий разброс заряда должен быть не более 5 п.п., температуры — не более 3 °C.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary
            )
        } else {
            Text("Сравниваются медианные значения в близких условиях. Это телеметрия батареи, а не прямое измерение USB-входа.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
            if (comparison.size >= 2) {
                val first = comparison.firstOrNull { it.name == selectedComparisonFirst } ?: comparison[0]
                val second = comparison.firstOrNull {
                    it.name == selectedComparisonSecond && it.name != first.name
                } ?: comparison.first { it.name != first.name }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { firstComparisonExpanded = true },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("А: ${first.name}", maxLines = 1) }
                        DropdownMenu(
                            expanded = firstComparisonExpanded,
                            onDismissRequest = { firstComparisonExpanded = false }
                        ) {
                            comparison.filter { it.name != second.name }.forEach { item ->
                                DropdownMenuItem(
                                    text = { Text(item.name) },
                                    onClick = {
                                        selectedComparisonFirst = item.name
                                        firstComparisonExpanded = false
                                    }
                                )
                            }
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { secondComparisonExpanded = true },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Б: ${second.name}", maxLines = 1) }
                        DropdownMenu(
                            expanded = secondComparisonExpanded,
                            onDismissRequest = { secondComparisonExpanded = false }
                        ) {
                            comparison.filter { it.name != first.name }.forEach { item ->
                                DropdownMenuItem(
                                    text = { Text(item.name) },
                                    onClick = {
                                        selectedComparisonSecond = item.name
                                        secondComparisonExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
                val usePower = first.medianPowerWatts != null && second.medianPowerWatts != null && first.medianPowerWatts > 0.0 && second.medianPowerWatts > 0.0
                val firstValue = if (usePower) first.medianPowerWatts!! else first.medianCurrentMa
                val secondValue = if (usePower) second.medianPowerWatts!! else second.medianCurrentMa
                val deltaPercent = (firstValue / secondValue - 1.0) * 100.0
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Сравнение результатов", style = MaterialTheme.typography.titleMedium)
                        val winner = if (deltaPercent >= 0.0) first.name else second.name
                        val metricName = if (usePower) "средней мощности АКБ" else "тока АКБ"
                        Text(winner + " показывает на " + BatteryFormatters.number(kotlin.math.abs(deltaPercent), 1) + "% больше " + metricName, fontWeight = FontWeight.SemiBold)
                        Text(if (usePower) first.name + ": " + BatteryFormatters.power(firstValue) + " · " + second.name + ": " + BatteryFormatters.power(secondValue) else first.name + ": " + BatteryFormatters.current(firstValue) + " · " + second.name + ": " + BatteryFormatters.current(secondValue))
                    }
                }
            }
            comparison.forEachIndexed { index, item ->
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${index + 1}. ${item.name}", fontWeight = FontWeight.SemiBold)
                        Text(String.format(Locale("ru", "RU"), "Медианный ток АКБ: %.0f мА", item.medianCurrentMa), style = MaterialTheme.typography.titleMedium)
                        Text(String.format(Locale("ru", "RU"), "Диапазон тока: %.0f–%.0f мА · повторов: %d", item.minCurrentMa, item.maxCurrentMa, item.repetitionCount))
                        Text(String.format(Locale("ru", "RU"), "Медианная стабильность: %.0f%% · заряд: %.1f%% · температура: %.1f °C", item.medianStabilityPercent, item.medianBatteryPercent, item.medianTemperatureC))
                        item.medianPowerWatts?.let {
                            Text(String.format(Locale("ru", "RU"), "Медианная мощность АКБ: %.2f Вт · записей мощности: %d", it, item.powerSampleCount))
                        }
                    }
                }
            }
        }
        Text("Все сохранённые результаты", style = MaterialTheme.typography.titleMedium)
        CableTestMath.rank(records).forEachIndexed { index, record ->
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${index + 1}. ${record.name}", fontWeight = FontWeight.SemiBold)
                    Text("Стабильность: ${record.stabilityPercent}% · средний ток АКБ: ${record.averageCurrentMa.toInt()} мА")
                    Text("Замеров: ${record.sampleCount} · ${formatTime(record.recordedAt)}", style = MaterialTheme.typography.bodySmall)
                    record.averagePowerWatts?.let { Text("Мощность АКБ: ${String.format(Locale("ru", "RU"), "%.2f", it)} Вт") }
                    record.batteryPercent?.let { Text("Заряд: ${it}%") }
                    record.temperatureC?.let { Text("Температура: ${String.format(Locale("ru", "RU"), "%.1f", it)} °C") }
                    TextButton(onClick = { onDelete(record.id) }) { Text("Удалить замер") }
                }
            }
        }
    }
}


private enum class HistoryFilter(val label: String) {
    ALL("Все"),
    CHARGE_SESSIONS("Сессии зарядки"),
    CABLE_TESTS("Кабель"),
    USB_TESTER("USB-тестер")
}

@Composable
internal fun HistoryScreen(
    sessions: List<ChargeSession>,
    idleSessions: List<IdleDrainSession>,
    cableRecords: List<CableTestRecord>,
    usbTesterRecords: List<UsbTesterRecord>,
    onDeleteCableTest: (String) -> Unit,
    onSaveCableTest: (CableTestRecord) -> Unit,
    onSaveUsbTester: (UsbTesterRecord) -> Unit,
    onDeleteUsbTester: (String) -> Unit
) {
    var selectedFilter by remember { mutableStateOf(HistoryFilter.ALL) }
    val showSessions = selectedFilter == HistoryFilter.ALL || selectedFilter == HistoryFilter.CHARGE_SESSIONS

    if (selectedFilter == HistoryFilter.CABLE_TESTS || selectedFilter == HistoryFilter.USB_TESTER) {
        TextButton(onClick = { selectedFilter = HistoryFilter.ALL }) { Text("← Назад к истории") }
    }
    PremiumSectionCard(
        title = if (selectedFilter == HistoryFilter.CABLE_TESTS) "Тесты кабеля" else if (selectedFilter == HistoryFilter.USB_TESTER) "USB-тестер" else "История аккумулятора",
        subtitle = "Сессии зарядки, разряд в покое и сохранённые измерения"
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            HistoryFilter.entries.forEach { filter ->
                FilterChip(
                    selected = selectedFilter == filter,
                    onClick = { selectedFilter = filter },
                    label = { Text(filter.label) }
                )
            }
        }
    }

    if (showSessions) {
        PremiumSectionCard(
            title = "Сессии и разряд",
            subtitle = "История работы аккумулятора и накопленный износ"
        ) {
        InfoCard("Сохранено сессий зарядки", sessions.size.toString())
        Text("Разряд в покое", style = MaterialTheme.typography.titleLarge)
        InfoCard("Ночных интервалов", idleSessions.size.toString())
        if (idleSessions.isEmpty()) {
            Text(
                "Для учёта разряда выключите экран и отключите питание. Мониторинг должен оставаться включённым.",
                color = MaterialTheme.colorScheme.secondary
            )
        } else {
            idleSessions.takeLast(20).asReversed().forEach { idle ->
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            formatTime(idle.startedAt) + " — " + formatTime(idle.endedAt),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text("${idle.startPercent}% → ${idle.endPercent}%", style = MaterialTheme.typography.titleLarge)
                        Text("Длительность: ${idle.durationMinutes} мин · замеров: ${idle.sampleCount}")
                        Text(
                            "Темп разряда: ${String.format(Locale("ru", "RU"), "%.2f", idle.percentPerHour)} п.п./ч"
                        )
                    }
                }
            }
        }
        Text("Сессии зарядки", style = MaterialTheme.typography.titleLarge)
        if (sessions.isEmpty()) {
            ElevatedCard(Modifier.fillMaxWidth()) {
                Text(
                    "История начнёт заполняться после включения мониторинга и первой зарядной сессии.",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        } else {
            sessions.forEach { session ->
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val endTime = session.endedAt?.let { formatTime(it) } ?: "идёт сейчас"
                        Text(formatTime(session.startedAt) + " — " + endTime, style = MaterialTheme.typography.titleSmall)
                        Text(
                            session.startPercent.toString() + "% → " + (session.endPercent?.toString() ?: "…"),
                            style = MaterialTheme.typography.titleLarge
                        )
                        if (session.endedAt != null) {
                            Text("Использовано циклов: " + formatCycles(session.usedCycles))
                            Text("Взвешенный износ: " + formatCycles(session.weightedWear))
                            ChargeSessionRatingCalculator.assess(
                                session.maxTemperatureC?.toDouble(),
                                session.endPercent
                            )?.let { rating ->
                                Text("Качество зарядки: ${rating.score}/100", fontWeight = FontWeight.SemiBold)
                                Text(
                                    rating.explanation,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                Text(
                                    "Ориентировочная оценка по температуре и конечному заряду, не лабораторный показатель.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        } else {
                            Text("Итог циклов и износа будет рассчитан после отключения питания.")
                        }
                        session.maxTemperatureC?.let { Text("Максимальная температура: " + BatteryFormatters.temperature(it.toDouble())) }
                        session.peakPowerMilliWatts?.let { Text("Пиковая мощность батареи: " + BatteryFormatters.powerMilliwatts(it)) }
                        session.estimatedCapacityMah?.let { Text("Расчётная ёмкость по сессии: ${it.toInt()} мА·ч") }
                    }
                }
            }
        }
        }
    }

    if (selectedFilter == HistoryFilter.ALL || selectedFilter == HistoryFilter.CABLE_TESTS ||
        selectedFilter == HistoryFilter.USB_TESTER
    ) {
        PremiumSectionCard(
            title = "Проверка зарядных комплектов",
            subtitle = "Сравнение по телеметрии АКБ и ручным показаниям USB-тестера"
        ) {
        if (selectedFilter != HistoryFilter.USB_TESTER) {
            Text("Тесты кабеля по телеметрии АКБ", style = MaterialTheme.typography.titleLarge)
        }
        CableTestPanel(
            records = cableRecords,
            onSave = onSaveCableTest,
            onDelete = onDeleteCableTest,
            usbTesterRecords = usbTesterRecords,
            onSaveUsbTester = onSaveUsbTester,
            onDeleteUsbTester = onDeleteUsbTester,
            showCableTests = selectedFilter == HistoryFilter.ALL || selectedFilter == HistoryFilter.CABLE_TESTS,
            showUsbTester = selectedFilter == HistoryFilter.ALL || selectedFilter == HistoryFilter.USB_TESTER
        )
        }
    }
}

@Composable
internal fun InfoCard(title: String, value: String) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.secondary
            )
            Text(value, style = MaterialTheme.typography.titleMedium)
        }
    }
}
