# Battery Guru 2.5.1.3 (749) archive audit

## What the archive actually contains

- Archive: `Battery Guru_v2.5.1.3(749)_src.zip`
- APK package: `com.paget96.batteryguru`
- Version: `2.5.1.3`, versionCode `749`
- Decoded APK metadata: min SDK 24, target SDK 37, compile SDK 37
- Entries: 1,399 files; expanded size: 21,126,534 bytes
- Formats: 956 XML, 266 version marker files, 38 PNG, 37 WebP, 2 DEX, 4 native shared libraries, plus binary metadata and notices
- No `.kt`, `.java`, or `.smali` files are present. The application implementation is in `classes.dex` and `classes2.dex`, not in editable source form.

This is an apktool-decoded APK package, not the original Android Studio/Kotlin source project. The archive therefore cannot be copied into the existing application as a complete buildable source tree.

## Application structure observed in AndroidManifest.xml

Application entry points and components include:

- Main activity, splash screen, onboarding activity, and an always-on-display overlay activity
- Battery information foreground service declared as `specialUse`
- Bluetooth LE service
- Notification listener service
- Quick Settings battery tile service
- Boot, package-replaced, power-disconnected, time-change, notification-action, and overnight-report receivers
- Glance AppWidget integration

The decoded manifest lists 25 permissions, including notifications, foreground service and special-use foreground service, boot completion, usage stats, wake lock, overlay, vibration, Bluetooth, network, storage, phone state, advertising ID, and billing permissions. Many are associated with ads, analytics, billing, overlays, or optional features; they should not be imported indiscriminately into Доктор АКБ.

## Battery and charging feature areas evidenced by resource names and descriptions

1. Live battery readings: percentage, temperature, voltage, current, power, charger type, charge/discharge state, and estimated remaining time.
2. Charging/discharging sessions: session start and end, charging history, charger profiles, charging rate, peak charging power, charge limits, charging stalls, and overnight summaries.
3. Battery health: estimated capacity, health confidence states, battery replacement date, calibration/learning sessions, and history.
4. Cycle and wear tracking: separate "used cycles" and weighted wear. The Russian help text describes SOC weighting bands of 0–50% = 1x, 50–80% = 2x, 80–90% = 5x, and 90–100% = 10x. Its example for an 80–100% charge reports 0.10 used cycles and 0.75 wear cycles.
5. Charging quality: a 0–100 per-session score is described with factors of charge power (25%), final state of charge (40%), and temperature (35%). The archive does not expose the exact scoring implementation, so Доктор АКБ must not claim to reproduce its precise score formula.
6. Alerts and insights: battery level, temperature, abnormal drain, full charge, charging stall, battery warm/hot, deep sleep, and overnight reports.
7. Usage and device diagnostics: app battery usage, launches, screen-on/off time, deep sleep/Doze, device event log, and optional usage-access integration.
8. Optional device-facing features: Bluetooth LE devices, always-on display, floating overlays, and a Quick Settings tile.
9. Widgets: 12 widget providers are present for battery info, deep sleep, screen time, cycles, health, peak power, graph, current/power, remaining time, status, temperature, and a clock variant. Several are 2×1 or larger; compact variants are 1×1.

## Integration decisions

- Keep Доктор АКБ's package `ru.doctorakb`, signing identity, and app label.
- Implement original Kotlin/Compose functionality from the observable feature inventory; do not embed the Battery Guru DEX files or third-party app package.
- Do not copy third-party branding, artwork, closed SDKs, ad/analytics/billing integrations, or signing material.
- Request permissions only when a Доктор АКБ feature actually needs them and explain optional access in the UI.
- Do not claim USB-input power is directly measured. Current/power values are device-reported battery-side telemetry and vary by hardware.
- Do not present battery health as measured/verified until enough reliable charge-counter data exists.
- Keep app-usage, overlay, AOD, Bluetooth and advanced diagnostics as separate opt-in modules; they require additional policy, permission, and device testing.

## Source boundary

The archive contains open-source notices and dependency license files for bundled libraries, but the presence of those notices does not license the separate Battery Guru application code, brand, or app-specific artwork. This audit records the archive's observable structure and feature information; it does not assert permission to redistribute the original APK contents.


## License and notice inventory

The ZIP includes 37 paths matching license/notice/readme/copyright markers. Distinct bundled dependency notice/license paths include AndroidX artifacts for collection, collection-ktx, concurrent-futures, concurrent-futures-ktx, DataStore components, Glance appwidget/proto components, annotation, lifecycle, ConstraintLayout, Room, Paging, and Compose Remote components. Several appear twice under both `original/` and `unknown/` decoding directories, so the path count is not the number of unique projects.

The archive also includes an Eclipse Jakarta Dependency Injection notice stating Apache License 2.0 and a separate OkHttp Public Suffix List notice referencing Mozilla Public License 2.0. These notices relate to bundled third-party material; they do not grant rights to the Battery Guru app's proprietary source, branding, or artwork. Since this branch does not copy those bundled libraries, these notices are preserved as audit findings rather than added as app dependencies.


## Additional Russian resource strings verified directly from the archive

The Russian resources further describe these feature behaviors and eligibility rules:

### Capacity and health confidence

The archive names five user-facing confidence states: "Пока нет", "Обучение", "Оценочно", "Приблизительно", and "Подтверждено". It says the app measures health from charging-session history, and may exclude sessions from health estimation for these stated reasons:

- charger stopped at a pinned charge limit, so the session did not expose full capacity;
- bypass charging powered most of the device directly from the adapter;
- the charge counter repeated a value already reported by the phone, so it could not be cross-checked;
- no usable measurement of charge added was obtained;
- session did not approach the battery's maximum;
- reported added charge exceeded the expected capacity;
- charging was too slow for a reliable capacity measurement;
- too little charge was added;
- screen-on device use slowed charging and reduced measurement quality.

The resources mention tracking a user-entered battery replacement date, and recommend additional full charge measurements when the phone's charge-limit behavior prevents a full-capacity measurement. The resources do not disclose enough implementation detail to reproduce the vendor's full estimator or its confidence classification exactly.

### Charging and discharging analytics

The Russian strings explicitly name:
- separate charging and discharging history;
- charger profiles grouped by typical power;
- charge rate (mAh/h), peak charge power and maximum temperature during a charge session;
- battery capacity added and capacity drained;
- charge-stall detection when the phone is plugged in but battery level falls;
- abnormal discharge alerts measured as a current rate compared with a learned normal rate;
- remaining-time predictions separated into screen-on and screen-off use;
- last-full-charge information and a reminder;
- daily/periodic summaries and charging-session summary notifications.

A Russian help string says power is measured at the battery input and is therefore lower than the charger's advertised power. This reinforces the distinction between battery-side telemetry and wall/USB-input power.

### Usage, screen and overnight statistics

The resource strings describe:
- per-app battery-use estimates, launches and screen time;
- separate current and previous discharge sessions, plus an all-apps view;
- a configurable reset at charger connect/disconnect;
- screen-on time and screen-off time;
- deep-sleep / deep-Doze duration and percentage of screen-off time spent in deep sleep;
- overnight battery-drain summaries, time windows, screen wake events and periods when battery level dropped;
- daily, weekly and monthly summary notifications.

These are optional modules. The resources explicitly name `PACKAGE_USAGE_STATS` permission for usage-derived functions. They must be separate opt-in features; the baseline app does not silently request usage access or infer app-level drain from battery-current samples alone.

### Temperature and notification behavior

The resource strings describe temperature thresholds on both sides (minimum and maximum), battery-level alert thresholds (low and near-full), full-charge notifications, a configurable repeat interval while temperature remains outside the configured range, and a priority setting for the ongoing notification.

### Battery care and interpretation

The strings include battery-care advice, charge-cycle/wear explanations, replacement-date handling, battery chemistry/type information, health-history chart interpretation, and a reminder that devices may not report design capacity accurately. Several descriptions explicitly say device-side battery properties may be approximate and that history-based estimates need enough suitable sessions.

### Limits of what is recoverable

These entries prove the existence and user-facing descriptions of those feature areas. They do not reveal the full Kotlin implementation, proprietary scoring calculations, model training, thresholds learned per device, database schema, or internal prediction logic. Where such logic is undocumented, Доктор АКБ must use separately designed and tested calculations and clearly label them as its own estimates.
