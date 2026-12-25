# Daymark — Engineering Implementation Roadmap

**Status:** Phases 0–9 Approved & Completed · Phase 10 Implemented (Pending Final Approval)  
**Execution Model:** Controlled phases; each phase ends with test execution, verification report, known-issues log, and explicit approval before advancing.

---

## Phase 0: Architecture Documentation & Requirement Freeze
- **Objective:** Audit existing Stitch package, freeze architecture, database schema, recurrence rules, lifecycle rules, testing matrix, and roadmap without starting application coding prematurely.
- **Components:** `docs/ARCHITECTURE.md`, `docs/DATABASE_SCHEMA.md`, `docs/RECURRENCE_RULES.md`, `docs/TASK_LIFECYCLE.md`, `docs/TESTING_STRATEGY.md`, `docs/IMPLEMENTATION_ROADMAP.md`.
- **Dependencies:** Pre-development audit report and approved product decisions.
- **Expected Deliverables:** Six mutually consistent engineering specification documents in `docs/`.
- **Tests:** Cross-document consistency verification checklist.
- **Acceptance Criteria:** All 6 documents cover every required section, schema/engine/test alignment verified, ambiguities surfaced.
- **Status:** **Approved & Completed** (Phase 0 frozen and updated per final Phase 0 decisions).

---

## Phase 1: Android Project Scaffolding & UI Foundation
- **Objective:** Establish native Kotlin + Jetpack Compose + Material 3 + Hilt project structure, navigation graph, theme system, reusable components, and all 12 screens as UI shells.
- **Components to Implement:** Gradle/KSP/Hilt setup; locally bundled OFL fonts (`Manrope`, `Source Sans 3`, `Fira Code` in `res/font/`); `DaymarkTheme` (Light, Dark, System, Black & White); `DaymarkBottomBar` (3 destinations); `DaymarkNavGraph` (12 routes); reusable task cards, priority selector, form controls, modals; 4-stage swipe-capable `AddTaskScreen` (`HorizontalPager` + `AddTaskViewModel` state preservation with multi-weekday & 1–31/last-day-of-month recurrence); `EditTaskScreen` with recurrence & reminder controls; Dashboard showing separate `Scheduled`, `Completed`, `Pending`, and `Overdue` metrics with no Add Task button/CTA.
- **Dependencies:** Phase 0 approval.
- **Expected Deliverables:** Compilable debug APK + all 12 Compose screens + `README.md`.
- **Unit Tests:** `AddTaskViewModelTest` (4-stage navigation & state preservation), `DaymarkDestinationsTest`, `DashboardViewModelTest`.
- **Integration / UI Tests:** `DaymarkPhase1UiTest` (Dashboard 3-section check, no empty-state Add Task CTA, 4-stage Add Task flow).
- **Acceptance Criteria:** Zero WebViews; `assembleDebug` and `testDebugUnitTest` pass cleanly.
- **Status:** **Approved & Completed.**

---

## Phase 2: Local Database & Repositories
- **Objective:** Implement Room SQLite persistence, DataStore preferences, and transactional repositories as the single source of truth.
- **Components to Implement:** `DaymarkDatabase` (`exportSchema = true`, explicit `Migration` support), 6 Room entities (`TaskSeriesEntity`, `TaskOccurrenceEntity`, `RecurrenceRuleEntity`, `TaskEventEntity`, `ReminderEntity`, `DailySnapshotEntity`), DAOs, `TypeConverter`s, `UserPreferencesRepository` (DataStore), `TaskRepositoryImpl`, `RecurrenceRepositoryImpl`, `DatabaseModule`, `RepositoryModule`.
- **Dependencies:** Phase 1.
- **Expected Deliverables:** Full Room + DataStore persistence layer wired via Hilt; zero UI direct DAO access.
- **Unit Tests:** Entity mapper tests, TypeConverter round-trip tests (LocalDate, LocalTime, enums, weekday bitmask).
- **Integration Tests:** In-memory Room DAO tests (`UNIQUE(seriesId, occurrenceDateLocal)`, FK cascades, transaction rollback) + `MigrationTestHelper` baseline schema verification.
- **Acceptance Criteria:** Task and preference data survive process death and app restart.
- **Status:** **Approved & Completed** (profile first-run default aligned to empty neutral state, V1 schema test verified).

---

## Phase 3: Core Task Management
- **Objective:** Connect Dashboard, Add Task, Edit Task, and Upcoming UI to Room repositories for immediate persistent CRUD, completion, undo, and rescheduling.
- **Components to Implement:** `CreateTaskUseCase`, `UpdateTaskUseCase`, `DeleteTaskUseCase`, `CompleteTaskUseCase`, `UndoCompletionUseCase`, `RescheduleTaskUseCase`; full `EditTaskScreen` parity (including recurrence & reminder fields); `PersonalProfileScreen` DataStore persistence.
- **Dependencies:** Phase 2.
- **Expected Deliverables:** End-to-end offline persistent task creation, editing, deletion, completion, snackbar/inline Undo, and rescheduling.
- **Unit Tests:** UseCase tests with fake clock/repositories covering create, edit, complete, undo, reschedule, delete.
- **Integration Tests:** Repository transaction + Compose UI flow tests verifying persistence across ViewModel recreation.
- **Acceptance Criteria:** All mutations persist immediately in SQLite; Undo restores exact pre-completion status.
- **Status:** **Approved & Completed.**

---

## Phase 4: Priority & Task Classification Engines
- **Objective:** Implement centralized, deterministic classification (`Overdue`, `Today`, `Upcoming`, `Completed`, `Archived`) and Eisenhower priority sorting.
- **Components to Implement:** `TaskClassificationEngine`, `PriorityEngine`, injectable `DaymarkTimeProvider` (`Clock` + `ZoneId`); connect `DashboardViewModel` and `UpcomingTasksViewModel` strictly to these engines.
- **Dependencies:** Phase 3.
- **Expected Deliverables:** Single source of classification truth; timed vs. all-day overdue rules enforced.
- **Unit Tests:** Exhaustive boundary tests (1 second before/after `dueTimeLocal`, all-day midnight rollover, Eisenhower ranks 1–4 sorting, early completion of upcoming tasks).
- **Integration Tests:** Dashboard & Upcoming UI tests verifying Overdue precedes Today and sections sort accurately.
- **Acceptance Criteria:** Zero duplicated classification logic in ViewModels or Composables.
- **Status:** **Approved & Completed.**

---

## Phase 5: Recurrence Engine
- **Objective:** Implement independent recurring series/rules and idempotent bounded-horizon occurrence generation.
- **Components Implemented:** `RecurrenceEngine` (Daily, Weekly multi-weekday bitmask, Monthly 1–31 & last-day-of-month clamping), `GenerateHorizonOccurrencesUseCase`, `EditRecurringSeriesUseCase` (3 edit scopes with root lineage splitting), `LaunchReconciliationUseCase` foreground/system-receiver horizon hook, and Room V2 `MIGRATION_1_2` (`rootSeriesId` lineage uniqueness; periodic `RecurrenceHorizonWorker` explicitly disallowed and removed).
- **Dependencies:** Phase 4.
- **Delivered:** Deterministic recurring task creation, completion, miss handling, and lineage-safe series splitting.
- **Unit Tests:** Scenarios 1–6 from `TESTING_STRATEGY.md` (daily completion, missed occurrence non-blocking, duplicate prevention, 3 edit scopes, monthly day 31 & leap year, undo).
- **Integration Tests:** Room `UNIQUE` constraint & `MIGRATION_1_2` tests + beyond-horizon split-lineage idempotency tests.
- **Acceptance Criteria:** Repeating horizon generation `N` times produces `0` duplicates; completing one occurrence leaves series active; split segments never duplicate historical slots.
- **Status:** **Approved & Completed** (including V2 migration & `rootSeriesId` lineage correction).

---

## Phase 6: Notifications & Haptic Feedback
- **Objective:** Implement native offline local reminders (`AlarmManager` + `NotificationManager`), permission handling, reboot/timezone recovery, and preference-aware haptics.
- **Components to Implement:** `NotificationChannels`, `AlarmScheduler` (`canScheduleExactAlarms()` check + honest inexact fallback), `ReminderReceiver`, `QuickCompleteNotificationReceiver`, `BootCompletedReceiver`, `TimeChangeReceiver`, `NotificationSettingsScreen` permission status cards, `HapticFeedbackController`.
- **Dependencies:** Phase 5.
- **Expected Deliverables:** Reliable local reminders (lead-time + daily overdue summary), Quick Complete notification action, reboot/timezone recovery, optional haptic feedback on complete/undo/save.
- **Unit Tests:** Trigger epoch calculation across lead times, DST spring-forward/fall-back, timezone shifts (Scenario 7), haptic preference gating.
- **Integration Tests:** Receiver -> UseCase -> DB reconciliation tests and `NotificationSettingsScreen` permission state UI tests.
- **Acceptance Criteria:** Core reminders operate with zero network connectivity; permission denials degrade gracefully without crashes.
- **Status:** **Approved & Completed** (including `ExactAlarmPermissionReceiver` and Android 16 emulator verification).

---

## Phase 7: Productivity Analytics & Strict Tracking
- **Objective:** Implement historical accountability tracking, daily rollover snapshot materialization, and real charts/metrics on `DailyProgressScreen` and `StrictTrackingScreen`.
- **Components to Implement:** `TrackingEngine`, `ProgressEngine`, `DailyRolloverMaintenanceWorker`, `AnalyticsRepositoryImpl` reading `TaskEvent` + `DailySnapshot`.
- **Dependencies:** Phase 6.
- **Expected Deliverables:** Accurate live metrics for Scheduled, Completed, Pending, On Time, Completed Late, Missed, Rescheduled, 7-day bar chart, and weekly/monthly summaries.
- **Unit Tests:** Analytics math (excluding future recurring occurrences from Today's scheduled count, preserving missed deadlines at midnight, late vs. on-time classification).
- **Integration Tests:** Multi-day `DailySnapshot` DAO + `DailyProgressScreen`/`StrictTrackingScreen` UI tests.
- **Acceptance Criteria:** Missed tasks are never deleted at midnight; archiving a completed task does not erase historical stats.
- **Status:** **Approved & Completed** (including schedule-window identity accounting & archive semantics).

---

## Phase 8: Archive, Backup & Restore
- **Objective:** Implement full Task Archive workflows and passphrase-encrypted (`AES-256-GCM`) portable backup/restore/export/import via Android Storage Access Framework (SAF).
- **Components Implemented:** `ArchiveTaskUseCase`, `RestoreTaskUseCase`, `DeleteTaskUseCase`, `BackupCryptoManager` (`PBKDF2WithHmacSHA256` 600,000 iterations + AES-256-GCM + canonical 9-field AAD), `BackupSerializer` (`schemaVersion = 1`, `dbSchemaVersion = 2`, SHA-256), `BackupValidator` (non-FK `rootSeriesId` lineage), `BackupRepositoryImpl` (Replace & root-first two-pass Safe Merge), `pending_obsolete_alarm_cancels` DataStore recovery queue, SAF file pickers in `DataManagementScreen`, RFC-4180 CSV exporter with formula neutralization, `NoOpCloudSyncGateway` boundary.
- **Dependencies:** Phase 7.
- **Expected Deliverables:** Working Task Archive (`Restore` / `Delete Permanently`) and passphrase-encrypted SAF Backup/Restore + Export/Import.
- **Unit Tests:** Passphrase encryption/decryption & wrong-passphrase rejection, backup schema validation, corrupt JSON rejection, duplicate/merge conflict handling, archive pre-state restoration (Scenarios 9 & 10).
- **Integration Tests:** End-to-end Room DB export -> wipe -> import -> verification test.
- **Acceptance Criteria:** Reinstall/wipe + restore recovers 100% of tasks, series, events, snapshots, reminders, and preferences offline.
- **Status:** **Approved & Completed** (including real SAF E2E verification and stale-alarm recovery).

---

## Phase 9: Integration, Release Hardening, Minified Verification & Documentation Synchronization
- **Objective:** Execute full 10-scenario and 12-screen regression coverage, R8 minification & resource shrinking hardening, signed non-debuggable minified APK verification on Android 16 (`Pixel_8`, API 36) and Android 8.0 (`Daymark_API26`, API 26), quantitative performance benchmarking, security audit, and 7-document synchronization.
- **Components Implemented:** Scenario 1/3/7/8/10 & 12-screen regression suites, `Api26CryptoCompatibilityDeviceTest`, `DaymarkApplication` off-main-thread WorkManager/reminder startup, lazy `AddTaskViewModel` nav scoping, `DashboardViewModel` `Dispatchers.Default` projection, RFC-2898 `Mac("HmacSHA256")` PBKDF2 + single-derive preview→restore handoff, monotonic `PerfTrace` stage instrumentation, `isMinifyEnabled = true` + `isShrinkResources = true` release configuration, signed minified release APK verification (`versionCode = 1`, `versionName = 2.4.0`, `minSdk = 26`, `targetSdk = 35`), API 26 <-> API 36 SAF backup interoperability, security audit, and 7-document synchronization.
- **Dependencies:** Phase 8.
- **Verification Summary:** `117/117` JVM unit tests (`27` suites), `24/24` `Pixel_8` (API 36) instrumentation tests, `3/3` targeted `Daymark_API26` (API 26) crypto/backup instrumentation tests; `0` lint errors (`69` debug / `49` release warnings); warmed cold start median `961 ms` / max `1,111 ms` (`5,641 ms` post-`pm clear`, `2,644 ms` post-reinstall); 120-task `.daymark` backup create E2E median `1,193.51 ms` / max `1,609.42 ms`. Physical-device scrolling remains **NOT VERIFIED** (no physical device connected).
- **Status:** **Approved & Completed.**

---

## Phase 10: V1 Distribution Readiness & Physical-Device Validation
- **Objective:** Complete production external release signing, signed `.apk` / `bundletool`-validated `.aab` + `universal.apk` packaging, Baseline Profile inspection, pre-distribution privacy/manifest/dependency audit (`docs/DISTRIBUTION_AND_PRIVACY_AUDIT.md`), and physical-device scrolling/functional acceptance testing.
- **Components Implemented:** External keystore (`daymark_upload`) + `DAYMARK_KEYSTORE_*` env / `local.properties` signing; root `.gitignore`; `bundletool-all-1.18.3.jar validate` + `build-apks --mode=universal` (`universal.apk` `2,479,648` B); Compose scrolling optimization (`@Immutable DashboardTaskCardModel` with precomputed date/time labels on `Dispatchers.Default`, `DashboardUiState.findTaskById`, `LazyColumn` stable `key` + `contentType`, single-pass `CompactTagWrapRow`, lightweight `TaskCard` / `CompletedTaskCard` / `PriorityBadge`); `docs/DISTRIBUTION_AND_PRIVACY_AUDIT.md`.
- **Verified Results (`LAVA LEX402`, Android 12 / API 31, `arm64-v8a`, `60.0 fps` => `16.67 ms` deadline):**
  - 120-task sustained scrolling dropped from `28.70% / 33.25% / 27.17%` (`Slow UI thread = 98 / 125 / 96`) to **`1.90% / 2.07% / 1.88%`** (`[status=verify]`, `Slow UI thread = 9 / 7 / 8`) and **`2.82% / 2.18% / 1.67%`** (`[status=speed-profile]`, `Slow UI thread = 6 / 5 / 7`, **PASS `< 5%` target**).
  - Clean DB cold start median `1,095 ms` / max `1,157 ms`; 120-task cold start median `702 ms` / max `1,100 ms` (`[status=speed-profile]`).
  - `118/118` JVM unit tests (`27` suites), `25/25` `LAVA LEX402` instrumentation tests, `0` lint errors, `assembleRelease` & `bundleRelease` exit `0`.
- **Status:** **Approved & Completed** (Play Console Data Safety / Privacy Policy / `SCHEDULE_EXACT_ALARM` store declarations remain publisher-side pre-submission tasks).

---

## v2.5.1 Stabilization & Notification Reliability (Phases 1–6)
- **Phase 1 — Update Dialog Redesign:** Markdown release-notes formatting (`ReleaseNotesFormatter`), balanced `UpdateDialogs` actions. **Approved & Completed.**
- **Phase 2 — Task Editing & Interaction UX:** `EditTaskScreen` / `TaskActionsModalHost` improvements, checkbox `Complete ↔ Restore` interaction, and test isolation fixes. **Approved & Completed.**
- **Phase 3 — Task Lifecycle Semantics:** Separated same-day `Late` (past `endTimeLocal` on `dueDateLocal == today`) from next-day `Overdue`, `detectPrematureSameDayMissed` healing with `MARKED_MISSED` evidence and disqualifying-event guards, and Daily Pending Tasks Reminder. **Approved & Completed.**
- **Phase 4 — Start/End Time Picker UX:** Continuous Start → End time picker chaining without overwriting existing End Time. **Approved & Completed.**
- **Phase 5 — Notification Reliability & Permission Hub:** `NotificationPostResult`, `PermissionsAccessScreen` (`ON_RESUME` refresh, OnePlus/OxygenOS guidance, intent fallbacks), `Send Test Notification`, scheduled `AlarmManager` `POST_FAILED` retry alarms (`1m / 5m / 15m`, max 3 retries; `setAndAllowWhileIdle` fallback subject to Doze/OEM deferral), DataStore `REMINDER_RETRY_METADATA` cleanup, bounded `inFlightGuardKeys` / `recentPostedGuardKeys` (`256`), `setOnlyAlertOnce(true)`, and strict `ReminderReceiver` action/ID validation. **Approved & Completed.**
- **Phase 6 — Final Verification & Documentation Sync:** `220/220` JVM tests (`44` suites, `0` failed, `0` skipped), `assembleDebug`, `compileDebugAndroidTestKotlin`, and signed R8-minified `assembleRelease` (`versionCode = 250`, `versionName = 2.5.0`, certificate SHA-256 `3607b7d6dbbad5d4b5616e8d53c426272396065d8780001113ae2c1ed489d807`, Room V2 preserved). Physical-device verification remains **NOT VERIFIED** (no device attached). **Implemented — Pending Final Approval & Version Bump Authorization.**
