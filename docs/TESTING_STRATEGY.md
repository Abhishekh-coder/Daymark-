# Daymark — Testing Strategy & Verification Matrix

**Status:** Phases 0–9 Approved & Completed · Phase 10 Implemented (Pending Final Approval)  
**Frameworks:** JUnit 4, Kotlin Coroutines Test, Robolectric, Room Testing (`MigrationTestHelper`), WorkManager `TestListenableWorkerBuilder`, Jetpack Compose UI Test (`createComposeRule`, `createAndroidComposeRule`), AndroidX Test.

---

## 1. Test Pyramid & Scope by Layer

| Category | Target | Tools | Runs Where |
|---|---|---|---|
| **Unit Tests** | `PriorityEngine`, `TaskClassificationEngine`, `RecurrenceEngine`, `TrackingEngine`, `ProgressEngine`, `DateTime` helpers, `ViewModel`s | JUnit 4, `kotlinx-coroutines-test`, fake `Clock`/`ZoneId`, MockK | JVM (`src/test`) |
| **Repository Tests** | Transactional multi-entity writes, Undo rollback, Backup JSON serialization/validation | JUnit 4 + in-memory Room DB or Robolectric/Instrumentation | `src/test` / `src/androidTest` |
| **Room Database & Migration Tests** | `UNIQUE(seriesId, occurrenceDateLocal)`, FK cascades, queries, `Migration(v, v+1)` | `androidx.room:room-testing`, `MigrationTestHelper` | Instrumentation (`src/androidTest`) |
| **Background Worker Tests** | Analytics-only `DailyRolloverMaintenanceWorker` idempotency (no recurrence generation) | `TestListenableWorkerBuilder` / JobScheduler | Instrumentation (`src/androidTest`) |
| **Notification & Alarm Tests** | Trigger epoch math, permission-blocked fallback, `BootCompletedReceiver`, `TimeChangeReceiver`, `ExactAlarmPermissionReceiver`, `QuickCompleteNotificationReceiver` | JUnit + Robolectric + Instrumentation | `src/test` + `src/androidTest` |
| **Backup & Restore Tests** | Passphrase-encrypted AES-256-GCM envelope encryption/decryption, wrong-passphrase rejection, version validation, corrupt JSON rejection, duplicate/merge conflict handling, full replace restore | JUnit + In-memory Room + temp streams | `src/test` / `src/androidTest` |
| **Compose UI & Navigation Tests** | All 12 screens, 3-tab bottom bar, Dashboard absence of Add Task button, 4-stage Add Task swipe/state preservation | `createComposeRule()`, Compose Semantics | Instrumentation (`src/androidTest`) |
| **Offline Operation Tests** | Full CRUD, analytics, reminders, backup with airplane mode / no `INTERNET` permission | Manual + Instrumented offline suite | Device / Emulator |
| **Device Reboot & Regression Tests** | DB persistence across kill/reboot, alarm rescheduling after `BOOT_COMPLETED`, full phase regression suite | `adb` reboot simulation + Gradle `testDebugUnitTest` + `connectedDebugAndroidTest` | Device / Emulator |

---

## 2. Mandatory Test Scenarios & Measurable Acceptance Criteria

### Scenario 1: Completing a Daily Recurring Task
- **Setup:** Daily recurring `TaskSeries` (`interval = 1`, `startDateLocal = 2026-12-10`, `dueTimeLocal = 09:00`). Horizon generated through `2026-12-24`.
- **Action:** Complete `2026-12-10` occurrence at `2026-12-10T08:30` local time.
- **Expected Result:**
  - `2026-12-10` occurrence has `status = COMPLETED_ON_TIME` and `completedAtEpochMs != null`.
  - `TaskSeries.isActive` remains `true` and `RecurrenceRule.isEnabled` remains `true`.
  - `2026-12-11` occurrence remains `status = PENDING`.
  - `Reminder` for `2026-12-10` is `CANCELLED`; `Reminder` for `2026-12-11` remains `SCHEDULED`.
- **Acceptance Criteria:** 100% assertion pass; zero sibling occurrences mutated.

### Scenario 2: Missing a Recurring Task
- **Setup:** Daily recurring task scheduled for `2026-12-10` (`dueTimeLocal = 09:00`). Current clock advances to `2026-12-11T08:00`.
- **Action:** Run daily rollover / open Dashboard.
- **Expected Result:**
  - `2026-12-10` occurrence is **not deleted**; `status = MISSED`, `wasEverOverdue = true`, classified in **Overdue** section, and `MARKED_MISSED` `TaskEvent` is recorded once.
  - `2026-12-11` occurrence exists in **Today** section with `status = PENDING`.
- **Acceptance Criteria:** Missed count = 1, Dec 11 occurrence generated and actionable.

### Scenario 3: Preventing Duplicate Occurrences
- **Setup:** Active Daily/Weekly/Monthly rules (`TaskSeries` V2 `rootSeriesId` lineage).
- **Action:** Execute `GenerateHorizonOccurrencesUseCase()` 5 consecutive times on/across dates, verify production `TaskOccurrenceDao.insertAllIgnoreDuplicates(...)` ignores duplicate `(seriesId, occurrenceDateLocal)` and `(rootSeriesId, occurrenceDateLocal)` slots (`-1L` return), and verify raw `TaskOccurrenceDao.insert(...)` (`OnConflictStrategy.ABORT`) rejects duplicate slots.
- **Expected Result:**
  - Repository generation inserts missing occurrences cleanly once; repeated generation runs insert `0` rows.
  - DB `UNIQUE(seriesId, occurrenceDateLocal)` and `UNIQUE(rootSeriesId, occurrenceDateLocal)` enforce zero duplicates under both `insertAllIgnoreDuplicates` (production generation path) and `ABORT` `insert`.
- **Acceptance Criteria:** `COUNT(*)` for `(seriesId, occurrenceDateLocal)` and `(rootSeriesId, occurrenceDateLocal)` is strictly `<= 1`.

### Scenario 4: Editing a Recurring Series (All 3 Scopes)
- **Setup:** Daily series with completed `Dec 9`, pending `Dec 10`, pending `Dec 11..Dec 24`.
- **Action A ("This occurrence only" on `Dec 10`):** Change title to `"Custom Dec 10"`.
  - **Expected:** Only `Dec 10` updates (`isDetachedFromSeries = true`); `Dec 9` and `Dec 11+` keep original title.
- **Action B ("This and future" on `Dec 11`):** Change priority to `IMPORTANT_URGENT`.
  - **Expected:** Old rule closes at `endDateLocal = Dec 10`; `Dec 9` and `Dec 10` remain unchanged; new `TaskSeries` + `RecurrenceRule` starts `Dec 11` with new priority.
- **Action C ("Entire series"):** Change `dueTimeLocal` to `10:00`.
  - **Expected:** Uncompleted future non-detached occurrences update to `10:00`; completed `Dec 9` retains historical snapshot.
- **Acceptance Criteria:** Zero historical data loss; zero duplicate slots across split boundary.

### Scenario 5: Undoing Completion
- **Setup:** Overdue task (`2026-12-09`, `status = MISSED`) completed late at `2026-12-10T10:00`.
- **Action:** Invoke `UndoCompletionUseCase` within snackbar or Completed card.
- **Expected Result:**
  - `status` reverts to `MISSED` (or `PENDING` if not overdue), `completedAtEpochMs` becomes `null`, task moves back to **Overdue** (or **Today**), `UNDONE` `TaskEvent` is appended, and `DailySnapshot` decrements completed count.
- **Acceptance Criteria:** Pre-completion classification and counts match 100% after Undo.

### Scenario 6: Monthly Recurrence on Day 31
- **Setup:** Monthly rule with `dayOfMonth = 31`, `isLastDayOfMonth = false`, `startDateLocal = 2026-01-31`.
- **Action:** Evaluate candidate dates across 2026 (non-leap) and 2028 (leap) across Jan, Feb, Mar, Apr.
- **Expected Result:** Generates `2026-01-31`, `2026-02-28`, `2026-03-31`, `2026-04-30`, and `2028-02-29`.
- **Acceptance Criteria:** Zero `DateTimeException` throws; exact clamped dates verified.

### Scenario 7: Changing the Device Timezone
- **Setup:** Task due `2026-12-11` at `09:00` created in `America/New_York` (`UTC-5`). Device timezone switches to `Asia/Kolkata` (`UTC+5:30`).
- **Action:** Trigger `TimeChangeReceiver` / `ReconcileTimeChangeUseCase`.
- **Expected Result:**
  - `dueDateLocal` (`2026-12-11`) and `dueTimeLocal` (`09:00`) remain `09:00` local wall-clock time.
  - `Reminder.scheduledTriggerEpochMs` updates to `2026-12-11T09:00+05:30` minus lead time, and `AlarmManager` alarm is rescheduled.
- **Acceptance Criteria:** Reminder fires at `09:00` local in new timezone; classification matches new `ZonedDateTime.now(newZone)`.

### Scenario 8: Completing an Upcoming Task Early
- **Setup:** Task due `2026-12-12` (`today = 2026-12-10`).
- **Action:** Mark complete from `UpcomingTasksScreen` on `2026-12-10`.
- **Expected Result:**
  - Occurrence receives `status = COMPLETED_ON_TIME` and `completedAtEpochMs` on `2026-12-10`.
  - Disappears from `UpcomingTasksScreen`; does **not** inflate Today's pending/overdue counts prior to completion.
- **Acceptance Criteria:** Status is `COMPLETED_ON_TIME`; Undo restores it to `Upcoming`.

### Scenario 9: Restoring an Archived Task
- **Setup:** Completed task archived on `2026-12-08` (`preArchiveStatus = COMPLETED_ON_TIME`, `isArchived = true`), and an incomplete task archived on `2026-12-09` (`preArchiveStatus = MISSED`).
- **Action:** Restore both from `TaskArchiveScreen`.
- **Expected Result:**
  - `isArchived` becomes `false`, `status` restores to `preArchiveStatus`, `RESTORED` `TaskEvent` is logged, and incomplete overdue task reappears in Dashboard **Overdue** section.
- **Acceptance Criteria:** Historical `TaskEvent`s remain unbroken across archive -> restore.

### Scenario 10: Restoring a Backup After Reinstalling the App
- **Setup:** Export full state (tasks, recurring series, events, reminders, snapshots, preferences) to a passphrase-encrypted JSON backup via SAF (`AES-256-GCM`); uninstall/clear app data; fresh install.
- **Action:** Select exported backup via SAF in `DataManagementScreen` -> enter passphrase -> Restore.
- **Expected Result:**
  - Wrong passphrase, tampered AAD metadata, or corrupted payload is rejected cleanly without modifying Room or DataStore; valid passphrase decrypts and passes SHA-256 + lineage validation; all 6 Room tables restore atomically in `withTransaction`, DataStore preferences restore explicitly with partial-success reporting (`roomRestored`, `preferencesRestored`, `remindersReconciled`), obsolete pre-restore alarm targets are drained safely via `pending_obsolete_alarm_cancels`, active future reminders reschedule with `AlarmManager`, and `GenerateHorizonOccurrencesUseCase` reconciles the current horizon idempotently without duplicating restored occurrences.
- **Acceptance Criteria:** Task counts, strict tracking totals, profile name, and theme match pre-uninstall export 100%, and post-restore horizon reconciliation yields `0` duplicates.

---

## 3. Phase Gate Release Criteria

No phase may be marked complete until:
1. All new unit tests and existing regression unit tests execute and pass (`0` failures, `0` skipped assertions).
2. Applicable Room / Compose instrumentation tests compile and pass on an emulator or physical device (or explicit hardware/emulator unavailability is documented).
3. Offline-only operation is verified (zero network calls in core flows).

---

## 4. Phase 10 Hardware & Distribution Verification Log

- **Physical Device Tested:** `LAVA` / `LAVA LEX402` (`LEX402`, `Android 12` / API `31`, `arm64-v8a`, `720x1600`, `60.0 fps` => `16.67 ms` deadline, `low_power = 0`, `bundletool`-built `universal.apk`; device serial redacted from public documentation).
- **Physical Cold Start (Optimized `universal.apk`, 1 warmup + 5 runs):** Clean DB (`[status=verify]`) `1,095 ms` median / `1,157 ms` max; 120-task DB (`[status=speed-profile]`) `702 ms` median / `1,100 ms` max (**PASS**).
- **Physical 120-Task Sustained Scrolling (`3` runs post-warmup, `< 5%` target):**
  - *Before Compose optimization (`[status=speed-profile]`):* `28.70%`, `33.25%`, `27.17%` janky frames (`P50 = 28–29 ms`, `Slow UI thread = 96–125`).
  - *After Compose optimization (`[status=verify]`):* `1.90%`, `2.07%`, `1.88%` janky frames (`P50 = 15–16 ms`, `P90 = 20–32 ms`, `P99 = 32 ms`, `Slow UI thread = 7–9`).
  - *After Compose optimization (`[status=speed-profile]`):* `2.82%`, `2.18%`, `1.67%` janky frames (`P50 = 15–16 ms`, `P90 = 18–32 ms`, `P99 = 25–36 ms`, `Slow UI thread = 5–7`) (**PASS**).
- **Physical Functional & Full Regression Verification:** Airplane Mode Complete/Undo + vendor SAF 120-task export (`2,250.95 ms`) & inspect/restore (`2,246.03 ms` / `245.41 ms`), Doze `force-idle` + `JobScheduler` run, `118/118` JVM unit tests (`27` suites), and `25/25` `connectedDebugAndroidTest` on `LAVA LEX402` passed (`0` failures, `0` skipped; includes `DaymarkPhase1UiTest` 120-item scroll/complete/Undo/live-update test and `TimezoneChangeDeviceTest`, which had 1 transient NITZ timeout on an earlier run before passing isolated, paired, and full-suite runs).
- **Lint & Build Verification:** `lintDebug` (`0` errors), `lintRelease` (`0` errors, `49` warnings), `assembleRelease` & `bundleRelease` exit `0`.

---

## 5. v2.5.1 Verification Log (Current Baseline)

- **JVM & Robolectric Regression Suite (`.\gradlew.bat testDebugUnitTest`):** **220/220 passed** across **44 suites** (`0` failures, `0` skipped), including `UpdateDialogs` / `ReleaseNotesFormatterTest`, `Phase2CheckboxRestorationTest`, `EditTaskViewModelTest`, `Phase3LifecycleSemanticsTest`, and `Phase5NotificationReliabilityTest` (`19` tests covering `NotificationPostResult`, scheduled `AlarmManager` `1m/5m/15m` retry alarms, bounded `256`-entry guard, `REMINDER_RETRY_METADATA` cleanup, `OverdueSummaryReceiver`, and `ReminderReceiver` action/ID validation).
- **Build & Instrumentation Compilation:** `assembleDebug` and `compileDebugAndroidTestKotlin` passed (including `UpdateDialogsUiTest`, `Phase2TaskInteractionUiTest`, `Phase4TimePickerFlowUiTest`, `NotificationSettingsUiTest`, and `PermissionsAccessUiTest`).
- **R8 Release Build (`assembleRelease`):** Passed (`minifyReleaseWithR8`, `shrinkReleaseRes`, `lintVitalRelease` exit `0`). Verified `app-release.apk`: `com.daymark.app`, `versionCode = 250`, `versionName = 2.5.0`, non-debuggable, signed with release certificate SHA-256 `3607b7d6dbbad5d4b5616e8d53c426272396065d8780001113ae2c1ed489d807`; Room schema V2 (`2.json`) unchanged.
- **Lint Status:** `lintDebug` has `0` new errors and `1` pre-existing untouched error in `ProfileAvatar.kt:45` (`ProduceStateDoesNotAssignValue`).
- **Physical-Device / Hardware Status:** `adb devices -l` reported no connected device or emulator. On-device `androidTest` execution, `AlarmManager` Doze/OEM timing on OnePlus Nord 4, and live `NotificationManager.activeNotifications` behavior remain **NOT VERIFIED**.
