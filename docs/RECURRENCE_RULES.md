# Daymark — Recurrence Engine Specification

**Status:** Phases 0–9 Approved & Completed  
**Scope:** Pure Kotlin `RecurrenceEngine` + Transactional Horizon Persistence (`rootSeriesId` Lineage-Aware)

---

## 1. Core Principles

1. **Rule vs. Occurrence Separation:** `RecurrenceRule` + `TaskSeries` describe *what repeats and when*. `TaskOccurrence` rows represent *concrete calendar instances*.
2. **Independent Occurrence Identity:** Completing, rescheduling, missing, or archiving one `TaskOccurrence` never mutates sibling occurrences or completes the `TaskSeries`.
3. **Controlled Rolling Horizon:** Daymark **never** generates unlimited future instances. It maintains a bounded rolling window **`[today, today + HORIZON_DAYS]`** (default **`HORIZON_DAYS = 14`** days, configurable constant) so **Today** and **Upcoming (next 2 weeks)** always have materialized occurrences without bloating SQLite.
4. **Idempotency & Zero Duplicates:** Running occurrence generation multiple times on the same day, across app restarts, or after series splits produces the exact same database state, enforced by lineage-aware repository queries plus SQLite `UNIQUE(seriesId, occurrenceDateLocal)` and `UNIQUE(rootSeriesId, occurrenceDateLocal)` (DB V2).

---

## 2. Supported Frequencies & Calendar Math

### 2.1 One-Time Tasks
- No `TaskSeries` and no `RecurrenceRule` created.
- Single `TaskOccurrence` with `seriesId = null`, `occurrenceDateLocal = null`.

### 2.2 Daily Recurrence
- Controlled by `interval >= 1` (default `1` = every day).
- Scheduled dates: `startDateLocal + (k * interval) days` for integer `k >= 0` where date `<= endDateLocal` (if set).
- Generates at most one `TaskOccurrence` per matching local calendar day.

### 2.3 Weekly Recurrence (Multi-Weekday Support)
- Controlled by `interval >= 1` (every `N` weeks) and `weekdaysMask` (7-bit mask supporting **1 to 7 selected weekdays**, e.g., Mon + Wed + Fri = `1 + 4 + 16 = 21`).
- Week alignment uses `TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)` anchored to `startDateLocal`'s ISO week:
  - A candidate date `d >= startDateLocal` matches if `(weeksBetween(anchorMonday, mondayOf(d)) % interval == 0)` AND `(d.dayOfWeek bit in weekdaysMask)`.
- If `weekdaysMask == 0` (invalid input), validation defaults to `startDateLocal.dayOfWeek`.

### 2.4 Monthly Recurrence (Days 1–31 & Last-Day-of-Month)
- Controlled by `interval >= 1`, `dayOfMonth` (`1..31`), and `isLastDayOfMonth` (`Boolean`):
  - A candidate month `ym` matches if `monthsBetween(YearMonth.from(startDateLocal), ym) % interval == 0`.
  - **Last-day-of-month (`isLastDayOfMonth == true`):** Scheduled day is `ym.lengthOfMonth()` (28 or 29 in Feb, 30 in Apr/Jun/Sep/Nov, 31 in Jan/Mar/...).
  - **Fixed day (`dayOfMonth = 1..31`):** Scheduled day is `min(dayOfMonth, ym.lengthOfMonth())`.
    - Example: `dayOfMonth = 31` schedules on **Jan 31**, **Feb 28** (or **Feb 29** in leap year), **Mar 31**, **Apr 30**, etc.
  - Candidate date must satisfy `candidateDate >= startDateLocal` and (`endDateLocal == null || candidateDate <= endDateLocal`).

---

## 3. Horizon Generation Algorithm (Deterministic & Idempotent)

```mermaid
flowchart TD
    A["Trigger: App Foreground / Rule Save / Edit / Reboot / Timezone Change / Restore"] --> B["Determine localToday = clock.today(zoneId)"]
    B --> C["Horizon End = localToday.plusDays(HORIZON_DAYS)"]
    C --> D["Load all enabled RecurrenceRules (isEnabled = true AND series.isActive = true)"]
    D --> E["For each rule: compute matching dates in [max(startDateLocal, localToday), min(endDateLocal, HorizonEnd)]"]
    E --> F["Query existing occurrenceDateLocal slots across BOTH seriesId AND rootSeriesId lineage"]
    F --> G["Filter out dates that already exist (including completed/missed/detached/archived/split-segment rows)"]
    G --> H["Insert missing TaskOccurrence via INSERT IGNORE (-1L on conflict), inserting Reminders & CREATED events ONLY for newly inserted rows"]
    H --> I["Update rule.generatedThroughDateLocal = HorizonEnd"]
```

### Critical Rules
- **Today's Occurrence Guarantee:** Because the generation window starts at `max(startDateLocal, localToday)` (and checks whether today's slot exists if `localToday >= startDateLocal`), **today's occurrence is guaranteed to exist whenever the app opens**—even if the device was turned off overnight or `WorkManager` was deferred.
- **No Recreation Across Splits, Detachments, or Archived/Completed History:** Checking existing `(seriesId, occurrenceDateLocal)` AND `(rootSeriesId, occurrenceDateLocal)` lineage slots covers rows regardless of `status` (`COMPLETED_*`, `MISSED`, `PENDING`), `isDetachedFromSeries`, `isArchived`, or historical series split ownership. Completing, rescheduling, detaching, or preserving an occurrence under a prior split segment will **never** cause the engine to regenerate a duplicate slot beyond or within the 14-day horizon.
- **No Periodic Recurrence WorkManager Job:** Horizon generation runs transactionally inside `GenerateHorizonOccurrencesUseCase` on app foreground (`LaunchReconciliationUseCase`), series/rule creation/edits, task completion, reboot/timezone recovery, and post-backup restoration. `DailyRolloverMaintenanceWorker` is analytics-only and never invokes occurrence generation.
- **Disabled Schedules (`isEnabled = false`):** Stops future generation immediately. Existing `PENDING` occurrences remain untouched unless the user explicitly archives/deletes them, and existing `COMPLETED`/`MISSED` occurrences remain in history.
- **Time Fields (`startTimeLocal`, `endTimeLocal`, `dueTimeLocal`):** All three fields remain distinct on `TaskSeries` and `TaskOccurrence`. `startTimeLocal` and `endTimeLocal` are informational time-block fields; **`dueTimeLocal` alone** determines deadline status and reminder trigger calculation.

---

## 4. Editing Recurring Tasks (Three Scopes)

When editing an occurrence where `seriesId != null`, the UI offers three explicit scopes:

| Edit Scope | Behavior | Effect on History & Future |
|---|---|---|
| **1. This occurrence only** | Updates only this `TaskOccurrence` row and sets `isDetachedFromSeries = true` (retains `seriesId`, `rootSeriesId`, and `occurrenceDateLocal` slot identity so neither the parent rule nor any split segment regenerates a duplicate date, while `EditRecurringSeriesUseCase` / `UpdateTaskUseCase` isolate the detached row from series edits and parent template updates). | Past and future series occurrences and the parent rule template remain unchanged. |
| **2. This and future occurrences** | Closes the existing `RecurrenceRule` (`endDateLocal = occurrenceDateLocal.minusDays(1)`), deletes *only uncompleted, non-missed future `PENDING` occurrences* (`occurrenceDateLocal >= targetDate` matching non-preserved slots; completed/missed/archived/detached boundary rows remain preserved), and inserts a child `TaskSeries` sharing the original **`rootSeriesId`** lineage + new `RecurrenceRule` starting on `targetDate` (updating/preserving target date without creating duplicate visible tasks), then runs lineage-aware horizon generation. | Past completed/missed/archived occurrences remain permanently linked to historical series ownership while future splits inherit `rootSeriesId`. |
| **3. Entire recurring series** | Updates the parent `TaskSeries` and `RecurrenceRule`, updates uncompleted `PENDING` non-detached occurrences whose `occurrenceDateLocal >= today`, deletes future uncompleted `PENDING` occurrences that no longer match the updated rule, and runs horizon generation. | Completed/missed historical occurrences are preserved intact. |

---

## 5. Missed Occurrences, Completion & Undo

- **Missed Occurrences:**
  - If a recurring `TaskOccurrence` from yesterday was not completed before its deadline (e.g., Dec 10 daily task missed), it transitions into Overdue / `MISSED` (see `TASK_LIFECYCLE.md`).
  - **Missing Dec 10 NEVER blocks generating Dec 11.** Dec 11 is generated independently on Dec 11.
- **Completing One Occurrence:**
  - Marks only that `TaskOccurrence` as `COMPLETED_ON_TIME` or `COMPLETED_LATE`, logs `TaskEvent`, and cancels only that occurrence's `Reminder`.
  - If the next occurrence is within `[today, today + HORIZON_DAYS]`, it already exists independently; if the user manually inspects beyond or completes today's task when horizon was `0` (e.g., unit test with `HORIZON_DAYS = 1`), the engine ensures the next valid occurrence exists idempotently.
- **Undo Completion:**
  - Restores only the undone `TaskOccurrence` back to `PENDING` (with its original `wasEverOverdue` / deadline state) and re-schedules its `Reminder` if trigger time is in the future. Sibling occurrences are unaffected.

---

## 6. Timezone Changes & Daylight Saving Time (DST)

1. **Wall-Clock Anchoring:** `occurrenceDateLocal` (`LocalDate`) and `dueTimeLocal` (`LocalTime`) store local calendar intent (e.g., *"7:00 AM local"*), not fixed UTC offsets.
2. **DST Spring-Forward / Fall-Back:**
   - Reminder epoch computation uses `ZonedDateTime.of(dueDateLocal, dueTimeLocal, zoneId)`:
     - On **spring-forward** gaps (e.g., `02:30` does not exist), `java.time.ZonedDateTime` automatically resolves to the valid post-gap instant (`03:30`).
     - On **fall-back** overlaps, `ZonedDateTime` picks the earlier offset deterministically.
3. **Device Timezone Travel:**
   - When `ACTION_TIMEZONE_CHANGED` fires (or on app resume if timezone/date shifted):
     1. Re-runs `GenerateHorizonOccurrencesUseCase` / `LaunchReconciliationUseCase` for `clock.today(newZoneId)`.
     2. Recomputes `scheduledTriggerEpochMs` for all active pending reminders against `newZoneId` and updates `AlarmManager`.
     3. Re-evaluates `TaskClassificationEngine` against `ZonedDateTime.now(newZoneId)`.
