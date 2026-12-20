package com.daymark.app.data.backup

import com.daymark.app.data.local.entities.DailySnapshotEntity
import com.daymark.app.data.local.entities.RecurrenceRuleEntity
import com.daymark.app.data.local.entities.ReminderEntity
import com.daymark.app.data.local.entities.TaskEventEntity
import com.daymark.app.data.local.entities.TaskOccurrenceEntity
import com.daymark.app.data.local.entities.TaskSeriesEntity
import com.daymark.app.domain.model.BackupError
import com.daymark.app.domain.model.BackupImportMode
import com.daymark.app.domain.model.BackupOperationResult
import com.daymark.app.domain.model.BackupRestoreReport
import com.daymark.app.domain.notification.AlarmRequestCode
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Deterministic, JSON-order-independent Safe Merge engine implementing root-first
 * two-pass identity resolution with pre-reserved ID allocation and finite alias retry.
 */
@Singleton
class SafeMergeEngine internal constructor(
    private val maxAliasAttempts: Int,
) {
    @Inject
    constructor() : this(DEFAULT_MAX_ALIAS_ATTEMPTS)

    internal enum class SeriesDisposition {
        REUSED,
        NEW,
        GENUINE_COLLISION,
    }

    internal data class ResolvedSeriesMapping(
        val importedSeries: TaskSeriesBackupDto,
        val destinationId: String,
        val destinationRootSeriesId: String,
        val disposition: SeriesDisposition,
    )

    internal data class SafeMergePlan(
        val seriesMappingsByImportedId: Map<String, ResolvedSeriesMapping>,
        val rootIdMap: Map<String, String>,
        val reusedSeriesIds: Set<String>,
        val seriesToInsert: List<TaskSeriesEntity>,
        val rulesToInsert: List<RecurrenceRuleEntity>,
        val occurrencesToInsert: List<TaskOccurrenceEntity>,
        val eventsToInsert: List<TaskEventEntity>,
        val remindersToInsert: List<ReminderEntity>,
        val snapshotsToInsert: List<DailySnapshotEntity>,
        val newlyImportedOccurrenceDates: Set<LocalDate>,
        val skippedSeriesCount: Int,
        val skippedRulesCount: Int,
        val skippedOccurrencesCount: Int,
        val skippedEventsCount: Int,
        val skippedRemindersCount: Int,
        val skippedSnapshotsCount: Int,
    ) {
        fun toReport(
            preferencesRestored: Boolean,
            remindersReconciled: Boolean,
            alarmPermissionsBlocked: Boolean,
            warningMessage: String? = null,
        ): BackupRestoreReport = BackupRestoreReport(
            mode = BackupImportMode.SAFE_MERGE,
            dataRestored = true,
            preferencesRestored = preferencesRestored,
            remindersReconciled = remindersReconciled,
            alarmPermissionsBlocked = alarmPermissionsBlocked,
            importedSeriesCount = seriesToInsert.size,
            skippedSeriesCount = skippedSeriesCount,
            importedRulesCount = rulesToInsert.size,
            skippedRulesCount = skippedRulesCount,
            importedOccurrencesCount = occurrencesToInsert.size,
            skippedOccurrencesCount = skippedOccurrencesCount,
            importedEventsCount = eventsToInsert.size,
            skippedEventsCount = skippedEventsCount,
            importedRemindersCount = remindersToInsert.size,
            skippedRemindersCount = skippedRemindersCount,
            importedSnapshotsCount = snapshotsToInsert.size,
            skippedSnapshotsCount = skippedSnapshotsCount,
            warningMessage = warningMessage,
        )
    }

    internal fun buildPlan(
        payload: DaymarkBackupPayload,
        existingSeries: List<TaskSeriesEntity>,
        existingRules: List<RecurrenceRuleEntity>,
        existingOccurrences: List<TaskOccurrenceEntity>,
        existingEvents: List<TaskEventEntity>,
        existingReminders: List<ReminderEntity>,
        existingSnapshots: List<DailySnapshotEntity>,
    ): BackupOperationResult<SafeMergePlan> {
        val existingSeriesById = existingSeries.associateBy { it.id }
        val importedOriginalSeriesIds = payload.taskSeries.map { it.id }.toSet()

        // Reserve all existing local IDs and all imported original IDs up front before any alias allocation.
        val allocatedSeriesIds = (existingSeriesById.keys + importedOriginalSeriesIds).toMutableSet()
        val assignedDestinationSeriesIds = mutableSetOf<String>()
        val reusedSeriesIds = mutableSetOf<String>()
        val rootIdMap = mutableMapOf<String, String>()
        val seriesMappingsByImportedId = linkedMapOf<String, ResolvedSeriesMapping>()

        // Stage A, Pass 1: Classify all root series first (id == rootSeriesId), sorted deterministically.
        val importedRoots = payload.taskSeries
            .filter { it.id == it.rootSeriesId }
            .sortedWith(compareBy<TaskSeriesBackupDto>({ it.createdAtEpochMs }, { it.id }))
        val importedChildren = payload.taskSeries
            .filter { it.id != it.rootSeriesId }
            .sortedWith(compareBy<TaskSeriesBackupDto>({ it.createdAtEpochMs }, { it.id }))

        for (impRoot in importedRoots) {
            val existing = existingSeriesById[impRoot.id]
            val mapping = when {
                existing == null -> {
                    assignedDestinationSeriesIds.add(impRoot.id)
                    ResolvedSeriesMapping(
                        importedSeries = impRoot,
                        destinationId = impRoot.id,
                        destinationRootSeriesId = impRoot.rootSeriesId,
                        disposition = SeriesDisposition.NEW,
                    )
                }

                existing.rootSeriesId == impRoot.rootSeriesId &&
                    existing.createdAtEpochMs == impRoot.createdAtEpochMs -> {
                    reusedSeriesIds.add(impRoot.id)
                    assignedDestinationSeriesIds.add(existing.id)
                    ResolvedSeriesMapping(
                        importedSeries = impRoot,
                        destinationId = existing.id,
                        destinationRootSeriesId = existing.rootSeriesId,
                        disposition = SeriesDisposition.REUSED,
                    )
                }

                else -> {
                    val aliasResult = allocateSeriesAlias(
                        importedSeries = impRoot,
                        isRootSeries = true,
                        expectedResolvedRootForChild = null,
                        existingSeriesById = existingSeriesById,
                        importedOriginalSeriesIds = importedOriginalSeriesIds,
                        allocatedSeriesIds = allocatedSeriesIds,
                        assignedDestinationSeriesIds = assignedDestinationSeriesIds,
                    )
                    when (aliasResult) {
                        is BackupOperationResult.Failure -> return aliasResult
                        is BackupOperationResult.PartialSuccess -> return BackupOperationResult.Failure(
                            BackupError.AliasAllocationExhausted(maxAliasAttempts),
                        )
                        is BackupOperationResult.Success -> {
                            val allocated = aliasResult.value
                            if (allocated.disposition == SeriesDisposition.REUSED) {
                                reusedSeriesIds.add(impRoot.id)
                            }
                            allocated
                        }
                    }
                }
            }
            rootIdMap[impRoot.rootSeriesId] = mapping.destinationRootSeriesId
            seriesMappingsByImportedId[impRoot.id] = mapping
        }

        // Historical root IDs referenced by child series or detached occurrences whose root TaskSeries
        // was previously removed must retain their root identity unless an imported root collided.
        for (child in importedChildren) {
            if (child.rootSeriesId !in rootIdMap) {
                rootIdMap[child.rootSeriesId] = child.rootSeriesId
            }
        }
        for (occ in payload.taskOccurrences) {
            val occRoot = occ.rootSeriesId
            if (occRoot != null && occRoot !in rootIdMap) {
                rootIdMap[occRoot] = occRoot
            }
        }

        // Stage A, Pass 2: Classify all child series only after rootIdMap is complete.
        for (impChild in importedChildren) {
            val resolvedRootId = rootIdMap[impChild.rootSeriesId] ?: impChild.rootSeriesId

            val existing = existingSeriesById[impChild.id]
            val canReuseLocal = existing != null &&
                existing.id == impChild.id &&
                existing.createdAtEpochMs == impChild.createdAtEpochMs &&
                existing.rootSeriesId == resolvedRootId &&
                existing.id !in assignedDestinationSeriesIds

            val mapping = when {
                canReuseLocal -> {
                    val local = existing!!
                    reusedSeriesIds.add(impChild.id)
                    assignedDestinationSeriesIds.add(local.id)
                    ResolvedSeriesMapping(
                        importedSeries = impChild,
                        destinationId = local.id,
                        destinationRootSeriesId = local.rootSeriesId,
                        disposition = SeriesDisposition.REUSED,
                    )
                }

                existing == null && impChild.id !in assignedDestinationSeriesIds -> {
                    assignedDestinationSeriesIds.add(impChild.id)
                    ResolvedSeriesMapping(
                        importedSeries = impChild,
                        destinationId = impChild.id,
                        destinationRootSeriesId = resolvedRootId,
                        disposition = SeriesDisposition.NEW,
                    )
                }

                else -> {
                    val aliasResult = allocateSeriesAlias(
                        importedSeries = impChild,
                        isRootSeries = false,
                        expectedResolvedRootForChild = resolvedRootId,
                        existingSeriesById = existingSeriesById,
                        importedOriginalSeriesIds = importedOriginalSeriesIds,
                        allocatedSeriesIds = allocatedSeriesIds,
                        assignedDestinationSeriesIds = assignedDestinationSeriesIds,
                    )
                    when (aliasResult) {
                        is BackupOperationResult.Failure -> return aliasResult
                        is BackupOperationResult.PartialSuccess -> return BackupOperationResult.Failure(
                            BackupError.AliasAllocationExhausted(maxAliasAttempts),
                        )
                        is BackupOperationResult.Success -> {
                            val allocated = aliasResult.value
                            if (allocated.disposition == SeriesDisposition.REUSED) {
                                reusedSeriesIds.add(impChild.id)
                            }
                            allocated
                        }
                    }
                }
            }
            seriesMappingsByImportedId[impChild.id] = mapping
        }

        // Pre-insertion Stage A validation invariants.
        validateSeriesMappings(
            payloadSeries = payload.taskSeries,
            seriesMappingsByImportedId = seriesMappingsByImportedId,
            rootIdMap = rootIdMap,
            reusedSeriesIds = reusedSeriesIds,
            existingSeriesById = existingSeriesById,
            importedOriginalSeriesIds = importedOriginalSeriesIds,
        )?.let { error -> return BackupOperationResult.Failure(error) }

        val seriesToInsert = seriesMappingsByImportedId.values
            .filter { it.disposition != SeriesDisposition.REUSED }
            .map { mapping ->
                mapping.importedSeries.toEntity(
                    idOverride = mapping.destinationId,
                    rootSeriesIdOverride = mapping.destinationRootSeriesId,
                )
            }
        val skippedSeriesCount = payload.taskSeries.size - seriesToInsert.size

        // Stage B1: Recurrence rules — keep existing local rule if destination series already has one.
        val occupiedRuleSeriesIds = existingRules.map { it.seriesId }.toMutableSet()
        val allocatedRuleIds = (existingRules.map { it.id } + payload.recurrenceRules.map { it.id }).toMutableSet()
        val rulesToInsert = mutableListOf<RecurrenceRuleEntity>()
        var skippedRulesCount = 0

        for (impRule in payload.recurrenceRules.sortedBy { it.id }) {
            val destSeriesId = seriesMappingsByImportedId[impRule.seriesId]?.destinationId
            if (destSeriesId == null || destSeriesId in occupiedRuleSeriesIds) {
                skippedRulesCount++
                continue
            }
            val destRuleId = resolveEntityId(
                originalId = impRule.id,
                namespace = "rule",
                salt = destSeriesId,
                existingIds = existingRules.mapTo(mutableSetOf()) { it.id },
                allocatedIds = allocatedRuleIds,
            ) ?: return BackupOperationResult.Failure(BackupError.AliasAllocationExhausted(maxAliasAttempts))

            occupiedRuleSeriesIds.add(destSeriesId)
            rulesToInsert.add(
                impRule.toEntity(
                    idOverride = destRuleId,
                    seriesIdOverride = destSeriesId,
                ),
            )
        }

        // Stage B2: Occurrences — One-time Local Wins, Recurring checks root-lineage date slots.
        val existingOccurrenceIds = existingOccurrences.mapTo(mutableSetOf()) { it.id }
        val allocatedOccurrenceIds = (existingOccurrenceIds + payload.taskOccurrences.map { it.id }).toMutableSet()
        val occupiedRecurringSlots = existingOccurrences
            .filter { it.rootSeriesId != null && it.occurrenceDateLocal != null }
            .mapTo(mutableSetOf()) { it.rootSeriesId!! to it.occurrenceDateLocal!! }

        val importedOccurrenceIdMap = mutableMapOf<String, String>()
        val skippedOccurrenceIds = mutableSetOf<String>()
        val occurrencesToInsert = mutableListOf<TaskOccurrenceEntity>()
        val newlyImportedOccurrenceDates = mutableSetOf<LocalDate>()
        var skippedOccurrencesCount = 0

        for (impOcc in payload.taskOccurrences.sortedWith(compareBy<TaskOccurrenceBackupDto>({ it.createdAtEpochMs }, { it.id }))) {
            val isOneTime = impOcc.seriesId == null && impOcc.rootSeriesId == null && impOcc.occurrenceDateLocal == null
            if (isOneTime) {
                if (impOcc.id in existingOccurrenceIds) {
                    skippedOccurrenceIds.add(impOcc.id)
                    skippedOccurrencesCount++
                } else {
                    importedOccurrenceIdMap[impOcc.id] = impOcc.id
                    val entity = impOcc.toEntity(
                        idOverride = impOcc.id,
                        seriesIdOverride = null,
                        rootSeriesIdOverride = null,
                    )
                    occurrencesToInsert.add(entity)
                    newlyImportedOccurrenceDates.add(entity.dueDateLocal)
                }
                continue
            }

            val resolvedSeriesId = impOcc.seriesId?.let { seriesMappingsByImportedId[it]?.destinationId }
            val resolvedRootId = impOcc.rootSeriesId?.let { rootIdMap[it] ?: it }
                ?: resolvedSeriesId?.let { destId ->
                    seriesMappingsByImportedId.values.firstOrNull { it.destinationId == destId }?.destinationRootSeriesId
                }
            val occSlotDate = impOcc.occurrenceDateLocal?.let { LocalDate.parse(it) }

            if (resolvedRootId != null && occSlotDate != null) {
                val slot = resolvedRootId to occSlotDate
                if (slot in occupiedRecurringSlots) {
                    skippedOccurrenceIds.add(impOcc.id)
                    skippedOccurrencesCount++
                    continue
                }
                occupiedRecurringSlots.add(slot)
            }

            val destOccId = resolveEntityId(
                originalId = impOcc.id,
                namespace = "occ",
                salt = "${resolvedSeriesId.orEmpty()}|${resolvedRootId.orEmpty()}|${impOcc.createdAtEpochMs}",
                existingIds = existingOccurrenceIds,
                allocatedIds = allocatedOccurrenceIds,
            ) ?: return BackupOperationResult.Failure(BackupError.AliasAllocationExhausted(maxAliasAttempts))

            importedOccurrenceIdMap[impOcc.id] = destOccId
            val entity = impOcc.toEntity(
                idOverride = destOccId,
                seriesIdOverride = resolvedSeriesId,
                rootSeriesIdOverride = resolvedRootId,
            )
            occurrencesToInsert.add(entity)
            newlyImportedOccurrenceDates.add(entity.dueDateLocal)
        }

        // Stage B3: TaskEvents — zero orphans if occurrence was skipped.
        val existingEventIds = existingEvents.mapTo(mutableSetOf()) { it.id }
        val allocatedEventIds = (existingEventIds + payload.taskEvents.map { it.id }).toMutableSet()
        val eventsToInsert = mutableListOf<TaskEventEntity>()
        var skippedEventsCount = 0

        for (impEvent in payload.taskEvents.sortedWith(compareBy<TaskEventBackupDto>({ it.occurredAtEpochMs }, { it.id }))) {
            if (impEvent.occurrenceId in skippedOccurrenceIds) {
                skippedEventsCount++
                continue
            }
            val destOccurrenceId = importedOccurrenceIdMap[impEvent.occurrenceId]
            if (destOccurrenceId == null) {
                skippedEventsCount++
                continue
            }
            val destSeriesId = impEvent.seriesId?.let { seriesMappingsByImportedId[it]?.destinationId }
            val destEventId = resolveEntityId(
                originalId = impEvent.id,
                namespace = "event",
                salt = "$destOccurrenceId|${impEvent.occurredAtEpochMs}",
                existingIds = existingEventIds,
                allocatedIds = allocatedEventIds,
            ) ?: return BackupOperationResult.Failure(BackupError.AliasAllocationExhausted(maxAliasAttempts))

            eventsToInsert.add(
                impEvent.toEntity(
                    idOverride = destEventId,
                    occurrenceIdOverride = destOccurrenceId,
                    seriesIdOverride = destSeriesId,
                ),
            )
        }

        // Stage B4: Reminders — zero orphans if occurrence was skipped; imported UNSCHEDULED.
        val existingReminderIds = existingReminders.mapTo(mutableSetOf()) { it.id }
        val existingReminderOccurrences = existingReminders.mapTo(mutableSetOf()) { it.occurrenceId }
        val allocatedReminderIds = (existingReminderIds + payload.reminders.map { it.id }).toMutableSet()
        val remindersToInsert = mutableListOf<ReminderEntity>()
        var skippedRemindersCount = 0

        for (impReminder in payload.reminders.sortedBy { it.id }) {
            if (impReminder.occurrenceId in skippedOccurrenceIds) {
                skippedRemindersCount++
                continue
            }
            val destOccurrenceId = importedOccurrenceIdMap[impReminder.occurrenceId]
            if (destOccurrenceId == null || destOccurrenceId in existingReminderOccurrences) {
                skippedRemindersCount++
                continue
            }
            val destReminderId = resolveEntityId(
                originalId = impReminder.id,
                namespace = "rem",
                salt = destOccurrenceId,
                existingIds = existingReminderIds,
                allocatedIds = allocatedReminderIds,
            ) ?: return BackupOperationResult.Failure(BackupError.AliasAllocationExhausted(maxAliasAttempts))

            existingReminderOccurrences.add(destOccurrenceId)
            remindersToInsert.add(
                impReminder.toUnscheduledEntity(
                    idOverride = destReminderId,
                    occurrenceIdOverride = destOccurrenceId,
                    alarmRequestCodeOverride = AlarmRequestCode.forOccurrence(destOccurrenceId),
                ),
            )
        }

        // Stage B5: DailySnapshots — local snapshots take precedence on date conflicts.
        val existingSnapshotDates = existingSnapshots.mapTo(mutableSetOf()) { it.dateLocal.toString() }
        val snapshotsToInsert = mutableListOf<DailySnapshotEntity>()
        var skippedSnapshotsCount = 0

        for (impSnapshot in payload.dailySnapshots.sortedBy { it.dateLocal }) {
            if (impSnapshot.dateLocal in existingSnapshotDates) {
                skippedSnapshotsCount++
            } else {
                existingSnapshotDates.add(impSnapshot.dateLocal)
                snapshotsToInsert.add(impSnapshot.toEntity())
            }
        }

        return BackupOperationResult.Success(
            SafeMergePlan(
                seriesMappingsByImportedId = seriesMappingsByImportedId,
                rootIdMap = rootIdMap,
                reusedSeriesIds = reusedSeriesIds,
                seriesToInsert = seriesToInsert,
                rulesToInsert = rulesToInsert,
                occurrencesToInsert = occurrencesToInsert,
                eventsToInsert = eventsToInsert,
                remindersToInsert = remindersToInsert,
                snapshotsToInsert = snapshotsToInsert,
                newlyImportedOccurrenceDates = newlyImportedOccurrenceDates,
                skippedSeriesCount = skippedSeriesCount,
                skippedRulesCount = skippedRulesCount,
                skippedOccurrencesCount = skippedOccurrencesCount,
                skippedEventsCount = skippedEventsCount,
                skippedRemindersCount = skippedRemindersCount,
                skippedSnapshotsCount = skippedSnapshotsCount,
            ),
        )
    }

    private fun allocateSeriesAlias(
        importedSeries: TaskSeriesBackupDto,
        isRootSeries: Boolean,
        expectedResolvedRootForChild: String?,
        existingSeriesById: Map<String, TaskSeriesEntity>,
        importedOriginalSeriesIds: Set<String>,
        allocatedSeriesIds: MutableSet<String>,
        assignedDestinationSeriesIds: MutableSet<String>,
    ): BackupOperationResult<ResolvedSeriesMapping> {
        for (attempt in 1..maxAliasAttempts) {
            val rootContext = if (isRootSeries) "ROOT" else expectedResolvedRootForChild.orEmpty()
            val candidate = deterministicUuid(
                "daymark-merge-series|${importedSeries.id}|${importedSeries.rootSeriesId}|$rootContext|${importedSeries.createdAtEpochMs}|$attempt",
            )
            if (candidate in importedOriginalSeriesIds || candidate in assignedDestinationSeriesIds) {
                continue
            }
            val existingAtCandidate = existingSeriesById[candidate]
            if (existingAtCandidate != null) {
                val expectedCandidateRoot = if (isRootSeries) candidate else expectedResolvedRootForChild
                val canReuseRemapped = existingAtCandidate.rootSeriesId == expectedCandidateRoot &&
                    existingAtCandidate.createdAtEpochMs == importedSeries.createdAtEpochMs
                if (canReuseRemapped) {
                    allocatedSeriesIds.add(candidate)
                    assignedDestinationSeriesIds.add(candidate)
                    return BackupOperationResult.Success(
                        ResolvedSeriesMapping(
                            importedSeries = importedSeries,
                            destinationId = candidate,
                            destinationRootSeriesId = existingAtCandidate.rootSeriesId,
                            disposition = SeriesDisposition.REUSED,
                        ),
                    )
                }
                continue
            }
            if (candidate in allocatedSeriesIds) {
                continue
            }
            allocatedSeriesIds.add(candidate)
            assignedDestinationSeriesIds.add(candidate)
            val destinationRoot = if (isRootSeries) candidate else expectedResolvedRootForChild!!
            return BackupOperationResult.Success(
                ResolvedSeriesMapping(
                    importedSeries = importedSeries,
                    destinationId = candidate,
                    destinationRootSeriesId = destinationRoot,
                    disposition = SeriesDisposition.GENUINE_COLLISION,
                ),
            )
        }
        return BackupOperationResult.Failure(BackupError.AliasAllocationExhausted(maxAliasAttempts))
    }

    private fun resolveEntityId(
        originalId: String,
        namespace: String,
        salt: String,
        existingIds: Set<String>,
        allocatedIds: MutableSet<String>,
    ): String? {
        if (originalId !in existingIds) {
            allocatedIds.add(originalId)
            return originalId
        }
        for (attempt in 1..maxAliasAttempts) {
            val candidate = deterministicUuid("daymark-merge-$namespace|$originalId|$salt|$attempt")
            if (candidate !in allocatedIds) {
                allocatedIds.add(candidate)
                return candidate
            }
        }
        return null
    }

    private fun validateSeriesMappings(
        payloadSeries: List<TaskSeriesBackupDto>,
        seriesMappingsByImportedId: Map<String, ResolvedSeriesMapping>,
        rootIdMap: Map<String, String>,
        reusedSeriesIds: Set<String>,
        existingSeriesById: Map<String, TaskSeriesEntity>,
        importedOriginalSeriesIds: Set<String>,
    ): BackupError? {
        if (seriesMappingsByImportedId.size != payloadSeries.size) {
            return BackupError.InvalidLineageOrSchema("Incomplete Safe Merge series mapping")
        }
        val destinations = seriesMappingsByImportedId.values.map { it.destinationId }
        if (destinations.toSet().size != destinations.size) {
            return BackupError.InvalidLineageOrSchema("Duplicate destination TaskSeries ID in Safe Merge mapping")
        }

        for ((importedId, mapping) in seriesMappingsByImportedId) {
            val isReused = importedId in reusedSeriesIds
            if (isReused) {
                val local = existingSeriesById[mapping.destinationId]
                    ?: return BackupError.InvalidLineageOrSchema("Reused series '${mapping.destinationId}' missing locally")
                if (local.rootSeriesId != mapping.destinationRootSeriesId ||
                    local.createdAtEpochMs != mapping.importedSeries.createdAtEpochMs
                ) {
                    return BackupError.InvalidLineageOrSchema("Reused series '${mapping.destinationId}' identity mismatch")
                }
            } else {
                if (mapping.destinationId in existingSeriesById) {
                    return BackupError.InvalidLineageOrSchema("New alias '${mapping.destinationId}' collides with existing local series")
                }
                if (mapping.destinationId != importedId && mapping.destinationId in importedOriginalSeriesIds) {
                    return BackupError.InvalidLineageOrSchema("Generated alias '${mapping.destinationId}' collides with another imported series")
                }
            }

            if (mapping.importedSeries.id != mapping.importedSeries.rootSeriesId) {
                val expectedRoot = rootIdMap[mapping.importedSeries.rootSeriesId]
                    ?: mapping.importedSeries.rootSeriesId
                if (mapping.destinationRootSeriesId != expectedRoot) {
                    return BackupError.InvalidLineageOrSchema("Child series '${mapping.importedSeries.id}' root lineage mismatch")
                }
            } else if (mapping.destinationId != mapping.destinationRootSeriesId) {
                return BackupError.InvalidLineageOrSchema("Root series '${mapping.destinationId}' must equal its rootSeriesId")
            }
        }
        return null
    }

    companion object {
        const val DEFAULT_MAX_ALIAS_ATTEMPTS = 1_024

        internal fun deterministicUuid(seed: String): String =
            UUID.nameUUIDFromBytes(seed.toByteArray(Charsets.UTF_8)).toString()
    }
}
