# Daymark — System Architecture Specification

**Status:** Phases 0–9 Approved & Completed  
**Platform:** Native Android (Kotlin, Jetpack Compose, Material 3)  
**Mode:** 100% Offline-First (Local Source of Truth)

---

## 1. System Architecture Overview

Daymark is a local-first personal productivity application engineered for Android without any backend server, mandatory internet connectivity, or mandatory user account. All task data, recurrence rules, historical audit events, productivity snapshots, and local reminders live on-device in Room (SQLite) and Jetpack DataStore.

The system follows a strict **four-layer unidirectional architecture**:

1. **Presentation Layer** (`presentation`): Jetpack Compose UI, Material 3 + Daymark tokens, Compose Navigation (`13` routes including `PermissionsAccessScreen`), and `ViewModel`s exposing immutable `StateFlow` UI states.
2. **Domain Layer** (`domain`): Pure Kotlin models, use cases, repository interfaces, and deterministic business-logic engines (`PriorityEngine`, `TaskClassificationEngine`, `RecurrenceEngine`, `TrackingEngine`, `ProgressEngine`). Zero Android framework or Room dependencies.
3. **Data Layer** (`data`): Room V2 database (`daymark.db`), DAOs, entities, type converters, DataStore preferences (`UserPreferencesDataStore` including `pending_obsolete_alarm_cancels` and `reminder_retry_metadata`), repository implementations, and Storage Access Framework (SAF) passphrase-encrypted `.daymark` backup/restore + read-only `.csv` export.
4. **Android Platform Integration Layer** (`core`, `worker`): `AlarmManager` reminder & bounded `POST_FAILED` retry scheduler (`1m / 5m / 15m`, max 3 retries; `setAndAllowWhileIdle` inexact fallback subject to Doze/OEM limits), `AndroidTaskNotificationPresenter` (`NotificationPostResult`, `setOnlyAlertOnce(true)`, `activeNotifications`), `BroadcastReceiver`s (`ReminderReceiver` with strict action/ID validation, `QuickCompleteNotificationReceiver`, `BootCompletedReceiver`, `TimeChangeReceiver`, `ExactAlarmPermissionChangeReceiver`, `OverdueSummaryReceiver`), `WorkManager` analytics-only `DailyRolloverMaintenanceWorker` (never generates recurring occurrences), and `Vibrator` / haptic feedback controller.

```mermaid
flowchart TB
    subgraph Presentation["1. Presentation Layer (Jetpack Compose + MVVM)"]
        Screens["12 Compose Screens & Reusable Components"]
        Nav["DaymarkNavGraph & 3-Tab Bottom Bar"]
        VMs["ViewModels (StateFlow / Events)"]
        Screens --> VMs
        Nav --> Screens
    end

    subgraph Domain["2. Domain Layer (Pure Kotlin)"]
        UC["Use Cases (CRUD, Complete, Undo, Archive, Backup)"]
        Engines["Core Engines: Classification · Priority · Recurrence · Tracking · Progress"]
        RepoIf["Repository Interfaces"]
        UC --> Engines
        UC --> RepoIf
    end

    subgraph Data["3. Data Layer (Local Source of Truth)"]
        RepoImpl["Repository Implementations (Transactions)"]
        Room["Room + SQLite (TaskSeries, TaskOccurrence, RecurrenceRule, TaskEvent, Reminder, DailySnapshot)"]
        DS["Jetpack DataStore (Preferences & Local Profile)"]
        Backup["SAF Encrypted .daymark & CSV Engine"]
        RepoImpl --> Room
        RepoImpl --> DS
        RepoImpl --> Backup
    end

    subgraph Platform["4. Android Platform Layer"]
        Alarm["AlarmManager + Exact Alarm Policy"]
        Notif["NotificationManager + Action Receivers"]
        Work["WorkManager (DailyRolloverMaintenanceWorker — Analytics Only)"]
        Boot["Boot / Timezone / Exact-Alarm Receivers"]
        Haptics["HapticFeedback / Vibrator"]
    end

    subgraph FutureCloud["Optional Future Extension (Deferred)"]
        SyncIf["Optional SyncGateway (Disabled by Default)"]
    end

    VMs --> UC
    RepoImpl -. implements .-> RepoIf
    UC --> Alarm
    UC --> Haptics
    Work --> UC
    Boot --> UC
    Alarm --> Notif
    Notif --> UC
    Data -. optional future export/sync .-> SyncIf
```

---

## 2. Layer Responsibilities

| Layer | Allowed Dependencies | Responsibilities | Forbidden Responsibilities |
|---|---|---|---|
| **Presentation** | Domain models, Use Cases, Compose, Android UI | Render UI state, dispatch user intents to ViewModels, handle screen navigation, request runtime permissions (`POST_NOTIFICATIONS`), trigger Compose/View haptics. | Direct DAO/SQLite queries, business classification rules, alarm scheduling logic, recurrence date math. |
| **Domain** | Kotlin stdlib, `java.time`, Coroutines/Flow, `javax.inject` | Encapsulate business rules in pure testable engines; orchestrate multi-step transactional flows via use cases; define repository contracts. | Android `Context`, Room `@Entity` types, `SharedPreferences`, Compose state objects. |
| **Data** | Domain interfaces, Room, DataStore, Kotlinx Serialization, Android `ContentResolver` (SAF) | Persist entities atomically via Room `@Transaction`, map Entities <-> Domain models, enforce unique constraints and migrations, read/write DataStore & SAF JSON files. | UI formatting, navigation, direct notification rendering. |
| **Platform** | Domain Use Cases, Android SDK (`AlarmManager`, `WorkManager`, `NotificationManager`, `Vibrator`) | Schedule/cancel exact or inexact local alarms, post notifications with Quick Complete action, recover schedules after reboot/timezone change, run deferrable background horizon checks. | Acting as task source of truth; mutating SQLite directly outside Repositories/UseCases. |

---

## 3. Package Structure

```text
app/src/main/java/com/daymark/app/
├── DaymarkApplication.kt
├── MainActivity.kt
├── core/
│   ├── common/          # AppDispatchers, Result wrappers, Clock/ZoneId providers
│   ├── datetime/        # LocalDate/LocalTime helpers, DST-safe boundary calculators
│   ├── haptics/         # HapticFeedbackManager (respects system + app prefs)
│   ├── notification/    # NotificationChannels, NotificationHelper, AlarmScheduler, Receivers
│   └── sync/            # Future optional CloudSyncGateway interface + NoOpCloudSyncGateway
├── data/
│   ├── local/
│   │   ├── database/    # DaymarkDatabase, explicit Migrations
│   │   ├── dao/         # TaskDao, RecurrenceDao, TaskEventDao, ReminderDao, SnapshotDao
│   │   ├── entities/    # Room @Entity definitions
│   │   └── converters/  # LocalDate, LocalTime, Enum, Bitmask converters
│   ├── mapper/          # Entity <-> Domain mappers
│   ├── preferences/     # DataStore UserPreferencesRepository
│   ├── repository/      # Room-backed Repository implementations
│   └── backup/          # Versioned JSON serializer, validator, SAF importer/exporter
├── domain/
│   ├── model/           # Pure Kotlin domain models & enums
│   ├── repository/      # Repository interfaces
│   ├── engine/          # PriorityEngine, TaskClassificationEngine, RecurrenceEngine, TrackingEngine, ProgressEngine
│   └── usecase/         # CreateTaskUseCase, CompleteTaskUseCase, UndoTaskUseCase, etc.
├── presentation/
│   ├── theme/           # Color, Type, Shape, Theme (Light, Dark, System, Monochrome)
│   ├── navigation/      # DaymarkRoute, DaymarkNavGraph, DaymarkBottomBar
│   ├── components/      # TaskCard, CompletedTaskCard, PrioritySelector, FormControls, Modals
│   └── screens/         # dashboard, addtask, edittask, upcoming, settings, progress, tracking, archive, appearance, notifications, backup, profile
├── worker/              # DailyRolloverMaintenanceWorker (analytics rollover & snapshot refresh only)
└── di/                  # Hilt modules (CoreModule, DatabaseModule, RepositoryModule, PlatformModule)
```

---

## 4. Data Flow: User Interaction to Database and Back to UI

All state changes follow a strict reactive loop where **Room is the single source of truth**:

```mermaid
sequenceDiagram
    actor User
    participant UI as Compose Screen
    participant VM as Screen ViewModel
    participant UC as Domain UseCase + Engines
    participant Repo as TaskRepository (Room @Transaction)
    participant DB as SQLite / Room
    participant Plat as AlarmScheduler / Haptics

    User->>UI: Tap "Mark Complete" on TaskCard
    UI->>VM: onCompleteTask(occurrenceId)
    VM->>UC: CompleteTaskUseCase(occurrenceId, clock.now())
    UC->>Repo: getOccurrenceWithSeries(occurrenceId)
    Repo-->>UC: Occurrence + RecurrenceRule?
    UC->>UC: TrackingEngine classifies COMPLETED_ON_TIME vs COMPLETED_LATE
    UC->>Repo: completeOccurrenceAtomically(updatedOccurrence, taskEvent, nextOccurrence?)
    Repo->>DB: BEGIN TRANSACTION -> UPDATE occurrence, INSERT event, INSERT next occurrence if recurring -> COMMIT
    UC->>Plat: Cancel current reminder, schedule next occurrence reminder, trigger haptic
    DB-->>Repo: Reactive Flow<List<TaskOccurrence>> emits updated rows
    Repo-->>VM: Flow mapped via TaskClassificationEngine + PriorityEngine
    VM-->>UI: StateFlow<DashboardUiState> emits (task moves to Completed, Undo snackbar shown)
```

---

## 5. Dependency Injection Strategy (Hilt)

- **`CoreModule` (`@Singleton`)**: Provides `AppDispatchers` and an injectable `DaymarkTimeProvider` (wrapping `Clock` and `ZoneId`) so all date/time classification, overdue checks, and recurrence engines are 100% deterministic in unit tests.
- **`DatabaseModule` (`@Singleton`)**: Provides `DaymarkDatabase` (`DATABASE_VERSION = 2`) with explicit `Migration` objects (`MIGRATION_1_2`, never `fallbackToDestructiveMigration()`), all DAOs, and `DataStore<Preferences>`.
- **`RepositoryModule` (`@Singleton`)**: Binds pure Domain `Repository` interfaces (`TaskRepository`, `RecurrenceRepository`, `AnalyticsRepository`, `PreferencesRepository`, `BackupRepository`, `ReminderRepository`, `ProfileRepository`) to their Data implementations.
- **`PlatformModule` (`@Singleton`)**: Provides `AlarmScheduler`, `DaymarkNotificationManager`, `HapticFeedbackController`, `NotificationPermissionChecker`, and `NoOpCloudSyncGateway`.
- **`Worker` Injection**: Uses `@HiltWorker` and `HiltWorkerFactory` so `DailyRolloverMaintenanceWorker` receives analytics/rollover dependencies cleanly without invoking recurrence generation.

---

## 6. Repository Boundaries & ViewModel Responsibilities

- **Repository Boundaries**:
  - Repositories are the **only** components permitted to call Room DAOs or DataStore.
  - Multi-table mutations (e.g., completing an occurrence + writing `TaskEvent` + generating the next occurrence + updating `DailySnapshot`) execute inside a single Room `withTransaction` block inside the Repository.
  - Repositories expose `Flow<T>` for reactive reads and `suspend fun` for writes, running I/O on `AppDispatchers.IO`.
- **ViewModel Responsibilities**:
  - Inject Domain Use Cases and Read Repositories/Engines—never DAOs or `Context`.
  - Transform reactive Domain flows into immutable `@Immutable` `UiState` objects (`StateFlow`) using `stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ...)`.
  - Hold transient UI-only state (e.g., open modal ID, 4-stage `AddTaskScreen` pager state and validation errors).
  - Emit one-shot UI effects (e.g., Undo snackbar trigger, navigation completion) via `Channel` / `SharedFlow` or state flags.

---

## 7. Navigation Architecture & Design Integration

All 12 existing Stitch screens are translated natively to Jetpack Compose (zero WebViews) and connected via `DaymarkNavGraph`:

| # | Stitch Reference | Compose Screen | Navigation Access & Approved Corrections |
|---|---|---|---|
| 1 | `main_to_do_dashboard` | `DashboardScreen` | Start destination (`To-Do List` tab). **No Add Task button on dashboard or empty state.** Retains `Overdue`, `Today`, and `Completed` sections, `Today`/`Upcoming` chip switcher, Daily Progress card, Undo snackbar, and action/detail/reschedule/delete dialogs. |
| 2 | `add_task` | `AddTaskScreen` | `Add Task` bottom nav tab. **4-stage stacked, swipe-capable (`HorizontalPager`) flow**: (1) Title & Description, (2) Priority, (3) Date, Time & Recurrence, (4) Local Reminder & Save. Form state preserved across stages. |
| 3 | `edit_task` | `EditTaskScreen` | Entered from Task Actions / Detail / Upcoming cards. **Includes Recurrence and Local Reminder editing** in addition to Title, Description, Priority, and Schedule. |
| 4 | `upcoming_tasks` | `UpcomingTasksScreen` | `Upcoming` filter chip on Dashboard. Groups future tasks by date; supports early completion and editing. |
| 5 | `settings` | `SettingsScreen` | `Settings` bottom nav tab. Links to Profile, Daily Progress, Strict Tracking, Task Archive, Appearance, Notifications, Data Management, inline Haptic toggle, About `v2.4.0`. |
| 6 | `daily_progress_analytics` | `DailyProgressScreen` | Settings -> Daily Progress. Compose-rendered 7-day bar chart, today snapshot, weekly & monthly stats. |
| 7 | `strict_tracking` | `StrictTrackingScreen` | Settings -> Strict Tracking. On Time, Completed Late, Missed, Rescheduled totals and daily rate history. |
| 8 | `task_archive` | `TaskArchiveScreen` | Settings -> Task Archive. Restore or permanently delete archived tasks with confirmation dialog. |
| 9 | `appearance_settings` | `AppearanceSettingsScreen` | Settings -> Appearance. Supports **all 4 modes**: `Light`, `Dark`, `System Default`, `Black & White` (Monochrome). |
| 10 | `notification_settings` | `NotificationSettingsScreen` | Settings -> Notifications. Master toggle, permission/exact-alarm status guidance, default lead time, daily overdue summary time, sound/vibration, quick complete action. |
| 11 | `data_management_backup` | `DataManagementScreen` | Settings -> Data Management. Local-first status, SAF passphrase-encrypted `.daymark` Backup/Restore (`Replace` & `Safe Merge`), read-only `.csv` Export, disabled-by-default `Cloud Backup & Sync` placeholder toggle (`NoOpCloudSyncGateway`). |
| 12 | `personal_profile` | `PersonalProfileScreen` | Dashboard avatar or Settings profile card. Local avatar/photo URI, Display Name, Daily Task Target, offline privacy notice. |

**Bottom Navigation Bar:** Strictly 3 persistent destinations (`To-Do List`, `Add Task`, `Settings`), visible on top-level views (`Dashboard`, `Upcoming`, `Add Task`, `Settings`) and hidden on sub-screens (`Edit Task` and Settings sub-pages).

---

## 8. Offline-First & Android Platform Integration

- **Offline-First Invariant:** `AndroidManifest.xml` never declares `INTERNET` or `USE_EXACT_ALARM` permissions. Fonts (`Manrope`, `Source Sans 3`, `Fira Code` under SIL Open Font License 1.1) and vector icons are bundled locally in `app/src/main/res/font/` and APK drawable resources.
- **Database & Backup Security:** V1 uses standard app-sandboxed Room/SQLite (`daymark.db`, schema V2; no claim of SQLite encryption at rest). Portable `.daymark` backup files exported via Storage Access Framework are always encrypted using AES-256-GCM (128-bit tag), PBKDF2-HMAC-SHA256 (`>= 600,000` iterations), canonical 9-field AAD binding, and a user-controlled passphrase (minimum 12 characters on creation; non-empty check on restore). Plaintext JSON export is disallowed; read-only spreadsheet export uses RFC-4180 `.csv` with formula-prefix neutralization (`=`, `+`, `-`, `@`, and leading whitespace/control chars before formula prefixes).
- **Notifications (`POST_NOTIFICATIONS` on Android 13+ / API 33+):** Checked before scheduling; if denied, tasks and reminders remain saved in Room (`Reminder.scheduleState = PERMISSION_BLOCKED`) and Notification Settings displays an actionable prompt to grant permission.
- **Exact-Time Alarms (`AlarmManager`):**
  - Uses `setExactAndAllowWhileIdle()` when `AlarmManager.canScheduleExactAlarms()` is `true` (Android 12+ / API 31+ `SCHEDULE_EXACT_ALARM` user-granted or exempted).
  - If exact-alarm permission is not granted, degrades honestly to `setAndAllowWhileIdle()` (inexact window, `ReminderScheduleState.INEXACT_FALLBACK`) and surfaces an informational banner in Notification Settings rather than failing silently or claiming exactness.
- **Reboot, Timezone & Exact-Alarm Permission Recovery:** `BootCompletedReceiver` (`RECEIVE_BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`), `TimeChangeReceiver` (`ACTION_TIME_CHANGED`, `ACTION_TIMEZONE_CHANGED`, `ACTION_DATE_CHANGED`), and `ExactAlarmPermissionReceiver` (`ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED`) trigger immediate idempotent reconciliation from Room (updating overdue state, recurrence horizon, and `AlarmManager` schedules, plus draining any persisted `pending_obsolete_alarm_cancels`).
- **Battery Optimization / Doze:** `WorkManager` periodic job `DailyRolloverMaintenanceWorker` performs **analytics rollover and snapshot refresh only** as a deferrable safety net (never generates recurring occurrences and never claims exact-midnight execution). On app foreground (`MainActivity.onStart` -> `LaunchReconciliationUseCase`), Daymark always reconciles pending obsolete alarm cancels, overdue rollover, recurrence horizon, snapshots, and reminders immediately so UI state stays current even if OEM battery savers defer background work.

---

## 9. Future Optional Cloud Integration Boundary

Cloud backup and cross-device sync are **deferred** and strictly optional:
- A `CloudSyncGateway` interface (`suspend fun syncIfEnabled(): SyncResult`) lives in `core/sync/`, bound to `NoOpCloudSyncGateway` in v1.
- Core repositories never wait on, branch on, or require `CloudSyncGateway`.
- Enabling `Cloud Backup & Sync` in UI only toggles a DataStore flag and informs the user that optional online sync is reserved for a future extension.

---

## 10. Error Handling Strategy

- **Domain Validation Errors:** Returned synchronously/typed (e.g., `ValidationResult.InvalidTitle`, `BackupValidationError`) so ViewModels render inline field or dialog errors cleanly.
- **Database / I/O Failures:** Wrapped in `Result<T>` or `BackupOperationResult<T>` (`BackupError` / `DaymarkError`). Single-store Room mutations roll back atomically on exception. Because Room (`daymark.db`) and DataStore (`daymark_preferences.preferences_pb`) are separate stores without cross-store transactions, backup `Replace` persists pre-restore obsolete alarm targets in `pending_obsolete_alarm_cancels` before committing Room, reconciles DataStore/reminders afterward, and reports explicit partial-success outcomes (`roomRestored`, `preferencesRestored`, `remindersReconciled`) alongside startup cleanup of any leftover obsolete alarms if the process is killed mid-restore.
- **Platform Permission Denials:** Treated as recoverable states (`PERMISSION_BLOCKED`), never crashes.
