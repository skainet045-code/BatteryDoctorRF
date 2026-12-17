package ru.doctorakb

import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryDiagnosticReportTest {
    @Test fun reportExplainsBatterySideMeasurementAndMissingSensors() {
        val report = BatteryDiagnosticReport.format(
            manufacturer = "Samsung", model = "Galaxy A15", androidVersion = "15",
            sdkInt = 35, appVersion = "1.0.0", monitoringEnabled = false,
            reading = null, currentUnit = "Авто", profile = "Автоопределение", invertedCurrent = false
        )
        assertTrue(report.contains("Мощность на стороне АКБ"))
        assertTrue(report.contains("USB-входу"))
        assertTrue(report.contains("Нет данных"))
        assertTrue(report.contains("не отправляется автоматически"))
    }

    @Test fun reportIncludesHistoryCoverageAndExplainsTransientRawCurrentSign() {
        val history = listOf(
            reading(1_000L, status = 2, plugged = true, current = -58L, percent = 94, temperature = 20.6f, voltage = 4_125),
            reading(61_000L, status = 2, plugged = true, current = 725L, percent = 94, temperature = 21.0f, voltage = 4_214),
            reading(121_000L, status = 4, plugged = true, current = null, percent = 95, temperature = 21.5f, voltage = 4_279)
        )
        val report = BatteryDiagnosticReport.format(
            manufacturer = "Samsung", model = "Galaxy A15", androidVersion = "15",
            sdkInt = 35, appVersion = "1.0.0", monitoringEnabled = true,
            reading = history.last(), currentUnit = "Авто", profile = "Samsung One UI",
            invertedCurrent = false, history = history
        )
        assertTrue(report.contains("Количество точек: 3"))
        assertTrue(report.contains("Сырые отрицательные значения тока при статусе «заряжается»: 1"))
        assertTrue(report.contains("не доказывает неисправность"))
        assertTrue(report.contains("питание подключено, заряд приостановлен: 1"))
    }

    private fun reading(
        at: Long,
        status: Int,
        plugged: Boolean,
        current: Long?,
        percent: Int,
        temperature: Float,
        voltage: Int
    ) = BatteryReading(
        recordedAt = at, percent = percent, temperatureC = temperature,
        voltageMilliVolts = voltage, currentMicroAmps = current,
        chargeCounterMicroAh = 3_800_000L, plugged = plugged,
        plugType = if (plugged) 1 else 0, batteryHealth = 2,
        technology = "Li-ion", status = status
    )
}
