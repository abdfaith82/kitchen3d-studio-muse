package com.example

import com.example.core.export.ExportValidator
import com.example.core.export.ExportValidator.ExportFixAction
import com.example.core.export.ExportValidator.ExportIssueCategory
import com.example.core.export.ExportValidator.TransformSubCheck
import com.example.core.export.GltfCloudExporter
import com.example.core.filament.live.FilamentLiveSceneMapper
import com.example.core.filament.live.LivePart
import com.example.core.math.Vector3
import com.example.domain.model.FinishCategory
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import com.example.domain.model.MaterialFinish
import com.example.domain.model.RoomStructure
import com.example.domain.repository.KitchenProject
import com.example.presentation.viewmodel.CameraState
import com.example.core.camera.CameraMode
import com.example.core.filament.live.LiveCamera
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Pre-export validator (Phase C) — mostly pure JVM, no Android.
 *
 * Covers the rules the Blender add-on (tools/blender/kitchen_validator.py)
 * mirrors: naming, duplicate labels, unapplied scale / location /
 * rotation (checked separately), roughness out of range, empty project.
 * The validator must LIST every problem and never silently succeed
 * while the scene is ambiguous.
 *
 * The class runs under Robolectric (like GltfCloudExportTest) because
 * the two end-to-end tests call GltfCloudExporter.exportScene, which
 * builds org.json — an Android stub ("Stub!" RuntimeException) in a
 * plain JVM test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExportValidatorTest {

    private fun oakFinish(roughness: Float = 0.55f): MaterialFinish {
        return MaterialFinish(
            id = "oak",
            name = "Oak",
            category = FinishCategory.WOOD,
            colorHex = 0xFFC8A165,
            roughness = roughness
        )
    }

    private fun glassFinish(): MaterialFinish {
        return MaterialFinish(
            id = "smoked_glass",
            name = "Smoked glass",
            category = FinishCategory.METAL,
            colorHex = 0xFF888888,
            roughness = 0.1f
        )
    }

    private fun element(
        id: String = "base_1",
        name: String = "Base 60",
        position: Vector3 = Vector3(1000f, 0f, 600f),
        rotationY: Float = 0f,
        dimensions: Vector3 = Vector3(600f, 850f, 600f),
        isVisible: Boolean = true,
        material: MaterialFinish = oakFinish()
    ): KitchenElement {
        return KitchenElement(
            id = id,
            name = name,
            type = KitchenElementType.BASE_SINGLE_DOOR,
            position = position,
            rotationY = rotationY,
            dimensions = dimensions,
            material = material,
            countertopMaterial = null,
            isVisible = isVisible
        )
    }

    private fun part(
        label: String = "base_1:carcass",
        roughness: Float = 0.55f,
        isGlass: Boolean = false,
        finish: MaterialFinish? = oakFinish(),
        centerM: FloatArray = floatArrayOf(1.0f, 0.425f, 0.6f),
        sizeM: FloatArray = floatArrayOf(0.6f, 0.85f, 0.6f),
        rotationYDeg: Float = 0f
    ): LivePart {
        return LivePart(
            centerM = centerM,
            sizeM = sizeM,
            rotationYDeg = rotationYDeg,
            colorHex = 0xFFC8A165,
            baseColorLinear = floatArrayOf(0.5f, 0.4f, 0.3f),
            roughness = roughness,
            metallic = 0f,
            castShadows = true,
            receiveShadows = true,
            label = label,
            isGlass = isGlass,
            finish = finish
        )
    }

    private fun project(elements: List<KitchenElement>): KitchenProject {
        return KitchenProject(
            id = "proj-1",
            name = "Test kitchen",
            room = RoomStructure(),
            elements = elements
        )
    }

    // A real camera for the default room (same orbit view the
    // end-to-end tests use): without one the validator correctly
    // reports a missing-camera issue, which the "clean" / exact-count
    // tests below must not trip over.
    private fun testCamera(): LiveCamera {
        return FilamentLiveSceneMapper.buildCamera(
            room = RoomStructure(),
            cameraMode = CameraMode.ORBIT,
            yawDeg = 35f,
            pitchDeg = 30f,
            zoom = 1f,
            panXMm = 0f,
            panYMm = 0f,
            walkPositionMm = Vector3(2500f, 1600f, 2500f),
            walkLookYawDeg = 0f,
            walkLookPitchDeg = 0f,
            isTweening = false
        )
    }

    private fun issuesOfCategory(
        issues: List<ExportValidator.ExportIssue>,
        category: ExportIssueCategory
    ): List<ExportValidator.ExportIssue> {
        return issues.filter { it.category == category }
    }

    @Test
    fun cleanProjectHasNoIssues() {
        val issues = ExportValidator.validateExport(
            project(listOf(element())),
            listOf(part()),
            camera = testCamera()
        )
        assertTrue("expected no issues, got $issues", issues.isEmpty())
    }

    @Test
    fun namingFlagsWhitespaceSpacesAndDuplicateSuffix() {
        val bad = element(id = "base 1.001", name = " Base 60 ")
        val issues = issuesOfCategory(
            ExportValidator.validateExport(project(listOf(bad)), listOf(part(label = "base 1.001:carcass"))),
            ExportIssueCategory.NAMING
        )
        // id: spaces + .001 suffix; name: leading/trailing whitespace + spaces.
        assertTrue(issues.any { it.label == "base 1.001" && it.messageEn.contains("spaces") })
        assertTrue(issues.any { it.label == "base 1.001" && it.messageEn.contains("duplicate suffix") })
        assertTrue(issues.any { it.messageEn.contains("whitespace") })
        assertTrue(issues.all { it.fixable && it.fixAction == ExportFixAction.FIX_NAMING })
    }

    @Test
    fun duplicateNodeLabelsAreFlagged() {
        val issues = issuesOfCategory(
            ExportValidator.validateExport(
                project(listOf(element())),
                listOf(part(), part())
            ),
            ExportIssueCategory.MISSING_OR_DUPLICATE_PART
        )
        assertEquals(1, issues.size)
        assertEquals("base_1:carcass", issues[0].label)
        assertTrue(issues[0].messageEn.contains("duplicated"))
    }

    @Test
    fun duplicateElementIdsAreFlagged() {
        val issues = issuesOfCategory(
            ExportValidator.validateExport(
                project(listOf(element(id = "dup"), element(id = "dup", name = "Second"))),
                listOf(part(label = "dup:carcass"))
            ),
            ExportIssueCategory.MISSING_OR_DUPLICATE_PART
        )
        assertTrue(issues.any { it.label == "dup" && it.messageEn.contains("duplicated") })
    }

    @Test
    fun unappliedScaleFlagsFractionalDimensions() {
        val fractional = element(dimensions = Vector3(600.5f, 850f, 600f))
        val issues = ExportValidator.validateExport(project(listOf(fractional)), listOf(part()))
        val scale = issues.filter {
            it.category == ExportIssueCategory.UNAPPLIED_TRANSFORM &&
                it.transformSubCheck == TransformSubCheck.SCALE
        }
        assertTrue(scale.isNotEmpty())
        assertTrue(scale.all { !it.fixable && it.fixAction == ExportFixAction.SHOW_TRANSFORM_GUIDANCE })
    }

    @Test
    fun unappliedLocationRotationAndScaleAreSplit() {
        val skewed = element(
            position = Vector3(1000.5f, 0f, 600f),
            rotationY = 45f,
            dimensions = Vector3(600f, 850.5f, 600f)
        )
        val issues = ExportValidator.validateExport(project(listOf(skewed)), listOf(part(rotationYDeg = 45f)))
        val subChecks = issues
            .filter { it.category == ExportIssueCategory.UNAPPLIED_TRANSFORM }
            .mapNotNull { it.transformSubCheck }
            .toSet()
        // Location, rotation and scale are three separate issues — never one merged "apply all".
        assertTrue(TransformSubCheck.LOCATION in subChecks)
        assertTrue(TransformSubCheck.ROTATION in subChecks)
        assertTrue(TransformSubCheck.SCALE in subChecks)
    }

    @Test
    fun orthogonalRotationIsNotFlagged() {
        val rotated = element(rotationY = 90f)
        val issues = ExportValidator.validateExport(
            project(listOf(rotated)),
            listOf(part(rotationYDeg = 90f, centerM = floatArrayOf(1.0f, 0.425f, 0.6f)))
        )
        assertTrue(
            issues.none {
                it.category == ExportIssueCategory.UNAPPLIED_TRANSFORM &&
                    it.transformSubCheck == TransformSubCheck.ROTATION
            }
        )
    }

    @Test
    fun roughnessOutOfRangeIsFlagged() {
        val tooSmooth = part(label = "base_1:carcass", roughness = 0.01f)
        val tooRough = part(label = "base_1:door", roughness = 1.5f)
        val issues = issuesOfCategory(
            ExportValidator.validateExport(
                project(listOf(element())),
                listOf(tooSmooth, tooRough),
                camera = testCamera()
            ),
            ExportIssueCategory.EXPORT_SETTINGS
        )
        assertEquals(2, issues.size)
        assertTrue(issues.all { it.fixable && it.fixAction == ExportFixAction.FIX_EXPORT_SETTINGS })
        // Boundary values are accepted.
        val boundary = ExportValidator.validateExport(
            project(listOf(element())),
            listOf(part(roughness = 0.04f), part(label = "base_1:door", roughness = 1.0f)),
            camera = testCamera()
        )
        assertTrue(boundary.none { it.category == ExportIssueCategory.EXPORT_SETTINGS })
    }

    @Test
    fun emptyProjectIsFlagged() {
        val issues = ExportValidator.validateExport(project(emptyList()), emptyList())
        val settings = issuesOfCategory(issues, ExportIssueCategory.EXPORT_SETTINGS)
        assertTrue(settings.any { it.label == "project" && it.messageEn.contains("no elements") })
        // And the missing camera is flagged too (no camera passed).
        assertTrue(settings.any { it.label == "camera" })
    }

    @Test
    fun missingRoomDimensionsAreFlagged() {
        val badRoom = RoomStructure(widthMm = 0f, depthMm = 3600f, heightMm = 2700f)
        val badProject = KitchenProject(id = "p", name = "Bad room", room = badRoom, elements = listOf(element()))
        val issues = issuesOfCategory(
            ExportValidator.validateExport(badProject, listOf(part())),
            ExportIssueCategory.EXPORT_SETTINGS
        )
        assertTrue(issues.any { it.label == "room" })
    }

    @Test
    fun hiddenElementWithExportedPartsIsFlagged() {
        val hidden = element(isVisible = false)
        val issues = issuesOfCategory(
            ExportValidator.validateExport(project(listOf(hidden)), listOf(part())),
            ExportIssueCategory.COLLECTION_PLACEMENT
        )
        assertEquals(1, issues.size)
        assertFalse(issues[0].fixable)
        assertEquals(ExportFixAction.SHOW_COLLECTION_GUIDANCE, issues[0].fixAction)
    }

    @Test
    fun orphanPartWithNoMatchingElementIsFlagged() {
        val issues = issuesOfCategory(
            ExportValidator.validateExport(project(listOf(element())), listOf(part(label = "ghost_9:carcass"))),
            ExportIssueCategory.COLLECTION_PLACEMENT
        )
        assertTrue(issues.any { it.label == "ghost_9:carcass" })
        // Structural labels (floor, walls, ceiling) are NOT orphans.
        val structural = ExportValidator.validateExport(
            project(listOf(element())),
            listOf(part(), part(label = "floor"), part(label = "wall_north:seg-0"))
        )
        assertTrue(
            structural.none {
                it.category == ExportIssueCategory.COLLECTION_PLACEMENT && it.label == "floor"
            }
        )
    }

    @Test
    fun elementWithNoPartsIsFlagged() {
        val issues = issuesOfCategory(
            ExportValidator.validateExport(project(listOf(element(), element(id = "base_2", name = "Base 2"))), listOf(part())),
            ExportIssueCategory.MISSING_OR_DUPLICATE_PART
        )
        assertTrue(issues.any { it.label == "base_2" && it.messageEn.contains("no parts") })
    }

    @Test
    fun glassFinishOnNonGlassPartIsFlagged() {
        val glassy = part(finish = glassFinish(), isGlass = false)
        val issues = issuesOfCategory(
            ExportValidator.validateExport(
                project(listOf(element())),
                listOf(glassy),
                camera = testCamera()
            ),
            ExportIssueCategory.EXPORT_SETTINGS
        )
        assertTrue(issues.any { it.messageEn.contains("OPAQUE") })
        // A real glass part is fine.
        val realGlass = part(finish = glassFinish(), isGlass = true)
        val clean = ExportValidator.validateExport(
            project(listOf(element())),
            listOf(realGlass),
            camera = testCamera()
        )
        assertTrue(clean.none { it.category == ExportIssueCategory.EXPORT_SETTINGS })
    }

    @Test
    fun fixNamingTrimsSpacesAndDedupes() {
        val fixed = ExportValidator.fixNaming(
            project(
                listOf(
                    element(id = "base 1.001", name = " Base 60 "),
                    element(id = "base 1", name = "Base 60"),
                    element(id = "base_1", name = "Third")
                )
            )
        )
        assertEquals("base_1", fixed.elements[0].id)
        assertEquals("Base 60", fixed.elements[0].name)
        assertEquals("base_1_2", fixed.elements[1].id)
        assertEquals("base_1_3", fixed.elements[2].id)
        // Fixed project validates clean on naming.
        val issues = issuesOfCategory(
            ExportValidator.validateExport(fixed, listOf(part(label = "base_1:carcass"))),
            ExportIssueCategory.NAMING
        )
        assertTrue(issues.isEmpty())
    }

    @Test
    fun fixExportSettingsClampsRoughness() {
        val roughElement = element(material = oakFinish(roughness = 1.5f))
        val fixed = ExportValidator.fixExportSettings(project(listOf(roughElement)))
        assertEquals(1.0f, fixed.elements[0].material.roughness, 0.001f)
        val smoothElement = element(material = oakFinish(roughness = 0.01f))
        val fixedSmooth = ExportValidator.fixExportSettings(project(listOf(smoothElement)))
        assertEquals(0.04f, fixedSmooth.elements[0].material.roughness, 0.001f)
    }

    @Test
    fun validateForExportChecksExactlyWhatWouldBeExported() {
        // End-to-end through the real part builder: a normal sample
        // project validates clean, and its export records zero issues.
        val sample = KitchenProject(
            id = "proj-1",
            name = "Test kitchen",
            room = RoomStructure(),
            elements = listOf(element())
        )
        val cameraState = CameraState(
            cameraMode = CameraMode.ORBIT,
            cameraYaw = 35f,
            cameraPitch = 30f,
            cameraZoom = 1f,
            cameraPanX = 0f,
            cameraPanY = 0f,
            walkCameraPosition = Vector3(2500f, 1600f, 2500f),
            walkLookYaw = 0f,
            walkLookPitch = 0f,
            isWalkSprinting = false,
            walkCollisionFeedback = null,
            isCameraTweening = false,
            isCameraAutoRotate = false,
            activeCameraPreset = null
        )
        val camera = FilamentLiveSceneMapper.buildCamera(
            room = sample.room,
            cameraMode = cameraState.cameraMode,
            yawDeg = cameraState.cameraYaw,
            pitchDeg = cameraState.cameraPitch,
            zoom = cameraState.cameraZoom,
            panXMm = cameraState.cameraPanX,
            panYMm = cameraState.cameraPanY,
            walkPositionMm = cameraState.walkCameraPosition,
            walkLookYawDeg = cameraState.walkLookYaw,
            walkLookPitchDeg = cameraState.walkLookPitch,
            isTweening = cameraState.isCameraTweening
        )
        val issues = GltfCloudExporter.validateForExport(
            project = sample,
            camera = camera,
            sunAzimuthDeg = 42f,
            sunElevationDeg = 55f,
            sunIntensityLux = 100_000f
        )
        assertTrue("expected no issues, got $issues", issues.isEmpty())
        // The export records the validation in extras.validation.
        // (String checks, not org.json: JSONObject is an Android stub
        // that throws in plain JVM unit tests.)
        val gltf = GltfCloudExporter.exportScene(
            project = sample,
            camera = camera,
            cameraState = cameraState,
            sunAzimuthDeg = 42f,
            sunElevationDeg = 55f,
            sunIntensityLux = 100_000f,
            validationIssues = issues,
            exportConfirmedWithWarnings = false
        )
        assertTrue(gltf.contains("\"issueCount\": 0"))
        assertTrue(gltf.contains("\"confirmedWithWarnings\": false"))
        // Node/material format unchanged apart from the v1.5 extras.
        assertTrue(gltf.contains("\"exporterVersion\": \"1.5\""))
    }

    @Test
    fun exportRecordsIssuesWhenConfirmedWithWarnings() {
        val bad = element(id = "base 1", name = "Base 1")
        val badProject = project(listOf(bad))
        val cameraState = CameraState(
            cameraMode = CameraMode.ORBIT,
            cameraYaw = 35f,
            cameraPitch = 30f,
            cameraZoom = 1f,
            cameraPanX = 0f,
            cameraPanY = 0f,
            walkCameraPosition = Vector3(2500f, 1600f, 2500f),
            walkLookYaw = 0f,
            walkLookPitch = 0f,
            isWalkSprinting = false,
            walkCollisionFeedback = null,
            isCameraTweening = false,
            isCameraAutoRotate = false,
            activeCameraPreset = null
        )
        val camera = FilamentLiveSceneMapper.buildCamera(
            room = badProject.room,
            cameraMode = cameraState.cameraMode,
            yawDeg = cameraState.cameraYaw,
            pitchDeg = cameraState.cameraPitch,
            zoom = cameraState.cameraZoom,
            panXMm = cameraState.cameraPanX,
            panYMm = cameraState.cameraPanY,
            walkPositionMm = cameraState.walkCameraPosition,
            walkLookYawDeg = cameraState.walkLookYaw,
            walkLookPitchDeg = cameraState.walkLookPitch,
            isTweening = cameraState.isCameraTweening
        )
        val issues = GltfCloudExporter.validateForExport(
            project = badProject,
            camera = camera,
            sunAzimuthDeg = 42f,
            sunElevationDeg = 55f,
            sunIntensityLux = 100_000f
        )
        assertTrue(issues.any { it.category == ExportIssueCategory.NAMING })
        val gltf = GltfCloudExporter.exportScene(
            project = badProject,
            camera = camera,
            cameraState = cameraState,
            sunAzimuthDeg = 42f,
            sunElevationDeg = 55f,
            sunIntensityLux = 100_000f,
            validationIssues = issues,
            exportConfirmedWithWarnings = true
        )
        assertTrue(gltf.contains("\"issueCount\": ${issues.size}"))
        assertTrue(gltf.contains("\"confirmedWithWarnings\": true"))
        assertTrue(gltf.contains("\"NAMING\""))
    }
}
