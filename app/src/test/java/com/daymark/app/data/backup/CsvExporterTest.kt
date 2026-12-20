package com.daymark.app.data.backup

import com.daymark.app.data.local.entities.DailySnapshotEntity
import com.daymark.app.data.local.entities.TaskOccurrenceEntity
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class CsvExporterTest {

    private val exporter = CsvExporter()

    @Test
    fun export_escapesRfc4180CharactersAndNeutralizesSpreadsheetFormulas() {
        val archivedFormulaTask = TaskOccurrenceEntity(
            id = "occ-1",
            seriesId = null,
            rootSeriesId = null,
            occurrenceDateLocal = null,
            title = "=CMD(\"calc\"), \"urgent\"\nline2",
            description = "+SUM(A1:A5) | -1+1 | @evil\t\r",
            priority = EisenhowerPriority.IMPORTANT_URGENT,
            dueDateLocal = LocalDate.of(2026, 12, 18),
            startTimeLocal = LocalTime.of(9, 0),
            endTimeLocal = LocalTime.of(10, 0),
            dueTimeLocal = LocalTime.of(10, 0),
            status = OccurrenceStatus.COMPLETED_ON_TIME,
            isArchived = true,
            archivedAtEpochMs = 2_000L,
            preArchiveStatus = OccurrenceStatus.COMPLETED_ON_TIME,
            isDetachedFromSeries = false,
            wasEverOverdue = false,
            completedAtEpochMs = 1_500L,
            createdAtEpochMs = 1_000L,
            updatedAtEpochMs = 2_000L,
        )
        val normalTask = TaskOccurrenceEntity(
            id = "occ-2",
            seriesId = null,
            rootSeriesId = null,
            occurrenceDateLocal = null,
            title = "\tTabbed formula",
            description = "-42 subtraction",
            priority = EisenhowerPriority.NOT_IMPORTANT_NOT_URGENT,
            dueDateLocal = LocalDate.of(2026, 12, 19),
            startTimeLocal = null,
            endTimeLocal = null,
            dueTimeLocal = null,
            status = OccurrenceStatus.PENDING,
            isArchived = false,
            archivedAtEpochMs = null,
            preArchiveStatus = null,
            isDetachedFromSeries = false,
            wasEverOverdue = false,
            completedAtEpochMs = null,
            createdAtEpochMs = 1_100L,
            updatedAtEpochMs = 1_100L,
        )
        val snapshot = DailySnapshotEntity(
            dateLocal = LocalDate.of(2026, 12, 18),
            scheduledCount = 2,
            completedOnTimeCount = 1,
            completedLateCount = 0,
            missedCount = 0,
            rescheduledCount = 0,
            pendingEndOfDayCount = 1,
            completionRatePercent = 50f,
            computedAtEpochMs = 2_000L,
        )

        val csv = exporter.export(
            occurrences = listOf(archivedFormulaTask, normalTask),
            snapshots = listOf(snapshot),
        )

        assertTrue(csv.contains("\"'=CMD(\"\"calc\"\"), \"\"urgent\"\"\nline2\""))
        assertTrue(csv.contains("\"'+SUM(A1:A5) | -1+1 | @evil\t\r\""))
        assertTrue(csv.contains("\"'\tTabbed formula\""))
        assertTrue(csv.contains("\"'-42 subtraction\""))
        assertTrue(csv.contains("\"COMPLETED_ON_TIME\",\"true\",\"\",\"\"")) // status + isArchived = true
        assertTrue(csv.contains("\"DAILY_SNAPSHOT\",\"2026-12-18\",\"\",\"\",\"\",\"2026-12-18\",\"\",\"50.00\",\"\",\"\",\"\",\"2\",\"1\",\"0\",\"0\",\"0\""))
        assertFalse(csv.contains("\"=CMD"))
        assertFalse(csv.contains("\"+SUM"))
        assertFalse(csv.contains("\"-42"))
    }

    @Test
    fun formatCsvField_neutralizesWhitespaceNewlineAndControlPrefixedFormulasWhilePreservingSafeText() {
        val dangerousInputs = listOf(
            "=SUM(A1:A2)",
            "+1+1",
            "-cmd|'/C calc'!A0",
            "@SUM(1,2)",
            "  =SUM(A1)",
            "\t=CMD()",
            " \t +1+1",
            "   -42",
            "  @evil",
            "\n=CMD()",
            "\r=SUM(A1)",
            "\r\n+1+1",
            "\n\t-42",
            "\u0000=CMD",
            "\u000B+1",
            "\u000C@SUM",
            "\u0000\n =evil",
        )
        dangerousInputs.forEach { raw ->
            val formatted = exporter.formatCsvField(raw)
            assertTrue("Expected apostrophe neutralization for input=$raw but got $formatted", formatted.startsWith("\"'"))
            assertTrue(formatted.endsWith("\""))
        }

        // Ordinary text & spaces without formula triggers must not receive spurious apostrophes.
        assertEquals("\"Plain title\"", exporter.formatCsvField("Plain title"))
        assertEquals("\"  Indented note\"", exporter.formatCsvField("  Indented note"))
        assertEquals("\"Quote \"\"here\"\"\"", exporter.formatCsvField("Quote \"here\""))
    }
}
