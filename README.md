# Daymark — Offline-First Personal Productivity App (Android)

Daymark is a native, offline-first Android personal to-do and productivity application built with Kotlin, Jetpack Compose, Material 3, Room/SQLite, DataStore, Hilt, WorkManager, and `AlarmManager`.

Core task management works **100% offline** with no account, no cloud backend, and no telemetry SDKs. Starting in **v2.4.1**, Daymark declares `INTERNET` and `REQUEST_INSTALL_PACKAGES` solely for optional GitHub Releases update discovery and user-approved in-place APK updates.

## Current Baseline Version

- **Package / Application ID:** `com.daymark.app`
- **Current Gradle Baseline:** `2.5.0` (`versionCode = 250`; v2.5.1 Phases 1–6 code & docs verified, pending version bump and release packaging authorization)
- **Android compatibility:** Android 8.0 (API 26) or newer (`targetSdk = 35`)
- **Distribution:** Official [GitHub Releases](https://github.com/Abhishekh-coder/Daymark-/releases) (not distributed on Google Play)

> Release versioning transitions to strictly increasing semantic codes (e.g., `2.4.1` / `versionCode = 241`) for published updates — see [Release Process](docs/RELEASE_PROCESS.md).

## Main Features

- **13 native Jetpack Compose screens:** Main To-Do Dashboard, 4-stage swipe-capable Add Task + Bulk Add flow, Edit Task, Upcoming Tasks, Daily Progress, Strict Tracking, Task Archive, Settings, Appearance Settings, Notification Settings, **Permissions & Notifications Hub**, Data Management & Backup, and Personal Profile.
- **Eisenhower Priority & Smart Sections:** Automatic Overdue, Today (including same-day `Late` tasks past `endTimeLocal`), Upcoming, and Completed classification with deterministic priority ordering. Overdue tasks never inflate Today's completion percentage.
- **Recurring Tasks & Grouped Upcoming View:** Daily, multi-weekday Weekly, and Monthly (`1–31` / last day of month) recurrence over a 14-day idempotent rolling horizon with Room V2 `rootSeriesId` lineage uniqueness. Upcoming groups each recurring series into one expandable primary card showing its next scheduled occurrence.
- **Full Lifecycle & Recurring Scopes:** Completion & checkbox Undo restoration, rescheduling, archiving/restoring, 3-scope recurring edit, 3-scope recurring deletion (`This occurrence`, `This and future occurrences`, `Entire series`), and Start → End time picker chaining.
- **Local Reminders, Retry Recovery & Permission Hub:** On-device `AlarmManager` scheduling (exact + `setAndAllowWhileIdle` inexact fallback), structured `NotificationPostResult` tracking, bounded `POST_FAILED` retry alarms (`1m / 5m / 15m`, max 3 automatic retries), **Daily Pending Tasks Reminder**, in-app **Send Test Notification**, reboot/timezone/exact-alarm-permission receivers, and live `ON_RESUME` **Permissions & Notifications** diagnostics.
- **Analytics & Strict Tracking:** Daily Progress charts, on-time vs. late completion tracking, missed-deadline rollover audit history, and analytics-only `DailyRolloverMaintenanceWorker`.
- **Encrypted Backup & Portability:** Passphrase-encrypted `.daymark` backups (AES-256-GCM, PBKDF2-HMAC-SHA256 `600,000` iterations, canonical 9-field AAD), Replace and Safe Merge restore, read-only RFC-4180 CSV export, and Android Storage Access Framework integration.
- **Themes, Typography & Quiet Motion:** Light, Dark, System, and Monochrome themes; locally bundled OFL fonts (`Manrope`, `Source Sans 3`, `Fira Code`); app-wide motion system honoring Android reduced-motion settings.

## Screenshots

Screenshots are not yet published in this repository. The original Stitch UI visual reference remains intact under `stitch_offline_productivity_app/stitch_offline_productivity_app/`.

## Installation

1. Open the official [GitHub Releases](https://github.com/Abhishekh-coder/Daymark-/releases) page.
2. Download `Daymark-<version>.apk` (and optionally `SHA256SUMS.txt` to verify integrity).
3. Open the APK on your Android 8.0+ device and approve installation via Android Package Installer.

Full instructions and SHA-256 verification steps: [Installation Guide](docs/INSTALLATION_GUIDE.md).

## Automatic Update Notifications (Obtainium)

Daymark supports both built-in **GitHub Releases** update checks (**Settings → Check for Updates**, plus throttled launch/resume prompts starting in v2.4.1) and **Obtainium** with user-approved Android Package Installer updates:

1. Install [Obtainium](https://github.com/ImranR98/Obtainium/releases).
2. Add `https://github.com/Abhishekh-coder/Daymark-` as a GitHub app source.
3. Obtainium notifies you when a new release is published and hands installation to Android Package Installer (preserving existing data when signed with the same release certificate).

Full setup steps: [Update Guide](docs/UPDATE_GUIDE.md).

## Known Limitations

- **v2.5.1 physical-device verification pending:** No device was attached (`adb devices -l` empty), so physical-device notification delivery, OnePlus/OxygenOS background behavior, and `androidTest` execution for v2.5.1 remain **NOT VERIFIED**. Automated verification passed `220/220` JVM/Robolectric tests (`44` suites), `assembleDebug`, `compileDebugAndroidTestKotlin`, and R8-minified `assembleRelease` (`lintDebug` has `1` pre-existing untouched error in `ProfileAvatar.kt:45`).
- **Inexact `AlarmManager` fallback & Doze/OEM timing:** When `SCHEDULE_EXACT_ALARM` is unavailable or revoked, reminders and `POST_FAILED` retry alarms fall back to `AlarmManagerCompat.setAndAllowWhileIdle(...)`, which is inexact and subject to Android Doze, App Standby, and OEM battery-optimization deferrals.
- **Local database encryption:** V1 uses standard OS-sandboxed Room/SQLite (`daymark.db`, schema V2; not claimed encrypted at rest). Portable `.daymark` backups are passphrase-encrypted with AES-256-GCM.
- **Cross-store boundary:** Room and DataStore Preferences are not one atomic transaction (addressed with explicit partial-success reporting, `pending_obsolete_alarm_cancels`, `postedInProcessGuard`, and `activeNotifications` reconciliation).
- **OEM variations:** Document picker UI and OEM background/Auto-launch settings (e.g., OxygenOS) cannot be queried directly by Android apps; Android channel sound settings cannot be overridden programmatically once a channel is created.
- **License:** Not yet selected by the repository owner.

## Privacy & Security

- `INTERNET` and `REQUEST_INSTALL_PACKAGES` are used solely for read-only GitHub Releases update checks and verified APK installation (`USE_EXACT_ALARM` remains absent).
- Zero analytics, ad, crash-reporting, or networking SDKs in release dependencies.
- Release signing keys and credentials are kept strictly outside the repository — see [Signing & Security](docs/SIGNING_SECURITY.md) and [Distribution & Privacy Audit](docs/DISTRIBUTION_AND_PRIVACY_AUDIT.md).

## Documentation

- [Installation Guide](docs/INSTALLATION_GUIDE.md)
- [Update Guide (Obtainium)](docs/UPDATE_GUIDE.md)
- [Release Process](docs/RELEASE_PROCESS.md)
- [Signing & Security](docs/SIGNING_SECURITY.md)
- [Changelog](CHANGELOG.md)
- [Contributing](CONTRIBUTING.md)
- [Architecture](docs/ARCHITECTURE.md)
- [Database Schema](docs/DATABASE_SCHEMA.md)
- [Recurrence Rules](docs/RECURRENCE_RULES.md)
- [Task Lifecycle & Analytics](docs/TASK_LIFECYCLE.md)
- [Testing Strategy](docs/TESTING_STRATEGY.md)
- [Implementation Roadmap](docs/IMPLEMENTATION_ROADMAP.md)
- [Distribution & Privacy Audit](docs/DISTRIBUTION_AND_PRIVACY_AUDIT.md)
