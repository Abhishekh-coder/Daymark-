package com.daymark.app.data.local.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Explicit Room migration registry.
 * Daymark strictly prohibits destructive fallback migrations so user data is never wiped on upgrade.
 * Add explicit Migration(N, N + 1) objects here whenever DaymarkDatabase.version increments.
 */
object DatabaseMigrations {

    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE task_series ADD COLUMN rootSeriesId TEXT NOT NULL DEFAULT ''")
            db.execSQL("UPDATE task_series SET rootSeriesId = id")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_task_series_rootSeriesId ON task_series(rootSeriesId)")

            db.execSQL("ALTER TABLE task_occurrences ADD COLUMN rootSeriesId TEXT DEFAULT NULL")
            db.execSQL("UPDATE task_occurrences SET rootSeriesId = seriesId WHERE seriesId IS NOT NULL")
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS index_task_occurrences_rootSeriesId_occurrenceDateLocal ON task_occurrences(rootSeriesId, occurrenceDateLocal)",
            )
        }
    }

    val ALL_MIGRATIONS: Array<Migration> = arrayOf(
        MIGRATION_1_2,
    )
}
