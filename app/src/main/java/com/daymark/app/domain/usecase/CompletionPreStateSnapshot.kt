package com.daymark.app.domain.usecase

import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.ReminderScheduleState
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class CompletionPreStateSnapshot(
    val status: String,
    val wasEverOverdue: Boolean,
    val completedAtEpochMs: Long? = null,
    val reminderState: String? = null,
    val reminderTriggerEpochMs: Long? = null,
) {
    fun toOccurrenceStatus(): OccurrenceStatus = OccurrenceStatus.valueOf(status)
    fun toReminderState(): ReminderScheduleState? = reminderState?.let { raw ->
        runCatching { ReminderScheduleState.valueOf(raw) }.getOrNull()
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun encode(
            status: OccurrenceStatus,
            wasEverOverdue: Boolean,
            completedAtEpochMs: Long?,
            reminderState: ReminderScheduleState?,
            reminderTriggerEpochMs: Long?,
        ): String = json.encodeToString(
            CompletionPreStateSnapshot(
                status = status.name,
                wasEverOverdue = wasEverOverdue,
                completedAtEpochMs = completedAtEpochMs,
                reminderState = reminderState?.name,
                reminderTriggerEpochMs = reminderTriggerEpochMs,
            ),
        )

        fun decode(raw: String?): CompletionPreStateSnapshot? =
            raw?.let { runCatching { json.decodeFromString<CompletionPreStateSnapshot>(it) }.getOrNull() }
    }
}
