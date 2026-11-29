package com.example.data.local.relation

import androidx.room.Embedded
import androidx.room.Relation
import com.example.core.math.Vector3
import com.example.data.local.entity.FurnitureAssetEntity
import com.example.data.local.entity.ProjectGroupEntity
import com.example.data.local.entity.ProjectMetadataEntity
import com.example.data.local.entity.WallEntity
import com.example.data.local.entity.WallOpeningEntity
import com.example.data.local.entity.WallUtilityPointEntity
import com.example.domain.model.*
import com.example.domain.repository.KitchenProject

/**
 * Everything needed to write one project to Room in a single transaction.
 * Produced by [ProjectWithAssets.fromDomain] and consumed by the DAO save calls.
 */
data class ProjectSaveBundle(
    val metadata: ProjectMetadataEntity,
    val assets: List<FurnitureAssetEntity>,
    val openings: List<WallOpeningEntity>,
    val walls: List<WallEntity>,
    val utilityPoints: List<WallUtilityPointEntity>,
    val groups: List<ProjectGroupEntity>
)

/**
 * Composite relational representation of a Project with its embedded metadata,
 * child furniture assets, architectural wall openings, walls, MEP utility
 * points and element groups.
 */
data class ProjectWithAssets(
    @Embedded
    val metadata: ProjectMetadataEntity,

    @Relation(
        parentColumn = "id",
        entityColumn = "projectId"
    )
    val furnitureAssets: List<FurnitureAssetEntity>,

    @Relation(
        parentColumn = "id",
        entityColumn = "projectId"
    )
    val openings: List<WallOpeningEntity>,

    @Relation(
        parentColumn = "id",
        entityColumn = "projectId"
    )
    val walls: List<WallEntity> = emptyList(),

    @Relation(
        parentColumn = "id",
        entityColumn = "projectId"
    )
    val utilityPoints: List<WallUtilityPointEntity> = emptyList(),

    @Relation(
        parentColumn = "id",
        entityColumn = "projectId"
    )
    val groups: List<ProjectGroupEntity> = emptyList()
) {
    /**
     * Converts the database entities into a domain [KitchenProject].
     *
     * Schema v3: walls (with corner angles, enabled state and utility points),
     * the room layout shape, all 12 previously dropped element fields and the
     * stored group names round-trip losslessly. When no wall rows exist (a
     * pre-v3 row written by a caller that only saved metadata/assets/openings),
     * four rectangular walls are derived from the room dimensions as before.
     */
    fun toDomainProject(): KitchenProject {
        val openingsByWallId = openings.groupBy { it.wallId }
        val openingsBySide = openings.groupBy { it.wallSide }
        val pointsByWallId = utilityPoints.groupBy { it.wallId }

        val layoutShape = try {
            RoomLayoutShape.valueOf(metadata.layoutShape)
        } catch (e: Exception) {
            RoomLayoutShape.RECTANGULAR
        }

        val roomWalls: List<Wall> = if (walls.isNotEmpty()) {
            walls.sortedBy { it.sortOrder }.map { wallEntity ->
                val side = try {
                    WallSide.valueOf(wallEntity.side)
                } catch (e: Exception) {
                    WallSide.NORTH
                }
                Wall(
                    id = wallEntity.id,
                    side = side,
                    lengthMm = wallEntity.lengthMm,
                    heightMm = wallEntity.heightMm,
                    thicknessMm = wallEntity.thicknessMm,
                    cornerAngleDegrees = wallEntity.cornerAngleDegrees,
                    isEnabled = wallEntity.isEnabled,
                    openings = (
                        openingsByWallId[wallEntity.id]
                            ?: openingsBySide[side.name]
                            ?: emptyList()
                        ).map { it.toDomainOpening() },
                    utilityPoints = (pointsByWallId[wallEntity.id] ?: emptyList())
                        .map { it.toDomainPoint() }
                )
            }
        } else {
            listOf(
                Wall(
                    id = "wall_north",
                    side = WallSide.NORTH,
                    lengthMm = metadata.roomWidthMm,
                    heightMm = metadata.roomHeightMm,
                    thicknessMm = metadata.wallThicknessMm,
                    openings = openingsBySide[WallSide.NORTH.name]?.map { it.toDomainOpening() } ?: emptyList()
                ),
                Wall(
                    id = "wall_east",
                    side = WallSide.EAST,
                    lengthMm = metadata.roomDepthMm,
                    heightMm = metadata.roomHeightMm,
                    thicknessMm = metadata.wallThicknessMm,
                    openings = openingsBySide[WallSide.EAST.name]?.map { it.toDomainOpening() } ?: emptyList()
                ),
                Wall(
                    id = "wall_south",
                    side = WallSide.SOUTH,
                    lengthMm = metadata.roomWidthMm,
                    heightMm = metadata.roomHeightMm,
                    thicknessMm = metadata.wallThicknessMm,
                    openings = openingsBySide[WallSide.SOUTH.name]?.map { it.toDomainOpening() } ?: emptyList()
                ),
                Wall(
                    id = "wall_west",
                    side = WallSide.WEST,
                    lengthMm = metadata.roomDepthMm,
                    heightMm = metadata.roomHeightMm,
                    thicknessMm = metadata.wallThicknessMm,
                    openings = openingsBySide[WallSide.WEST.name]?.map { it.toDomainOpening() } ?: emptyList()
                )
            )
        }

        val floorMaterial = MaterialFinish.ALL_FINISHES.find { it.id == metadata.floorMaterialId }
            ?: MaterialFinish.PARQUET_OAK_FLOOR
        val wallFinish = MaterialFinish.ALL_FINISHES.find { it.id == metadata.wallFinishId }
            ?: MaterialFinish.WHITE_HIGH_GLOSS

        val room = RoomStructure(
            widthMm = metadata.roomWidthMm,
            depthMm = metadata.roomDepthMm,
            heightMm = metadata.roomHeightMm,
            wallThicknessMm = metadata.wallThicknessMm,
            layoutShape = layoutShape,
            walls = roomWalls,
            floorMaterial = floorMaterial,
            wallFinish = wallFinish
        )

        val elements = furnitureAssets.sortedBy { it.sortOrder }.map { asset ->
            val elementType = try {
                KitchenElementType.valueOf(asset.typeCode)
            } catch (e: Exception) {
                KitchenElementType.values().find { it.code == asset.typeCode }
                    ?: KitchenElementType.BASE_SINGLE_DOOR
            }

            val layer = try {
                LayerType.valueOf(asset.layer)
            } catch (e: Exception) {
                LayerType.fromElementType(elementType)
            }

            val material = MaterialFinish.ALL_FINISHES.find { it.id == asset.materialId }
                ?: MaterialFinish.NATURAL_OAK

            val countertopMat = asset.countertopMaterialId?.let { cId ->
                MaterialFinish.ALL_FINISHES.find { it.id == cId }
            }

            val sidePanelMat = asset.sidePanelMaterialId?.let { sId ->
                MaterialFinish.ALL_FINISHES.find { it.id == sId }
            }

            KitchenElement(
                id = asset.id,
                name = asset.name,
                type = elementType,
                position = Vector3(asset.posX, asset.posY, asset.posZ),
                rotationY = asset.rotationY,
                dimensions = Vector3(asset.dimWidthMm, asset.dimHeightMm, asset.dimDepthMm),
                material = material,
                countertopMaterial = countertopMat,
                isLocked = asset.isLocked,
                isVisible = asset.isVisible,
                groupId = asset.groupId,
                layer = layer,
                linkedBaseElementId = asset.linkedBaseElementId,
                hasBackPanel = asset.hasBackPanel,
                backPanelMaterialType = asset.backPanelMaterialType,
                backGrooveInsetMm = asset.backGrooveInsetMm,
                topStretcherWidthMm = asset.topStretcherWidthMm,
                customBoardThicknessMm = asset.customBoardThicknessMm,
                customAluminumProfileMm = asset.customAluminumProfileMm,
                hasFullSidePanels = asset.hasFullSidePanels,
                sidePanelMaterial = sidePanelMat,
                frontPhotoUri = asset.frontPhotoUri,
                sidePhotoUri = asset.sidePhotoUri,
                customDivisionsCount = asset.customDivisionsCount
            )
        }

        val groups = if (groups.isNotEmpty()) {
            groups.sortedBy { it.sortOrder }.map { groupEntity ->
                KitchenGroup(
                    id = groupEntity.id,
                    name = groupEntity.name,
                    elementIds = elements.filter { it.groupId == groupEntity.id }.map { it.id },
                    isLocked = groupEntity.isLocked,
                    isVisible = groupEntity.isVisible
                )
            }
        } else {
            elements.mapNotNull { it.groupId }.distinct().map { gId ->
                val groupElems = elements.filter { it.groupId == gId }
                KitchenGroup(
                    id = gId,
                    name = "مجموعة $gId",
                    elementIds = groupElems.map { it.id }
                )
            }
        }

        return KitchenProject(
            id = metadata.id,
            name = metadata.name,
            room = room,
            elements = elements,
            groups = groups,
            createdAt = metadata.createdAt
        )
    }

    companion object {
        fun fromDomain(
            project: KitchenProject,
            cameraState: SavedCameraState? = null
        ): ProjectSaveBundle {
            val metadata = ProjectMetadataEntity(
                id = project.id,
                name = project.name,
                createdAt = project.createdAt,
                updatedAt = System.currentTimeMillis(),
                isCurrentActive = true,
                roomWidthMm = project.room.widthMm,
                roomDepthMm = project.room.depthMm,
                roomHeightMm = project.room.heightMm,
                wallThicknessMm = project.room.wallThicknessMm,
                layoutShape = project.room.layoutShape.name,
                floorMaterialId = project.room.floorMaterial.id,
                wallFinishId = project.room.wallFinish.id,
                cameraMode = cameraState?.mode ?: "ORBIT",
                cameraEyeX = cameraState?.eyeX ?: 2500f,
                cameraEyeY = cameraState?.eyeY ?: 1600f,
                cameraEyeZ = cameraState?.eyeZ ?: 2500f,
                cameraTargetX = cameraState?.targetX ?: 2500f,
                cameraTargetY = cameraState?.targetY ?: 850f,
                cameraTargetZ = cameraState?.targetZ ?: 2500f,
                cameraYawDegrees = cameraState?.yaw ?: 35f,
                cameraPitchDegrees = cameraState?.pitch ?: 30f,
                cameraZoomFactor = cameraState?.zoom ?: 1.0f,
                cameraPanX = cameraState?.panX ?: 0f,
                cameraPanY = cameraState?.panY ?: 0f,
                walkEyeHeightMm = cameraState?.walkEyeHeightMm ?: 1600f,
                walkPosX = cameraState?.walkPosX ?: 2100f,
                walkPosY = cameraState?.walkPosY ?: 1600f,
                walkPosZ = cameraState?.walkPosZ ?: 1800f,
                walkLookYaw = cameraState?.walkLookYaw ?: 0f,
                walkLookPitch = cameraState?.walkLookPitch ?: 0f
            )

            val assets = project.elements.mapIndexed { index, elem ->
                FurnitureAssetEntity(
                    id = elem.id,
                    projectId = project.id,
                    name = elem.name,
                    typeCode = elem.type.name,
                    category = elem.type.category.name,
                    layer = elem.layer.name,
                    posX = elem.position.x,
                    posY = elem.position.y,
                    posZ = elem.position.z,
                    dimWidthMm = elem.dimensions.x,
                    dimHeightMm = elem.dimensions.y,
                    dimDepthMm = elem.dimensions.z,
                    rotationY = elem.rotationY,
                    materialId = elem.material.id,
                    countertopMaterialId = elem.countertopMaterial?.id,
                    isLocked = elem.isLocked,
                    isVisible = elem.isVisible,
                    groupId = elem.groupId,
                    sortOrder = index,
                    linkedBaseElementId = elem.linkedBaseElementId,
                    hasBackPanel = elem.hasBackPanel,
                    backPanelMaterialType = elem.backPanelMaterialType,
                    backGrooveInsetMm = elem.backGrooveInsetMm,
                    topStretcherWidthMm = elem.topStretcherWidthMm,
                    customBoardThicknessMm = elem.customBoardThicknessMm,
                    customAluminumProfileMm = elem.customAluminumProfileMm,
                    hasFullSidePanels = elem.hasFullSidePanels,
                    sidePanelMaterialId = elem.sidePanelMaterial?.id,
                    frontPhotoUri = elem.frontPhotoUri,
                    sidePhotoUri = elem.sidePhotoUri,
                    customDivisionsCount = elem.customDivisionsCount
                )
            }

            val walls = project.room.walls.mapIndexed { index, wall ->
                WallEntity(
                    id = wall.id,
                    projectId = project.id,
                    side = wall.side.name,
                    lengthMm = wall.lengthMm,
                    heightMm = wall.heightMm,
                    thicknessMm = wall.thicknessMm,
                    cornerAngleDegrees = wall.cornerAngleDegrees,
                    isEnabled = wall.isEnabled,
                    sortOrder = index
                )
            }

            val utilityPoints = project.room.walls.flatMap { wall ->
                wall.utilityPoints.map { point ->
                    WallUtilityPointEntity(
                        id = point.id,
                        projectId = project.id,
                        wallId = wall.id,
                        type = point.type.name,
                        offsetFromWallStartMm = point.offsetFromWallStartMm,
                        elevationFromFloorMm = point.elevationFromFloorMm,
                        label = point.label
                    )
                }
            }

            val openings = mutableListOf<WallOpeningEntity>()
            project.room.walls.forEach { wall ->
                wall.openings.forEach { op ->
                    openings.add(
                        WallOpeningEntity(
                            id = op.id,
                            projectId = project.id,
                            wallId = wall.id,
                            wallSide = wall.side.name,
                            openingType = op.type.name,
                            offsetMm = op.offsetMm,
                            widthMm = op.widthMm,
                            heightMm = op.heightMm,
                            sillHeightMm = op.sillHeightMm
                        )
                    )
                }
            }

            val groups = project.groups.mapIndexed { index, group ->
                ProjectGroupEntity(
                    id = group.id,
                    projectId = project.id,
                    name = group.name,
                    isLocked = group.isLocked,
                    isVisible = group.isVisible,
                    sortOrder = index
                )
            }

            return ProjectSaveBundle(metadata, assets, openings, walls, utilityPoints, groups)
        }
    }
}

data class SavedCameraState(
    val mode: String = "ORBIT",
    val eyeX: Float = 2500f,
    val eyeY: Float = 1600f,
    val eyeZ: Float = 2500f,
    val targetX: Float = 2500f,
    val targetY: Float = 850f,
    val targetZ: Float = 2500f,
    val yaw: Float = 35f,
    val pitch: Float = 30f,
    val zoom: Float = 1.0f,
    val panX: Float = 0f,
    val panY: Float = 0f,
    val walkEyeHeightMm: Float = 1600f,
    val walkPosX: Float = 2100f,
    val walkPosY: Float = 1600f,
    val walkPosZ: Float = 1800f,
    val walkLookYaw: Float = 0f,
    val walkLookPitch: Float = 0f
)

private fun WallOpeningEntity.toDomainOpening(): WallOpening {
    val oType = try {
        OpeningType.valueOf(openingType)
    } catch (e: Exception) {
        OpeningType.WINDOW
    }
    return WallOpening(
        id = id,
        type = oType,
        offsetMm = offsetMm,
        widthMm = widthMm,
        heightMm = heightMm,
        sillHeightMm = sillHeightMm
    )
}

private fun WallUtilityPointEntity.toDomainPoint(): WallUtilityPoint {
    val pType = try {
        UtilityPointType.valueOf(type)
    } catch (e: Exception) {
        UtilityPointType.ELECTRICAL_SOCKET
    }
    return WallUtilityPoint(
        id = id,
        type = pType,
        offsetFromWallStartMm = offsetFromWallStartMm,
        elevationFromFloorMm = elevationFromFloorMm,
        label = label
    )
}
