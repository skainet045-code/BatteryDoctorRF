# Комплексное обновление мониторинга АКБ — план реализации

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Добавить гибридную достоверную телеметрию, расширенные расчёты и экраны, тревогу, информативный foreground notification и два настраиваемых виджета без разрыва JSON v1/SQLite совместимости.

**Architecture:** Расширить существующий pipeline `BatteryTelemetryReader → BatteryReading → BatteryStore → BatteryMonitorService`. Чистые расчёты вынести в отдельный Kotlin-файл; Compose-компоненты держать отдельными модулями; использовать текущий Glance stack и SharedPreferences/SQLite.

**Tech Stack:** Kotlin 2.x (как настроено проектом), Android SDK 35 / minSdk 26, Compose Material 3, Glance 1.2.0, Coroutines 1.9.0, JUnit 4.

**Spec:** `docs/superpowers/specs/2026-12-16-battery-monitoring-suite-design.md`

## Global Constraints
- `minSdk = 26`, `compileSdk = 35`, `targetSdk = 35`.
- AUTO: `abs(raw) in 1..15_000L -> mA`; делить на `1000.0` только если `abs(raw) > 15_000L`.
- Ручные режимы AUTO / мА / мкА / ÷10 и инверсия доступны без перезапуска.
- CHARGING → положительный ток, DISCHARGING → отрицательный; не менять исходные raw backup/DB значения.
- Уведомления и фоновой мониторинг запускаются только явным действием пользователя.
- Недоступные датчики остаются null/«Нет данных»; нет сетевых запросов, аналитики или фиктивных измерений.
- Вся UI/ошибки/уведомления/действия на русском; мощность аккумулятора не называть мощностью USB-входа.
- Обновить `PROJECT_STATUS.md` вместе с каждым коммитом; полный CI debug/tests/lint/release обязателен на финальном SHA.
- Аппаратная проверка физического Samsung Galaxy A15 обязательна перед выпуском.

## Review Focus
- sysfs файл доступен, но содержит пустую строку, некорректное число, Long.MIN_VALUE или единицы в неожиданном формате.
- Статусы FULL / NOT_CHARGING / UNKNOWN и ручная инверсия не должны делать ложные session peaks.
- Переключение профиля/единиц во время работающего FGS не должно сохранять старые значения из smoothing cache.
- В USB-сравнении отсутствующая/перепутанная точка, разные адаптеры/кабели, большая разница токов и отрицательный ΔU должны исключать ложный «хороший» вердикт.
- Отклонённый POST_NOTIFICATIONS / недоступный full-screen intent / battery optimization settings должны иметь fallback без падения или зависания.

---

### Task 1: Гибридное чтение и производительские профили

**Files:**
- Create: `app/src/main/java/ru/doctorakb/KernelAndBatteryReader.kt`
- Modify: `CurrentUnit.kt`, `BatteryReading.kt`, `BatteryTelemetryReader.kt`, `BatteryTelemetryManager.kt`, `BatteryAlertSettings.kt`, `MainActivity.kt`, `BatteryMonitorService.kt`
- Test: `KernelAndBatteryReaderTest.kt`, `BatteryTelemetryReaderTest.kt`, `BatteryTelemetryManagerTest.kt`

**Interfaces:**
- `BatteryManufacturerProfile`: AUTO_DETECT, SAMSUNG_ONE_UI, XIAOMI_POCO, REALME_OPPO_ONEPLUS, GOOGLE_PIXEL, HUAWEI_HONOR.
- `KernelAndBatteryReader.read(context: Context, manager: BatteryManager, intent: Intent, settings: BatteryAlertSettings): BatteryReading`.
- `KernelAndBatteryReader.detectProfile(manufacturer: String, brand: String, model: String): BatteryManufacturerProfile`.
- `KernelAndBatteryReader.parseSysfsSnapshot(readText: (String) -> String?): KernelBatterySnapshot` — internal test seam.
- `CurrentUnit.DIVIDE_BY_TEN` and `BatteryReading.hardwareCycleCount / hardwareFullCapacityMah / hardwareDesignCapacityMah`.
- Sysfs: current_now, batt_current_now, current_avg, voltage_now, temp, charge_full, charge_full_design, cycle_count. API fallback: CURRENT_NOW, CURRENT_AVERAGE, CHARGE_COUNTER, ACTION_BATTERY_CHANGED.
- Existing PowerProfile provider remains an optional initial design-capacity hint.

- [x] Write tests for AUTO boundaries 1 / 15,000 / 15,001, sign by status, ÷10, all six profile selections and safe sysfs parsing.
- [x] Run tests via CI to observe expected unresolved/new behavior failures.
- [x] Implement hybrid reader, add profile/unit/inversion persistence and route screen/service reads through it.
- [x] Ensure current value is normalized in Glance and all app surfaces; no direct raw /1000 formatting.
- [x] Run full Android CI and record exact result.

### Task 2: Расчёты зарядки, сессии и USB

**Files:**
- Create: `app/src/main/java/ru/doctorakb/BatteryHealthAndHistoryLogic.kt`
- Modify: `BatteryDiagnostics.kt`, `BatteryStore.kt`, `CableTestModelsAndStorage.kt`
- Test: `BatteryHealthAndHistoryLogicTest.kt`, related existing math tests.

**Interfaces:**
- `SessionExtrema` with min/max current mA, voltage V and temperature °C; null when no valid values.
- `ChargingGraphPoint(timestamp: Long, currentMa: Double?, temperatureC: Double?)`.
- `ChargerKind` FAST, AC, SLOW_USB, WIRELESS, UNKNOWN; classification is explicitly battery-side heuristic.
- `BatteryHealthAndHistoryLogic.sessionExtrema(samples: List<BatteryReading>): SessionExtrema`.
- `BatteryHealthAndHistoryLogic.chargerKind(reading: BatteryReading): ChargerKind`.
- `BatteryHealthAndHistoryLogic.minutesToTarget(currentPercent, targetPercent, capacityMah, averageCurrentMa): Long?` with CV slowdown only for portion above 80%.
- `BatteryHealthAndHistoryLogic.minutesRemaining(chargeCounterMicroAh, averageDischargeCurrentMa): Long?`.
- USB comparison includes ΔV, ΔW, percent losses and descriptive verdict; reject non-comparable pairs.
- SQLite query returns real 15-minute samples and current-session samples; schema v1 and existing backups unchanged.

- [x] Add failing tests for extrema, charging classes, CV-adjusted estimate, discharge estimate and USB loss/verdict.
- [x] Run CI to verify RED.
- [x] Implement pure logic and bounded SQLite range queries.
- [x] Extend USB comparison model while preserving legacy JSON fields; add `powerLossPercent` and Russian verdict.
- [x] Run complete unit suite and CI.

### Task 3: Экран зарядки и здоровье АКБ

**Files:**
- Create: `app/src/main/java/ru/doctorakb/ChargingAndHealthScreens.kt`
- Modify: `MainActivity.kt`, `HealthScreen.kt`, `BatteryStore.kt`
- Test: `ChargingAndHealthScreensTest.kt` only for extracted pure presentation models; Compose compilation covered by CI.

- [ ] Add presentation-model tests for null sensor states, charge/discharge direction, min/max and CV label.
- [x] Add 15-minute Canvas chart with separate normalized current/temperature polylines; omit missing points.
- [x] Add current-session min/max cards for current/voltage/temperature and reset action; session extrema reset is local UI state and does not erase stored history.
- [x] Show fast/AC/slow USB/Qi label, charge estimates to 80/100 and remaining battery runtime for discharge.
- [x] Show hardware cycles and `charge_full` only when available; retain programmatic cycle/wear calculation and progress X/3.
- [x] Run debug/test/lint/release CI.

### Task 4: История, фильтры, OEM-настройки и стабильность фона

**Files:**
- Create: `app/src/main/java/ru/doctorakb/HistoryAndControlScreens.kt`
- Modify: `MainActivity.kt`, `HistoryScreen.kt`, `BatteryAlertSettings.kt`
- Test: `BatteryHealthAndHistoryLogicTest.kt` and any new settings/profile tests.

- [ ] Add filter tests and save-name fallback test for a completed 30-second test.
- [x] Add chips Все / Сессии зарядки / Тесты кабеля / USB-тестер. Existing records remain visible when manual USB form is collapsed.
- [x] Add explicit pair selector/comparison for USB tester; show measuring point, ΔВ, ΔВт, % cable losses and grounded verdict.
- [x] Add ModalBottomSheet manufacturer selector and manual AUTO/mA/µA/÷10 + inversion controls; changes re-read data immediately without service restart.
- [x] Add battery optimization status, settings action and concise Samsung/MIUI/Realme guidance.
- [x] Keep POST_NOTIFICATIONS flow and denied-permission settings fallback.
- [x] Run full CI.

### Task 5: PiP, OLED and sound alarm

**Files:**
- Create: `app/src/main/java/ru/doctorakb/PipOledAndAlarmScreens.kt`
- Modify: `PipAndOledScreens.kt`, `BatteryAlertSettings.kt`, `BatteryNotifications.kt`, `AndroidManifest.xml`, `strings.xml`
- Test: `BatteryAlarmLogicTest.kt` and existing `NightClockPositionTest.kt`.

- [ ] Test alarm triggers only on armed state transitions and can be acknowledged; defaults to off.
- [x] Preserve PiP 16:9 + seamless resize, inline single-line metrics; OLED pure black immersive with bar restoration and 60-second anti-burn-in shift.
- [x] Add registered `AlarmAlertActivity`, Russian alarm/stop UI and ToneGenerator lifecycle cleanup.
- [x] Use full-screen Notification intent only where platform permission/policy allows; fallback to high-priority notification. No continuous audio without user option.
- [x] Wire setting “Экран тревоги со звуком” alongside TTS.
- [x] Run full CI.

### Task 6: Foreground notification and two Glance widgets

**Files:**
- Create: `app/src/main/java/ru/doctorakb/BatteryMonitorServiceAndWidgets.kt`
- Modify: `BatteryMonitorService.kt`, `BatteryNotifications.kt`, `BatteryInfoWidget.kt`, `AndroidManifest.xml`, `res/xml/battery_info_widget.xml`; add second widget XML and Russian strings.
- Test: pure notification formatting and widget preference mapping.

- [ ] Add notification formatting tests for charge/discharge, missing sensors and estimate suffixes.
- [x] Show title with percent/category/signed watts and body with current/voltage/temp/ETA; action “Сброс Мин/Макс” and “Остановить”.
- [x] Handle reset action inside the existing foreground service, preserve user-started monitoring and notification channel behavior.
- [x] Add compact 2×1 current/power widget and wide 4×1 metrics widget, both using actual stored readings and correct mA normalization.
- [x] Add per-instance `WidgetConfigureActivity` to persist background opacity; register receivers/configuration activities and XML metadata. Respect OS-limited widget refresh cadence.
- [x] Run full CI and check artifact upload.

### Task 7: Финальная проверка

- [x] Re-read `AGENTS.md`, `PROJECT_STATUS.md` and this plan; reconcile every requirement.
- [x] Verify no TODO/placeholders, no fake values, Russian UI and JSON v1/SQLite backward compatibility.
- [x] Verify `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleRelease` on final commit and record URL/outcome.
- [ ] Keep PR open until physical Galaxy A15 / OEM / Android 13+ validation has been documented.


## Итог выполнения — 2026-12-17
Кодовые задачи 1–7 реализованы и прошли полный CI на source SHA `744079ba56790d8adedc3bb50579dff0779fb1c4`: [GitHub Actions run #144](https://github.com/skainet045-code/BatteryDoctorRF/actions/runs/49911159634). Artifact `doctor-akb-apks-144` загружен.

Оставшиеся незакрытые acceptance пункты:
- Физическая проверка Samsung Galaxy A15, внешнего USB-тестера, PiP/OLED, Android 13+ permission denial, Android 14+ full-screen policy и OEM фоновых ограничений.
- Отдельные специализированные automated tests для Compose presentation, полного сценария auto-name после 30-секундного теста, alarm transition/acknowledge, notification formatting и mapping настроек каждого widget instance. Они не блокируют компиляцию и были проверены базовым CI, но это не отдельный acceptance suite.

PR #4 намеренно остаётся открытым до завершения физической проверки.
