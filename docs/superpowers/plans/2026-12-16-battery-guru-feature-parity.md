# Current implementation status

Updated in branch `android-source-bootstrap`:

- Implemented archive-derived pure Kotlin metrics and unit tests: used cycles, SOC-weighted wear, battery-side power, charge-counter capacity estimate and conservative health percentage gate.
- Implemented normalized BatteryManager telemetry, SQLite sample/session storage with schema migration 1→2, local alert settings, edge-triggered threshold notification logic, user-started foreground monitoring and a Glance 2×1 widget.
- Replaced placeholder Compose screens with live readings, charger source/system battery status, capacity input, cycle/wear summaries, monitoring controls and recent charge sessions.
- Connected optional RuStore environment secrets to the release signing config.
- Added archive audit, extracted feature map, notice inventory, design spec and this implementation plan.

Verification so far:
- 25 manual pure-Kotlin assertions pass for math, capacity/health gating and alert transitions.
- The SQL partial unique index and SQLite migration shape were exercised with a local SQLite engine.
- Android XML and the full Android Gradle build, Compose compilation, Glance widget installation, foreground-service runtime behavior and actual APK signing still require a completed Android CI/device run. Do not mark the project fully verified before that.
- Deferred modules from the archive inventory: optional per-app usage / deep-sleep analytics, Bluetooth LE diagnostics, AOD, overlay, Quick Settings tile, overnight report and additional widget variants. Their special permissions and runtime behavior require separate opt-in implementation/testing.

---
# Battery Guru feature-informed integration Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build an independently implemented battery monitor in Доктор АКБ using the observable feature inventory from the supplied Battery Guru APK decode.

**Architecture:** Pure Kotlin metrics → SQLite persistence → opt-in foreground monitor/alerts → Glance 2×1 widget → Compose presentation. No APK/Dex transplant or third-party monetization SDKs.

**Tech Stack:** Kotlin 2.0.21, Android SDK 35, Jetpack Compose Material 3, Android framework BatteryManager/Service/SQLiteOpenHelper, Jetpack Glance AppWidget, JUnit 4.

**Spec:** `docs/superpowers/specs/2026-12-16-battery-guru-feature-parity-design.md`

## Global Constraints
- Preserve package/application ID `ru.doctorakb`.
- minSdk 26, compileSdk/targetSdk 35, Java 17; Gradle 8.11.1 with AGP 8.9.1.
- No copied Battery Guru DEX, package identity, signature, branded artwork, ad/analytics/billing SDKs or unrelated permissions.
- Unsupported hardware telemetry must be represented as unavailable, never fabricated.
- Used-cycle and weighted-wear rules must match the archive's explicit help example.
- Do not describe USB input power as measured from battery-side current and voltage.
- The foreground monitor must be explicitly user-started and show an ongoing notification.

## Review Focus
- Missing/unsupported charge counter: health remains unavailable rather than showing 0%.
- Percent or temperature readings outside sensor range: reject or clamp safely.
- Repeated connect/disconnect broadcasts: no duplicate or zero-length sessions.
- Reboot/process death: stored sessions remain readable; service state is not falsely claimed active.
- Notification permission denied: UI explains notification limitations and does not claim alerts are guaranteed.

---

### Task 1: Battery metrics and archive-defined cycle/wear calculations

**Files:**
- Create: `app/src/main/java/ru/doctorakb/BatteryMath.kt`
- Modify: `app/src/test/java/ru/doctorakb/BatteryMathTest.kt`

**Interfaces:**
- Produces `BatteryMath.usedCycles(startPercent: Int, endPercent: Int): Double`
- Produces `BatteryMath.weightedWear(startPercent: Int, endPercent: Int): Double`
- Produces `BatteryMath.powerMilliWatts(currentMicroAmps: Long, voltageMilliVolts: Int): Long?`

- [ ] Write tests for 80→100 yielding 0.10 used cycles and 0.75 weighted wear.
- [ ] Run the tests and confirm the missing `BatteryMath` API fails compilation.
- [ ] Implement segment overlap math for SOC weights 1x/2x/5x/10x; reject invalid descending/out-of-range inputs.
- [ ] Test 0→100, no change, partial bands, 100→100, and invalid inputs.
- [ ] Verify the full unit-test suite.

### Task 2: Persistent telemetry and charge-session repository

**Files:**
- Create: `app/src/main/java/ru/doctorakb/BatteryStore.kt`
- Create: `app/src/main/java/ru/doctorakb/BatteryReading.kt`
- Create: `app/src/test/java/ru/doctorakb/BatterySessionMathTest.kt` (pure session eligibility helpers only)

**Interfaces:**
- `BatteryReading` contains timestamp, percent, temperature, voltage, current, charge counter, plugged and status.
- Store supports inserting samples, opening/closing a charge session and fetching recent samples/sessions.
- Session records include start/end time and SOC, max temperature, peak battery-side power, and charge-counter delta when available.

- [ ] Add tests for charge-session eligibility (minimum SOC delta and positive charge-counter delta).
- [ ] Verify the tests fail before adding the helper.
- [ ] Implement SQLite schema version 1 with transactions and parameterized statements.
- [ ] Test the helper and manually inspect SQL statements for session lifecycle consistency.

### Task 3: User-started monitor service and alert preferences

**Files:**
- Create: `app/src/main/java/ru/doctorakb/BatteryMonitorService.kt`
- Create: `app/src/main/java/ru/doctorakb/BatteryAlertSettings.kt`
- Create: `app/src/main/java/ru/doctorakb/BatteryNotifications.kt`
- Modify: `app/src/main/AndroidManifest.xml`
- Modify: `app/build.gradle.kts`

- [ ] Add pure tests for low/high SOC and temperature threshold crossing without repeat spam.
- [ ] Verify red tests before implementation.
- [ ] Declare FOREGROUND_SERVICE, FOREGROUND_SERVICE_SPECIAL_USE and POST_NOTIFICATIONS; add a specialUse service subtype rationale.
- [ ] Sample BatteryManager values, persist them and evaluate enabled thresholds.
- [ ] Keep notification channel creation and foreground notification lifecycle in one component.
- [ ] Verify unit tests and inspect the manifest for minimum-necessary permissions.

### Task 4: 2×1 Glance widget

**Files:**
- Create: `app/src/main/java/ru/doctorakb/BatteryInfoWidget.kt`
- Create: `app/src/main/res/xml/battery_info_widget.xml`
- Modify: `app/src/main/AndroidManifest.xml`
- Modify: `app/build.gradle.kts`

- [ ] Add Glance AppWidget dependencies.
- [ ] Declare a 2×1 provider and receiver.
- [ ] Render percent, charge state and temperature/current with unavailable fallbacks.
- [ ] Refresh the widget after a saved sample; verify configuration and provider declarations statically.

### Task 5: Compose screens and monitoring controls

**Files:**
- Modify: `app/src/main/java/ru/doctorakb/MainActivity.kt`
- Create: `app/src/main/java/ru/doctorakb/BatteryViewModel.kt` (only if the screen requires lifecycle state collection)
- Modify: `app/src/test/java/ru/doctorakb/BatteryMathTest.kt` if UI-independent presentation rules are added.

- [ ] Keep the four existing navigation sections.
- [ ] Add actual available metrics, session history and cycle/wear estimates.
- [ ] Add monitor start/stop and threshold controls.
- [ ] Explain absent device readings and missing design-capacity data in Russian.
- [ ] Verify all unit tests and Android lint/build in CI.

### Task 6: Documentation and integration verification

**Files:**
- Create: `docs/archive/BATTERY_GURU_2_5_1_3_AUDIT.md`
- Create: this implementation plan and its design spec.

- [ ] Document which archive-derived features were integrated and which remain future opt-in modules.
- [ ] Run `:app:testDebugUnitTest`, `:app:lintDebug`, `:app:assembleDebug`, and `:app:assembleRelease` in CI.
- [ ] Inspect generated APK artifacts and report signed/unsigned status accurately.
- [ ] Do not merge until the PR has a verified successful build and the user approves integration.
