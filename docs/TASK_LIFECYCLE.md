# Daymark — Task Lifecycle, Classification & Analytics Specification

**Status:** Phases 0–9 Approved & Completed  
**Scope:** `TaskClassificationEngine`, `PriorityEngine`, `TrackingEngine`, `ProgressEngine`

---

## 1. Current Classification vs. Historical Events

Daymark enforces a strict separation between **derived UI classification** and **immutable historical facts**:

- **Derived UI Classification (`TaskSection`):** Computed dynamically by `TaskClassificationEngine` from `TaskOccurrence` fields (`dueDateLocal`, `dueTimeLocal`, `status`, `isArchived`, `completedAtEpochMs`) and the current `ZonedDateTime.now(zoneId)`. **Never stored as a static UI section column.**
- **Stored Occurrence Status (`OccurrenceStatus`):** `PENDING`, `COMPLETED_ON_TIME`, `COMPLETED_LATE`, `MISSED`.
- **Historical Audit Log (`TaskEvent`):** Append-only records (`CREATED`, `EDITED`, `COMPLETED_ON_TIME`, `COMPLETED_LATE`, `UNDONE`, `RESCHEDULED`, `MARKED_MISSED`, `ARCHIVED`, `RESTORED`) that preserve accountability forever—even after archiving or rescheduling.

---

## 2. Lifecycle States & Deadline Rules

### 2.1 Overdue Detection Rules & Time Field Semantics (Exact)
Let `now = ZonedDateTime.now(zoneId)` and `today = now.toLocalDate()`:

- **Time Field Roles:** `startTimeLocal` and `endTimeLocal` remain distinct informational time-block fields and never trigger **Overdue** status. Crossing `endTimeLocal` on `dueDateLocal == today` makes an incomplete task **Late** (still shown in **Today's Tasks** and completable as `COMPLETED_LATE` before midnight). **`dueDateLocal` / `dueTimeLocal`** govern overdue status as follows:
1. **Timed Task (`dueTimeLocal != null`):**
   - Deadline instant = `ZonedDateTime.of(dueDateLocal, dueTimeLocal, zoneId)`.
   - Becomes **Overdue** at and after the deadline (`!now.isBefore(deadlineInstant)`, i.e. `now >= deadlineInstant`).
2. **All-Day / Un-timed Task (`dueTimeLocal == null`):**
   - Effective overdue instant = `ZonedDateTime.of(dueDateLocal.plusDays(1), LocalTime.MIDNIGHT, zoneId)` (beginning of the following local calendar day).
   - Becomes **Overdue** at `00:00` of `dueDateLocal.plusDays(1)` (`dueDateLocal < today`), never on the same day merely because `endTimeLocal` passed.

### 2.2 `TaskClassificationEngine` Section Mapping

For any non-archived `TaskOccurrence` (`isArchived == false`):

| Derived Section | Condition |
|---|---|
| **Archived** | `isArchived == true` (shown only in `TaskArchiveScreen`) |
| **Completed** | `status in {COMPLETED_ON_TIME, COMPLETED_LATE}` AND completed on `today` (using `completedAtEpochMs` converted to `zoneId` local date `== today`) |
| **Overdue** | `status in {PENDING, MISSED}` AND deadline rule evaluates to **overdue** as of `now` |
| **Today** | `status == PENDING` AND `dueDateLocal == today` AND **not overdue** |
| **Upcoming** | `status == PENDING` AND `dueDateLocal > today` |

> **Historical Completed Tasks (Prior Days):** Completed occurrences whose `completedAtLocalDate < today` remain stored in SQLite for `DailyProgress` and `StrictTracking`, and are no longer shown in Today's `Completed Tasks` section once the local date rolls over.

### 2.3 Strict Tracking Outcomes (On Time vs. Completed Late vs. Missed)

- **Completed On Time (`COMPLETED_ON_TIME`):** User completes a `PENDING` occurrence **before or at** its active deadline (`!isOverdue(occurrence, now)`). If an overdue/missed task was **rescheduled** to a new future deadline, completion is judged against the **revised deadline**, while the prior `MARKED_MISSED` and `RESCHEDULED` events remain permanently preserved in `TaskEvent` historical records.
- **Missed (`MISSED`):** When an occurrence's deadline passes (`isOverdue == true`) and it remains uncompleted, `TrackingEngine` / daily rollover maintenance sets `wasEverOverdue = true`, transitions `status = MISSED` (while still classifying it into the Dashboard **Overdue** section so it is **never deleted at midnight**!), and logs a `MARKED_MISSED` `TaskEvent` (idempotently, at most once per overdue window).
- **Completed Late (`COMPLETED_LATE`):** User completes an occurrence whose deadline has already passed (`isOverdue(occurrence, now) == true` OR `status == MISSED`).
- **Deleted (Permanent Removal):** Ordinary lifecycle operations (editing, completing, undoing, rescheduling, archiving, and restoring) always preserve `TaskEvent` history. By contrast, **permanent deletion** (`DELETE FROM task_occurrences`) intentionally removes the occurrence and its associated `TaskEvent` and `Reminder` rows via `ON DELETE CASCADE`, while already-materialized `DailySnapshot` historical aggregates remain preserved unless the user explicitly resets data.

```mermaid
stateDiagram-v2
    [*] --> PENDING : Create Task / Generate Occurrence
    PENDING --> COMPLETED_ON_TIME : Complete before deadline
    PENDING --> MISSED : Deadline passes (Still shown in Overdue UI)
    MISSED --> COMPLETED_LATE : Complete after deadline
    PENDING --> COMPLETED_LATE : Complete after deadline (before rollover)
    COMPLETED_ON_TIME --> PENDING : Undo Completion
    COMPLETED_LATE --> MISSED : Undo Completion (restores overdue/missed state)
    PENDING --> ARCHIVED : Archive (isArchived=true)
    MISSED --> ARCHIVED : Archive (isArchived=true)
    COMPLETED_ON_TIME --> ARCHIVED : Archive (isArchived=true)
    COMPLETED_LATE --> ARCHIVED : Archive (isArchived=true)
    ARCHIVED --> PENDING : Restore (if preArchiveStatus was PENDING)
    ARCHIVED --> MISSED : Restore (if preArchiveStatus was MISSED)
    ARCHIVED --> COMPLETED_ON_TIME : Restore (if preArchiveStatus was COMPLETED_ON_TIME)
    PENDING --> [*] : Permanent Delete
    ARCHIVED --> [*] : Permanent Delete
```

---

## 3. Lifecycle Operations

| Operation | Transactional Behavior |
|---|---|
| **Task Creation** | Validates non-blank title. One-time creates `TaskOccurrence` + optional `Reminder` + `CREATED` `TaskEvent`. Recurring creates `TaskSeries` + `RecurrenceRule` + bounded horizon `TaskOccurrence`s + `Reminder`s + `CREATED` events. |
| **Editing** | Updates fields; if due date/time moves from past to future, resets `status = PENDING` and logs `EDITED` / `RESCHEDULED`; updates `Reminder` alarm. For recurring tasks, applies chosen scope (`This occurrence`, `This and future`, `Entire series`). |
| **Completion** | Evaluates `COMPLETED_ON_TIME` vs `COMPLETED_LATE`, sets `completedAtEpochMs`, cancels active `Reminder`, appends `COMPLETED_*` `TaskEvent`, updates `DailySnapshot`, and runs idempotent recurrence horizon check. |
| **Undo Completion** | Reads latest `COMPLETED_*` `TaskEvent` for that occurrence, restores `preCompletionStatus` (`PENDING` or `MISSED`) and clears `completedAtEpochMs`, reschedules `Reminder` if trigger is in future, appends `UNDONE` `TaskEvent`, and recalculates `DailySnapshot`. |
| **Rescheduling** | Changes `dueDateLocal` / `dueTimeLocal` (e.g., Today 17:00, Tomorrow 09:00, Next Mon 10:00, Today No time). Automatically reclassifies task (removing from Overdue if moved to future), resets active `status = PENDING` against the revised deadline so future completion is judged against the revised deadline, **preserves all prior `MARKED_MISSED` and `RESCHEDULED` events in `TaskEvent` history**, and reschedules `Reminder`. |
| **Archiving** | Sets `isArchived = true`, `archivedAtEpochMs = now`, `preArchiveStatus = status`, cancels active `Reminder`, logs `ARCHIVED` `TaskEvent`. Does **not** erase historical `TaskEvent` or `DailySnapshot` metrics. |
| **Restoring** | Sets `isArchived = false`, restores `status = preArchiveStatus ?: PENDING`, reschedules `Reminder` if pending & future, logs `RESTORED` `TaskEvent`. |
| **Permanent Deletion** | Requires confirmation dialog. Deletes `TaskOccurrence` (cascading `TaskEvent` + `Reminder`). |
| **Early Completion of Upcoming Tasks** | User can complete a future-dated (`dueDateLocal > today`) occurrence on `UpcomingTasksScreen`. Classified as `COMPLETED_ON_TIME` with `completedAtEpochMs = now`. Counts toward the completion date's completed metrics without inflating Today's pending/overdue counts beforehand. |

---

## 4. Dashboard Sorting, Counts & Analytics Definitions

### 4.1 Dashboard Section Ordering (`PriorityEngine`)
1. **Overdue Tasks** always appear above **Today's Tasks**, followed by **Completed Tasks**.
2. Within **Overdue** and **Today**, tasks sort by:
   1. `EisenhowerPriority.sortRank` (`1 = Important + Urgent`, `2 = Important + Not Urgent`, `3 = Not Important + Urgent`, `4 = Not Important + Not Urgent`).
   2. Earlier `dueDateLocal` ascending.
   3. Timed tasks before all-day tasks, then `dueTimeLocal` ascending.
   4. `createdAtEpochMs` ascending (deterministic tie-breaker).

### 4.2 Dashboard Counts & Completion Percentage (Finalized Separation Rule)
`Scheduled Today`, `Completed Today`, `Pending Today`, and `Overdue Tasks` are calculated and displayed **separately**, and **Overdue tasks must never inflate today's completion percentage**:

- **`Pending Today` (`pendingTodayCount`):** Non-archived `PENDING` occurrences scheduled for `dueDateLocal == today` whose deadline has not yet passed (displayed in **Today's Tasks**).
- **`Overdue` (`overdueCount`):** Non-archived uncompleted occurrences (`PENDING` or `MISSED`) whose deadline has passed (`dueDateLocal < today`, or `dueDateLocal == today && now >= dueTimeLocal` for timed tasks) — displayed in their own **Overdue Tasks** section and **Overdue** counter.
- **`Completed Today` (`completedTodayCount`):** Non-archived occurrences scheduled for today (`dueDateLocal == today`) that were completed today (`COMPLETED_ON_TIME` or `COMPLETED_LATE`). *(Note: prior-day overdue occurrences completed late today are shown in the Completed list with a late indicator and recorded in Strict Tracking, without inflating `Completed Today` or `Today's Completion %`.)*
- **`Scheduled Today` (`scheduledTodayCount`):** Total non-archived occurrences whose `dueDateLocal == today` (`pendingTodayCount + overdueDueTodayCount + completedTodayCount`).
- **`Today's Completion %`:** `if (scheduledTodayCount == 0) 0 else round((completedTodayCount / scheduledTodayCount.toFloat()) * 100)`.
- **Invariant:** Prior-day overdue tasks (`dueDateLocal < today`) and future recurring occurrences (`dueDateLocal > today`) are **strictly excluded** from `Scheduled Today`, `Completed Today`, `Pending Today`, and `Today's Completion %`.

### 4.3 Analytics & Strict Tracking Definitions (Authoritative Phase 7 Specification)

All Phase 7 metrics are derived exclusively from local Room truth (`TaskOccurrence` including `isArchived = true` non-deleted rows, and append-only `TaskEvent` history). `DailySnapshot` rows are derived, rebuildable per-date aggregates (`<= today`) updated deterministically and idempotently without duplicating `TaskEvent`s.

1. **Missed-Deadline Rollover (`TrackingEngine`) & Distinct Window Identity:**
   - Any active (`isArchived == false`) occurrence with `status == PENDING` and `TaskClassificationEngine.isExpired(occurrence, now) == true` (timed: `now >= ZonedDateTime(dueDateLocal, dueTimeLocal, zoneId)`; all-day: `now >= next-day 00:00`) transitions transactionally to `status = MISSED` and `wasEverOverdue = true`. Missed occurrences are **never deleted** and remain in Dashboard **Overdue**.
   - **Schedule-Window Generation Identity:** Rather than relying solely on `dueDateLocal|dueTimeLocal` (which would collide if a task is rescheduled from A -> B -> back to A), each active deadline window is uniquely identified by its schedule-establishing anchor event (`CREATED` or `RESCHEDULED` event `id`) and occurrence schedule generation count (`win:<gen>:<anchorEventId>:<dueDateLocal>|<dueTimeLocal|ALL_DAY>`).
   - `MARKED_MISSED` (`TaskEvent.localDateKey = now.toLocalDate()`, `previousStateJson = "${occurrence.status.name}|$windowId"`, `newStateJson = windowId`) is appended **if and only if** no `MARKED_MISSED` event already references the active `anchorEventId` / `windowId`.
   - Every reschedule (even back to an identical prior date/time) appends a new `RESCHEDULED` event with a fresh UUID, incrementing the schedule generation and establishing a brand-new deadline-window identity, while repeated reconciliation within the same window appends **0** duplicate events.

2. **`DailySnapshot(D)` Exact Field Formulas & Archived-Task Accountability (`D <= today`):**
   - **Archived-Task Accounting Policy (Consistent Across Rollover, Snapshot, and Strict Tracking):**
     - **Completed or Already-Missed Archived Tasks (`COMPLETED_*`, `MISSED`, or `PENDING` archived at/after its deadline):** Archiving preserves accountability. When a `PENDING` occurrence is archived *after* its deadline has already passed (`archivedAt >= deadline`), `ArchiveTaskUseCase` transitions it transactionally to `MISSED` (`preArchiveStatus = MISSED`, `wasEverOverdue = true`, idempotent `MARKED_MISSED` event), ensuring overdue deadlines cannot be erased by archiving late.
     - **Un-expired Pending Tasks Archived Before Deadline (`PENDING` with `archivedAt < deadline`):** Archiving before a task's deadline explicitly shelves the commitment from active schedule accountability. While archived (`isArchived == true`), it does **not** transition to `MISSED` at midnight and is **excluded** from `scheduledCount`, `pendingEndOfDayCount`, `missedCount`, completion rates, and `StrictTracking` accountable totals.
     - **Restoring Archived Tasks:** Restoring sets `isArchived = false` and restores `preArchiveStatus`. For tasks scheduled on prior days (`dueDateLocal < today`), restoration updates current/Today accounting (`today` only) without rewriting closed historical past snapshots (`D < today`); if its deadline has now passed, it reappears in Dashboard **Overdue** and is picked up on current rollover (`localDateKey = today`).
   - **Accountable Cohort for `D`:** All non-deleted occurrences on `dueDateLocal == D` that are NOT archived-pending-before-deadline. Future occurrences (`D > today`) are never included in today/past snapshots.
   - `scheduledCount(D)` = `accountableCohort(D).size`.
   - `completedOnTimeCount(D)` = count in `accountableCohort(D)` with `status == COMPLETED_ON_TIME`.
   - `completedLateCount(D)` = count in `accountableCohort(D)` with `status == COMPLETED_LATE`.
   - `missedCount(D)` = count in `accountableCohort(D)` in `MISSED` (or active expired `PENDING`).
   - `pendingEndOfDayCount(D)` = count in `accountableCohort(D)` with `!isArchived && status == PENDING && !isExpired` (`0` for all `D < today`).
   - `rescheduledCount(D)` = count of `TaskEventType.RESCHEDULED` rows with `localDateKey == D`.
   - `completionRatePercent(D)` = `if (scheduledCount == 0) 0f else ((completedOnTimeCount + completedLateCount).toFloat() / scheduledCount.toFloat()) * 100f` (zero-task days yield `0f` with no division by zero).
   - **Undo & Archive Reconstruction:** Archived completed/missed tasks remain in `accountableCohort(D)`. `UndoCompletionUseCase` restores the occurrence's exact pre-completion status (`PENDING` or `MISSED`) and `completedAtEpochMs`, logs `UNDONE`, and refreshes affected snapshots (`dueDateLocal`, `completedLocalDate`, `today`).

3. **Daily Progress Screen Formulas (`ProgressEngine`):**
   - **Today Card:** Tile `"Scheduled Today"` = `scheduledCount(today)`; `"Completed"` = `completedOnTimeCount(today) + completedLateCount(today)`; `"Pending"` = `pendingEndOfDayCount(today)`; `"Missed Deadlines"` = `missedCount(today)`; `"TODAY'S COMPLETION"` = `round(completionRatePercent(today))`. Prior-day overdue completions on `today` are tracked as an informational count only and never inflate Today's completion %.
   - **7-Day Performance Chart:** Rolling window `[today.minusDays(6) .. today]`. Each bar `d` has fraction `(completionRatePercent(d) / 100f).coerceIn(0f, 1f)` and `hasTasks = scheduledCount(d) > 0` (zero-task days render as empty baseline tracks).
   - **7-Day Average (`Avg XX%`):** Weighted completion percentage across the 7-day window: `sumCompleted = sum(completedOnTimeCount + completedLateCount)` over the 7 days; `sumScheduled = sum(scheduledCount)` over the 7 days; `avgPercent = if (sumScheduled == 0) 0 else round((sumCompleted.toFloat() / sumScheduled) * 100f)`.
   - **Calendar Week (`THIS WEEK`) & Calendar Month (`<MONTH>`):** Week spans `Monday (previousOrSame(MONDAY)) .. today`; Month spans `today.withDayOfMonth(1) .. today`. Ratio = `sumCompleted / sumScheduled`; rate = `0%` when `sumScheduled == 0`, else `round((sumCompleted.toFloat() / sumScheduled) * 100f)`.

4. **Strict Tracking Screen Formulas (`TrackingEngine`):**
   - **Accountable Occurrences:** All non-deleted occurrences (`isArchived` true or false) whose status is `COMPLETED_ON_TIME`, `COMPLETED_LATE`, `MISSED`, or currently expired `PENDING` (`!isArchived && isExpired`). Unexpired future `PENDING` tasks are excluded.
   - **On Time / Completed Late / Missed (Uncompleted):** Mutually exclusive outcome counts over accountable occurrences (`On Time % + Completed Late % + Missed % == 100%` when `accountableTotal > 0`, `0%` when empty). Prior-day overdue tasks completed late always contribute to `Completed Late`.
   - **Historical Misses:** Total `TaskEventType.MARKED_MISSED` audit rows preserved independently across reschedules and late completions.
   - **Rescheduled:** Independent count of `TaskEventType.RESCHEDULED` audit events.
   - **Daily Completion Rate & Audit Rows:** Overall `((onTimeCount + completedLateCount) / accountableTotal) * 100f`, accompanied by descending historical `DailySnapshot` audit rows (`D <= today`) showing missed/late/rescheduled outcomes and completion rates.

5. **Deleted Occurrence Snapshot Preservation Rule:**
   - Selective snapshot recomputation updates `today`, dates referenced by newly missed occurrences, and dates explicitly affected by an active task mutation (without rewriting historical snapshots for unrelated past dates whose tasks were permanently deleted).
