package com.example

import com.example.core.command.CommandHistory
import com.example.core.command.TransformCommand
import com.example.core.geometry.CollisionDetector
import com.example.core.geometry.SmartSnapper
import com.example.core.geometry.WallGeometryCutter
import com.example.core.math.Vector3
import com.example.domain.model.*
import org.junit.Assert.*
import org.junit.Test

/**
 * Phase E step 5 — split out of ExampleUnitTest.kt (audit F-02):
 * the old KitchenStudioEngineTest class held 33 tests for ~20
 * unrelated subsystems in one 1,240-line file. This file holds
 * the 10 tests for camera, lighting, PBR and walkthrough, moved verbatim — no test was edited or
 * deleted in the move.
 */
class EngineCameraRenderTest {

    @Test
    fun testPerspectiveCalibrator_HorizonAndCamera() {
        val quad = com.example.core.perspective.FloorCalibrationQuad(
            frontLeft = androidx.compose.ui.geometry.Offset(100f, 800f),
            frontRight = androidx.compose.ui.geometry.Offset(900f, 800f),
            backRight = androidx.compose.ui.geometry.Offset(700f, 400f),
            backLeft = androidx.compose.ui.geometry.Offset(300f, 400f)
        )

        val cam = com.example.core.perspective.PerspectiveCalibrator.calibrateFromFloorQuad(
            quad = quad,
            imageWidth = 1000f,
            imageHeight = 1000f
        )

        assertTrue(cam.cameraPosition.y > 500f) // Camera is elevated above floor
        assertTrue(cam.pitchDegrees > 0f) // Looking downward at floor
        // Test projection of point on floor
        val projected = cam.project3DToImage(com.example.core.math.Vector3(1500f, 0f, 1500f))
        assertNotNull(projected)
    }


    @Test
    fun testPbrMaterials_CookTorranceMathAndRefraction() {
        val marble = com.example.core.filament.PbrMaterial.POLISHED_CARRARA_MARBLE
        assertEquals(0.08f, marble.roughness, 0.001f)
        assertEquals(1.0f, marble.clearcoat, 0.001f)
        assertEquals(0.0f, marble.metallic, 0.001f)

        // F0 computation for dielectric
        val f0Dielectric = com.example.core.filament.PbrShadingMath.computeF0(
            baseColor = marble.baseColor,
            metallic = marble.metallic,
            reflectance = marble.reflectance
        )
        // 0.16 * 0.65^2 = 0.0676
        assertEquals(0.0676f, f0Dielectric.x, 0.005f)

        // GGX distribution
        val d = com.example.core.filament.PbrShadingMath.distributionGgx(nDotH = 1.0f, roughness = 0.5f)
        assertTrue(d > 0f)

        // Snell's Law refraction for glass (IOR = 1.52)
        val incident = com.example.core.math.Vector3(0f, -1f, 1f).normalized()
        val normal = com.example.core.math.Vector3(0f, 1f, 0f)
        val refracted = com.example.core.filament.PbrShadingMath.refract(incident, normal, eta = 1.0f / 1.52f)
        assertNotNull(refracted)
        assertTrue(refracted!!.y < 0f) // Continues downward into medium
    }


    @Test
    fun testDeviceProfiler_QualityTierAssignment() {
        // High quality settings check
        val highSettings = com.example.core.filament.DeviceProfiler.getSettings(com.example.core.filament.QualityLevel.HIGH)
        assertTrue(highSettings.enableCookTorranceGGX)
        assertTrue(highSettings.enableClearcoatLobe)
        assertTrue(highSettings.enableTransmissionRefraction)
        assertEquals(2048, highSettings.shadowMapResolution)

        // Low quality settings check
        val lowSettings = com.example.core.filament.DeviceProfiler.getSettings(com.example.core.filament.QualityLevel.LOW)
        assertFalse(lowSettings.enableCookTorranceGGX)
        assertFalse(lowSettings.enableTransmissionRefraction)
        assertEquals(512, lowSettings.shadowMapResolution)
    }


    @Test
    fun testLightingEngine_SunLightAndLedStrips() {
        val sun = com.example.core.filament.DirectionalSunLight(
            azimuthDegrees = 90f, // East
            elevationDegrees = 45f,
            colorTemperatureKelvin = 5500f,
            illuminanceLux = 50000f
        )
        val dir = sun.directionToLight
        assertTrue(dir.x > 0f) // East positive X
        assertTrue(dir.y > 0f) // Above horizon positive Y

        val kelvinColor = com.example.core.filament.ColorTemperatureConverter.kelvinToRgb(3000f)
        // Warm 3000K should have more red than blue
        assertTrue(kelvinColor.x > kelvinColor.z)

        // Under-Cabinet LED generator
        val wallCabinet = com.example.domain.model.KitchenElement(
            id = "cab_upper_1",
            name = "خزانة علوية",
            type = com.example.domain.model.KitchenElementType.WALL_DOUBLE_DOOR,
            position = com.example.core.math.Vector3(1000f, 1500f, 600f), // elevated
            dimensions = com.example.core.math.Vector3(900f, 750f, 350f)
        )
        val ledStrips = com.example.core.filament.UnderCabinetLedGenerator.generateLedStrips(
            elements = listOf(wallCabinet),
            colorTempKelvin = 3200f
        )
        assertTrue(ledStrips.isNotEmpty())
        assertEquals(3200f, ledStrips[0].colorTemperatureKelvin, 0.01f)
        // Direction points downward onto countertop
        assertEquals(-1.0f, ledStrips[0].direction.y, 0.01f)
    }


    @Test
    fun testCameraExposure_Ev100AndAcesToneMapping() {
        val exposure = com.example.core.filament.CameraExposure(
            apertureFNumber = 4.0f,
            shutterSpeedSeconds = 1.0f / 125.0f,
            iso = 100f,
            useAcesToneMapping = true
        )
        // EV100 = log2(16 / (1/125)) - log2(1) = log2(2000) approx 10.965
        assertEquals(10.965f, exposure.ev100, 0.1f)
        assertTrue(exposure.exposureMultiplier > 0f)

        // ACES Tone mapping maps HDR values into [0..1]
        val hdrColor = com.example.core.math.Vector3(2.5f, 5.0f, 10.0f)
        val ldrColor = exposure.toneMapAces(hdrColor)
        assertTrue(ldrColor.x in 0f..1f)
        assertTrue(ldrColor.y in 0f..1f)
        assertTrue(ldrColor.z in 0f..1f)
    }


    @Test
    fun testWalkthroughCollision_WallBoundariesAndEyeHeight() {
        val room = RoomStructure(widthMm = 4000f, depthMm = 3000f, heightMm = 2800f)
        val elements = emptyList<KitchenElement>()

        // 1. Candidate position trying to penetrate west wall (x = -500mm)
        val candidatePos = Vector3(x = -500f, y = 1600f, z = 1500f)
        val result = com.example.core.camera.WalkthroughCollisionEngine.resolveMovement(
            currentPos = Vector3(1000f, 1600f, 1500f),
            candidatePos = candidatePos,
            room = room,
            elements = elements,
            bodyRadiusMm = 280f,
            eyeHeightMm = 1600f
        )

        assertTrue(result.hasCollided)
        assertEquals(1600f, result.resolvedPosition.y, 0.01f) // Fixed eye level
        val minAllowedX = 280f + com.example.core.camera.WalkthroughCollisionEngine.MIN_WALL_MARGIN_MM
        assertEquals(minAllowedX, result.resolvedPosition.x, 0.01f)
    }


    @Test
    fun testWalkthroughCollision_CabinetObstacleSliding() {
        val room = RoomStructure(widthMm = 5000f, depthMm = 5000f, heightMm = 2800f)
        // Cabinet at (x = 2000, z = 2000, width = 1000, depth = 600, height = 850)
        val cabinet = KitchenElement(
            id = "test_cab",
            name = "خزانة أرضية 100سم",
            type = KitchenElementType.BASE_DOUBLE_DOOR,
            position = Vector3(2000f, 0f, 2000f),
            dimensions = Vector3(1000f, 850f, 600f)
        )

        // Try walking directly into the center of the cabinet from the front (z = 2100)
        val candidateInside = Vector3(x = 2500f, y = 1600f, z = 2300f)
        val result = com.example.core.camera.WalkthroughCollisionEngine.resolveMovement(
            currentPos = Vector3(2500f, 1600f, 3500f),
            candidatePos = candidateInside,
            room = room,
            elements = listOf(cabinet),
            bodyRadiusMm = 280f,
            eyeHeightMm = 1600f
        )

        assertTrue(result.hasCollided)
        assertEquals(cabinet.name, result.collidedObstacleName)
        // Position must be pushed outside the cabinet
        val resolvedZ = result.resolvedPosition.z
        assertTrue("Camera must be pushed outside cabinet: $resolvedZ", resolvedZ > 2600f || resolvedZ < 2000f)
        assertEquals(1600f, result.resolvedPosition.y, 0.01f)
    }


    @Test
    fun testCameraTweening_EasingAndShortestAngleLerp() {
        // Cubic Ease-In-Out
        assertEquals(0f, com.example.core.camera.CameraTweenEngine.easeInOutCubic(0f), 0.001f)
        assertEquals(0.5f, com.example.core.camera.CameraTweenEngine.easeInOutCubic(0.5f), 0.001f)
        assertEquals(1f, com.example.core.camera.CameraTweenEngine.easeInOutCubic(1f), 0.001f)

        // Shortest arc angle lerp: from 350° to 10° halfway should be 0° (360°/0°)
        val midAngle = com.example.core.camera.CameraTweenEngine.lerpAngleDegrees(350f, 10f, 0.5f)
        assertEquals(0f, midAngle, 0.01f)

        // Preset Pose Calculation for Top View
        val room = RoomStructure(widthMm = 4000f, depthMm = 3000f, heightMm = 2800f)
        val topPose = com.example.core.camera.CameraTweenEngine.computePresetPose(
            preset = com.example.core.camera.CameraNavigationPreset.TOP_VIEW,
            room = room
        )
        assertEquals(com.example.core.camera.CameraMode.TOP_DOWN, topPose.mode)
        assertEquals(89.5f, topPose.pitchDegrees, 0.1f)
        assertEquals(0f, topPose.yawDegrees, 0.1f)
    }


    @Test
    fun testArchViz3DVisualizationAndPromptEngine() {
        val room = RoomStructure(widthMm = 4200f, depthMm = 3600f, heightMm = 2700f)
        val elem1 = KitchenElement(
            id = "cab_oak_1",
            name = "خزانة بلوط طبيعي",
            type = KitchenElementType.BASE_DOUBLE_DOOR,
            position = Vector3(1200f, 0f, 300f),
            dimensions = Vector3(900f, 850f, 600f)
        )
        val project = com.example.domain.repository.KitchenProject(
            id = "proj_archviz",
            name = "مشروع رندر معماري",
            room = room,
            elements = listOf(elem1)
        )

        // Verify all 4 real-time ArchViz 3D Viewport modes exist
        val modes = com.example.presentation.ui.ArchVizRenderMode.entries
        assertEquals(4, modes.size)

        // Verify 4-stage ArchVizPromptEngine JSON payload generation
        val payload = com.example.core.filament.ArchVizPromptEngine.generateRenderPayload(
            project = project,
            focalLengthMm = 24,
            apertureFStop = 8.0f
        )
        assertTrue(payload.positivePrompt.contains("24mm architectural tilt-shift lens"))
        assertTrue(payload.positivePrompt.endsWith("photorealistic, raw photo, 8k resolution, ArchViz, Unreal Engine 5, V-Ray render, high surface imperfections"))
        assertEquals("canny_or_mlsd", payload.controlNetSettings.preprocessor)

        val formattedJson = payload.jsonString
        assertTrue(formattedJson.contains("\"positive_prompt\""))
        assertTrue(formattedJson.contains("\"controlnet_settings\""))
    }


    @Test
    fun testVrCameraSensorOpticalFlowAndStandardMaterialDimensionsControl() {
        // 1. Test VR Camera Sensor Optical Flow (Pan, Tilt, and Looming Walk)
        val gw = com.example.core.camera.VrCameraOpticalFlowEngine.GRID_W
        val gh = com.example.core.camera.VrCameraOpticalFlowEngine.GRID_H
        val prevGrid = FloatArray(gw * gh)
        val panCurrGrid = FloatArray(gw * gh)

        // Populate textured synthetic pattern and shift it by dx = -1, dy = +1
        for (y in 0 until gh) {
            for (x in 0 until gw) {
                val pattern = ((x * 23 + y * 31) % 200).toFloat() + 20f
                prevGrid[y * gw + x] = pattern
            }
        }
        for (y in 0 until gh) {
            for (x in 0 until gw) {
                val srcX = (x + 1).coerceIn(0, gw - 1)
                val srcY = (y - 1).coerceIn(0, gh - 1)
                panCurrGrid[y * gw + x] = prevGrid[srcY * gw + srcX]
            }
        }

        val panTiltTelemetry = com.example.core.camera.VrCameraOpticalFlowEngine.computeOpticalFlowAndWalkDelta(
            prevGrid = prevGrid,
            currGrid = panCurrGrid,
            gridW = gw,
            gridH = gh,
            sensitivity = 1.2f
        )
        assertTrue("Should track textured camera patches", panTiltTelemetry.trackedPatchesCount > 10)
        assertTrue("Horizontal shift should produce positive pan delta", panTiltTelemetry.panDeltaDeg > 0.1f)
        assertTrue("Vertical shift should produce positive tilt delta", panTiltTelemetry.tiltDeltaDeg > 0.1f)

        // 2. Test Standard Material Dimensions Control for Melamine Sheets & Aluminum Bars
        val defaultSizes = com.example.core.cam.StandardMelamineSheetSize.DEFAULT_SIZES
        assertTrue("Should provide at least 5 standard melamine sheet sizes", defaultSizes.size >= 5)

        val stdConfig = com.example.core.cam.StandardMaterialDimensionsConfig(
            melamineSheetLengthMm = 2800f,
            melamineSheetWidthMm = 2070f,
            melamineBoardThicknessMm = 18f,
            aluminumStandardBarLengthMm = 5800f
        )
        assertEquals(5.796f, stdConfig.singleMelamineSheetAreaSqM, 0.01f)

        val sampleCabinet = com.example.core.cam.ParametricCabinet(
            id = "cab_test_dims",
            name = "خزانة قياسية",
            widthMm = 900f,
            heightMm = 850f,
            depthMm = 600f,
            panelThicknessMm = stdConfig.melamineBoardThicknessMm
        )
        val cutParts = sampleCabinet.generateCarcassCutParts()
        val sheetsStandard244 = com.example.core.cam.NestingEngine.packPanels(
            parts = cutParts,
            sheetWidthMm = 2440f,
            sheetLengthMm = 1220f
        )
        val sheetsJumbo280 = com.example.core.cam.NestingEngine.packPanels(
            parts = cutParts,
            sheetWidthMm = stdConfig.melamineSheetLengthMm,
            sheetLengthMm = stdConfig.melamineSheetWidthMm
        )
        assertTrue(sheetsStandard244.isNotEmpty())
        assertTrue(sheetsJumbo280.isNotEmpty())
        assertTrue(
            "Jumbo 280x207 sheet has larger raw area than standard 244x122 sheet",
            sheetsJumbo280.first().totalAreaSqMm > sheetsStandard244.first().totalAreaSqMm
        )
    }

}
