package com.mutesee.data.recognize

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

@Dao
interface RecognizeDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBatch(batch: BatchEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTracks(tracks: List<TrackEntity>)

    @Update
    suspend fun updateTrack(track: TrackEntity)

    @Update
    suspend fun updateTracks(tracks: List<TrackEntity>)

    @Delete
    suspend fun deleteTrack(track: TrackEntity)

    @Delete
    suspend fun deleteTracks(tracks: List<TrackEntity>)

    @Query("DELETE FROM batches WHERE id = :batchId")
    suspend fun deleteBatch(batchId: String)

    @Query("SELECT * FROM batches ORDER BY createdAt DESC LIMIT 1")
    suspend fun latestBatch(): BatchEntity?

    @Query("SELECT * FROM tracks WHERE batchId = :batchId ORDER BY createdAt ASC, id ASC")
    suspend fun tracksForBatch(batchId: String): List<TrackEntity>
}
