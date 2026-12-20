package com.daymark.app.data.backup

import com.daymark.app.core.datetime.WeekdayBitmask
import com.daymark.app.data.local.entities.DailySnapshotEntity
import com.daymark.app.data.local.entities.RecurrenceRuleEntity
import com.daymark.app.data.local.entities.ReminderEntity
import com.daymark.app.data.local.entities.TaskEventEntity
import com.daymark.app.data.local.entities.TaskOccurrenceEntity
import com.daymark.app.data.local.entities.TaskSeriesEntity
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.model.TaskEventType
import com.daymark.app.domain.model.ThemeMode
import com.daymark.app.domain.model.UserPreferences
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalTime

@Serializable
data class DaymarkEncryptedEnvelope(
    val format: String,
    val schemaVersion: Int,
    val kdf: String,
    val iterations: Int,
    val keyBits: Int,
    val cipher: String,
    val tagBits: Int,
    val saltBase64: String,
    val ivBase64: String,
    val ciphertextBase64: String,
)

@Serializable
data class DaymarkBackupPayload(
    val schemaVersion: Int = CURRENT_PAYLOAD_SCHEMA_VERSION,
    val dbSchemaVersion: Int = CURRENT_DB_SCHEMA_VERSION,
    val appVersion: String,
    val exportedAtEpochMs: Long,
    val checksumSha256: String = "",
    val preferences: PreferencesBackupDto,
    val taskSeries: List<TaskSeriesBackupDto>,
    val recurrenceRules: List<RecurrenceRuleBackupDto>,
    val taskOccurrences: List<TaskOccurrenceBackupDto>,
    val taskEvents: List<TaskEventBackupDto>,
    val reminders: List<ReminderBackupDto>,
    val dailySnapshots: List<DailySnapshotBackupDto>,
) {
    companion object {
        const val CURRENT_PAYLOAD_SCHEMA_VERSION = 1
        const val CURRENT_DB_SCHEMA_VERSION = 2
    }
}

@Serializable
data class PreferencesBackupDto(
    val themeMode: String,
    val hapticsEnabled: Boolean,
    val notificationsEnabled: Boolean,
    val defaultLeadTime: String,
    val dailyOverdueSummaryTimeLocal: String,
    val soundAndVibrationEnabled: Boolean,
    val quickCompleteActionEnabled: Boolean,
    val profileDisplayName: String,
    val profilePhotoUri: String? = null,
    val dailyTaskTarget: Int,
    val cloudSyncEnabled: Boolean = false,
)

@Serializable
data class TaskSeriesBackupDto(
    val id: String,
    val rootSeriesId: String,
    val title: String,
    val description: String,
    val priority: String,
    val startTimeLocal: String? = null,
    val endTimeLocal: String? = null,
    val dueTimeLocal: String? = null,
    val reminderLeadTime: String,
    val isActive: Boolean,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

@Serializable
data class RecurrenceRuleBackupDto(
    val id: String,
    val seriesId: String,
    val frequency: String,
    val interval: Int,
    val weekdaysBitmask: Int,
    val dayOfMonth: Int? = null,
    val isLastDayOfMonth: Boolean,
    val startDateLocal: String,
    val endDateLocal: String? = null,
    val isEnabled: Boolean,
    val generatedThroughDateLocal: String? = null,
    val updatedAtEpochMs: Long,
)

@Serializable
data class TaskOccurrenceBackupDto(
    val id: String,
    val seriesId: String? = null,
    val rootSeriesId: String? = null,
    val occurrenceDateLocal: String? = null,
    val title: String,
    val description: String,
    val priority: String,
    val dueDateLocal: String,
    val startTimeLocal: String? = null,
    val endTimeLocal: String? = null,
    val dueTimeLocal: String? = null,
    val status: String,
    val isArchived: Boolean,
    val archivedAtEpochMs: Long? = null,
    val preArchiveStatus: String? = null,
    val isDetachedFromSeries: Boolean,
    val wasEverOverdue: Boolean,
    val completedAtEpochMs: Long? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

@Serializable
data class TaskEventBackupDto(
    val id: String,
    val occurrenceId: String,
    val seriesId: String? = null,
    val eventType: String,
    val previousStateJson: String? = null,
    val newStateJson: String? = null,
    val localDateKey: String,
    val occurredAtEpochMs: Long,
)

@Serializable
data class ReminderBackupDto(
    val id: String,
    val occurrenceId: String,
    val leadTimeType: String,
    val isEnabled: Boolean,
    val scheduledTriggerEpochMs: Long? = null,
    val alarmRequestCode: Int,
    val scheduleState: String,
    val updatedAtEpochMs: Long,
)

@Serializable
data class DailySnapshotBackupDto(
    val dateLocal: String,
    val scheduledCount: Int,
    val completedOnTimeCount: Int,
    val completedLateCount: Int,
    val missedCount: Int,
    val rescheduledCount: Int,
    val pendingEndOfDayCount: Int,
    val completionRatePercent: Float,
    val computedAtEpochMs: Long,
)

internal fun UserPreferences.toBackupDto(): PreferencesBackupDto = PreferencesBackupDto(
    themeMode = themeMode.name,
    hapticsEnabled = hapticsEnabled,
    notificationsEnabled = notificationsEnabled,
    defaultLeadTime = defaultLeadTime.name,
    dailyOverdueSummaryTimeLocal = dailyOverdueSummaryTimeLocal.toString(),
    soundAndVibrationEnabled = soundAndVibrationEnabled,
    quickCompleteActionEnabled = quickCompleteActionEnabled,
    profileDisplayName = profileDisplayName,
    profilePhotoUri = profilePhotoUri,
    dailyTaskTarget = dailyTaskTarget,
    cloudSyncEnabled = cloudSyncEnabled,
)

internal fun PreferencesBackupDto.toDomain(): UserPreferences = UserPreferences(
    themeMode = ThemeMode.valueOf(themeMode),
    hapticsEnabled = hapticsEnabled,
    notificationsEnabled = notificationsEnabled,
    defaultLeadTime = ReminderLeadTime.valueOf(defaultLeadTime),
    dailyOverdueSummaryTimeLocal = LocalTime.parse(dailyOverdueSummaryTimeLocal),
    soundAndVibrationEnabled = soundAndVibrationEnabled,
    quickCompleteActionEnabled = quickCompleteActionEnabled,
    profileDisplayName = profileDisplayName,
    profilePhotoUri = profilePhotoUri,
    dailyTaskTarget = dailyTaskTarget.coerceIn(1, 30),
    cloudSyncEnabled = cloudSyncEnabled,
)

internal fun TaskSeriesEntity.toBackupDto(): TaskSeriesBackupDto = TaskSeriesBackupDto(
    id = id,
    rootSeriesId = rootSeriesId,
    title = title,
    description = description,
    priority = priority.name,
    startTimeLocal = startTimeLocal?.toString(),
    endTimeLocal = endTimeLocal?.toString(),
    dueTimeLocal = dueTimeLocal?.toString(),
    reminderLeadTime = reminderLeadTime.name,
    isActive = isActive,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
)

internal fun TaskSeriesBackupDto.toEntity(
    idOverride: String = id,
    rootSeriesIdOverride: String = rootSeriesId,
): TaskSeriesEntity = TaskSeriesEntity(
    id = idOverride,
    rootSeriesId = rootSeriesIdOverride,
    title = title,
    description = description,
    priority = EisenhowerPriority.valueOf(priority),
    startTimeLocal = startTimeLocal?.let { LocalTime.parse(it) },
    endTimeLocal = endTimeLocal?.let { LocalTime.parse(it) },
    dueTimeLocal = dueTimeLocal?.let { LocalTime.parse(it) },
    reminderLeadTime = ReminderLeadTime.valueOf(reminderLeadTime),
    isActive = isActive,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
)

internal fun RecurrenceRuleEntity.toBackupDto(): RecurrenceRuleBackupDto = RecurrenceRuleBackupDto(
    id = id,
    seriesId = seriesId,
    frequency = frequency.name,
    interval = interval,
    weekdaysBitmask = weekdaysMask,
    dayOfMonth = dayOfMonth,
    isLastDayOfMonth = isLastDayOfMonth,
    startDateLocal = startDateLocal.toString(),
    endDateLocal = endDateLocal?.toString(),
    isEnabled = isEnabled,
    generatedThroughDateLocal = generatedThroughDateLocal?.toString(),
    updatedAtEpochMs = updatedAtEpochMs,
)

internal fun RecurrenceRuleBackupDto.toEntity(
    idOverride: String = id,
    seriesIdOverride: String = seriesId,
): RecurrenceRuleEntity = RecurrenceRuleEntity(
    id = idOverride,
    seriesId = seriesIdOverride,
    frequency = RecurrenceFrequency.valueOf(frequency),
    interval = interval,
    weekdaysMask = WeekdayBitmask.toBitmask(WeekdayBitmask.fromBitmask(weekdaysBitmask)),
    dayOfMonth = dayOfMonth,
    isLastDayOfMonth = isLastDayOfMonth,
    startDateLocal = LocalDate.parse(startDateLocal),
    endDateLocal = endDateLocal?.let { LocalDate.parse(it) },
    isEnabled = isEnabled,
    generatedThroughDateLocal = generatedThroughDateLocal?.let { LocalDate.parse(it) },
    updatedAtEpochMs = updatedAtEpochMs,
)

internal fun TaskOccurrenceEntity.toBackupDto(): TaskOccurrenceBackupDto = TaskOccurrenceBackupDto(
    id = id,
    seriesId = seriesId,
    rootSeriesId = rootSeriesId,
    occurrenceDateLocal = occurrenceDateLocal?.toString(),
    title = title,
    description = description,
    priority = priority.name,
    dueDateLocal = dueDateLocal.toString(),
    startTimeLocal = startTimeLocal?.toString(),
    endTimeLocal = endTimeLocal?.toString(),
    dueTimeLocal = dueTimeLocal?.toString(),
    status = status.name,
    isArchived = isArchived,
    archivedAtEpochMs = archivedAtEpochMs,
    preArchiveStatus = preArchiveStatus?.name,
    isDetachedFromSeries = isDetachedFromSeries,
    wasEverOverdue = wasEverOverdue,
    completedAtEpochMs = completedAtEpochMs,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
)

internal fun TaskOccurrenceBackupDto.toEntity(
    idOverride: String = id,
    seriesIdOverride: String? = seriesId,
    rootSeriesIdOverride: String? = rootSeriesId,
): TaskOccurrenceEntity = TaskOccurrenceEntity(
    id = idOverride,
    seriesId = seriesIdOverride,
    rootSeriesId = rootSeriesIdOverride,
    occurrenceDateLocal = occurrenceDateLocal?.let { LocalDate.parse(it) },
    title = title,
    description = description,
    priority = EisenhowerPriority.valueOf(priority),
    dueDateLocal = LocalDate.parse(dueDateLocal),
    startTimeLocal = startTimeLocal?.let { LocalTime.parse(it) },
    endTimeLocal = endTimeLocal?.let { LocalTime.parse(it) },
    dueTimeLocal = dueTimeLocal?.let { LocalTime.parse(it) },
    status = OccurrenceStatus.valueOf(status),
    isArchived = isArchived,
    archivedAtEpochMs = archivedAtEpochMs,
    preArchiveStatus = preArchiveStatus?.let { OccurrenceStatus.valueOf(it) },
    isDetachedFromSeries = isDetachedFromSeries,
    wasEverOverdue = wasEverOverdue,
    completedAtEpochMs = completedAtEpochMs,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
)

internal fun TaskEventEntity.toBackupDto(): TaskEventBackupDto = TaskEventBackupDto(
    id = id,
    occurrenceId = occurrenceId,
    seriesId = seriesId,
    eventType = eventType.name,
    previousStateJson = previousStateJson,
    newStateJson = newStateJson,
    localDateKey = localDateKey.toString(),
    occurredAtEpochMs = occurredAtEpochMs,
)

internal fun TaskEventBackupDto.toEntity(
    idOverride: String = id,
    occurrenceIdOverride: String = occurrenceId,
    seriesIdOverride: String? = seriesId,
): TaskEventEntity = TaskEventEntity(
    id = idOverride,
    occurrenceId = occurrenceIdOverride,
    seriesId = seriesIdOverride,
    eventType = TaskEventType.valueOf(eventType),
    previousStateJson = previousStateJson,
    newStateJson = newStateJson,
    localDateKey = LocalDate.parse(localDateKey),
    occurredAtEpochMs = occurredAtEpochMs,
)

internal fun ReminderEntity.toBackupDto(): ReminderBackupDto = ReminderBackupDto(
    id = id,
    occurrenceId = occurrenceId,
    leadTimeType = leadTimeType.name,
    isEnabled = isEnabled,
    scheduledTriggerEpochMs = scheduledTriggerEpochMs,
    alarmRequestCode = alarmRequestCode,
    scheduleState = scheduleState.name,
    updatedAtEpochMs = updatedAtEpochMs,
)

internal fun ReminderBackupDto.toUnscheduledEntity(
    idOverride: String = id,
    occurrenceIdOverride: String = occurrenceId,
    alarmRequestCodeOverride: Int = alarmRequestCode,
): ReminderEntity = ReminderEntity(
    id = idOverride,
    occurrenceId = occurrenceIdOverride,
    leadTimeType = ReminderLeadTime.valueOf(leadTimeType),
    isEnabled = isEnabled,
    scheduledTriggerEpochMs = null,
    alarmRequestCode = alarmRequestCodeOverride,
    scheduleState = ReminderScheduleState.UNSCHEDULED,
    updatedAtEpochMs = updatedAtEpochMs,
)

internal fun DailySnapshotEntity.toBackupDto(): DailySnapshotBackupDto = DailySnapshotBackupDto(
    dateLocal = dateLocal.toString(),
    scheduledCount = scheduledCount,
    completedOnTimeCount = completedOnTimeCount,
    completedLateCount = completedLateCount,
    missedCount = missedCount,
    rescheduledCount = rescheduledCount,
    pendingEndOfDayCount = pendingEndOfDayCount,
    completionRatePercent = completionRatePercent,
    computedAtEpochMs = computedAtEpochMs,
)

internal fun DailySnapshotBackupDto.toEntity(): DailySnapshotEntity = DailySnapshotEntity(
    dateLocal = LocalDate.parse(dateLocal),
    scheduledCount = scheduledCount,
    completedOnTimeCount = completedOnTimeCount,
    completedLateCount = completedLateCount,
    missedCount = missedCount,
    rescheduledCount = rescheduledCount,
    pendingEndOfDayCount = pendingEndOfDayCount,
    completionRatePercent = completionRatePercent,
    computedAtEpochMs = computedAtEpochMs,
)
