# Daymark — Room Database & Persistence Schema

**Status:** Phases 0–9 Approved & Completed  
**Database Engine:** Standard Room 2.6+ over SQLite (V2 — `MIGRATION_1_2` implemented; not encrypted at rest)  
**Portable Backup Security:** AES-256-GCM encrypted `.daymark` files with user-controlled passphrase (`>= 12` chars on create; `PBKDF2WithHmacSHA256`, `600,000` iterations, 9-field canonical AAD) + RFC-4180 CSV export  
**Preferences Engine:** Jetpack DataStore (Preferences)

---

## 1. Design Evaluation: Entities & Non-Redundancy

To support **one-time tasks**, **independent recurring task occurrences**, **immutable strict-tracking audit history**, **undo completion**, and **local reminders** without conflating templates with daily instances, Daymark separates **Series/Rule definition** from **Task Occurrence instances**:

| Entity | Necessity & Responsibility |
|---|---|
| `TaskSeries` | Owns the shared definition (title, description, priority, default times, reminder lead time, active flag) for a **recurring** task series. **One-time tasks do NOT create a `TaskSeries` row**, avoiding redundant 1:1 boilerplate rows. |
| `RecurrenceRule` | Stores the recurrence schedule (`DAILY`, `WEEKLY` multi-day bitmask, `MONTHLY` 1–31 or last-day-of-month, interval, start/end dates, enabled flag, generation watermark) linked 1:1 to `TaskSeries`. Kept distinct from `TaskSeries` so schedule edits/splits and rule queries stay cleanly normalized. |
| `TaskOccurrence` | Represents every individual task item shown in Dashboard, Upcoming, and Archive—whether one-time (`seriesId = NULL`) or generated from a recurring series (`seriesId != NULL`). Holds its own identity, scheduled date/times, status (`PENDING`, `COMPLETED_ON_TIME`, `COMPLETED_LATE`, `MISSED`), completion timestamp, and archive state. |
| `TaskEvent` | Append-only lifecycle event log (`CREATED`, `EDITED`, `COMPLETED_ON_TIME`, `COMPLETED_LATE`, `UNDONE`, `RESCHEDULED`, `MARKED_MISSED`, `ARCHIVED`, `RESTORED`) storing serialized state deltas for **Undo** and **Strict Tracking**. |
| `Reminder` | Stores per-occurrence local reminder configuration, computed trigger epoch, Android `AlarmManager` request code, and scheduling state (`UNSCHEDULED`, `SCHEDULED`, `FIRED`, `CANCELLED`, `PERMISSION_BLOCKED`). Separated from `TaskOccurrence` so alarm reconciliation and permission-blocked retries do not lock/rewrite task rows unnecessarily. |
| `DailySnapshot` | Materialized daily productivity summary keyed by `LocalDate` (`dateLocal`) for fast rendering of 7-day, weekly, and monthly charts without scanning all historical `TaskEvent` rows on every frame. |

> **Why not merge `TaskSeries` and `RecurrenceRule`?** Keeping `TaskSeries` (task content/defaults) separate from `RecurrenceRule` (calendar rule + `generatedThroughDateLocal`) cleanly supports "Edit this occurrence only" (detaches `TaskOccurrence`) vs. "Edit this and future occurrences" (closes old `RecurrenceRule.endDateLocal` and spawns a new `TaskSeries` + `RecurrenceRule` from the cutoff date) without losing history of past occurrences.

---

## 2. Entity Relationship Diagram

```mermaid
erDiagram
    TASK_SERIES ||--|| RECURRENCE_RULE : "has schedule (1:1)"
    TASK_SERIES ||--o{ TASK_OCCURRENCE : "generates (0..N, nullable FK)"
    TASK_OCCURRENCE ||--o{ TASK_EVENT : "records history (1..N)"
    TASK_OCCURRENCE ||--o| REMINDER : "has reminder (0..1)"
    DAILY_SNAPSHOT {
        string dateLocal PK
        int scheduledCount
        int completedOnTimeCount
        int completedLateCount
        int missedCount
        int rescheduledCount
        int pendingEndOfDayCount
        float completionRatePercent
        long computedAtEpochMs
    }
```

---

## 3. Room Kotlin Models & SQLite Table Definitions (Schema Version 2)

> **Implemented State:** Schema V1 and V2 JSON snapshots reside under `app/schemas/com.daymark.app.data.local.database.DaymarkDatabase/` (`DATABASE_VERSION = 2` via `MIGRATION_1_2`).

### 3.1 `TaskSeries`

```kotlin
@Entity(
    tableName = "task_series",
    indices = [Index(value = ["rootSeriesId"])],
)
data class TaskSeriesEntity(
    @PrimaryKey val id: String,
    val rootSeriesId: String = id,
    val title: String,
    val description: String,
    val priority: EisenhowerPriority,
    val startTimeLocal: LocalTime?,
    val endTimeLocal: LocalTime?,
    val dueTimeLocal: LocalTime?,
    val reminderLeadTime: ReminderLeadTime,
    val isActive: Boolean,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)
```

```sql
CREATE TABLE task_series (
    id TEXT NOT NULL PRIMARY KEY,
    rootSeriesId TEXT NOT NULL,
    title TEXT NOT NULL,
    description TEXT NOT NULL,
    priority TEXT NOT NULL,
    startTimeLocal TEXT,
    endTimeLocal TEXT,
    dueTimeLocal TEXT,
    reminderLeadTime TEXT NOT NULL,
    isActive INTEGER NOT NULL,
    createdAtEpochMs INTEGER NOT NULL,
    updatedAtEpochMs INTEGER NOT NULL
);
CREATE INDEX index_task_series_rootSeriesId ON task_series(rootSeriesId);
```

### 3.2 `RecurrenceRule`

```kotlin
@Entity(
    tableName = "recurrence_rules",
    foreignKeys = [
        ForeignKey(
            entity = TaskSeriesEntity::class,
            parentColumns = ["id"],
            childColumns = ["seriesId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["seriesId"], unique = true),
        Index(value = ["isEnabled", "startDateLocal", "endDateLocal"]),
    ],
)
data class RecurrenceRuleEntity(
    @PrimaryKey val id: String,
    val seriesId: String,
    val frequency: RecurrenceFrequency, // DAILY | WEEKLY | MONTHLY
    val interval: Int,                  // >= 1
    val weekdaysMask: Int,              // Bitmask: Mon=1, Tue=2, Wed=4, Thu=8, Fri=16, Sat=32, Sun=64
    val dayOfMonth: Int?,               // 1..31 for MONTHLY when isLastDayOfMonth == false
    val isLastDayOfMonth: Boolean,      // true => clamp to lengthOfMonth()
    val startDateLocal: LocalDate,
    val endDateLocal: LocalDate?,
    val isEnabled: Boolean,
    val generatedThroughDateLocal: LocalDate?,
    val updatedAtEpochMs: Long,
)
```

```sql
CREATE TABLE recurrence_rules (
    id TEXT NOT NULL PRIMARY KEY,
    seriesId TEXT NOT NULL,
    frequency TEXT NOT NULL,
    interval INTEGER NOT NULL,
    weekdaysMask INTEGER NOT NULL,
    dayOfMonth INTEGER,
    isLastDayOfMonth INTEGER NOT NULL,
    startDateLocal TEXT NOT NULL,
    endDateLocal TEXT,
    isEnabled INTEGER NOT NULL,
    generatedThroughDateLocal TEXT,
    updatedAtEpochMs INTEGER NOT NULL,
    FOREIGN KEY (seriesId) REFERENCES task_series(id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX idx_recurrence_rules_series_id ON recurrence_rules(seriesId);
CREATE INDEX idx_recurrence_rules_active_range ON recurrence_rules(isEnabled, startDateLocal, endDateLocal);
```

### 3.3 `TaskOccurrence`

```kotlin
@Entity(
    tableName = "task_occurrences",
    foreignKeys = [
        ForeignKey(
            entity = TaskSeriesEntity::class,
            parentColumns = ["id"],
            childColumns = ["seriesId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["seriesId", "occurrenceDateLocal"], unique = true),
        Index(value = ["rootSeriesId", "occurrenceDateLocal"], unique = true),
        Index(value = ["dueDateLocal", "isArchived", "status"]),
        Index(value = ["isArchived", "status"]),
    ],
)
data class TaskOccurrenceEntity(
    @PrimaryKey val id: String,
    val seriesId: String?,                  // NULL for one-time tasks
    val rootSeriesId: String?,              // Lineage root ID (NOT a foreign key; NULL for one-time tasks)
    val occurrenceDateLocal: LocalDate?,    // Non-null when recurring; immutable series/lineage slot key
    val title: String,
    val description: String,
    val priority: EisenhowerPriority,
    val dueDateLocal: LocalDate,            // May differ from occurrenceDateLocal if rescheduled
    val startTimeLocal: LocalTime?,
    val endTimeLocal: LocalTime?,
    val dueTimeLocal: LocalTime?,
    val status: OccurrenceStatus,           // PENDING | COMPLETED_ON_TIME | COMPLETED_LATE | MISSED
    val isArchived: Boolean,
    val archivedAtEpochMs: Long?,
    val preArchiveStatus: OccurrenceStatus?,
    val isDetachedFromSeries: Boolean,
    val wasEverOverdue: Boolean,
    val completedAtEpochMs: Long?,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)
```

> **Duplicate Prevention Invariant:** In SQLite, `NULL` values in `UNIQUE(seriesId, occurrenceDateLocal)` and `UNIQUE(rootSeriesId, occurrenceDateLocal)` are treated as distinct, so multiple one-time tasks (`seriesId IS NULL`, `rootSeriesId IS NULL`) never conflict, while duplicate occurrences for either a `(seriesId, occurrenceDateLocal)` or a split/detached lineage slot `(rootSeriesId, occurrenceDateLocal)` are rejected at the database level. Note that `rootSeriesId` is lineage metadata, not a foreign key, so historical lineage slots remain protected even if an ancestor `TaskSeries` row was deleted.

```sql
CREATE TABLE task_occurrences (
    id TEXT NOT NULL PRIMARY KEY,
    seriesId TEXT,
    rootSeriesId TEXT,
    occurrenceDateLocal TEXT,
    title TEXT NOT NULL,
    description TEXT NOT NULL,
    priority TEXT NOT NULL,
    dueDateLocal TEXT NOT NULL,
    startTimeLocal TEXT,
    endTimeLocal TEXT,
    dueTimeLocal TEXT,
    status TEXT NOT NULL,
    isArchived INTEGER NOT NULL,
    archivedAtEpochMs INTEGER,
    preArchiveStatus TEXT,
    isDetachedFromSeries INTEGER NOT NULL,
    wasEverOverdue INTEGER NOT NULL,
    completedAtEpochMs INTEGER,
    createdAtEpochMs INTEGER NOT NULL,
    updatedAtEpochMs INTEGER NOT NULL,
    FOREIGN KEY (seriesId) REFERENCES task_series(id) ON DELETE SET NULL
);
CREATE UNIQUE INDEX idx_occurrences_series_slot ON task_occurrences(seriesId, occurrenceDateLocal);
CREATE UNIQUE INDEX idx_occurrences_root_slot ON task_occurrences(rootSeriesId, occurrenceDateLocal);
CREATE INDEX idx_occurrences_due_status ON task_occurrences(dueDateLocal, isArchived, status);
CREATE INDEX idx_occurrences_archive_status ON task_occurrences(isArchived, status);
```

### 3.4 `TaskEvent`

```kotlin
@Entity(
    tableName = "task_events",
    foreignKeys = [
        ForeignKey(
            entity = TaskOccurrenceEntity::class,
            parentColumns = ["id"],
            childColumns = ["occurrenceId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["occurrenceId", "occurredAtEpochMs"]),
        Index(value = ["localDateKey", "eventType"]),
    ],
)
data class TaskEventEntity(
    @PrimaryKey val id: String,
    val occurrenceId: String,
    val seriesId: String?,
    val eventType: TaskEventType,
    val previousStateJson: String?,
    val newStateJson: String?,
    val localDateKey: LocalDate,
    val occurredAtEpochMs: Long,
)
```

```sql
CREATE TABLE task_events (
    id TEXT NOT NULL PRIMARY KEY,
    occurrenceId TEXT NOT NULL,
    seriesId TEXT,
    eventType TEXT NOT NULL,
    previousStateJson TEXT,
    newStateJson TEXT,
    localDateKey TEXT NOT NULL,
    occurredAtEpochMs INTEGER NOT NULL,
    FOREIGN KEY (occurrenceId) REFERENCES task_occurrences(id) ON DELETE CASCADE
);
CREATE INDEX idx_task_events_occurrence_time ON task_events(occurrenceId, occurredAtEpochMs);
CREATE INDEX idx_task_events_date_type ON task_events(localDateKey, eventType);
```

### 3.5 `Reminder`

```kotlin
@Entity(
    tableName = "reminders",
    foreignKeys = [
        ForeignKey(
            entity = TaskOccurrenceEntity::class,
            parentColumns = ["id"],
            childColumns = ["occurrenceId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["occurrenceId"], unique = true),
        Index(value = ["scheduleState", "scheduledTriggerEpochMs"]),
    ],
)
data class ReminderEntity(
    @PrimaryKey val id: String,
    val occurrenceId: String,
    val leadTimeType: ReminderLeadTime,
    val isEnabled: Boolean,
    val scheduledTriggerEpochMs: Long?,
    val alarmRequestCode: Int,
    val scheduleState: ReminderScheduleState, // UNSCHEDULED | SCHEDULED | FIRED | CANCELLED | PERMISSION_BLOCKED
    val updatedAtEpochMs: Long,
)
```

### 3.6 `DailySnapshot`

```kotlin
@Entity(tableName = "daily_snapshots")
data class DailySnapshotEntity(
    @PrimaryKey val dateLocal: LocalDate,
    val scheduledCount: Int,
    val completedOnTimeCount: Int,
    val completedLateCount: Int,
    val missedCount: Int,
    val rescheduledCount: Int,
    val pendingEndOfDayCount: Int,
    val completionRatePercent: Float,
    val computedAtEpochMs: Long,
)
```

---

## 4. Date/Time Storage & TypeConverters

- **Calendar Dates & Clock Times** (`LocalDate`, `LocalTime`): Stored as ISO-8601 strings (`YYYY-MM-DD`, `HH:mm:ss`) because a user's intention ("Due Dec 14 at 09:00") is anchored to wall-clock local time regardless of timezone travel.
- **Audit Instants & Alarm Triggers** (`*EpochMs`): Stored as UTC `Long` milliseconds since epoch so event ordering and `AlarmManager` triggers are unambiguous across timezone shifts.

---

## 5. User Preferences & Local Profile (Jetpack DataStore)

Stored in `daymark_preferences.preferences_pb` (outside SQLite tables, yet included in JSON backups):

| Key | Type | Default | Used By |
|---|---|---|---|
| `theme_mode` | String (`ThemeMode`) | `SYSTEM` | `AppearanceSettingsScreen`, `DaymarkTheme` |
| `haptics_enabled` | Boolean | `true` | `SettingsScreen`, `HapticFeedbackController` |
| `notifications_enabled` | Boolean | `true` | `NotificationSettingsScreen`, `AlarmScheduler` |
| `default_lead_time` | String (`ReminderLeadTime`) | `FIFTEEN_MINUTES` | `AddTaskScreen`, `NotificationSettingsScreen` |
| `overdue_summary_time` | String (`HH:mm`) | `"08:30"` | `NotificationSettingsScreen`, Daily Overdue Summary alarm |
| `sound_and_vibration` | Boolean | `true` | Notification channel / builder configuration |
| `quick_complete_action` | Boolean | `true` | Notification action button visibility |
| `profile_display_name` | String | `""` (neutral first-run) | `DashboardScreen`, `SettingsScreen`, `PersonalProfileScreen` |
| `profile_photo_uri` | String? | `null` | `PersonalProfileScreen` (local `ACTION_OPEN_DOCUMENT` persisted URI) |
| `daily_task_target` | Int | `6` | `PersonalProfileScreen`, `DailyProgressScreen` reference |
| `cloud_sync_enabled` | Boolean | `false` | `DataManagementScreen` (reserved future extension; `NoOpCloudSyncGateway`) |
| `pending_obsolete_alarm_cancels` | StringSet (`"<requestCode>\|<occurrenceId>"`) | Empty set | Durable pre-Replace queue of obsolete `AlarmManager` targets drained on restore & startup |

---

## 6. Cascade Behavior, Transactions & Migrations

- **Cascades & Event History Preservation:**
  - **Ordinary Lifecycle Operations Preserve History:** Task edits, completions, undo operations, reschedules, archiving, and restoring append new `TaskEvent` rows and **never overwrite or delete existing `TaskEvent` history**.
  - **Archiving:** Sets `isArchived = true` on `TaskOccurrence` and cancels active `Reminder` alarms **without deleting `TaskEvent` or `DailySnapshot` records**.
  - **Series Deletion:** Deleting a `TaskSeries` cascades to its `RecurrenceRule` (`CASCADE`), while already-created `TaskOccurrence` rows keep their history with `seriesId = NULL` (`SET_NULL`) unless explicitly deleted by the user.
  - **Permanent Deletion (Intentional Cascade):** Permanently deleting a `TaskOccurrence` intentionally removes its associated `TaskEvent` and `Reminder` rows via `ON DELETE CASCADE`, while already-materialized `DailySnapshot` records remain preserved unless the user explicitly resets data.
- **Atomic Transactions (`withTransaction`)**:
  - `createOneTimeTask` / `createRecurringSeries`: inserts `TaskSeries` + `RecurrenceRule` + initial `TaskOccurrence`(s) + `Reminder` + `CREATED` `TaskEvent` atomically.
  - `completeOccurrence`: updates `TaskOccurrence` + cancels `Reminder` + writes `COMPLETED_*` `TaskEvent` + updates `DailySnapshot` + (if recurring) idempotently ensures next horizon occurrence.
  - `undoCompletion`: reads latest `COMPLETED_*` `TaskEvent`, restores `TaskOccurrence`, restores `Reminder` if future, writes `UNDONE` `TaskEvent`, and updates `DailySnapshot`.
  - `restoreBackup`: validates schema/version/lineage/SHA-256 first, then clears/replaces or merges Room tables inside one Room `withTransaction` block. Room and DataStore cannot share a single cross-store transaction; therefore, Replace persists pre-restore obsolete alarm targets in `pending_obsolete_alarm_cancels` prior to committing Room, updates DataStore preferences afterward, cancels obsolete alarms and drains `pending_obsolete_alarm_cancels`, reconciles reminders, and returns explicit per-step status (`roomRestored`, `preferencesRestored`, `remindersReconciled`).
- **Migration Strategy:**
  - `Room.databaseBuilder(..., DaymarkDatabase::class.java, "daymark.db")` with `DATABASE_VERSION = 2`, `exportSchema = true` (V1 and V2 JSON schemas exported under `app/schemas/`).
  - Explicit `MIGRATION_1_2` upgrades V1 databases safely (`rootSeriesId` added and backfilled on `task_series` and `task_occurrences`, keeping one-time `rootSeriesId` null and preserving all records/events/reminders) and is verified with `MigrationTestHelper`.
  - `fallbackToDestructiveMigration()` is **strictly prohibited**.

---

## 7. Backup Representation (Passphrase-Encrypted `.daymark` & Read-Only `.csv`)

Local backups exported via Android Storage Access Framework (`.daymark`) use a versioned JSON payload (`schemaVersion = 1`, `dbSchemaVersion = 2`) encrypted with **AES-256-GCM** (128-bit authentication tag) using a 256-bit key derived from a **user-controlled passphrase** (minimum 12 characters at creation; non-empty check on restore) via RFC-2898 `PBKDF2WithHmacSHA256` (`600,000` iterations via `Mac("HmacSHA256")` / Conscrypt BoringSSL, 16-byte random salt, 12-byte random IV), binding all 9 canonical header metadata fields as GCM AAD (`format=...`). Verified UI inspection sessions avoid redundant re-derivation on confirm (`restoreVerifiedBackup`), while direct `restoreEncryptedBackup` calls always decrypt and validate independently. Plaintext JSON export is not offered; read-only spreadsheet export writes RFC-4180 `.csv` with formula-prefix neutralization (`=`, `+`, `-`, `@`, and leading whitespace/control chars preceding them).

```json
{
  "format": "DAYMARK_ENCRYPTED_BACKUP",
  "schemaVersion": 1,
  "kdf": "PBKDF2WithHmacSHA256",
  "iterations": 600000,
  "keyBits": 256,
  "cipher": "AES/GCM/NoPadding",
  "tagBits": 128,
  "saltBase64": "...",
  "ivBase64": "...",
  "ciphertextBase64": "..."
}
```

Decrypted inner JSON payload (`schemaVersion = 1`, `dbSchemaVersion = 2`):

```json
{
  "schemaVersion": 1,
  "dbSchemaVersion": 2,
  "appVersion": "2.4.0",
  "exportedAtEpochMs": 1765369800000,
  "checksumSha256": "...",
  "preferences": { "themeMode": "SYSTEM", "dailyTaskTarget": 6, "..." : "..." },
  "taskSeries": [ ... ],
  "recurrenceRules": [ ... ],
  "taskOccurrences": [ ... ],
  "taskEvents": [ ... ],
  "reminders": [ ... ],
  "dailySnapshots": [ ... ]
}
```

- **Validation before import:** Prompt for non-empty passphrase, decrypt and verify GCM tag + canonical 9-field AAD, verify SHA-256 checksum, validate enum/date formats, referential integrity, and non-FK `rootSeriesId` lineage rules before touching local storage.
- **Import modes:**
  - **Replace Local Data:** Queues existing reminder targets into `pending_obsolete_alarm_cancels`, wipes and restores all 6 Room tables atomically inside `withTransaction`, restores DataStore preferences, drains obsolete alarm cancellations, reconciles restored reminders (`UNSCHEDULED` -> scheduled), and runs horizon reconciliation.
  - **Safe Merge:** Executes root-first two-pass identity resolution (`id`, `rootSeriesId`, `createdAtEpochMs`) with pre-reserved local + imported IDs and deterministic collision aliases; applies Local Wins for one-time occurrence IDs and recurring lineage slot conflicts; preserves existing local recurrence rules on reused series; imports non-conflicting series/rules/occurrences and remapped dependents without rewriting local DataStore preferences.
