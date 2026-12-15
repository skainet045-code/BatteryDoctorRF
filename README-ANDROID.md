# Доктор АКБ и Зарядки — Android

Kotlin + Jetpack Compose application. This app is an independent implementation based on the battery-monitoring feature inventory observed in the supplied Battery Guru 2.5.1.3 (749) decoded APK archive.

## Project configuration

- Package/application ID: `ru.doctorakb`
- minSdk: 26
- compileSdk / targetSdk: 35
- Java: 17
- Android Gradle Plugin: 8.9.1
- Gradle: 8.11.1
- Kotlin: 2.0.21

## Implemented in this branch

- Four Compose sections: Зарядка, Здоровье АКБ, Контроль, История.
- Battery readings when the device reports them: charge percentage, temperature, voltage, current, charge counter, charger source, system battery-health status and battery technology.
- Battery-side power estimate from battery current × battery voltage. This is not USB input power.
- Local SQLite samples and charge-session history.
- Archive-derived used-cycle and weighted-wear calculations:
  - 0–50%: 1×
  - 50–80%: 2×
  - 80–90%: 5×
  - 90–100%: 10×
  - 80% → 100%: 0.10 used cycles and 0.75 weighted wear.
- Conservative full-capacity estimate from at least three completed sessions with a supported charge counter.
- Battery-health percentage only when a design-capacity value has been entered.
- User-started foreground monitoring with a persistent notification and local sampling.
- Configurable low-charge, charge-limit, high-temperature and full-charge notifications.
- A compact Glance home-screen widget (2×1 target size).
- Archive audit and implementation plan:
  - `docs/archive/BATTERY_GURU_2_5_1_3_AUDIT.md`
  - `docs/superpowers/specs/2026-12-16-battery-guru-feature-parity-design.md`
  - `docs/superpowers/plans/2026-12-16-battery-guru-feature-parity.md`

## Important measurement boundaries

- Some Android devices do not expose current or charge-counter properties; these values remain unavailable rather than being fabricated.
- Current and power are battery-side telemetry. Android does not provide a universal direct measurement of charger USB input power.
- Capacity and health are estimates, not a manufacturer's diagnostic result. No estimate is shown until there are enough usable charge sessions and the user enters the device's design capacity.
- The archive describes charging-quality weights but does not include the exact scoring algorithm. This app does not claim to reproduce that score.

## Not included in this integration pass

Usage access for per-app battery statistics, deep-sleep analytics, Bluetooth LE diagnostics, AOD, overlay windows, Quick Settings tile, all 12 original widget variants, a reverse-engineered charging-quality score, ad/analytics/billing SDKs, Battery Guru branding/assets, or its compiled DEX code.

The uploaded file was an apktool-decoded APK archive, not an original Kotlin/Java source project. It contained DEX binaries and resources but no `.kt`, `.java` or `.smali` source. Therefore this project reimplements documented/observable battery functions rather than transplanting the original closed application.

## Build and checks

Use a JDK 17 installation, Android SDK platform 35 and Build Tools 35.0.0:

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease --no-daemon
```

GitHub Actions is configured to run unit tests, lint and debug/release APK packaging. When all four GitHub secrets `RUSTORE_KEYSTORE_BASE64`, `RUSTORE_STORE_PASSWORD`, `RUSTORE_KEY_ALIAS` and `RUSTORE_KEY_PASSWORD` are present, the workflow decodes the keystore and Gradle signs the release APK. Without the complete set, the release output is unsigned. A successful local math-only check is not a substitute for the Android Gradle build; APK availability and signing status must be confirmed from a completed CI run.

## Permissions

Only the permissions needed for user-started monitoring and notifications are declared at this stage: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` and `POST_NOTIFICATIONS`. Optional app-usage, overlay and Bluetooth access are not silently requested.
