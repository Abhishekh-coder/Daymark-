package com.daymark.app.data.local.converters

import androidx.room.TypeConverter
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.model.TaskEventType
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class DaymarkTypeConverters {

    @TypeConverter
    fun fromLocalDate(value: LocalDate?): String? = value?.format(DateTimeFormatter.ISO_LOCAL_DATE)

    @TypeConverter
    fun toLocalDate(value: String?): LocalDate? = value?.let { LocalDate.parse(it, DateTimeFormatter.ISO_LOCAL_DATE) }

    @TypeConverter
    fun fromLocalTime(value: LocalTime?): String? = value?.format(DateTimeFormatter.ISO_LOCAL_TIME)

    @TypeConverter
    fun toLocalTime(value: String?): LocalTime? = value?.let { LocalTime.parse(it, DateTimeFormatter.ISO_LOCAL_TIME) }

    @TypeConverter
    fun fromPriority(value: EisenhowerPriority?): String? = value?.name

    @TypeConverter
    fun toPriority(value: String?): EisenhowerPriority? = value?.let { EisenhowerPriority.valueOf(it) }

    @TypeConverter
    fun fromRecurrenceFrequency(value: RecurrenceFrequency?): String? = value?.name

    @TypeConverter
    fun toRecurrenceFrequency(value: String?): RecurrenceFrequency? = value?.let { RecurrenceFrequency.valueOf(it) }

    @TypeConverter
    fun fromReminderLeadTime(value: ReminderLeadTime?): String? = value?.name

    @TypeConverter
    fun toReminderLeadTime(value: String?): ReminderLeadTime? = value?.let { ReminderLeadTime.valueOf(it) }

    @TypeConverter
    fun fromOccurrenceStatus(value: OccurrenceStatus?): String? = value?.name

    @TypeConverter
    fun toOccurrenceStatus(value: String?): OccurrenceStatus? = value?.let { OccurrenceStatus.valueOf(it) }

    @TypeConverter
    fun fromTaskEventType(value: TaskEventType?): String? = value?.name

    @TypeConverter
    fun toTaskEventType(value: String?): TaskEventType? = value?.let { TaskEventType.valueOf(it) }

    @TypeConverter
    fun fromReminderScheduleState(value: ReminderScheduleState?): String? = value?.name

    @TypeConverter
    fun toReminderScheduleState(value: String?): ReminderScheduleState? = value?.let { raw ->
        runCatching { ReminderScheduleState.valueOf(raw) }.getOrElse { ReminderScheduleState.UNSCHEDULED }
    }
}
