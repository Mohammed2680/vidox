package com.example.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [DownloadRecordEntity::class, LinkHistoryEntity::class],
    version = 3,
    exportSchema = false
)
abstract class SafiDatabase : RoomDatabase() {
    abstract fun downloadRecordDao(): DownloadRecordDao
    abstract fun linkHistoryDao(): LinkHistoryDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE download_records ADD COLUMN mediaType TEXT NOT NULL DEFAULT 'VIDEO'")
                db.execSQL("ALTER TABLE download_records ADD COLUMN extractAudioFromVideo INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE download_records ADD COLUMN partialFilePath TEXT")
                db.execSQL("ALTER TABLE download_records ADD COLUMN downloadedBytes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE download_records ADD COLUMN totalBytes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE download_records ADD COLUMN folderName TEXT NOT NULL DEFAULT 'Safi'")
                db.execSQL("ALTER TABLE download_records ADD COLUMN isFavorite INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE download_records ADD COLUMN isPrivate INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE download_records ADD COLUMN isTrashed INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE download_records ADD COLUMN trashedAt INTEGER")
                db.execSQL("ALTER TABLE download_records ADD COLUMN lastPlaybackPositionMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE download_records ADD COLUMN durationSeconds INTEGER")
                db.execSQL("ALTER TABLE download_records ADD COLUMN contentHash TEXT")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS link_history (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        url TEXT NOT NULL,
                        platformName TEXT NOT NULL,
                        title TEXT,
                        thumbnailUrl TEXT,
                        succeeded INTEGER NOT NULL DEFAULT 1,
                        errorMessage TEXT,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE download_records ADD COLUMN requiresAudioMerge INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE download_records ADD COLUMN audioDownloadUrl TEXT")
                db.execSQL("ALTER TABLE download_records ADD COLUMN audioExtension TEXT")
                db.execSQL("ALTER TABLE download_records ADD COLUMN targetResolutionHeight INTEGER")
            }
        }
    }
}
