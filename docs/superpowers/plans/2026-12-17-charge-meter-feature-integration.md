# Charge Meter feature integration Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [x]`) syntax for tracking.

**Goal:** Add trustworthy charging-state classification, a 3-minute temperature trend, metric explanations, observed-cycle lower-bound estimation, a user-initiated local diagnostic report, and additional widget presentations.

**Architecture:** Keep pure calculations in testable Kotlin helpers. Add small Compose components to existing screens, use Android's chooser for explicit report sharing, and extend existing widget rendering without introducing network services or a database schema migration.

**Tech Stack:** Kotlin, Android SDK 35, Jetpack Compose Material 3, Glance/AppWidget, JUnit 4.

**Spec:** `docs/superpowers/specs/2026-12-17-charge-meter-feature-integration-design.md`

## Global Constraints
- minSdk 26; all visible strings in Russian.
- No analytics, ads, tracking, network uploads, or hidden background work.
- Battery-side current/power must never be labelled as USB input measurement.
- Unavailable sensors remain unavailable; never replace with zero.
- Monitoring remains explicitly user-started with existing foreground notification.
- Widget refresh must respect Android scheduling limits.

## Review Focus
- FULL / NOT_CHARGING / DISCHARGING while plugged: must not be labelled fast charge.
- Temperature samples with missing values, duplicates, out-of-order timestamps, and long gaps: trend must be unavailable or cautious.
- SOC increases, plugged samples, and gaps over five minutes: must not inflate observed discharge cycles.
- Device/API fields unavailable: report must render “Нет данных” without crashing.
- No sample yet: widgets must show “—”, not synthetic values.

---

### Task 1: Charging state classification

**Files:**
- Modify: `app/src/main/java/ru/doctorakb/BatteryHealthAndHistoryLogic.kt`
- Test: `app/src/test/java/ru/doctorakb/BatteryHealthAndHistoryLogicTest.kt`

**Interfaces:**
- Add `ChargerKind.FULL` and `ChargerKind.PAUSED` (or equivalent distinct labels).
- Keep `chargerKind(reading: BatteryReading): ChargerKind`.

- [x] Add tests for CHARGING fast/slow, FULL, NOT_CHARGING, DISCHARGING and UNKNOWN.
- [x] Run the targeted JVM test and confirm the new cases fail against current behavior.
- [x] Change classification order: unplugged/unknown first; FULL next; non-CHARGING statuses next; wireless/AC/USB and battery-side power only for active charging.
- [x] Run the targeted test and full unit suite.

### Task 2: Three-minute temperature trend and explanations

**Files:**
- Create: `app/src/main/java/ru/doctorakb/BatteryTemperatureTrend.kt`
- Create: `app/src/test/java/ru/doctorakb/BatteryTemperatureTrendTest.kt`
- Modify: `app/src/main/java/ru/doctorakb/ChargingAndHealthScreens.kt`
- Modify: `app/src/main/java/ru/doctorakb/ChargeScreen.kt` (or the actual charge screen file identified during execution)

**Interfaces:**
- `BatteryTemperatureTrend.assess(readings: List<BatteryReading>, nowMillis: Long): TemperatureTrend?`
- `TemperatureTrend(startC: Double, endC: Double, deltaC: Double, sampleCount: Int, spanMillis: Long, label: String)`
- `BatteryMetricHelpDialog` presents Russian explanation text for current, voltage, temperature, SOC, battery-side power and estimated capacity.

- [x] Add tests for rising/falling/stable trends, sparse samples, stale samples, duplicate timestamps, and missing temperatures.
- [x] Verify tests fail before implementation.
- [x] Implement a three-minute, timestamp-aware median trend; require at least three readings and at least 60 seconds of coverage.
- [x] Add a trend card to the charge/health details and tap-to-explain metric help.
- [x] Run targeted tests, full unit tests, debug build and lint.

### Task 3: Observed discharge-cycle lower bound

**Files:**
- Create: `app/src/main/java/ru/doctorakb/ObservedCycleMath.kt`
- Create: `app/src/test/java/ru/doctorakb/ObservedCycleMathTest.kt`
- Modify: `app/src/main/java/ru/doctorakb/BatteryStore.kt`
- Modify: `app/src/main/java/ru/doctorakb/HealthScreen.kt`
- Modify: `app/src/main/java/ru/doctorakb/MainActivity.kt`

**Interfaces:**
- `ObservedCycleMath.estimate(readings: List<BatteryReading>, maxGapMillis: Long = 5 * 60_000L): Double`
- `BatteryStore.observedDischargeCycles(): Double`

- [x] Add tests for continuous discharge, charging intervals, SOC rise, repeated SOC, invalid percentages, and gaps over five minutes.
- [x] Verify tests fail before implementation.
- [x] Query actual saved battery samples oldest-first and compute only observed, adjacent discharge drops.
- [x] Show “Наблюдаемый расход циклов (нижняя оценка)” separately from hardware cycles and session-derived wear.
- [x] Run targeted tests and full suite.

### Task 4: Local diagnostic report

**Files:**
- Create: `app/src/main/java/ru/doctorakb/BatteryDiagnosticReport.kt`
- Create: `app/src/test/java/ru/doctorakb/BatteryDiagnosticReportTest.kt` (pure formatting portion)
- Modify: `app/src/main/java/ru/doctorakb/HistoryAndControlScreens.kt`
- Modify: `app/src/main/java/ru/doctorakb/MainActivity.kt`

**Interfaces:**
- `BatteryDiagnosticReport.build(context, reading, settings, monitoringEnabled): String`
- `BatteryDiagnosticReport.share(context, report)` starts ACTION_SEND chooser only after user tap.

- [x] Add tests for absent sensor values and safe report formatting.
- [x] Build report from Build/SDK/app version and current battery telemetry; do not include account identifiers, file paths, secrets or history contents.
- [x] Add an explicit “Поделиться диагностическим отчётом” action in Control.
- [x] Run debug build, lint and unit tests.

### Task 5: Additional widget presentations

**Files:**
- Modify: `app/src/main/java/ru/doctorakb/BatteryInfoWidget.kt`
- Modify: `app/src/main/java/ru/doctorakb/BatteryMonitorServiceAndWidgets.kt`
- Modify: widget resources and `AndroidManifest.xml` as required.

**Interfaces:**
- Keep existing widget IDs and defaults backward-compatible.
- Add selectable widget metric modes for charge/current/voltage/temperature and battery-side power, all sourced from the latest persisted sample.

- [x] Add tests for widget text formatting where practical.
- [x] Extend existing widget configuration to choose a metric presentation; do not create duplicate update loops.
- [x] Preserve existing default widget appearance and click-through.
- [x] Confirm no manifest permissions or FGS types are added unnecessarily.
- [x] Run full Gradle verification and inspect CI artifact.

### Task 6: Documentation and final verification

**Files:**
- Modify: `PROJECT_STATUS.md`
- Review: all touched implementation and test files.

- [x] Review all Russian strings and measurement labels.
- [x] Run `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleRelease`.
- [x] If local Gradle is unavailable, wait for GitHub Actions on the committed HEAD and record exact run URL/outcome in PROJECT_STATUS.md in the same commit.
- [x] Keep all PRs open and do not merge.


## Completion
- All implementation tasks are complete on branch feature/charge-meter-enhancements.
- GitHub Actions run #168 for commit e86511103c1d00d6d2e3ed80018a28894cff9f8e passed: Debug build, unit tests, lint, Release build and APK artifacts.
- Physical verification on Samsung Galaxy A15 remains outside CI and is still pending.
