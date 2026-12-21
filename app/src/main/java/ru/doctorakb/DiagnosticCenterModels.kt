package ru.doctorakb

enum class DiagnosticProblem { FAST_DRAIN, SLOW_CHARGING, OVERHEATING, SOC_FLUCTUATION, MONITORING, OTHER }
enum class DiagnosticConfidence { LOW, MEDIUM, HIGH }
enum class DiagnosticSeverity { INFO, WARNING, CRITICAL }

data class DiagnosticEvidence(val label: String, val value: String)
data class DiagnosticFinding(
    val title: String,
    val description: String,
    val severity: DiagnosticSeverity = DiagnosticSeverity.INFO,
    val confidence: DiagnosticConfidence = DiagnosticConfidence.LOW,
    val evidence: List<DiagnosticEvidence> = emptyList(),
    val recommendation: String? = null,
    val isInsufficientData: Boolean = false
)
data class DiagnosticInput(
    val problem: DiagnosticProblem,
    val currentReading: BatteryReading?,
    val recentReadings: List<BatteryReading> = emptyList(),
    val idleDrainSessions: List<IdleDrainSession> = emptyList(),
    val dischargeActivity: DischargeActivitySnapshot? = null,
    val monitoringEnabled: Boolean? = null,
    val usageStatsAvailable: Boolean = false,
    val nowMillis: Long = currentReading?.recordedAt ?: System.currentTimeMillis()
)
data class DiagnosticResult(val problem: DiagnosticProblem, val createdAt: Long, val findings: List<DiagnosticFinding>)
