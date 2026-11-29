package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * Room Entity representing one named group of kitchen elements.
 *
 * Added in schema v3: group names (and lock/visibility) were previously
 * re-derived from element groupIds with a placeholder name on every load,
 * so the user-chosen group name was lost.
 */
@Entity(
    tableName = "project_groups",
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
data class ProjectGroupEntity(
    val id: String,
    val projectId: String,
    val name: String,
    val isLocked: Boolean = false,
    val isVisible: Boolean = true,
    val sortOrder: Int = 0
)
