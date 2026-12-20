package com.daymark.app.data.backup

import com.daymark.app.domain.model.BackupError
import com.daymark.app.domain.model.BackupOperationResult
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.TaskEventType
import com.daymark.app.domain.model.UserPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupValidatorAndSerializerTest {

    private val serializer = BackupSerializer()
    private val validator = BackupValidator()

    @Test
    fun serializer_verifiesChecksumAndRejectsPayloadModification() {
        val payload = samplePayload()
        val raw = serializer.serializeWithChecksum(payload)

        val valid = serializer.deserializeAndVerifyChecksum(raw)
        assertTrue(valid is BackupOperationResult.Success)
        assertEquals("occ-detached", (valid as BackupOperationResult.Success).value.taskOccurrences.single().id)

        val tamperedRaw = raw.replace("Detached task", "Tampered task")
        val tampered = serializer.deserializeAndVerifyChecksum(tamperedRaw)
        assertTrue(tampered is BackupOperationResult.Failure)
        assertEquals(BackupError.ChecksumMismatch, (tampered as BackupOperationResult.Failure).error)
    }

    @Test
    fun validator_allowsHistoricalRootSeriesIdWithoutExistingRootSeriesRow() {
        val payload = samplePayload()
        val error = validator.validate(payload)
        assertNull(error)
    }

    @Test
    fun validator_rejectsDuplicateRootLineageSlotsAndDanglingForeignKeys() {
        val occ1 = samplePayload().taskOccurrences.single()
        val occ2SameSlot = occ1.copy(id = "occ-detached-2")
        val duplicateSlotError = validator.validate(
            samplePayload().copy(taskOccurrences = listOf(occ1, occ2SameSlot)),
        )
        assertTrue(duplicateSlotError is BackupError.InvalidLineageOrSchema)

        val badEvent = TaskEventBackupDto(
            id = "evt-missing",
            occurrenceId = "non-existent-occ",
            seriesId = null,
            eventType = TaskEventType.CREATED.name,
            localDateKey = "2026-12-18",
            occurredAtEpochMs = 1_000L,
        )
        val fkError = validator.validate(samplePayload().copy(taskEvents = listOf(badEvent)))
        assertTrue(fkError is BackupError.InvalidLineageOrSchema)
    }

    private fun samplePayload(): DaymarkBackupPayload = DaymarkBackupPayload(
        appVersion = "2.4.0",
        exportedAtEpochMs = 1_766_050_000_000L,
        preferences = UserPreferences().toBackupDto(),
        taskSeries = emptyList(),
        recurrenceRules = emptyList(),
        taskOccurrences = listOf(
            TaskOccurrenceBackupDto(
                id = "occ-detached",
                seriesId = null,
                rootSeriesId = "deleted-root-r1",
                occurrenceDateLocal = "2026-12-18",
                title = "Detached task",
                description = "",
                priority = EisenhowerPriority.IMPORTANT_URGENT.name,
                dueDateLocal = "2026-12-18",
                status = OccurrenceStatus.COMPLETED_ON_TIME.name,
                isArchived = false,
                isDetachedFromSeries = true,
                wasEverOverdue = false,
                completedAtEpochMs = 1_766_050_000_000L,
                createdAtEpochMs = 1_766_000_000_000L,
                updatedAtEpochMs = 1_766_050_000_000L,
            ),
        ),
        taskEvents = emptyList(),
        reminders = listOf(
            ReminderBackupDto(
                id = "rem-1",
                occurrenceId = "occ-detached",
                leadTimeType = ReminderLeadTime.NONE.name,
                isEnabled = false,
                alarmRequestCode = 4242,
                scheduleState = "UNSCHEDULED",
                updatedAtEpochMs = 1_766_050_000_000L,
            ),
        ),
        dailySnapshots = emptyList(),
    )
}
