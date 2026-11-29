package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * Room Entity representing one architectural wall of a project room.
 *
 * Added in schema v3: walls are stored relationally (one row per wall) so the
 * L/U room shape, per-wall lengths, corner angles and enabled state survive
 * save/load instead of being re-derived as four identical rectangular walls.
 */
@Entity(
    tableName = "walls",
    primaryKeys = ["projectId", "id"],
    foreignKeys = [
        ForeignKey(
            entity = ProjectMetadataEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["projectId"])]
)
data class WallEntity(
    val id: String,
    val projectId: String,
    val side: String, // NORTH, EAST, SOUTH, WEST
    val lengthMm: Float,
    val heightMm: Float,
    val thicknessMm: Float = 150f,
    val cornerAngleDegrees: Float = 90f,
    val isEnabled: Boolean = true,
    val sortOrder: Int = 0
)
