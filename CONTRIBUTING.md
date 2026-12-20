# Contributing to Daymark

Thank you for contributing to Daymark, an offline-first native Android productivity app.

## Tech Stack & Architecture

- **Language & UI:** Kotlin, Jetpack Compose, Material 3
- **Persistence:** Room/SQLite (schema V2), Jetpack DataStore
- **DI & Async:** Hilt, Kotlin Coroutines & Flow
- **Scheduling:** `AlarmManager` (local reminders), `WorkManager` (analytics rollover only)
- **Offline-first rule:** Do not add `INTERNET` permission, backends, telemetry, or cloud SDKs to core task workflows.

## Development Workflow

1. Never commit secrets, signing keys, `local.properties`, `keystore.properties`, `.apk`, `.aab`, `.daymark`, or `.csv` files.
2. Preserve the approved layered architecture (`presentation` → `domain` → `data` / `core`). Compose screens and ViewModels must not access DAOs directly.
3. Run verification before opening a pull request:
   - `./gradlew :app:testDebugUnitTest`
   - `./gradlew :app:lintDebug :app:lintRelease`
   - `./gradlew :app:assembleRelease` (builds an unsigned validation APK when release signing env vars are absent)
4. Keep changes focused and update relevant documentation (`CHANGELOG.md`, `docs/`) when behaviour changes.
5. Never modify Room schema without an explicit version increment, `MIGRATION_*`, and exported schema JSON.

## Reporting Bugs

Include:
- Daymark version (`Settings → About Daymark`)
- Android version and device model
- Exact steps to reproduce
- Expected vs. actual behaviour

## Pull Requests

Do not include APKs, screenshots containing personal data, or signing configuration values in pull requests.
