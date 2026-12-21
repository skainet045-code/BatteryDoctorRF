# Diagnostic Center Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build a local-first troubleshooting wizard for battery, charging, heat, discharge and phone energy-use issues.

**Architecture:** Keep diagnostic rules pure and unit-testable, with Android data collection isolated behind small adapters. Compose screens orchestrate problem selection, checks, results and local history; existing telemetry and report facilities are reused.

**Tech Stack:** Kotlin, Android SDK (minSdk 26 / compileSdk 35), Jetpack Compose Material 3, SharedPreferences/JSON for bounded local history, JUnit 4.

**Spec:** `docs/superpowers/specs/diagnostic-center.md`

## Global Constraints
- Kotlin 2.0.21, AGP 8.9.1, Gradle 8.11.1, JDK 17; do not upgrade unrelated build tooling.
- Compose BOM 2025.02.00; minSdk 26, compileSdk/targetSdk 35.
- Reuse existing telemetry; do not rewrite BatteryMonitorService or alter sampling cadence.
- Battery current/power remain battery-side measurements, never label them USB-input values.
- UsageStats is optional and is not an energy meter; never infer per-app mAh.
- Local-only: no INTERNET permission, network calls, ads, trackers, analytics or automatic upload.
- No fabricated battery health score, exact capacity, internal resistance or certainty.
- Keep existing navigation/theme conventions and Russian copy.
- Work on `feature/diagnostic-center`; do not merge.

## Review Focus
- Missing sensor fields: result must say insufficient data rather than substitute zeros.
- Stale or sparse readings: do not infer a live fault from old or single samples.
- Contradictory sign/status/plug state: report telemetry inconsistency, not a component failure.
- UsageStats denied or unavailable: all non-app checks still work and no repeated permission prompt occurs.
- Empty, corrupt or future-dated history: loading must recover safely without crashing or fabricating records.

---

### Task 1: Diagnostic domain model and pure rules

**Files:**
- Create: `app/src/main/java/ru/doctorakb/DiagnosticCenterModels.kt`
- Create: `app/src/main/java/ru/doctorakb/DiagnosticCenterEngine.kt`
- Test: `app/src/test/java/ru/doctorakb/DiagnosticCenterEngineTest.kt`

**Interfaces:**
- Produces `enum class DiagnosticProblem` (FAST_DRAIN, SLOW_CHARGING, OVERHEATING, SOC_FLUCTUATION, MONITORING, OTHER), `enum class DiagnosticConfidence` (LOW, MEDIUM, HIGH), `data class DiagnosticEvidence`, `data class DiagnosticFinding`, `data class DiagnosticInput`, and `data class DiagnosticResult`.
- Produces `object DiagnosticCenterEngine { fun evaluate(input: DiagnosticInput): DiagnosticResult }`.
- `DiagnosticInput` carries selected problem, current `BatteryReading?`, recent readings, existing idle-drain sessions, discharge activity snapshot, monitoring state, sensor/permission availability and optional app-usage summaries. Keep Android Context out of this model.

- [ ] **Step 1: Write failing tests** for missing telemetry, valid discharging sample, elevated temperature with no causal overclaim, charging without current sensor, SOC fluctuation requiring multiple samples, stale samples, and contradictory plugged/status/current values.
- [ ] **Step 2: Run** `./gradlew testDebugUnitTest`; confirm new tests fail because the engine is not implemented.
- [ ] **Step 3: Implement** immutable models and deterministic `evaluate(input)`; use explicit evidence and confidence, and return an insufficient-data finding when thresholds/sample windows are not met. Reuse `BatteryDiagnostics` helpers where relevant.
- [ ] **Step 4: Run** `./gradlew testDebugUnitTest`; all diagnostic engine tests pass.
- [ ] **Step 5: Commit** `feat: add diagnostic center rules`.

### Task 2: Optional app-usage source

**Files:**
- Create: `app/src/main/java/ru/doctorakb/UsageStatsDiagnosticSource.kt`
- Modify: `app/src/main/AndroidManifest.xml`
- Test: `app/src/test/java/ru/doctorakb/UsageStatsDiagnosticSourceTest.kt` (pure mapping/helper tests; Android permission flow verified on device)

**Interfaces:**
- Produces `data class AppUsageSummary(val packageName: String, val foregroundMillis: Long, val lastTimeUsed: Long)`.
- Produces `interface AppUsageDiagnosticSource { fun hasAccess(): Boolean; fun query(startMillis: Long, endMillis: Long): List<AppUsageSummary> }`.
- Android implementation wraps `UsageStatsManager`; query uses a bounded recent interval and filters empty/invalid records.

- [ ] **Step 1: Write failing tests** for empty results, negative/zero durations, invalid time windows, and package aggregation.
- [ ] **Step 2: Run** `./gradlew testDebugUnitTest`; confirm the new mapping tests fail.
- [ ] **Step 3: Add** `android.permission.PACKAGE_USAGE_STATS` declaration only; implement access detection and bounded UsageStats query. Do not request it at startup.
- [ ] **Step 4: Implement** user-triggered rationale and an explicit action opening `Settings.ACTION_USAGE_ACCESS_SETTINGS`; after return, re-check access. Denial must leave other diagnostics usable.
- [ ] **Step 5: Run** `./gradlew testDebugUnitTest`; verify permission grant/denial manually on Android 16.
- [ ] **Step 6: Commit** `feat: add optional local app usage diagnostics`.

### Task 3: Local diagnostic history and report

**Files:**
- Create: `app/src/main/java/ru/doctorakb/DiagnosticHistoryStore.kt`
- Create: `app/src/test/java/ru/doctorakb/DiagnosticHistoryStoreTest.kt`
- Modify: `app/src/main/java/ru/doctorakb/BatteryDiagnosticReport.kt` only if a small formatter adapter is needed.

**Interfaces:**
- Produces `class DiagnosticHistoryStore(context: Context)` with `fun save(result: DiagnosticResult): Long`, `fun load(): List<DiagnosticResult>`, `fun delete(id: Long)`, and `fun clear()`.
- Store a bounded maximum of 50 records in app-private SharedPreferences JSON; malformed entries are skipped safely.
- Reuse `BatteryDiagnosticReport.share` for explicit user-initiated sharing where appropriate; no automatic export.

- [ ] **Step 1: Write failing tests** for round-trip serialization, max-50 retention, delete/clear, malformed JSON and invalid timestamps.
- [ ] **Step 2: Run** `./gradlew testDebugUnitTest`; confirm new tests fail.
- [ ] **Step 3: Implement** versioned JSON serialization and bounded local persistence; never persist UsageStats unless the user has opted in and run the relevant diagnostic.
- [ ] **Step 4: Run** `./gradlew testDebugUnitTest`; all store tests pass.
- [ ] **Step 5: Commit** `feat: persist local diagnostic history`.

### Task 4: Wizard, results and history UI

**Files:**
- Create: `app/src/main/java/ru/doctorakb/DiagnosticCenterScreen.kt`
- Modify: `app/src/main/java/ru/doctorakb/MainActivity.kt`
- Test: manual Compose/device verification (the repository currently uses JVM JUnit tests, not Compose UI tests).

**Interfaces:**
- Produces `@Composable fun DiagnosticCenterScreen(reading: BatteryReading?, monitoringEnabled: Boolean, onRunDiagnostic: (DiagnosticProblem) -> Unit, onOpenUsageAccess: () -> Unit, onShare: (DiagnosticResult) -> Unit)` or a small state-holder wrapper if that better matches current MainActivity patterns.
- Add a `DIAGNOSTICS` destination to existing `Screen` navigation; keep current four destinations and their persisted state intact.
- Screen states: landing, problem selection, checking, results, history. Include findings, evidence, confidence, safe action and insufficient-data explanations.

- [ ] **Step 1: Implement** a diagnostics navigation destination and empty landing screen; confirm existing tabs still render and restore selection.
- [ ] **Step 2: Implement** problem picker for all six problem types and run action using existing in-memory/store telemetry; do not start or stop monitoring automatically.
- [ ] **Step 3: Implement** result layout with severity, observations, evidence, likely causes, confidence and safe next action.
- [ ] **Step 4: Implement** opt-in UsageStats explanation/settings action and denial fallback.
- [ ] **Step 5: Implement** history list, detail, delete/clear and explicit share action.
- [ ] **Step 6: Verify** back navigation, process recreation, small screens, dark/light theme, and existing tabs on Samsung Galaxy A15 Android 16.
- [ ] **Step 7: Commit** `feat: add diagnostic center wizard UI`.

### Task 5: Integration, quality gates and PR

**Files:**
- Modify only files identified above if integration fixes are required.
- Add focused tests for any regression found.

- [ ] **Step 1: Run** `./gradlew testDebugUnitTest`; expected: BUILD SUCCESSFUL.
- [ ] **Step 2: Run** `./gradlew lintDebug`; expected: BUILD SUCCESSFUL with no new actionable warnings.
- [ ] **Step 3: Run** `./gradlew assembleDebug`; expected: BUILD SUCCESSFUL.
- [ ] **Step 4: Run** `./gradlew assembleRelease`; expected: BUILD SUCCESSFUL (unsigned unless signing is configured in the environment).
- [ ] **Step 5: Review diff** for INTERNET permission, network clients, analytics, trackers, unintended monitor changes and unbounded storage; expected: none.
- [ ] **Step 6: Open a draft PR** from `feature/diagnostic-center` into `feature/faster-notification-refresh`; include test/build results and manual device-test checklist. Do not merge.
