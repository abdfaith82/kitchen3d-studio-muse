package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * Room Entity representing one manually placed MEP utility point on a wall
 * (plumbing drain, gas outlet, electrical socket, ventilation duct).
 *
 * Added in schema v3: utility points were never stored relationally before,
 * so every water/electric point was lost on save/load.
 */
@Entity(
    tableName = "wall_utility_points",
    primaryKeys = ["projectId", "id"],
    foreignKeys = [
        ForeignKey(
            entity = ProjectMetadataEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["projectId"]),
        Index(value = ["projectId", "wallId"])
    ]
)
data class WallUtilityPointEntity(
    val id: String,
    val projectId: String,
    val wallId: String,
    val type: String, // UtilityPointType name: PLUMBING_DRAIN, GAS_OUTLET, ELECTRICAL_SOCKET, VENTILATION_DUCT
    val offsetFromWallStartMm: Float,
    val elevationFromFloorMm: Float,
    val label: String
)
