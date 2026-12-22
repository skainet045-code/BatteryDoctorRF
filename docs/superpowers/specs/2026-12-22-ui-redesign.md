# UI Redesign: Dashboard and Navigation

## Goal
Refresh the app's visual hierarchy and navigation while preserving all battery monitoring behavior and existing user data.

## Approved direction
- Redesign the home screen with a prominent battery state / charge panel and a clear charge progress indicator.
- Show temperature, voltage, current, and power in a compact 2×2 metric-card grid.
- Use a three-destination bottom navigation: **Главная**, **Статистика**, **Настройки**.
- Place existing health and history views under **Статистика** without removing their information or actions.
- Group settings into clearly named sections with readable labels and consistent spacing.
- Preserve the existing light/dark system appearance behavior where supported by the current app theme.

## Strict non-goals
Do not change sensor access, telemetry formulas or units, current normalization, smoothing, sample or refresh intervals, alert thresholds or evaluation, notification behavior, voice alerts, background service lifecycle, boot restore, data storage, backup/import/export semantics, or battery optimization behavior.

## UX requirements
- Keep the Russian language and existing app identity.
- Make the current monitoring state easy to recognize without implying guaranteed overheating protection.
- Keep existing settings and actions reachable; do not silently remove or change their meaning.
- Support Android system back navigation between nested statistics/settings destinations.
- Maintain readable contrast, touch targets, and scroll behavior on phone-sized screens.
- Avoid adding dependencies unless the existing Compose Material 3 components cannot meet the requirement.

## Acceptance criteria
1. The home screen has a clear battery/charge focal panel and four compact metric cards.
2. Bottom navigation exposes Главная, Статистика, Настройки.
3. Existing health and history content remains accessible from Статистика.
4. Existing settings remain accessible and are visually grouped.
5. No monitoring, telemetry, notification, voice, persistence, or scheduling logic changes.
6. Existing tests pass; debug and release APK builds succeed.
