# Daymark — Offline-First Personal Productivity App (Android)

Daymark is a native, offline-first Android personal to-do and productivity application built with Kotlin, Jetpack Compose, Material 3, Room/SQLite, DataStore, Hilt, WorkManager, and `AlarmManager`.

Core task management works **100% offline** with no account, no cloud backend, and no telemetry SDKs. Starting in **v2.4.1**, Daymark declares `INTERNET` and `REQUEST_INSTALL_PACKAGES` solely for optional GitHub Releases update discovery and user-approved in-place APK updates.

## Current Baseline Version

- **Package / Application ID:** `com.daymark.app`
- **Version:** `2.4.0` (`versionCode = 1`, pre-distribution baseline)
- **Android compatibility:** Android 8.0 (API 26) or newer (`targetSdk = 35`)
- **Distribution:** Official [GitHub Releases](https://github.com/Abhishekh-coder/Daymark-/releases) (not distributed on Google Play)

> Release versioning transitions to strictly increasing semantic codes (e.g., `2.4.1` / `versionCode = 241`) for published updates — see [Release Process](docs/RELEASE_PROCESS.md).

## Main Features

- **12 native Jetpack Compose screens:** Main To-Do Dashboard, 4-stage swipe-capable Add Task flow, Edit Task, Upcoming Tasks, Daily Progress, Strict Tracking, Task Archive, Settings, Appearance Settings, Notification Settings, Data Management & Backup, and Personal Profile.
- **Eisenhower Priority & Smart Sections:** Automatic Overdue, Today, Upcoming, and Completed classification with deterministic priority ordering (`now >= deadline`). Overdue tasks never inflate Today's completion percentage.
- **Recurring Tasks & Grouped Upcoming View:** Daily, multi-weekday Weekly, and Monthly (`1–31` / last day of month) recurrence over a 14-day idempotent rolling horizon with Room V2 `rootSeriesId` lineage uniqueness. Upcoming groups each recurring series into one expandable primary card showing its next scheduled occurrence.
- **Full Lifecycle & Recurring Scopes:** Completion with exact Undo restoration, rescheduling, archiving/restoring, 3-scope recurring edit, and 3-scope recurring deletion (`This occurrence`, `This and future occurrences`, `Entire series`) keyed strictly by ID/series ID.
- **Local Reminders & Diagnostics:** On-device `AlarmManager` scheduling (honest exact/inexact handling), Quick Complete action, reboot/timezone/exact-alarm-permission receivers, and Android channel sound/importance/ringer/DND diagnostics.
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

- **Latest bug-fix sprint hardware verification pending:** Physical-device verification of audible notification playback, Gboard/system keyboard dismissal, and Android instrumentation tests for the latest sprint has not yet been executed (unit tests `129/129`, lint, and signed release builds passed).
- **Local database encryption:** V1 uses standard OS-sandboxed Room/SQLite (`daymark.db`, schema V2; not claimed encrypted at rest). Portable `.daymark` backups are passphrase-encrypted with AES-256-GCM.
- **Cross-store boundary:** Room and DataStore Preferences are not one atomic transaction (addressed with explicit partial-success reporting and `pending_obsolete_alarm_cancels` startup cleanup).
- **OEM variations:** Document picker UI and background alarm behavior can vary across Android OEM skins; Android channel sound settings cannot be overridden programmatically once a channel is created.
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
