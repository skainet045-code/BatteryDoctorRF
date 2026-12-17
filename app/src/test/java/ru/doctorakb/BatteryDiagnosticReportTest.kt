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
}
