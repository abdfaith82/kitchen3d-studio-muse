package com.example

import com.example.core.camera.CameraMode
import com.example.core.filament.live.FilamentLiveConfig
import com.example.core.filament.live.FilamentLiveMaterial
import com.example.core.filament.live.FilamentLiveMesh
import com.example.core.filament.live.FilamentLiveSceneMapper
import com.example.core.filament.live.LiveLightKind
import com.example.core.math.Vector3
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import com.example.domain.model.MaterialFinish
import com.example.domain.model.RoomStructure
import com.example.domain.model.WallSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase B Slice 3 — Filament live view, JVM-side checks.
 *
 * These run without native code: they pin the scene mapping (project →
 * Filament parts), the material parameter mapping (roughness/metallic
 * actually honoured), the camera math (same formula as the old Canvas
 * projector, so switching views does not jump the camera), the unit-box
 * geometry, and the fallback decision (flag off OR init failed ⇒ old
 * view). The real proof (engine init + first frame + visual quality) is
 * the phone pass — these tests only guard the parts that can be checked
 * without a GPU.
 */
class FilamentLiveViewTest {

    // -- Flag / fallback --------------------------------------------------------

    @Test
    fun `flag defaults to the old view and fallback engages on init failure`() {
        assertFalse(FilamentLiveConfig.DEFAULT_ENABLED)
        assertTrue(FilamentLiveConfig.ENABLED)
        assertEquals("1.81.0", FilamentLiveConfig.FILAMENT_VERSION)
        // Flag on + init OK -> live view.
        assertTrue(FilamentLiveConfig.shouldUseFilamentLive(enabled = true, initFailed = false))
        // Flag off -> old view, even if init would have worked.
        assertFalse(FilamentLiveConfig.shouldUseFilamentLive(enabled = false, initFailed = false))
        // Init failed -> old view, even with the flag on (never a black screen).
        assertFalse(FilamentLiveConfig.shouldUseFilamentLive(enabled = true, initFailed = true))
        assertFalse(FilamentLiveConfig.shouldUseFilamentLive(enabled = false, initFailed = true))
    }

    // -- Material ---------------------------------------------------------------

    @Test
    fun `live material is lit with baseColor roughness metallic parameters`() {
        val source = FilamentLiveMaterial.SOURCE
        assertTrue(source.contains("shadingModel : lit"))
        assertTrue(source.contains("baseColor"))
        // Slice 4: roughness is still driven by materialParams.roughness,
        // now modulated by the procedural roughness map (was a plain
        // `material.roughness = materialParams.roughness` assignment).
        assertTrue(source.contains("material.roughness = clamp(materialParams.roughness"))
        assertTrue(source.contains("texture(materialParams.roughnessMap"))
        assertTrue(source.contains("material.metallic = materialParams.metallic"))
        assertTrue(source.contains("prepareMaterial(material)"))
    }

    @Test
    fun `material finish roughness and metallic pass through to the part`() {
        val steel = KitchenElement(
            id = "fridge",
            name = "Fridge",
            type = KitchenElementType.REFRIGERATOR_FROST,
            position = Vector3(500f, 0f, 300f),
            dimensions = Vector3(700f, 2000f, 650f),
            material = MaterialFinish.STAINLESS_STEEL,
        )
        val parts = FilamentLiveSceneMapper.mapElement(steel)
        val carcass = parts.first { it.label.endsWith(":carcass") }
        assertEquals(0.22f, carcass.roughness, 0.001f)
        assertEquals(0.88f, carcass.metallic, 0.001f)
        // Glossy white acrylic must stay glossy, matte charcoal must stay matte.
        val gloss = MaterialFinish.WHITE_HIGH_GLOSS
        assertEquals(0.08f, gloss.roughness, 0.001f)
        val matte = MaterialFinish.CHARCOAL_MATTE
        assertEquals(0.80f, matte.roughness, 0.001f)
        assertTrue(matte.roughness > gloss.roughness)
    }

    // -- Colour -----------------------------------------------------------------

    @Test
    fun `sRGB colours are linearised for Filament`() {
        // White stays white, black stays black.
        val white = FilamentLiveSceneMapper.linearizeColor(0xFFFFFFFFL)
        assertEquals(1f, white[0], 0.001f)
        assertEquals(1f, white[1], 0.001f)
        assertEquals(1f, white[2], 0.001f)
        val black = FilamentLiveSceneMapper.linearizeColor(0xFF000000L)
        assertEquals(0f, black[0], 0.001f)
        // Mid grey 0x80 sRGB -> ~0.216 linear (NOT 0.502: linearisation matters).
        val grey = FilamentLiveSceneMapper.linearizeColor(0xFF808080L)
        assertEquals(0.216f, grey[0], 0.005f)
        // Alpha is ignored: same RGB with a different alpha gives the same linear colour.
        val halfAlpha = FilamentLiveSceneMapper.linearizeColor(0x80808080L)
        assertEquals(grey[0], halfAlpha[0], 0.001f)
    }

    // -- Elements ---------------------------------------------------------------

    @Test
    fun `base cabinet maps to carcass plus countertop plus door plus handle`() {
        val cabinet = KitchenElement(
            id = "base60",
            name = "Base 60",
            type = KitchenElementType.BASE_SINGLE_DOOR,
            position = Vector3(1000f, 0f, 300f),
            dimensions = Vector3(600f, 850f, 600f),
            material = MaterialFinish.NATURAL_OAK,
            countertopMaterial = MaterialFinish.BLACK_GRANITE,
        )
        val parts = FilamentLiveSceneMapper.mapElement(cabinet)
        assertEquals(4, parts.size)
        val carcass = parts.first { it.label.endsWith(":carcass") }
        assertEquals(1.0f, carcass.centerM[0], 0.001f)
        assertEquals(0.425f, carcass.centerM[1], 0.001f)
        assertEquals(0.3f, carcass.centerM[2], 0.001f)
        assertEquals(0.6f, carcass.sizeM[0], 0.001f)
        assertEquals(0.85f, carcass.sizeM[1], 0.001f)
        val top = parts.first { it.label.endsWith(":countertop") }
        // 38 mm slab on top of the 850 mm carcass, 20 mm overhang each side.
        assertEquals(0.869f, top.centerM[1], 0.001f)
        assertEquals(0.038f, top.sizeM[1], 0.001f)
        assertEquals(0.64f, top.sizeM[0], 0.001f)
        assertEquals(0.10f, top.roughness, 0.001f) // black granite is glossy
        val door = parts.first { it.label.endsWith(":door") }
        assertEquals(0.018f, door.sizeM[2], 0.001f)
        assertTrue(door.centerM[2] > carcass.centerM[2]) // proud of the front face
        val handle = parts.first { it.label.endsWith(":handle") }
        assertEquals(0.88f, handle.metallic, 0.001f) // stainless handle
        assertTrue(handle.centerM[2] > door.centerM[2])
    }

    @Test
    fun `appliance maps to a single box with no door or handle`() {
        val fridge = KitchenElement(
            id = "fridge",
            name = "Fridge",
            type = KitchenElementType.REFRIGERATOR_FROST,
            position = Vector3(500f, 0f, 300f),
            dimensions = Vector3(700f, 2000f, 650f),
            material = MaterialFinish.STAINLESS_STEEL,
            countertopMaterial = null,
        )
        val parts = FilamentLiveSceneMapper.mapElement(fridge)
        assertEquals(1, parts.size)
        assertTrue(parts[0].label.endsWith(":carcass"))
        assertEquals(1.0f, parts[0].centerM[1], 0.001f)
    }

    @Test
    fun `rotated cabinet keeps its footprint and its door on the rotated front`() {
        val cabinet = KitchenElement(
            id = "base90",
            name = "Base 90",
            type = KitchenElementType.BASE_DOUBLE_DOOR,
            position = Vector3(1000f, 0f, 1000f),
            rotationY = 90f,
            dimensions = Vector3(900f, 850f, 600f),
            material = MaterialFinish.NATURAL_OAK,
            countertopMaterial = null,
        )
        val parts = FilamentLiveSceneMapper.mapElement(cabinet)
        val door = parts.first { it.label.endsWith(":door") }
        // rotation 90: front faces +X, so the door sits at +X of the centre.
        assertTrue(door.centerM[0] > 1.0f)
        assertEquals(1.0f, door.centerM[2], 0.001f)
        assertEquals(90f, door.rotationYDeg, 0.001f)
    }

    // -- Room -------------------------------------------------------------------

    @Test
    fun `floor is a slab whose top sits at y equals zero`() {
        val room = RoomStructure()
        val floor = FilamentLiveSceneMapper.mapFloor(room)
        assertEquals(4.2f, floor.sizeM[0], 0.001f)
        assertEquals(3.6f, floor.sizeM[2], 0.001f)
        assertEquals(-0.01f, floor.centerM[1], 0.001f)
        assertFalse(floor.castShadows)
        assertTrue(floor.receiveShadows)
        // Parquet floor keeps its real roughness (old view forced glossy).
        assertEquals(0.40f, floor.roughness, 0.001f)
    }

    @Test
    fun `north wall is split around its window opening`() {
        val room = RoomStructure()
        val north = room.walls.first { it.side == WallSide.NORTH }
        val segments = FilamentLiveSceneMapper.mapWallSegments(room, north)
        // Window 1200 wide at offset 1500, sill 1000, height 1100 in a
        // 4200 x 2700 wall -> left, right, below-sill, above-opening.
        assertEquals(4, segments.size)
        // The below-sill segment spans the window width and stops at 1.0 m.
        val below = segments.first { kotlin.math.abs(it.sizeM[1] - 1.0f) < 0.001f }
        assertEquals(1.2f, below.sizeM[0], 0.001f)
        // The above-opening segment spans the window width, 2100..2700.
        val above = segments.first { kotlin.math.abs(it.centerM[1] - 2.4f) < 0.001f }
        assertEquals(1.2f, above.sizeM[0], 0.001f)
        assertEquals(0.6f, above.sizeM[1], 0.001f)
        // All wall segments cast shadows (sun/LED occlusion).
        assertTrue(segments.all { it.castShadows })
    }

    @Test
    fun `door wall is split into left right and above-door segments`() {
        val room = RoomStructure()
        val south = room.walls.first { it.side == WallSide.SOUTH }
        val segments = FilamentLiveSceneMapper.mapWallSegments(room, south)
        // Door 900 wide at offset 600, sill 0, height 2100 -> left, right, above.
        assertEquals(3, segments.size)
        assertTrue(segments.none { it.sizeM[1] == 2.1f && it.sizeM[0] == 0.9f })
    }

    @Test
    fun `disabled walls are skipped for L-shape rooms`() {
        val room = RoomStructure().applyLayoutShape(
            com.example.domain.model.RoomLayoutShape.L_SHAPE
        )
        val parts = FilamentLiveSceneMapper.mapWalls(room)
        assertTrue(parts.none { it.label.startsWith("wall_south") })
        assertTrue(parts.none { it.label.startsWith("wall_east") })
        assertTrue(parts.any { it.label.startsWith("wall_north") })
        assertTrue(parts.any { it.label.startsWith("wall_west") })
    }

    // -- Lights -----------------------------------------------------------------

    @Test
    fun `sun points down from the azimuth and elevation and casts shadows`() {
        val sun = FilamentLiveSceneMapper.mapSun(42f, 55f)
        assertEquals(LiveLightKind.SUN, sun.kind)
        assertEquals(100_000f, sun.intensity, 0.001f)
        assertTrue(sun.castShadows)
        val dir = sun.directionM!!
        assertTrue(dir[1] < 0f) // travels downwards
        val len = kotlin.math.sqrt(dir[0] * dir[0] + dir[1] * dir[1] + dir[2] * dir[2])
        assertEquals(1f, len, 0.001f)
    }

    @Test
    fun `LEDs are shadow-casting point lights capped at two`() {
        val room = RoomStructure()
        val island = KitchenElement(
            id = "island",
            name = "Island",
            type = KitchenElementType.ISLAND_COUNTER,
            position = Vector3(2100f, 0f, 1800f),
            dimensions = Vector3(1800f, 900f, 900f),
            material = MaterialFinish.NATURAL_OAK,
            countertopMaterial = MaterialFinish.BLACK_GRANITE,
        )
        val leds = FilamentLiveSceneMapper.mapLeds(room, listOf(island))
        assertEquals(2, leds.size)
        assertTrue(leds.all { it.kind == LiveLightKind.LED })
        assertTrue(leds.all { it.castShadows })
        assertTrue(leds.all { it.falloffM > 0f })
        // First LED hangs at room centre, 150 mm below the ceiling.
        assertEquals(2.1f, leds[0].positionM[0], 0.001f)
        assertEquals(2.55f, leds[0].positionM[1], 0.001f)
        assertEquals(1.8f, leds[0].positionM[2], 0.001f)
        // Second LED hangs above the island.
        assertEquals(2.1f, leds[1].positionM[0], 0.001f)
        assertEquals(1.8f, leds[1].positionM[2], 0.001f)
    }

    // -- Camera -----------------------------------------------------------------

    @Test
    fun `orbit camera matches the old projector distance and target`() {
        val room = RoomStructure() // 4200 x 3600, height 2700
        val camera = FilamentLiveSceneMapper.buildCamera(
            room = room,
            cameraMode = CameraMode.ORBIT,
            yawDeg = 35f,
            pitchDeg = 30f,
            zoom = 1.0f,
            panXMm = 0f,
            panYMm = 0f,
            walkPositionMm = Vector3(2500f, 1600f, 2500f),
            walkLookYawDeg = 0f,
            walkLookPitchDeg = 0f,
            isTweening = false,
        )
        // Target is the room centre at 34% height.
        assertEquals(2.1f, camera.targetM[0], 0.001f)
        assertEquals(0.918f, camera.targetM[1], 0.001f)
        assertEquals(1.8f, camera.targetM[2], 0.001f)
        // Distance = max(4200, 3600) * 1.38 / 1.0 = 5796 mm.
        val dx = camera.eyeM[0] - camera.targetM[0]
        val dy = camera.eyeM[1] - camera.targetM[1]
        val dz = camera.eyeM[2] - camera.targetM[2]
        val dist = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
        assertEquals(5.796f, dist, 0.01f)
        assertEquals(48f, camera.fovDeg, 0.001f)
    }

    @Test
    fun `walk camera uses the walk eye and look direction`() {
        val room = RoomStructure()
        val camera = FilamentLiveSceneMapper.buildCamera(
            room = room,
            cameraMode = CameraMode.FIRST_PERSON_WALK,
            yawDeg = 35f,
            pitchDeg = 30f,
            zoom = 1.0f,
            panXMm = 0f,
            panYMm = 0f,
            walkPositionMm = Vector3(2100f, 1600f, 1800f),
            walkLookYawDeg = 180f,
            walkLookPitchDeg = 0f,
            isTweening = false,
        )
        assertEquals(2.1f, camera.eyeM[0], 0.001f)
        assertEquals(1.6f, camera.eyeM[1], 0.001f)
        assertEquals(1.8f, camera.eyeM[2], 0.001f)
        // Looking yaw 180 (level): target is 4 m behind the eye in Z
        // (Phase F Slice 4: the target is also the DOF focus point —
        // 1 m would blur the whole room in walk mode; the rendered
        // view is unchanged, lookAt only uses the direction).
        assertEquals(1.8f - 4.0f, camera.targetM[2], 0.01f)
    }

    // -- Transform / geometry ----------------------------------------------------

    @Test
    fun `transform is translation times rotation-Y times scale`() {
        // No rotation: diagonal is the size, last column is the centre.
        val m = FilamentLiveSceneMapper.composeTransform(
            floatArrayOf(1f, 2f, 3f), floatArrayOf(2f, 4f, 6f), 0f
        )
        assertEquals(2f, m[0], 0.001f)
        assertEquals(4f, m[5], 0.001f)
        assertEquals(6f, m[10], 0.001f)
        assertEquals(1f, m[12], 0.001f)
        assertEquals(2f, m[13], 0.001f)
        assertEquals(3f, m[14], 0.001f)
        assertEquals(1f, m[15], 0.001f)
        // Rotation 90: local +X (scaled by sx=2) lands on world -Z.
        val r90 = FilamentLiveSceneMapper.composeTransform(
            floatArrayOf(0f, 0f, 0f), floatArrayOf(2f, 1f, 1f), 90f
        )
        assertEquals(0f, r90[0], 0.001f)
        assertEquals(-2f, r90[2], 0.001f)
        assertEquals(1f, r90[8], 0.001f)
        assertEquals(0f, r90[10], 0.001f)
    }

    @Test
    fun `unit box has 24 vertices and 36 indices inside the unit cube`() {
        val vertices = FilamentLiveMesh.unitBoxVertices()
        val indices = FilamentLiveMesh.unitBoxIndices()
        assertEquals(
            FilamentLiveMesh.UNIT_BOX_VERTEX_COUNT * FilamentLiveMesh.FLOATS_PER_VERTEX,
            vertices.size,
        )
        assertEquals(FilamentLiveMesh.UNIT_BOX_INDEX_COUNT, indices.size)
        for (i in vertices.indices step FilamentLiveMesh.FLOATS_PER_VERTEX) {
            assertTrue(vertices[i] in -0.5f..0.5f)
            assertTrue(vertices[i + 1] in -0.5f..0.5f)
            assertTrue(vertices[i + 2] in -0.5f..0.5f)
            assertEquals(1f, vertices[i + 6], 0.001f) // tangent w = +1
        }
        assertTrue(indices.all { it in 0 until FilamentLiveMesh.UNIT_BOX_VERTEX_COUNT })
    }

    @Test
    fun `rotated part AABB half extents swap X and Z at 90 degrees`() {
        val base = FilamentLiveSceneMapper.mapElement(
            KitchenElement(
                id = "base90",
                name = "Base 90",
                type = KitchenElementType.BASE_DOUBLE_DOOR,
                position = Vector3(1000f, 0f, 1000f),
                rotationY = 0f,
                dimensions = Vector3(900f, 850f, 600f),
                material = MaterialFinish.NATURAL_OAK,
                countertopMaterial = null,
            )
        ).first { it.label.endsWith(":carcass") }
        val flat = FilamentLiveSceneMapper.aabbHalfExtentsM(base)
        assertEquals(0.45f, flat[0], 0.001f)
        assertEquals(0.30f, flat[2], 0.001f)
        val rotated = base.copy(rotationYDeg = 90f)
        val rot = FilamentLiveSceneMapper.aabbHalfExtentsM(rotated)
        assertEquals(0.30f, rot[0], 0.001f)
        assertEquals(0.45f, rot[2], 0.001f)
    }

    @Test
    fun `full scene build has floor walls sun and LEDs`() {
        val room = RoomStructure()
        val cabinet = KitchenElement(
            id = "base60",
            name = "Base 60",
            type = KitchenElementType.BASE_SINGLE_DOOR,
            position = Vector3(1000f, 0f, 300f),
            dimensions = Vector3(600f, 850f, 600f),
            material = MaterialFinish.NATURAL_OAK,
            countertopMaterial = MaterialFinish.BLACK_GRANITE,
        )
        val scene = FilamentLiveSceneMapper.buildSceneParts(room, listOf(cabinet), 42f, 55f)
        assertTrue(scene.parts.any { it.label == "floor" })
        assertTrue(scene.parts.any { it.label.startsWith("wall_north") })
        assertTrue(scene.parts.any { it.label == "base60:carcass" })
        assertEquals(LiveLightKind.SUN, scene.sun.kind)
        assertEquals(1, scene.leds.size) // no island in this scene
    }
}
