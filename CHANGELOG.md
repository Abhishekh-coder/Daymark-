# Changelog

All notable changes to Daymark are documented in this file.
Versioning follows Semantic Versioning (`MAJOR.MINOR.PATCH`) paired with strictly increasing Android `versionCode` values.

## [Unreleased]

### Added
- Grouped recurring-task series display in **Upcoming Tasks**: one primary card per series showing the next scheduled occurrence, true recurrence frequency label (`Daily`, `Weekly`, `Monthly`), and read-only expand/collapse controls.
- Explicit three-scope recurring task deletion (`This occurrence`, `This and future occurrences`, `Entire series`) across Dashboard, Upcoming, Edit Task, and Task Archive, keyed by `id`/`seriesId` with alarm cancellation.
- Notification channel sound, importance, ringer mode, and Do Not Disturb diagnostics in **Notification Settings**, with a direct shortcut to Android's channel sound settings.
- App-wide "Quiet Motion" animation system (`DaymarkMotion`), directional navigation transitions, native Android 12+ splash theme, animated modal hosts, and live reduced-motion support (`ANIMATOR_DURATION_SCALE` / `TRANSITION_ANIMATION_SCALE`).
- GitHub Releases and Obtainium distribution documentation (`CHANGELOG.md`, `CONTRIBUTING.md`, `docs/RELEASE_PROCESS.md`, `docs/INSTALLATION_GUIDE.md`, `docs/UPDATE_GUIDE.md`, `docs/SIGNING_SECURITY.md`).

### Fixed
- Stopping future occurrence regeneration when deleting a recurring task (`This and future occurrences` or `Entire series`) across app restarts and rolling horizon advances.
- Soft keyboard unexpectedly appearing or persisting on the **Add Task** wizard's Date, Time & Recurrence stage and when opening date/time pickers; added `BackHandler` stage stepping.
- Explicitly bound `DEFAULT_NOTIFICATION_URI` and `AudioAttributes` (`USAGE_NOTIFICATION`, `CONTENT_TYPE_SONIFICATION`) on newly created notification channels without renaming existing channel IDs.

### Verification Notes
- `129/129` JVM unit tests passing, `lintDebug` / `lintRelease` passing, signed release APK/AAB building cleanly.
- Physical-device verification of notification sound playback, Gboard/system keyboard dismissal, and Android instrumentation tests for the latest bug-fix sprint remains pending before publishing a GitHub Release.

## [2.4.0] — Pre-Distribution Release Baseline (`versionCode = 1`)

- Completed Phases 0–10 engineering baseline:
  - Native Jetpack Compose UI across all 12 screens with Light, Dark, System, and Monochrome themes and locally bundled OFL fonts (`Manrope`, `Source Sans 3`, `Fira Code`).
  - Offline-first Room/SQLite V2 persistence (`daymark.db`), `rootSeriesId` lineage uniqueness, and DataStore preferences.
  - Eisenhower Priority & Task Classification engines, 14-day rolling recurrence horizon (Daily, Weekly multi-weekday, Monthly 1–31 / last day).
  - Local `AlarmManager` reminders (exact/inexact handling), reboot/timezone/permission receivers, and Quick Complete action.
  - Strict Tracking & Daily Progress analytics with schedule-window-versioned missed-deadline history and analytics-only `DailyRolloverMaintenanceWorker`.
  - Task Archive, passphrase-encrypted `.daymark` backups (AES-256-GCM, PBKDF2-HMAC-SHA256 `600,000` iterations, 9-field canonical AAD), Replace & Safe Merge restore, RFC-4180 CSV export, and Android Storage Access Framework integration.
  - R8 minification & resource shrinking, zero `INTERNET` permission, verified across API 26, API 31 (physical `LAVA LEX402`), and API 36.
