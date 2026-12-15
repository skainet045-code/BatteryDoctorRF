# Battery Guru feature-informed integration — design

## Intent
Expand the existing Russian Kotlin app "Доктор АКБ и Зарядки" using the feature inventory found in the user-provided Battery Guru 2.5.1.3 (749) APK-decode archive. The aim is a capable, independently implemented battery companion, not a repackaging of Battery Guru.

## What the source establishes
The archive is an apktool-decoded APK package with package ID `com.paget96.batteryguru`, two DEX binaries, XML/resources and native libraries. It contains no Kotlin, Java, or Smali application source. Its manifest and Russian resource descriptions establish feature areas and some explicit calculation rules, including cycle-wear SOC weights and charging-quality factor weights. The audit is preserved in `docs/archive/BATTERY_GURU_2_5_1_3_AUDIT.md`.

## Goals
- Preserve the existing `ru.doctorakb` package and Compose app.
- Add trustworthy battery telemetry (SOC, temperature, voltage, current/charge-counter when supported).
- Persist charge sessions and sample history.
- Calculate used cycles and weighted wear from explicit archive help-text bands, with tests.
- Show an honest battery-health estimate only when suitable readings and a user/device design-capacity reference exist.
- Add opt-in foreground monitoring, configurable threshold notifications and a 2×1 Glance home-screen widget.
- Keep the four existing app destinations, expanding their content around charge, health, control and history.

## Non-goals for this integration pass
- Copying or embedding Battery Guru's DEX, APK package identity, signature, proprietary assets, or closed app code.
- Reproducing ads, analytics, billing, AppCoins, Yandex/Google ad infrastructure, or tracking permissions.
- Claiming the archive's undocumented 0–100 charging-quality algorithm is reproduced exactly.
- Implementing AOD, floating overlays, Bluetooth LE discovery, per-app usage analytics and all 12 original widget variants in the first pass. These are separately permissioned future modules.

## Approaches considered
1. Repackage/import the decoded APK contents. Rejected: it is not a source project; DEX/package/signature conflict with this app and bundled third-party SDKs are unrelated to the requested battery companion.
2. Clean-room implementation of the feature inventory using the current Kotlin/Compose codebase. Chosen: preserves the app identity and allows tests, privacy controls and hardware fallbacks.
3. Keep the archive as a separate app and only link to it. Rejected: does not integrate the requested features into Доктор АКБ.

## Architecture
- A pure Kotlin battery-math/domain layer with unit tests.
- A small SQLite-backed repository for timestamped samples and charge sessions, avoiding generated-code/build-plugin setup at this stage.
- A user-started Android foreground service for ongoing readings and alert evaluation.
- A Glance AppWidget receiver with a 2×1 status tile; the service refreshes existing widget instances.
- Compose UI reads repository snapshots and exposes explicit monitoring/alert settings.

## Rules and constraints
- Existing baseline: Kotlin 2.0.21, AGP 8.9.1, Gradle 8.11.1, minSdk 26, compile/target SDK 35, Java 17.
- Use API values only when the device reports them; unsupported sensors remain "Нет данных".
- Battery-side power is current × battery voltage, not charger USB input power.
- Archive cycle model: used cycles = charged percentage points / 200; weighted wear = sum of overlapping SOC-band percentage points × band weight / 200, using 1x/2x/5x/10x bands at 0–50/50–80/80–90/90–100%.
- No "verified" health state from a single session. Where reference capacity or enough valid session data is absent, show "Недостаточно данных".
- Foreground service type `specialUse` must have a clear manifest subtype explanation; service is user-initiated and visibly notifies the user.
- Do not copy the archive's branded assets, proprietary code or unrelated ad/analytics/billing libraries.

## Success criteria
- Math tests prove the used-cycle and wear examples, boundary handling and invalid input behavior.
- Repository records samples and closes charge sessions on unplug.
- Monitoring can be started/stopped from the app and issues threshold notifications only when enabled.
- A 2×1 Glance widget reports available battery values and handles unavailable telemetry.
- Compose screens distinguish measured, estimated and unavailable values.
- CI runs build, unit tests and lint before any APK is described as verified.
