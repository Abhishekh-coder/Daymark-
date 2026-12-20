package com.daymark.app.data.backup

import com.daymark.app.domain.model.BackupError
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.model.TaskEventType
import com.daymark.app.domain.model.ThemeMode
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Validates decrypted backup payload schema versions, enum/date formats,
 * referential integrity, and Phase 5 `rootSeriesId` lineage rules (where `rootSeriesId`
 * is preserved as lineage metadata and is NOT required to reference an existing `TaskSeries`).
 */
@Singleton
class BackupValidator @Inject constructor() {

    fun validate(payload: DaymarkBackupPayload): BackupError? {
        if (payload.schemaVersion !in 1..DaymarkBackupPayload.CURRENT_PAYLOAD_SCHEMA_VERSION) {
            return BackupError.InvalidLineageOrSchema("Unsupported payload schemaVersion=${payload.schemaVersion}")
        }
        if (payload.dbSchemaVersion < 1 || payload.dbSchemaVersion > DaymarkBackupPayload.CURRENT_DB_SCHEMA_VERSION) {
            return BackupError.InvalidLineageOrSchema("Unsupported dbSchemaVersion=${payload.dbSchemaVersion}")
        }

        // 1. Preferences validation
        runCatching {
            ThemeMode.valueOf(payload.preferences.themeMode)
            ReminderLeadTime.valueOf(payload.preferences.defaultLeadTime)
            LocalTime.parse(payload.preferences.dailyOverdueSummaryTimeLocal)
        }.onFailure {
            return BackupError.InvalidLineageOrSchema("Invalid preferences values")
        }

        // 2. TaskSeries validation
        val seriesById = HashMap<String, TaskSeriesBackupDto>(payload.taskSeries.size)
        for (series in payload.taskSeries) {
            if (series.id.isBlank() || series.rootSeriesId.isBlank()) {
                return BackupError.InvalidLineageOrSchema("TaskSeries id and rootSeriesId must be non-blank")
            }
            if (seriesById.put(series.id, series) != null) {
                return BackupError.InvalidLineageOrSchema("Duplicate TaskSeries id=${series.id}")
            }
            val parsedValid = runCatching {
                EisenhowerPriority.valueOf(series.priority)
                ReminderLeadTime.valueOf(series.reminderLeadTime)
                series.startTimeLocal?.let { LocalTime.parse(it) }
                series.endTimeLocal?.let { LocalTime.parse(it) }
                series.dueTimeLocal?.let { LocalTime.parse(it) }
            }.isSuccess
            if (!parsedValid) {
                return BackupError.InvalidLineageOrSchema("Invalid TaskSeries fields on id=${series.id}")
            }
        }

        // 3. RecurrenceRule validation
        val ruleIds = HashSet<String>(payload.recurrenceRules.size)
        val ruleSeriesIds = HashSet<String>(payload.recurrenceRules.size)
        for (rule in payload.recurrenceRules) {
            if (rule.id.isBlank() || rule.seriesId.isBlank()) {
                return BackupError.InvalidLineageOrSchema("RecurrenceRule id and seriesId must be non-blank")
            }
            if (!ruleIds.add(rule.id)) {
                return BackupError.InvalidLineageOrSchema("Duplicate RecurrenceRule id=${rule.id}")
            }
            if (rule.seriesId !in seriesById) {
                return BackupError.InvalidLineageOrSchema("RecurrenceRule ${rule.id} references missing seriesId=${rule.seriesId}")
            }
            if (!ruleSeriesIds.add(rule.seriesId)) {
                return BackupError.InvalidLineageOrSchema("Multiple RecurrenceRules for seriesId=${rule.seriesId}")
            }
            if (rule.interval < 1) {
                return BackupError.InvalidLineageOrSchema("RecurrenceRule interval must be >= 1")
            }
            val parsedValid = runCatching {
                RecurrenceFrequency.valueOf(rule.frequency)
                LocalDate.parse(rule.startDateLocal)
                rule.endDateLocal?.let { LocalDate.parse(it) }
                rule.generatedThroughDateLocal?.let { LocalDate.parse(it) }
            }.isSuccess
            if (!parsedValid) {
                return BackupError.InvalidLineageOrSchema("Invalid RecurrenceRule fields on id=${rule.id}")
            }
        }

        // 4. TaskOccurrence validation (explicitly keeping rootSeriesId as non-FK lineage metadata!)
        val occIds = HashSet<String>(payload.taskOccurrences.size)
        val seriesSlots = HashSet<Pair<String, LocalDate>>()
        val rootSlots = HashSet<Pair<String, LocalDate>>()

        for (occ in payload.taskOccurrences) {
            if (occ.id.isBlank()) {
                return BackupError.InvalidLineageOrSchema("TaskOccurrence id must be non-blank")
            }
            if (!occIds.add(occ.id)) {
                return BackupError.InvalidLineageOrSchema("Duplicate TaskOccurrence id=${occ.id}")
            }
            val parsedDatesAndEnums = runCatching {
                EisenhowerPriority.valueOf(occ.priority)
                OccurrenceStatus.valueOf(occ.status)
                occ.preArchiveStatus?.let { OccurrenceStatus.valueOf(it) }
                LocalDate.parse(occ.dueDateLocal)
                occ.startTimeLocal?.let { LocalTime.parse(it) }
                occ.endTimeLocal?.let { LocalTime.parse(it) }
                occ.dueTimeLocal?.let { LocalTime.parse(it) }
                occ.occurrenceDateLocal?.let { LocalDate.parse(it) }
            }
            if (parsedDatesAndEnums.isFailure) {
                return BackupError.InvalidLineageOrSchema("Invalid fields on TaskOccurrence id=${occ.id}")
            }
            val occDate = occ.occurrenceDateLocal?.let { LocalDate.parse(it) }
            val sId = occ.seriesId
            val rId = occ.rootSeriesId

            when {
                // One-time task
                sId == null && rId == null -> {
                    if (occDate != null || occ.isDetachedFromSeries) {
                        return BackupError.InvalidLineageOrSchema(
                            "One-time occurrence ${occ.id} must have null occurrenceDateLocal and isDetachedFromSeries=false",
                        )
                    }
                }
                // Attached recurring occurrence
                sId != null -> {
                    val parentSeries = seriesById[sId]
                        ?: return BackupError.InvalidLineageOrSchema("Occurrence ${occ.id} references missing seriesId=$sId")
                    if (rId.isNullOrBlank() || rId != parentSeries.rootSeriesId || occDate == null) {
                        return BackupError.InvalidLineageOrSchema(
                            "Attached occurrence ${occ.id} must match parent rootSeriesId=${parentSeries.rootSeriesId} and have occurrenceDateLocal",
                        )
                    }
                    if (!seriesSlots.add(sId to occDate)) {
                        return BackupError.InvalidLineageOrSchema("Duplicate slot ($sId, $occDate)")
                    }
                    if (!rootSlots.add(rId to occDate)) {
                        return BackupError.InvalidLineageOrSchema("Duplicate lineage slot ($rId, $occDate)")
                    }
                }
                // Historical / detached lineage occurrence without an active TaskSeries row
                else -> {
                    if (rId.isNullOrBlank() || occDate == null) {
                        return BackupError.InvalidLineageOrSchema(
                            "Lineage occurrence ${occ.id} requires non-blank rootSeriesId and occurrenceDateLocal",
                        )
                    }
                    if (!rootSlots.add(rId to occDate)) {
                        return BackupError.InvalidLineageOrSchema("Duplicate lineage slot ($rId, $occDate)")
                    }
                }
            }
        }

        // 5. TaskEvent validation
        val eventIds = HashSet<String>(payload.taskEvents.size)
        for (event in payload.taskEvents) {
            if (event.id.isBlank() || event.occurrenceId.isBlank()) {
                return BackupError.InvalidLineageOrSchema("TaskEvent id and occurrenceId must be non-blank")
            }
            if (!eventIds.add(event.id)) {
                return BackupError.InvalidLineageOrSchema("Duplicate TaskEvent id=${event.id}")
            }
            if (event.occurrenceId !in occIds) {
                return BackupError.InvalidLineageOrSchema("TaskEvent ${event.id} references missing occurrenceId=${event.occurrenceId}")
            }
            val parsedValid = runCatching {
                TaskEventType.valueOf(event.eventType)
                LocalDate.parse(event.localDateKey)
            }.isSuccess
            if (!parsedValid) {
                return BackupError.InvalidLineageOrSchema("Invalid TaskEvent fields on id=${event.id}")
            }
        }

        // 6. Reminder validation
        val remIds = HashSet<String>(payload.reminders.size)
        val remOccIds = HashSet<String>(payload.reminders.size)
        for (rem in payload.reminders) {
            if (rem.id.isBlank() || rem.occurrenceId.isBlank()) {
                return BackupError.InvalidLineageOrSchema("Reminder id and occurrenceId must be non-blank")
            }
            if (!remIds.add(rem.id)) {
                return BackupError.InvalidLineageOrSchema("Duplicate Reminder id=${rem.id}")
            }
            if (rem.occurrenceId !in occIds) {
                return BackupError.InvalidLineageOrSchema("Reminder ${rem.id} references missing occurrenceId=${rem.occurrenceId}")
            }
            if (!remOccIds.add(rem.occurrenceId)) {
                return BackupError.InvalidLineageOrSchema("Multiple Reminders for occurrenceId=${rem.occurrenceId}")
            }
            val parsedValid = runCatching {
                ReminderLeadTime.valueOf(rem.leadTimeType)
                ReminderScheduleState.valueOf(rem.scheduleState)
            }.isSuccess
            if (!parsedValid) {
                return BackupError.InvalidLineageOrSchema("Invalid Reminder fields on id=${rem.id}")
            }
        }

        // 7. DailySnapshot validation
        val snapshotDates = HashSet<LocalDate>(payload.dailySnapshots.size)
        for (snap in payload.dailySnapshots) {
            val parsedDate = runCatching { LocalDate.parse(snap.dateLocal) }.getOrNull()
                ?: return BackupError.InvalidLineageOrSchema("Invalid snapshot date=${snap.dateLocal}")
            if (!snapshotDates.add(parsedDate)) {
                return BackupError.InvalidLineageOrSchema("Duplicate DailySnapshot for date=${snap.dateLocal}")
            }
        }

        return null
    }
}
