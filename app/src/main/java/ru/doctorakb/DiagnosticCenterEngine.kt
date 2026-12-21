package ru.doctorakb

import android.os.BatteryManager
import java.util.Locale
import kotlin.math.abs

object DiagnosticCenterEngine {
    private const val MAX_SAMPLE_AGE_MS = 15 * 60_000L
    private const val MAX_FUTURE_SKEW_MS = 60_000L

    fun evaluate(input: DiagnosticInput): DiagnosticResult {
        val out = mutableListOf<DiagnosticFinding>()
        val r = input.currentReading
        val stale = r != null && (input.nowMillis - r.recordedAt > MAX_SAMPLE_AGE_MS ||
            r.recordedAt - input.nowMillis > MAX_FUTURE_SKEW_MS)
        if (r == null || stale) {
            out += insufficient(if (r == null) "Нет текущих измерений аккумулятора."
                else "Последнее измерение устарело; оно не подходит для текущего заключения.")
            return DiagnosticResult(input.problem, input.nowMillis, out)
        }

        val current = r.normalizedCurrentMilliAmps
        val charging = r.status == BatteryManager.BATTERY_STATUS_CHARGING ||
            r.status == BatteryManager.BATTERY_STATUS_FULL
        val discharging = r.status == BatteryManager.BATTERY_STATUS_DISCHARGING
        if ((r.plugged && discharging) || (!r.plugged && charging) ||
            (charging && current != null && current < -50.0) ||
            (discharging && current != null && current > 50.0)) {
            val evidence = mutableListOf(
                DiagnosticEvidence("Подключение", if (r.plugged) "подключено" else "не подключено"),
                DiagnosticEvidence("Статус Android", r.status.toString())
            )
            if (current != null) evidence += DiagnosticEvidence("Ток на стороне АКБ", current.toLong().toString() + " мА")
            out += DiagnosticFinding(
                "Несогласованность телеметрии",
                "Состояние подключения, статус батареи и направление тока противоречат друг другу. По этим данным нельзя делать вывод о неисправности.",
                DiagnosticSeverity.WARNING, DiagnosticConfidence.MEDIUM, evidence,
                "Повторите измерение после стабилизации подключения."
            )
        }

        when (input.problem) {
            DiagnosticProblem.FAST_DRAIN -> {
                if (current == null) out += insufficient("Датчик тока недоступен: скорость текущего энергопотребления оценить нельзя.")
                else if (current < -1.0) {
                    val evidence = mutableListOf(DiagnosticEvidence("Ток на стороне АКБ", abs(current).toLong().toString() + " мА, разряд"))
                    r.signedPowerWatts?.let { evidence += DiagnosticEvidence("Мощность на стороне АКБ", String.format(Locale.US, "%.2f Вт", abs(it))) }
                    out += DiagnosticFinding(
                        "Зафиксирована нагрузка на аккумулятор",
                        "Измеряется разрядный ток. Одного мгновенного значения недостаточно, чтобы определить причину быстрого разряда или неисправность.",
                        confidence = DiagnosticConfidence.HIGH, evidence = evidence,
                        recommendation = "Сравните несколько измерений в одинаковых условиях; для оценки фонового расхода используйте историю простоя."
                    )
                } else out += insufficient("По текущему измерению разряд не подтверждён.")
                input.idleDrainSessions.lastOrNull()?.let { session ->
                    out += DiagnosticFinding(
                        "Есть замер расхода в режиме простоя",
                        "Сохранённый интервал можно использовать для оценки фонового разряда.",
                        confidence = DiagnosticConfidence.MEDIUM,
                        evidence = listOf(
                            DiagnosticEvidence("Длительность", session.durationMinutes.toString() + " мин"),
                            DiagnosticEvidence("Падение заряда", session.drainedPercent.toString() + "%"),
                            DiagnosticEvidence("Выборок", session.sampleCount.toString())
                        )
                    )
                }
            }
            DiagnosticProblem.OVERHEATING -> {
                val temp = r.temperatureC
                if (temp == null) out += insufficient("Датчик температуры недоступен.")
                else out += DiagnosticFinding(
                    "Измеренная температура аккумулятора",
                    if (temp >= 45f) "Температура повышена. Снизьте нагрузку и дайте телефону остыть; единичное измерение само по себе не устанавливает причину."
                    else "Температура зафиксирована. Одно значение не доказывает неисправность аккумулятора.",
                    if (temp >= 45f) DiagnosticSeverity.WARNING else DiagnosticSeverity.INFO,
                    DiagnosticConfidence.HIGH,
                    listOf(DiagnosticEvidence("Температура АКБ", String.format(Locale.US, "%.1f °C", temp))),
                    if (temp >= 45f) "Отключите зарядку при сильном нагреве, прекратите тяжёлую нагрузку и дайте устройству остыть."
                    else "Сравните температуру при простое и под обычной нагрузкой."
                )
            }
            DiagnosticProblem.SLOW_CHARGING -> {
                if (!r.plugged || !charging) out += insufficient("Сейчас не подтверждён активный процесс зарядки.")
                else if (current == null || current <= 1.0) out += insufficient("Нет достоверного положительного тока на стороне АКБ; скорость зарядки оценить нельзя.")
                else out += DiagnosticFinding(
                    "Зарядный ток измеряется",
                    "Доступно измерение тока на стороне аккумулятора. Для оценки медленной зарядки нужны серия замеров, уровень заряда и температура.",
                    confidence = DiagnosticConfidence.MEDIUM,
                    evidence = listOf(DiagnosticEvidence("Ток на стороне АКБ", current.toLong().toString() + " мА"))
                )
            }
            DiagnosticProblem.SOC_FLUCTUATION -> {
                val samples = (input.recentReadings + r).distinctBy { it.recordedAt }.sortedBy { it.recordedAt }
                val values = samples.mapNotNull { it.percent }
                if (values.size < 3) out += insufficient("Для проверки скачков процента нужны минимум три измерения уровня заряда.")
                else {
                    val spread = (values.maxOrNull() ?: 0) - (values.minOrNull() ?: 0)
                    out += DiagnosticFinding(
                        if (spread >= 3) "Есть колебания уровня заряда" else "Резких колебаний не выявлено",
                        "Оценка сделана по серии измерений; она не определяет состояние ёмкости аккумулятора.",
                        confidence = DiagnosticConfidence.MEDIUM,
                        evidence = listOf(
                            DiagnosticEvidence("Диапазон SOC", values.minOrNull().toString() + "–" + values.maxOrNull() + "%"),
                            DiagnosticEvidence("Разброс", spread.toString() + "%")
                        )
                    )
                }
            }
            DiagnosticProblem.MONITORING -> {
                val enabled = input.monitoringEnabled
                if (enabled == null) out += insufficient("Состояние мониторинга не передано диагностическому центру.")
                else out += DiagnosticFinding(
                    if (enabled) "Мониторинг включён" else "Мониторинг выключен",
                    "Проверено состояние настройки мониторинга.",
                    confidence = DiagnosticConfidence.HIGH,
                    evidence = listOf(DiagnosticEvidence("Мониторинг", if (enabled) "включён" else "выключен"))
                )
            }
            DiagnosticProblem.OTHER -> out += DiagnosticFinding(
                "Базовые данные получены",
                "Выберите конкретный симптом, чтобы выполнить целевые проверки.",
                confidence = DiagnosticConfidence.LOW,
                evidence = listOfNotNull(
                    r.percent?.let { DiagnosticEvidence("Заряд", it.toString() + "%") },
                    r.temperatureC?.let { DiagnosticEvidence("Температура", String.format(Locale.US, "%.1f °C", it)) },
                    current?.let { DiagnosticEvidence("Ток АКБ", it.toLong().toString() + " мА") }
                )
            )
        }
        return DiagnosticResult(input.problem, input.nowMillis, out)
    }

    private fun insufficient(message: String) = DiagnosticFinding(
        title = "Недостаточно данных", description = message,
        severity = DiagnosticSeverity.INFO, confidence = DiagnosticConfidence.LOW,
        isInsufficientData = true
    )
}
