package ru.doctorakb

import android.os.BatteryManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticCenterEngineTest {
    private fun reading(
        at: Long = 1_000_000L,
        percent: Int? = 70,
        temperature: Float? = 30f,
        currentMa: Double? = -500.0,
        voltageMv: Int? = 3_900,
        plugged: Boolean = false,
        status: Int = BatteryManager.BATTERY_STATUS_DISCHARGING
    ) = BatteryReading(
        recordedAt = at,
        percent = percent,
        temperatureC = temperature,
        voltageMilliVolts = voltageMv,
        currentMicroAmps = null,
        chargeCounterMicroAh = null,
        plugged = plugged,
        plugType = if (plugged) BatteryManager.BATTERY_PLUGGED_USB else 0,
        batteryHealth = BatteryManager.BATTERY_HEALTH_GOOD,
        technology = "Li-ion",
        status = status,
        smoothedCurrentMilliAmps = currentMa
    )

    @Test
    fun missingTelemetryReturnsInsufficientData() {
        val result = DiagnosticCenterEngine.evaluate(
            DiagnosticInput(problem = DiagnosticProblem.FAST_DRAIN, currentReading = null)
        )
        assertTrue(result.findings.any { it.isInsufficientData })
        assertTrue(result.findings.none { it.confidence == DiagnosticConfidence.HIGH })
    }

    @Test
    fun validDischargeSampleReportsBatterySideLoadWithoutCallingItFault() {
        val result = DiagnosticCenterEngine.evaluate(
            DiagnosticInput(problem = DiagnosticProblem.FAST_DRAIN, currentReading = reading())
        )
        assertTrue(result.findings.any { it.evidence.any { evidence -> evidence.value.contains("500") } })
        assertFalse(result.findings.any { it.severity == DiagnosticSeverity.CRITICAL })
    }

    @Test
    fun elevatedTemperatureAloneDoesNotProveBatteryFailure() {
        val result = DiagnosticCenterEngine.evaluate(
            DiagnosticInput(
                problem = DiagnosticProblem.OVERHEATING,
                currentReading = reading(temperature = 35.8f, currentMa = -849.0)
            )
        )
        assertTrue(result.findings.any { it.title.contains("температур", ignoreCase = true) })
        assertFalse(result.findings.any { it.title.contains("неисправ", ignoreCase = true) })
    }

    @Test
    fun chargingWithoutCurrentSensorReportsMissingEvidence() {
        val result = DiagnosticCenterEngine.evaluate(
            DiagnosticInput(
                problem = DiagnosticProblem.SLOW_CHARGING,
                currentReading = reading(currentMa = null, plugged = true, status = BatteryManager.BATTERY_STATUS_CHARGING)
            )
        )
        assertTrue(result.findings.any { it.isInsufficientData })
    }

    @Test
    fun socFluctuationRequiresMultipleSamples() {
        val result = DiagnosticCenterEngine.evaluate(
            DiagnosticInput(
                problem = DiagnosticProblem.SOC_FLUCTUATION,
                currentReading = reading(percent = 52)
            )
        )
        assertTrue(result.findings.any { it.isInsufficientData })
    }

    @Test
    fun staleSampleIsNotPresentedAsCurrentDiagnosis() {
        val result = DiagnosticCenterEngine.evaluate(
            DiagnosticInput(
                problem = DiagnosticProblem.FAST_DRAIN,
                currentReading = reading(at = 1L),
                nowMillis = 2_000_000L
            )
        )
        assertTrue(result.findings.any { it.isInsufficientData })
    }

    @Test
    fun contradictoryPlugAndStatusIsReportedAsTelemetryInconsistency() {
        val result = DiagnosticCenterEngine.evaluate(
            DiagnosticInput(
                problem = DiagnosticProblem.SLOW_CHARGING,
                currentReading = reading(
                    plugged = false,
                    status = BatteryManager.BATTERY_STATUS_CHARGING,
                    currentMa = 700.0
                )
            )
        )
        assertTrue(result.findings.any { it.title.contains("телеметр", ignoreCase = true) })
    }

    @Test
    fun noUsageStatsDoesNotPreventOtherDiagnosticFindings() {
        val result = DiagnosticCenterEngine.evaluate(
            DiagnosticInput(
                problem = DiagnosticProblem.FAST_DRAIN,
                currentReading = reading(),
                usageStatsAvailable = false
            )
        )
        assertTrue(result.findings.isNotEmpty())
    }
}
