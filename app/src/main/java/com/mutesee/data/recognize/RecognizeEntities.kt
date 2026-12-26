package com.mutesee.data.recognize

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "batches")
data class BatchEntity(
    @PrimaryKey val id: String,
    val source: String,
    val imagePath: String? = null,
    val imagePaths: String? = null,
    val createdAt: Long,
)

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val id: String,
    val batchId: String,
    val rawText: String?,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val confidence: Float = 0f,
    val source: String? = null,
    val rid: String? = null,
    val level: String? = null,
    val candidatesJson: String? = null,
    val status: String = "pending",
    val createdAt: Long,
)
