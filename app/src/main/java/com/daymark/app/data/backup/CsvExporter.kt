package com.daymark.app.data.backup

import com.daymark.app.data.local.entities.DailySnapshotEntity
import com.daymark.app.data.local.entities.TaskOccurrenceEntity
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Generates portable, RFC-4180 compliant read-only CSV exports of tasks and
 * daily analytics snapshots with spreadsheet formula neutralization.
 */
@Singleton
class CsvExporter @Inject constructor() {

    fun export(
        occurrences: List<TaskOccurrenceEntity>,
        snapshots: List<DailySnapshotEntity>,
    ): String {
        val sb = StringBuilder()
        sb.appendLine(
            listOf(
                "record_type",
                "id_or_date",
                "title",
                "description",
                "priority",
                "due_date",
                "due_time",
                "status_or_rate",
                "archived",
                "series_id",
                "root_series_id",
                "scheduled_count",
                "completed_on_time",
                "completed_late",
                "missed_count",
                "rescheduled_count",
            ).joinToString(",") { formatCsvField(it) },
        )

        for (occ in occurrences) {
            sb.appendLine(
                listOf(
                    "TASK_OCCURRENCE",
                    occ.id,
                    occ.title,
                    occ.description,
                    occ.priority.name,
                    occ.dueDateLocal.toString(),
                    occ.dueTimeLocal?.toString().orEmpty(),
                    occ.status.name,
                    occ.isArchived.toString(),
                    occ.seriesId.orEmpty(),
                    occ.rootSeriesId.orEmpty(),
                    "",
                    "",
                    "",
                    "",
                    "",
                ).joinToString(",") { formatCsvField(it) },
            )
        }

        for (snap in snapshots) {
            sb.appendLine(
                listOf(
                    "DAILY_SNAPSHOT",
                    snap.dateLocal.toString(),
                    "",
                    "",
                    "",
                    snap.dateLocal.toString(),
                    "",
                    String.format(java.util.Locale.ENGLISH, "%.2f", snap.completionRatePercent),
                    "",
                    "",
                    "",
                    snap.scheduledCount.toString(),
                    snap.completedOnTimeCount.toString(),
                    snap.completedLateCount.toString(),
                    snap.missedCount.toString(),
                    snap.rescheduledCount.toString(),
                ).joinToString(",") { formatCsvField(it) },
            )
        }

        return sb.toString()
    }

    internal fun formatCsvField(raw: String): String {
        val neutralized = neutralizeFormula(raw)
        val escaped = neutralized.replace("\"", "\"\"")
        return "\"$escaped\""
    }

    internal fun neutralizeFormula(value: String): String {
        if (value.isEmpty()) return value
        val first = value.first()
        val firstSignificantIndex = value.indexOfFirst { !it.isWhitespace() && !it.isISOControl() }
        val firstSignificant = if (firstSignificantIndex >= 0) value[firstSignificantIndex] else null
        val startsWithDangerousChar =
            first == '=' || first == '+' || first == '-' || first == '@' ||
                first == '\t' || first == '\r' || first == '\n'
        val leadingWsControlBeforeFormula =
            firstSignificant == '=' || firstSignificant == '+' ||
                firstSignificant == '-' || firstSignificant == '@'
        return if (startsWithDangerousChar || leadingWsControlBeforeFormula) {
            "'$value"
        } else {
            value
        }
    }
}
