# Samsung Battery Telemetry and Health UX Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox syntax for tracking.

**Goal:** Correct Samsung milliamp telemetry, repair historical calculations safely, allow a preliminary capacity estimate from one long session, and split the requested Compose screens into focused files.

**Architecture:** Keep pure normalization and migration transforms in `BatteryTelemetryManager`; keep capacity qualification and confidence in `BatteryHealthCalculator`. Move existing composables into focused source files while preserving their call contracts from `MainActivity`. Make backup migration idempotent and preserve explicit manual OEM overrides unless the legacy Samsung-range signature and MICROAMPS setting jointly identify the known bad conversion.

**Tech Stack:** Kotlin, Android SDK BatteryManager, SQLite, org.json, Jetpack Compose Material 3, JUnit.

**Spec:** User request dated 2026-12-16 in conversation.

## Global Constraints
- minSdk 26; 100% Russian UI.
- No synthetic sensor values; preserve null when unavailable.
- Preserve the OEM-provided current sign by default; apply sign inversion only when the user explicitly enables it. Preserve explicit manual units except the targeted legacy migration.
- Keep USB power clearly distinguished from battery-side calculated power.
- Update PROJECT_STATUS.md in the same commit as every task.
- Run debug assemble, unit tests, lint, and release through GitHub Actions if local Gradle is unavailable; physical Samsung checks remain required before release.

## Review Focus
- Values exactly at 15,000 and 15,001, negative values, zero, null and Long.MIN_VALUE.
- Legacy MICROAMPS backups whose raw sample range is Samsung mA, plus backups already in AUTO/MILLIAMPS (must not scale twice).
- Session peak calculation excludes FULL, DISCHARGING, zero/negative current, and charging samples at or below 50 mA.
- Capacity estimates reject counter regression, invalid SOC, tiny SOC spans, and implausible results; one valid >=20-point session is explicitly preliminary.
- Missing voltage/current/counter remains unavailable and does not become zero.

---

### Task 1: Telemetry normalization and backup migration

**Files:**
- Create: `app/src/main/java/ru/doctorakb/BatteryTelemetryManager.kt`
- Modify: `BatteryDiagnostics.kt`, `BatteryStore.kt`, `BatteryAlertSettings.kt`, `AppBackupManager.kt`
- Test: `BatteryDiagnosticsTest.kt`, new `BatteryTelemetryManagerTest.kt`

**Interfaces:**
- `BatteryTelemetryManager.normalizeCurrentMilliAmps(raw: Long?, charging: Boolean, invertSign: Boolean, unit: CurrentUnit): Double?`
- `BatteryTelemetryManager.migrateBackup(source: JSONObject): JSONObject`
- AUTO maps abs(raw) 1..15,000 to mA; >15,000 to µA. Explicit units remain authoritative.
- Backup transform is idempotent; only migrate known bad MICROAMPS + small-magnitude histories. Recompute session peak power from CHARGING samples with current >50 mA and voltage, and scale legacy cable records' average current/power once.

- [x] Add tests for Samsung raw samples 2636, -1362, microamp 450000, boundary 15000/15001, and migration idempotency.
- [x] Run CI to observe the normalization tests fail against old behavior.
- [x] Implement the manager and route BatteryDiagnostics through it.
- [x] Apply the migration before backup restore; add one-time local settings/data migration marker.
- [x] Run CI debug, unit tests, lint and release on commit `88d1b7670c3aab0d1b14b1e1657103d3efc137e0`; full success, run #117. Additional polarity/UI fixes are in the next commit and require a fresh CI run.

### Task 2: Capacity estimate and session quality

**Files:**
- Create: `app/src/main/java/ru/doctorakb/BatteryHealthCalculator.kt`
- Modify: `BatterySessionMath.kt`, `BatteryStore.kt`, `MainActivity.kt`
- Test: `BatterySessionMathTest.kt`, new `BatteryHealthCalculatorTest.kt`

**Interfaces:**
- `BatteryHealthCalculator.estimate(sessions: List<BatteryChargeSessionSample>, currentChargeCounterMicroAh: Long?, currentPercent: Int?): BatteryHealthEstimate?`
- `BatteryHealthCalculator.estimateSessionCapacityMah(session: BatteryChargeSessionSample): Double?` requiring SOC delta >=20.
- One qualified session is preliminary; three or more are high-confidence aggregate estimates.
- Peak power is accumulated only from CHARGING samples with normalized current >50 mA.

- [x] Add tests for 69%/2,792,000 to 95%/3,800,000 => approximately 3,876.923 mAh, direct counter estimate, and invalid inputs.
- [x] Implement capacity calculator and session gating.
- [x] Pass estimate provenance and count into HealthScreen; show calibration progress X of 3 and preliminary label.
- [ ] Verify via CI.

### Task 3: Extract PiP and OLED screens

**Files:**
- Create: `PipAndOledScreens.kt`
- Modify: `MainActivity.kt`
- Test: existing `NightClockPositionTest.kt`

- [x] Move PiP and OLED composables without changing the Activity contract.
- [x] Preserve 16:9 and seamless resize; one-line short PiP labels with inline units.
- [x] Use black immersive OLED screen, restore system bars on dispose, shift once per 60 seconds.
- [x] Verify via CI.

### Task 4: Extract history and health screens

**Files:**
- Create: `HistoryScreen.kt`, `HealthScreen.kt`
- Modify: `MainActivity.kt`

- [x] Move existing composables and expose only required shared UI helpers.
- [x] Keep USB entry collapsed by default and show saved measurements first; preserve point type/comparison.
- [x] Merge health metrics and add preliminary label and 0–3 calibration progress.
- [x] Verify via CI.

### Task 5: Final review and project status

- [x] Review the complete diff for import idempotency, Russian strings, null handling and source-file boundaries.
- [x] Run `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleRelease` in GitHub Actions for commit `88d1b7670c3aab0d1b14b1e1657103d3efc137e0` (run #117 successful).
- [x] Record exact run URL and result in PROJECT_STATUS.md.
- [ ] Re-run the full workflow after the OEM-sign and OLED no-data refinements; run #118 found one outdated polarity test, now corrected to use negative raw discharge current.
- [x] Keep PR open until physical Samsung Galaxy A15 4G validation is performed.

- [x] Run full CI after correcting the OEM-polarity test input; run #119 succeeded: https://github.com/skainet045-code/BatteryDoctorRF/actions/runs/49897250643.
- [x] Run full CI after the local-history migration range guard and idempotence/manual-override tests; run #120 succeeded: https://github.com/skainet045-code/BatteryDoctorRF/actions/runs/49897996984.

- [ ] Perform the physical validation protocol on Samsung Galaxy A15 4G before merging/release.

- [x] Add guard for legacy AUTO cable-test scaling: rescale only if raw history proves values crossed the former 10,000 threshold; preserve manual MILLIAMPS and AUTO records that were never divided.
- [ ] Verify this migration refinement with full GitHub Actions on the committed revision.
