# Daymark — Project Context

## Overview
Daymark (`com.daymark.app`) is a native, offline-first Android personal productivity and to-do application built with Kotlin, Jetpack Compose, Material 3, Room/SQLite (schema V2), Jetpack DataStore, Hilt, WorkManager, and `AlarmManager`.

## Current Baseline
- **Current Stable Release:** `v2.5.1` (`versionCode = 251`, `versionName = "2.5.1"`)
- **Repository:** `https://github.com/Abhishekh-coder/Daymark-.git` (branch `main`)
- **Room Database:** Version 2 (`daymark.db`, `app/schemas/com.daymark.app.data.local.database.DaymarkDatabase/2.json`)
- **Signing Identity:** Release certificate SHA-256 `3607b7d6dbbad5d4b5616e8d53c426272396065d8780001113ae2c1ed489d807`
- **Physical-Device Validation:** Pending (`adb devices -l` had no attached device during v2.5.1 verification).

## Authoritative Specifications
All existing specifications in `docs/` remain authoritative and must not be overwritten:
- `docs/ARCHITECTURE.md`
- `docs/DATABASE_SCHEMA.md`
- `docs/RECURRENCE_RULES.md`
- `docs/TASK_LIFECYCLE.md`
- `docs/TESTING_STRATEGY.md`
- `docs/IMPLEMENTATION_ROADMAP.md`
- `docs/SIGNING_SECURITY.md`
- `docs/DISTRIBUTION_AND_PRIVACY_AUDIT.md`
