# Dashboard and Navigation Redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Refresh the home dashboard, navigation, and settings presentation without changing application behavior.

**Architecture:** Keep the existing Compose application and its state/data flow. Refactor only the presentation and destination selection in `MainActivity.kt`; retain existing screen content and settings callbacks, grouping health/history beneath a Statistics destination.

**Tech Stack:** Kotlin 17, Jetpack Compose, Material 3, existing Android Gradle build and tests.

**Spec:** `docs/superpowers/specs/2026-12-22-ui-redesign.md`

## Global Constraints
- Keep compileSdk 35, targetSdk 35, and minSdk 26.
- Do not add dependencies.
- Do not modify telemetry, sensors, calculations, smoothing, refresh/sample intervals, alerts, notifications, voice, background service, boot restore, persistence, or backup behavior.
- Work only on branch `ui/redesign-dashboard-navigation`; do not modify `main` or merge PR #36.

## Review Focus
- Small phone widths and long Russian labels: verify cards and navigation labels remain readable and do not overflow.
- Long settings content: verify the page remains vertically scrollable and every existing setting remains reachable.
- Android system Back from nested Statistics/Settings views: verify it returns to the expected parent destination.
- Light/dark system appearance: verify text, cards, and selected navigation state remain legible.
- Existing monitoring enabled/disabled states: verify presentation reflects the existing state and does not change service start/stop behavior.

---

### Task 1: Refactor destination navigation

**Files:**
- Modify: `app/src/main/java/ru/doctorakb/MainActivity.kt`

**Interfaces:**
- Preserve existing `Screen` content and callbacks for charge, health, control, and history.
- Introduce presentation-level navigation state for Главная, Статистика, Настройки; Statistics selects between existing health and history content, Settings renders existing Control content.

- [ ] **Step 1: Inspect all existing screen branches and BackHandler usage** in `DoctorApp`; map each existing screen body and its callbacks before editing.
- [ ] **Step 2: Implement the three-destination bottom navigation** with labels Главная, Статистика, Настройки and Material icons already available in the project.
- [ ] **Step 3: Add a compact Statistics sub-navigation** for the existing Здоровье АКБ and История views; preserve their current composables and data inputs.
- [ ] **Step 4: Route Настройки to the existing Control screen** without changing settings state, persistence, or callback behavior.
- [ ] **Step 5: Verify navigation and Back behavior** by reviewing every destination transition and running the app build.

### Task 2: Redesign the home dashboard

**Files:**
- Modify: `app/src/main/java/ru/doctorakb/MainActivity.kt`

**Interfaces:**
- Consume the existing `reading`, `monitoring`, and current dashboard state; do not introduce new telemetry sources or polling.
- Retain all existing home-screen actions and information not explicitly replaced by the new visual hierarchy.

- [ ] **Step 1: Identify the existing charge screen's battery percentage, status, and metric rendering** and preserve their source values.
- [ ] **Step 2: Create a prominent battery summary panel** with charge percentage, progress indicator, and existing monitoring status.
- [ ] **Step 3: Arrange temperature, voltage, current, and power into a compact 2×2 card grid**, retaining existing units, sign conventions, and explanatory text.
- [ ] **Step 4: Keep remaining charge-screen information and actions accessible** below the primary dashboard.
- [ ] **Step 5: Verify null, unavailable, charging, and discharging readings** render without crashes or misleading values.

### Task 3: Improve settings visual grouping

**Files:**
- Modify: `app/src/main/java/ru/doctorakb/MainActivity.kt`

**Interfaces:**
- Reuse the existing Control screen state, save functions, permission launchers, backup launchers, and settings controls unchanged.

- [ ] **Step 1: Inventory all existing settings controls and group them by purpose** (monitoring/notifications, alert thresholds, current measurement configuration, battery capacity, backup and maintenance).
- [ ] **Step 2: Add clear section headings and consistent card/spacing hierarchy** without changing control values or defaults.
- [ ] **Step 3: Preserve all existing permission, backup/import/export, optimization, and diagnostic actions.**
- [ ] **Step 4: Verify all controls remain reachable by vertical scrolling and still call their original handlers.**

### Task 4: Verification and delivery

**Files:**
- No additional source files unless required by the existing project structure.

- [ ] **Step 1: Run the relevant unit tests** using the repository's existing Gradle test tasks.
- [ ] **Step 2: Build debug and release APKs** using the existing CI workflow or equivalent Gradle tasks.
- [ ] **Step 3: Review the final diff** and confirm only presentation/navigation code changed; explicitly inspect for accidental changes to monitoring, telemetry, alerts, or service lifecycle.
- [ ] **Step 4: Open a pull request from `ui/redesign-dashboard-navigation`** and attach successful build evidence and APK artifacts when available.
