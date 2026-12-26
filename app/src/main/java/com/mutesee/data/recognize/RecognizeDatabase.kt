package com.mutesee.data.recognize

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.mutesee.data.download.DownloadDao
import com.mutesee.data.download.DownloadTaskEntity
import com.mutesee.data.history.PlayHistoryDao
import com.mutesee.data.history.PlayHistoryEntity
import com.mutesee.data.playlist.SavedPlaylistDao
import com.mutesee.data.playlist.SavedPlaylistEntity
import com.mutesee.data.source.CustomSourceDao
import com.mutesee.data.source.CustomSourceEntity

@Database(
    entities = [
        BatchEntity::class,
        TrackEntity::class,
        DownloadTaskEntity::class,
        PlayHistoryEntity::class,
        SavedPlaylistEntity::class,
        CustomSourceEntity::class,
    ],
    version = 6,
    exportSchema = false,
)
abstract class RecognizeDatabase : RoomDatabase() {
    abstract fun recognizeDao(): RecognizeDao

    abstract fun downloadDao(): DownloadDao

    abstract fun playHistoryDao(): PlayHistoryDao

    abstract fun savedPlaylistDao(): SavedPlaylistDao

    abstract fun customSourceDao(): CustomSourceDao

    companion object {
        /** Adds the list of screenshots of a batch (floating capture can take several). */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE batches ADD COLUMN imagePaths TEXT")
            }
        }

        /** Adds the download queue table. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `download_tasks` (" +
                        "`id` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, " +
                        "`album` TEXT NOT NULL, `source` TEXT NOT NULL, `rid` TEXT NOT NULL, " +
                        "`requestedLevel` TEXT NOT NULL, `actualLevel` TEXT, `degraded` INTEGER NOT NULL, " +
                        "`status` TEXT NOT NULL, `progressBytes` INTEGER NOT NULL, `totalBytes` INTEGER NOT NULL, " +
                        "`fileName` TEXT NOT NULL, `savedUri` TEXT, `coverUrl` TEXT NOT NULL, " +
                        "`errorCode` TEXT, `errorMessage` TEXT, `lyricProvider` TEXT, " +
                        "`hasLyrics` INTEGER NOT NULL, `translatedLyrics` INTEGER NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `completedAt` INTEGER, " +
                        "PRIMARY KEY(`id`))",
                )
            }
        }

        /** Adds the saved direct link column to download tasks. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN directUrl TEXT")
            }
        }

        /** Adds the user-saved playlists ("我的歌单") and custom sources tables. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `saved_playlists` (" +
                        "`id` TEXT NOT NULL, `title` TEXT NOT NULL, `platform` TEXT NOT NULL, " +
                        "`kind` TEXT NOT NULL, `coverUrl` TEXT NOT NULL, `sourceUrl` TEXT NOT NULL, " +
                        "`songsJson` TEXT NOT NULL, `songCount` INTEGER NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `custom_sources` (" +
                        "`id` TEXT NOT NULL, `name` TEXT NOT NULL, `json` TEXT NOT NULL, " +
                        "`enabled` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))",
                )
            }
        }

        /** Adds the played-song history table. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `play_history` (" +
                        "`id` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, " +
                        "`album` TEXT NOT NULL, `source` TEXT NOT NULL, `rid` TEXT NOT NULL, " +
                        "`coverUrl` TEXT NOT NULL, `durationSeconds` REAL, `songJson` TEXT NOT NULL, " +
                        "`playedAt` INTEGER NOT NULL, `playCount` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))",
                )
            }
        }
    }
}
