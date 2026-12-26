package com.mutesee.data.download

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update

@Entity(tableName = "download_tasks")
data class DownloadTaskEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val source: String,
    val rid: String,
    val requestedLevel: String,
    val actualLevel: String? = null,
    val degraded: Boolean = false,
    val status: String = DownloadStatus.QUEUED,
    val progressBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val fileName: String = "",
    val savedUri: String? = null,
    /** Resolved audio URL kept for "copy direct link" when the setting is on. */
    val directUrl: String? = null,
    val coverUrl: String = "",
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val lyricProvider: String? = null,
    val hasLyrics: Boolean = false,
    val translatedLyrics: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    val completedAt: Long? = null,
)

@Dao
interface DownloadDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(task: DownloadTaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(tasks: List<DownloadTaskEntity>)

    @Update
    suspend fun update(task: DownloadTaskEntity)

    @Query("SELECT * FROM download_tasks ORDER BY createdAt DESC, id DESC")
    suspend fun all(): List<DownloadTaskEntity>

    @Query("SELECT * FROM download_tasks WHERE id = :id")
    suspend fun byId(id: String): DownloadTaskEntity?

    @Query("SELECT * FROM download_tasks WHERE status IN ('queued','downloading') ORDER BY createdAt ASC")
    suspend fun active(): List<DownloadTaskEntity>

    @Query("SELECT id FROM download_tasks WHERE status = 'queued' ORDER BY createdAt ASC, id ASC LIMIT :limit")
    suspend fun queuedIds(limit: Int): List<String>

    @Query("DELETE FROM download_tasks WHERE id = :id")
    suspend fun deleteById(id: String)
}
