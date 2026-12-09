package com.example

import com.example.core.camera.CameraMode
import com.example.core.export.GltfCloudExporter
import com.example.core.filament.live.FilamentLiveSceneMapper
import com.example.core.math.Vector3
import com.example.data.repository.KitchenProjectRepositoryImpl
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import com.example.domain.model.MaterialFinish
import com.example.domain.model.OpeningType
import com.example.domain.model.RoomStructure
import com.example.domain.model.Wall
import com.example.domain.model.WallOpening
import com.example.domain.model.WallSide
import com.example.domain.repository.KitchenProject
import com.example.presentation.viewmodel.CameraState
import java.util.Base64
import kotlin.math.sqrt
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Phase B — cloud-render glTF export.
 *
 * Guards the contract the Blender side relies on: the file parses as
 * glTF 2.0, the embedded buffer is a valid unit cube, every element in
 * the project appears as a node with the right position / rotation /
 * dimensions (in metres), the camera node matches the live view, the
 * structured extras carry every element + the room, and an empty
 * project exports without crashing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GltfCloudExportTest {

    private fun cameraState(
        yaw: Float = 35f,
        pitch: Float = 30f,
        zoom: Float = 1f
    ) = CameraState(
        cameraMode = CameraMode.ORBIT,
        cameraYaw = yaw,
        cameraPitch = pitch,
        cameraZoom = zoom,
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

    /** Walk-mode camera standing inside the room, looking south. */
    private fun walkCameraState() = CameraState(
        cameraMode = CameraMode.FIRST_PERSON_WALK,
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

    private fun sampleProject(): KitchenProject {
        val walls = listOf(
            Wall(
                id = "wall_north",
                side = WallSide.NORTH,
                lengthMm = 4200f,
                heightMm = 2700f,
                thicknessMm = 150f,
                openings = listOf(
                    WallOpening("win_1", OpeningType.WINDOW, 1500f, 1200f, 1100f, 1000f)
                )
            ),
            Wall("wall_east", WallSide.EAST, 3600f, 2700f, 150f, openings = emptyList()),
            Wall(
                id = "wall_south",
                side = WallSide.SOUTH,
                lengthMm = 4200f,
                heightMm = 2700f,
                thicknessMm = 150f,
                openings = listOf(
                    WallOpening("door_1", OpeningType.DOOR, 600f, 900f, 2100f, 0f)
                )
            ),
            Wall("wall_west", WallSide.WEST, 3600f, 2700f, 150f, openings = emptyList())
        )
        val room = RoomStructure(
            widthMm = 4200f,
            depthMm = 3600f,
            heightMm = 2700f,
            wallThicknessMm = 150f,
            walls = walls
        )
        val elements = listOf(
            KitchenElement(
                id = "base_sink_1",
                name = "Sink base 80",
                type = KitchenElementType.BASE_SINK_UNIT,
                position = Vector3(1000f, 0f, 600f),
                rotationY = 0f,
                dimensions = Vector3(800f, 850f, 600f),
                material = MaterialFinish.NATURAL_OAK,
                countertopMaterial = MaterialFinish.BLACK_GRANITE
            ),
            KitchenElement(
                id = "wall_cab_1",
                name = "Wall cabinet 60",
                type = KitchenElementType.WALL_SINGLE_DOOR,
                position = Vector3(2000f, 1450f, 300f),
                rotationY = 90f,
                dimensions = Vector3(600f, 720f, 350f),
                material = MaterialFinish.WHITE_HIGH_GLOSS
            ),
            KitchenElement(
                id = "tall_1",
                name = "Tall unit",
                type = KitchenElementType.TALL_PANTRY,
                position = Vector3(3500f, 0f, 300f),
                rotationY = 180f,
                dimensions = Vector3(600f, 2100f, 600f),
                material = MaterialFinish.CHARCOAL_MATTE
            )
        )
        return KitchenProject(id = "proj-1", name = "Test kitchen", room = room, elements = elements)
    }

    private fun export(project: KitchenProject, state: CameraState = cameraState()): JSONObject {
        val camera = FilamentLiveSceneMapper.buildCamera(
            room = project.room,
            cameraMode = state.cameraMode,
            yawDeg = state.cameraYaw,
            pitchDeg = state.cameraPitch,
            zoom = state.cameraZoom,
            panXMm = state.cameraPanX,
            panYMm = state.cameraPanY,
            walkPositionMm = state.walkCameraPosition,
            walkLookYawDeg = state.walkLookYaw,
            walkLookPitchDeg = state.walkLookPitch,
            isTweening = state.isCameraTweening
        )
        val gltf = GltfCloudExporter.exportScene(
            project = project,
            camera = camera,
            cameraState = state,
            sunAzimuthDeg = 42f,
            sunElevationDeg = 55f,
            sunIntensityLux = 100_000f
        )
        return JSONObject(gltf)
    }

    private fun nodeNamed(doc: JSONObject, name: String): JSONObject? {
        val nodes = doc.getJSONArray("nodes")
        return (0 until nodes.length())
            .map { nodes.getJSONObject(it) }
            .firstOrNull { it.optString("name") == name }
    }

    private fun nodeNames(doc: JSONObject): List<String> {
        val nodes = doc.getJSONArray("nodes")
        return (0 until nodes.length()).map { nodes.getJSONObject(it).optString("name") }
    }

    /** Rotates vector [v] by unit quaternion [q] (x, y, z, w). */
    private fun rotateByQuat(q: DoubleArray, v: DoubleArray): DoubleArray {
        val (x, y, z, w) = q
        val (vx, vy, vz) = v
        // q * v * q^-1, expanded for a unit quaternion.
        val tx = 2.0 * (y * vz - z * vy)
        val ty = 2.0 * (z * vx - x * vz)
        val tz = 2.0 * (x * vy - y * vx)
        return doubleArrayOf(
            vx + w * tx + (y * tz - z * ty),
            vy + w * ty + (z * tx - x * tz),
            vz + w * tz + (x * ty - y * tx)
        )
    }

    private fun jsonArrayDoubles(obj: JSONObject, key: String): DoubleArray {
        val arr = obj.getJSONArray(key)
        return DoubleArray(arr.length()) { arr.getDouble(it) }
    }

    @Test
    fun exportProducesValidGltfDocument() {
        val doc = export(sampleProject())
        assertEquals("2.0", doc.getJSONObject("asset").getString("version"))
        assertTrue(doc.getJSONObject("asset").getString("generator").contains("Kitchen3D Studio"))
        assertEquals(0, doc.getInt("scene"))

        // One embedded buffer: the 648-byte unit cube.
        val buffer = doc.getJSONArray("buffers").getJSONObject(0)
        assertEquals(648, buffer.getInt("byteLength"))
        val uri = buffer.getString("uri")
        assertTrue(uri.startsWith("data:application/octet-stream;base64,"))
        val bytes = Base64.getDecoder().decode(uri.substringAfter("base64,"))
        assertEquals(648, bytes.size)

        // Buffer views stay inside the buffer.
        val views = doc.getJSONArray("bufferViews")
        assertEquals(3, views.length())
        for (i in 0 until views.length()) {
            val view = views.getJSONObject(i)
            assertTrue(view.getInt("byteOffset") + view.getInt("byteLength") <= 648)
        }

        // Accessors: 24 positions, 24 normals, 36 indices.
        val accessors = doc.getJSONArray("accessors")
        assertEquals(24, accessors.getJSONObject(0).getInt("count"))
        assertEquals("VEC3", accessors.getJSONObject(0).getString("type"))
        assertEquals(24, accessors.getJSONObject(1).getInt("count"))
        assertEquals(36, accessors.getJSONObject(2).getInt("count"))
        assertEquals("SCALAR", accessors.getJSONObject(2).getString("type"))

        // Every mesh primitive points at the shared accessors + a material.
        val meshes = doc.getJSONArray("meshes")
        assertTrue(meshes.length() > 0)
        for (i in 0 until meshes.length()) {
            val prim = meshes.getJSONObject(i).getJSONArray("primitives").getJSONObject(0)
            assertEquals(0, prim.getJSONObject("attributes").getInt("POSITION"))
            assertEquals(1, prim.getJSONObject("attributes").getInt("NORMAL"))
            assertEquals(2, prim.getInt("indices"))
            assertTrue(prim.getInt("material") < doc.getJSONArray("materials").length())
        }
    }

    @Test
    fun exportContainsEveryElementWithCorrectTransform() {
        val project = sampleProject()
        val doc = export(project)
        val nodes = doc.getJSONArray("nodes")

        // Each element's carcass node, by label.
        for (element in project.elements) {
            val node = (0 until nodes.length())
                .map { nodes.getJSONObject(it) }
                .firstOrNull { it.optString("name") == "${element.id}:carcass" }
            assertNotNull("missing carcass node for ${element.id}", node)
            node!!
            // Translation = centre in metres (position + half height).
            val t = jsonArrayDoubles(node, "translation")
            assertEquals(element.position.x / 1000.0, t[0], 0.001)
            assertEquals((element.position.y + element.dimensions.y / 2f) / 1000.0, t[1], 0.001)
            assertEquals(element.position.z / 1000.0, t[2], 0.001)
            // Scale = dimensions in metres.
            val s = jsonArrayDoubles(node, "scale")
            assertEquals(element.dimensions.x / 1000.0, s[0], 0.001)
            assertEquals(element.dimensions.y / 1000.0, s[1], 0.001)
            assertEquals(element.dimensions.z / 1000.0, s[2], 0.001)
            // Rotation quaternion matches the element's rotationY.
            val q = jsonArrayDoubles(node, "rotation")
            val expected = GltfCloudExporter.quatY(element.rotationY)
            assertEquals(expected[0].toDouble(), q[0], 0.001)
            assertEquals(expected[1].toDouble(), q[1], 0.001)
            assertEquals(expected[2].toDouble(), q[2], 0.001)
            assertEquals(expected[3].toDouble(), q[3], 0.001)
        }

        // The 90-degree wall cabinet: its quaternion rotates +X to (0,0,-1),
        // the same right-handed Ry as the live view's composeTransform.
        val wallNode = (0 until nodes.length())
            .map { nodes.getJSONObject(it) }
            .first { it.optString("name") == "wall_cab_1:carcass" }
        val q = jsonArrayDoubles(wallNode, "rotation")
        val rotated = rotateByQuat(q, doubleArrayOf(1.0, 0.0, 0.0))
        assertEquals(0.0, rotated[0], 0.001)
        assertEquals(0.0, rotated[1], 0.001)
        assertEquals(-1.0, rotated[2], 0.001)
    }

    @Test
    fun exportCarriesCameraMatchingLiveView() {
        val project = sampleProject()
        val state = cameraState()
        val camera = FilamentLiveSceneMapper.buildCamera(
            room = project.room,
            cameraMode = state.cameraMode,
            yawDeg = state.cameraYaw,
            pitchDeg = state.cameraPitch,
            zoom = state.cameraZoom,
            panXMm = state.cameraPanX,
            panYMm = state.cameraPanY,
            walkPositionMm = state.walkCameraPosition,
            walkLookYawDeg = state.walkLookYaw,
            walkLookPitchDeg = state.walkLookPitch,
            isTweening = state.isCameraTweening
        )
        val doc = export(project)
        val nodes = doc.getJSONArray("nodes")
        val cameraNode = (0 until nodes.length())
            .map { nodes.getJSONObject(it) }
            .firstOrNull { it.optString("name") == "kitchen_camera" }
        assertNotNull(cameraNode)
        cameraNode!!
        assertEquals(0, cameraNode.getInt("camera"))
        // Translation = live eye position in metres.
        val t = jsonArrayDoubles(cameraNode, "translation")
        assertEquals(camera.eyeM[0].toDouble(), t[0], 0.001)
        assertEquals(camera.eyeM[1].toDouble(), t[1], 0.001)
        assertEquals(camera.eyeM[2].toDouble(), t[2], 0.001)
        // The camera looks down -Z: rotating (0,0,-1) gives eye->target.
        val q = jsonArrayDoubles(cameraNode, "rotation")
        val forward = rotateByQuat(q, doubleArrayOf(0.0, 0.0, -1.0))
        val dx = camera.targetM[0] - camera.eyeM[0]
        val dy = camera.targetM[1] - camera.eyeM[1]
        val dz = camera.targetM[2] - camera.eyeM[2]
        val len = sqrt((dx * dx + dy * dy + dz * dz).toDouble())
        assertEquals(dx / len, forward[0], 0.001)
        assertEquals(dy / len, forward[1], 0.001)
        assertEquals(dz / len, forward[2], 0.001)
        // Extras carry the app's camera parameters.
        val extras = cameraNode.getJSONObject("extras")
        assertEquals(35.0, extras.getDouble("yawDeg"), 0.001)
        assertEquals(30.0, extras.getDouble("pitchDeg"), 0.001)
        assertEquals(1.0, extras.getDouble("zoom"), 0.001)
        // Perspective camera: 48-degree vertical FOV.
        val perspective = doc.getJSONArray("cameras").getJSONObject(0)
            .getJSONObject("perspective")
        assertEquals(Math.toRadians(48.0), perspective.getDouble("yfov"), 0.001)
        assertEquals(0.05, perspective.getDouble("znear"), 0.001)
    }

    @Test
    fun exportHandlesEmptyProjectWithoutCrashing() {
        val empty = KitchenProject(
            id = "empty-1",
            name = "Empty kitchen",
            room = RoomStructure(),
            elements = emptyList()
        )
        val doc = export(empty)
        assertEquals("2.0", doc.getJSONObject("asset").getString("version"))
        // Floor + wall segments + camera are still there.
        val nodes = doc.getJSONArray("nodes")
        assertTrue(nodes.length() >= 6)
        assertTrue(
            (0 until nodes.length()).any { nodes.getJSONObject(it).optString("name") == "floor" }
        )
        assertTrue(
            (0 until nodes.length()).any { nodes.getJSONObject(it).optString("name") == "kitchen_camera" }
        )
        // No elements in extras, room data still present.
        val extras = doc.getJSONObject("extras")
        assertEquals(0, extras.getJSONArray("kitchenElements").length())
        assertEquals(4200.0, extras.getJSONObject("room").getDouble("widthMm"), 0.001)
        // The scene lists every node.
        val sceneNodes = doc.getJSONArray("scenes").getJSONObject(0).getJSONArray("nodes")
        assertEquals(nodes.length(), sceneNodes.length())
    }

    @Test
    fun extrasCarryEveryElementAndRoomData() {
        val project = sampleProject()
        val doc = export(project)
        val extras = doc.getJSONObject("extras")
        assertEquals("meters", extras.getString("units"))
        assertEquals("Test kitchen", extras.getString("projectName"))

        val room = extras.getJSONObject("room")
        assertEquals(4200.0, room.getDouble("widthMm"), 0.001)
        assertEquals(3600.0, room.getDouble("depthMm"), 0.001)
        assertEquals(2700.0, room.getDouble("heightMm"), 0.001)
        assertEquals("RECTANGULAR", room.getString("layoutShape"))
        assertEquals(4, room.getJSONArray("walls").length())
        val north = room.getJSONArray("walls").getJSONObject(0)
        assertEquals("NORTH", north.getString("side"))
        assertEquals(1, north.getJSONArray("openings").length())
        assertEquals("WINDOW", north.getJSONArray("openings").getJSONObject(0).getString("type"))

        val sun = extras.getJSONObject("sun")
        assertEquals(42.0, sun.getDouble("azimuthDeg"), 0.001)
        assertEquals(55.0, sun.getDouble("elevationDeg"), 0.001)

        val elements = extras.getJSONArray("kitchenElements")
        assertEquals(3, elements.length())
        val sink = elements.getJSONObject(0)
        assertEquals("base_sink_1", sink.getString("id"))
        assertEquals("BASE_SINK_UNIT", sink.getString("type"))
        val pos = sink.getJSONArray("positionMm")
        assertEquals(1000.0, pos.getDouble(0), 0.001)
        assertEquals(0.0, pos.getDouble(1), 0.001)
        assertEquals(600.0, pos.getDouble(2), 0.001)
        val dims = sink.getJSONArray("dimensionsMm")
        assertEquals(800.0, dims.getDouble(0), 0.001)
        assertEquals(850.0, dims.getDouble(1), 0.001)
        assertEquals(600.0, dims.getDouble(2), 0.001)
        assertEquals("oak", sink.getString("materialId"))
        assertTrue(sink.getString("materialName").contains("Oak"))
        assertEquals("black_granite", sink.getString("countertopMaterialId"))
        // Wall cabinet has no countertop: explicit JSON null.
        assertTrue(elements.getJSONObject(1).isNull("countertopMaterialId"))
    }

    @Test
    fun materialsCarryFinishColoursAndRoughness() {
        val doc = export(sampleProject())
        val materials = doc.getJSONArray("materials")
        assertTrue(materials.length() > 0)
        // Natural oak: roughness 0.55, metallic 0, linear base colour in 0..1.
        val oak = (0 until materials.length())
            .map { materials.getJSONObject(it) }
            .firstOrNull { it.getString("name").startsWith("finish_c8a165") }
        assertNotNull(oak)
        oak!!
        val pbr = oak.getJSONObject("pbrMetallicRoughness")
        assertEquals(0.0, pbr.getDouble("metallicFactor"), 0.001)
        assertEquals(0.55, pbr.getDouble("roughnessFactor"), 0.001)
        val base = pbr.getJSONArray("baseColorFactor")
        assertEquals(1.0, base.getDouble(3), 0.001) // opaque
        for (i in 0..2) assertTrue(base.getDouble(i) in 0.0..1.0)
        // Every material is a valid PBR triplet.
        for (i in 0 until materials.length()) {
            val m = materials.getJSONObject(i).getJSONObject("pbrMetallicRoughness")
            assertTrue(m.getDouble("metallicFactor") in 0.0..1.0)
            assertTrue(m.getDouble("roughnessFactor") in 0.0..1.0)
        }
    }

    @Test
    fun wallOpeningsStayHolesInExportedWalls() {
        // The north wall has a 1200 mm window: its segments must not
        // include a full-length, full-height box.
        val doc = export(sampleProject())
        val nodes = doc.getJSONArray("nodes")
        val northSegments = (0 until nodes.length())
            .map { nodes.getJSONObject(it) }
            .filter { it.optString("name").startsWith("wall_north:seg-") }
        assertTrue(northSegments.isNotEmpty())
        for (node in northSegments) {
            val scale = jsonArrayDoubles(node, "scale")
            // No single segment spans the whole 4.2 m wall at full height.
            assertFalse(scale[0] >= 4.19 && scale[1] >= 2.69)
        }
    }

    @Test
    fun cutawayOmitsNearWallForDefaultOrbitCamera() {
        // The default orbit camera sits outside the room to the
        // south-east: the south wall lies between eye and target, so
        // all of its segments go — the dollhouse cutaway, derived
        // from the camera, never hardcoded to one wall.
        val doc = export(sampleProject())
        val nodes = doc.getJSONArray("nodes")
        val names = (0 until nodes.length())
            .map { nodes.getJSONObject(it).optString("name") }
        assertFalse(names.any { it.startsWith("wall_south:") })
        // The far walls stay: north (window segments), east, west.
        assertTrue(names.any { it.startsWith("wall_north:") })
        assertTrue(names.any { it.startsWith("wall_east:") })
        assertTrue(names.any { it.startsWith("wall_west:") })
        // The cutaway is recorded in extras.
        val extras = doc.getJSONObject("extras")
        assertEquals("1.5", extras.getString("exporterVersion"))
        val omitted = extras.getJSONArray("cutawayOmittedWalls")
        assertEquals(1, omitted.length())
        assertEquals("wall_south", omitted.getString(0))
    }

    @Test
    fun cutawayKeepsAllWallsForCameraInsideRoom() {
        // A walk-mode camera standing inside the room omits nothing:
        // the walls are the room you stand in, even when you look
        // straight at one of them.
        val doc = export(sampleProject(), walkCameraState())
        val nodes = doc.getJSONArray("nodes")
        val names = (0 until nodes.length())
            .map { nodes.getJSONObject(it).optString("name") }
        // 9 wall segments: north 4 (window), east 1, south 3 (door), west 1.
        // (":seg-" — the element "wall_cab_1" has carcass/door/handle
        // nodes that also start with "wall_" and must not be counted.)
        assertEquals(9, names.count { it.startsWith("wall_") && it.contains(":seg-") })
        assertTrue(names.any { it.startsWith("wall_south:") })
        assertEquals(
            0,
            doc.getJSONObject("extras").getJSONArray("cutawayOmittedWalls").length()
        )
    }

    @Test
    fun islandTemplateWallsMatchRoomBox() {
        val template = KitchenProjectRepositoryImpl.createIslandTemplate()
        val room = template.room
        assertEquals(4800f, room.widthMm, 0.001f)
        assertEquals(4000f, room.depthMm, 0.001f)
        assertEquals(2800f, room.heightMm, 0.001f)
        val bySide = room.walls.associateBy { it.side }
        assertEquals(4800f, bySide.getValue(WallSide.NORTH).lengthMm, 0.001f)
        assertEquals(4800f, bySide.getValue(WallSide.SOUTH).lengthMm, 0.001f)
        assertEquals(4000f, bySide.getValue(WallSide.EAST).lengthMm, 0.001f)
        assertEquals(4000f, bySide.getValue(WallSide.WEST).lengthMm, 0.001f)
        for (wall in room.walls) {
            assertEquals(2800f, wall.heightMm, 0.001f)
            assertEquals(150f, wall.thicknessMm, 0.001f)
        }
        // And the export of the template shows no wall gap: the north
        // wall spans the full 4.8 m room width in extras.
        val doc = export(template)
        val walls = doc.getJSONObject("extras").getJSONObject("room").getJSONArray("walls")
        assertEquals(4800.0, walls.getJSONObject(0).getDouble("lengthMm"), 0.001)
        // The default camera still gets its cutaway (south wall omitted).
        val names = (0 until doc.getJSONArray("nodes").length())
            .map { doc.getJSONArray("nodes").getJSONObject(it).optString("name") }
        assertFalse(names.any { it.startsWith("wall_south:") })
    }

    @Test
    fun allTemplatesWallsMatchRoomBox() {
        // The island template got its walls in the cloud-export
        // follow-up; the other four templates still carried the
        // 4200x3600x2700 default walls while their rooms differ — the
        // true end-to-end render of the Linear template (2026-12-02)
        // proved it: floor ending 1 m short of the walls' south ends,
        // wall extensions intruding as grey slabs at the frame edges.
        // Each template's walls must match its own room box.
        val templates = listOf(
            KitchenProjectRepositoryImpl.createLShapedTemplate(),
            KitchenProjectRepositoryImpl.createLuxuryDoubleTierVitrineTemplate(),
            KitchenProjectRepositoryImpl.createUShapedTemplate(),
            KitchenProjectRepositoryImpl.createLinearTemplate()
        )
        for (template in templates) {
            val room = template.room
            val bySide = room.walls.associateBy { it.side }
            assertEquals(room.widthMm, bySide.getValue(WallSide.NORTH).lengthMm, 0.001f)
            assertEquals(room.widthMm, bySide.getValue(WallSide.SOUTH).lengthMm, 0.001f)
            assertEquals(room.depthMm, bySide.getValue(WallSide.EAST).lengthMm, 0.001f)
            assertEquals(room.depthMm, bySide.getValue(WallSide.WEST).lengthMm, 0.001f)
            for (wall in room.walls) {
                assertEquals(room.heightMm, wall.heightMm, 0.001f)
                assertEquals(room.wallThicknessMm, wall.thicknessMm, 0.001f)
            }
        }
        assertEquals(4400f, templates[0].room.widthMm, 0.001f)
        assertEquals(3800f, templates[0].room.depthMm, 0.001f)
        assertEquals(4600f, templates[1].room.widthMm, 0.001f)
        assertEquals(4000f, templates[1].room.depthMm, 0.001f)
        assertEquals(3800f, templates[2].room.widthMm, 0.001f)
        assertEquals(3400f, templates[2].room.depthMm, 0.001f)
        assertEquals(3600f, templates[3].room.widthMm, 0.001f)
        assertEquals(2600f, templates[3].room.depthMm, 0.001f)
        assertEquals(2600f, templates[3].room.heightMm, 0.001f)
    }

    @Test
    fun exporterVersionIs1_5() {
        val doc = export(sampleProject())
        assertEquals("1.5", doc.getJSONObject("extras").getString("exporterVersion"))
        assertEquals("1.5", GltfCloudExporter.EXPORTER_VERSION)
    }

    @Test
    fun chandelierExportsNoCarcassBox() {
        // v1.4 — the royal (L-shape) template is the project Abd
        // exported: its chandelier is 600x550x600 brushed brass at
        // (2200, 2120, 1900). In v1.3 the generic LOW carcass box
        // made it a big brass block dominating the render; the live
        // view's chandelier has no body box at all (mount + rod +
        // bar + 3 shades + 3 bulbs), so the export omits the carcass
        // node entirely and keeps only the detail parts + ledstrip.
        val template = KitchenProjectRepositoryImpl.createLShapedTemplate()
        val doc = export(template)
        val names = nodeNames(doc)

        // No carcass node for the chandelier, and no chandelier node
        // carries the old 600x550x600 box (scale 0.6 / 0.55 / 0.6 m).
        assertTrue("chandelier carcass node still exported",
            nodeNamed(doc, "ceiling_chandelier_1:carcass") == null)
        val chandelierNodes = names.filter { it.startsWith("ceiling_chandelier_1:") }
            .mapNotNull { nodeNamed(doc, it) }
        assertFalse(chandelierNodes.isEmpty())
        for (node in chandelierNodes) {
            val s = jsonArrayDoubles(node, "scale")
            assertFalse("600x550x600 box still exported on ${node.optString("name")}",
                kotlin.math.abs(s[0] - 0.6) < 0.001 &&
                    kotlin.math.abs(s[1] - 0.55) < 0.001 &&
                    kotlin.math.abs(s[2] - 0.6) < 0.001)
        }

        // All 9 live-view chandelier parts are present, with the live
        // view's real dims (mm -> m). Chandelier top = 2120 + 550 =
        // 2670; bar at 2120 + 120 = 2240; shades at bar - 70 = 2170;
        // bulbs at bar - 140 = 2100; shade/bulb x offsets +-180.
        val mount = nodeNamed(doc, "ceiling_chandelier_1:chandelier-mount")
        assertNotNull("missing chandelier mount", mount)
        mount!!
        assertEquals(2.2, jsonArrayDoubles(mount, "translation")[0], 0.001)
        assertEquals(2.65, jsonArrayDoubles(mount, "translation")[1], 0.001)
        assertEquals(1.9, jsonArrayDoubles(mount, "translation")[2], 0.001)
        assertEquals(0.08, jsonArrayDoubles(mount, "scale")[0], 0.001)
        assertEquals(0.04, jsonArrayDoubles(mount, "scale")[1], 0.001)
        assertEquals(0.08, jsonArrayDoubles(mount, "scale")[2], 0.001)
        assertEquals("metal", mount.getJSONObject("extras").getString("materialClass"))
        assertEquals("stainless", mount.getJSONObject("extras").getString("finishId"))

        val rod = nodeNamed(doc, "ceiling_chandelier_1:chandelier-rod")!!
        assertEquals(2.455, jsonArrayDoubles(rod, "translation")[1], 0.001)
        assertEquals(0.024, jsonArrayDoubles(rod, "scale")[0], 0.001)
        assertEquals(0.43, jsonArrayDoubles(rod, "scale")[1], 0.001)
        assertEquals(0.024, jsonArrayDoubles(rod, "scale")[2], 0.001)

        val bar = nodeNamed(doc, "ceiling_chandelier_1:chandelier-bar")!!
        assertEquals(2.24, jsonArrayDoubles(bar, "translation")[1], 0.001)
        assertEquals(0.54, jsonArrayDoubles(bar, "scale")[0], 0.001)
        assertEquals(0.024, jsonArrayDoubles(bar, "scale")[1], 0.001)
        assertEquals(0.024, jsonArrayDoubles(bar, "scale")[2], 0.001)

        val shadeXs = doubleArrayOf(2.02, 2.2, 2.38)
        for (i in -1..1) {
            val shade = nodeNamed(doc, "ceiling_chandelier_1:chandelier-shade-$i")
            assertNotNull("missing shade $i", shade)
            shade!!
            assertEquals(shadeXs[i + 1], jsonArrayDoubles(shade, "translation")[0], 0.001)
            assertEquals(2.17, jsonArrayDoubles(shade, "translation")[1], 0.001)
            assertEquals(0.14, jsonArrayDoubles(shade, "scale")[0], 0.001)
            assertEquals(0.12, jsonArrayDoubles(shade, "scale")[1], 0.001)
            assertEquals(0.14, jsonArrayDoubles(shade, "scale")[2], 0.001)
            assertEquals("metal", shade.getJSONObject("extras").getString("materialClass"))
            val bulb = nodeNamed(doc, "ceiling_chandelier_1:chandelier-bulb-$i")
            assertNotNull("missing bulb $i", bulb)
            bulb!!
            assertEquals(shadeXs[i + 1], jsonArrayDoubles(bulb, "translation")[0], 0.001)
            assertEquals(2.10, jsonArrayDoubles(bulb, "translation")[1], 0.001)
            assertEquals(0.06, jsonArrayDoubles(bulb, "scale")[0], 0.001)
            assertEquals(0.04, jsonArrayDoubles(bulb, "scale")[1], 0.001)
            assertEquals(0.06, jsonArrayDoubles(bulb, "scale")[2], 0.001)
        }

        // The ledstrip is kept exactly as v1.3.
        assertTrue("missing chandelier ledstrip",
            "ceiling_chandelier_1:ledstrip" in names)

        // The element's parts array in extras agrees: 10 parts
        // (9 chandelier detail parts + ledstrip), no carcass.
        val elements = doc.getJSONObject("extras").getJSONArray("kitchenElements")
        val chandelierEl = (0 until elements.length())
            .map { elements.getJSONObject(it) }
            .first { it.getString("id") == "ceiling_chandelier_1" }
        val elParts = chandelierEl.getJSONArray("parts")
        assertEquals(10, elParts.length())
        val partNames = (0 until elParts.length())
            .map { elParts.getJSONObject(it).getString("part") }
        assertFalse("carcass in chandelier parts array", "carcass" in partNames)
        for (part in listOf("chandelier-mount", "chandelier-rod", "chandelier-bar",
            "chandelier-shade--1", "chandelier-shade-0", "chandelier-shade-1",
            "chandelier-bulb--1", "chandelier-bulb-0", "chandelier-bulb-1", "ledstrip")) {
            assertTrue("missing part $part", part in partNames)
        }

        // Extras summary agrees with the nodes.
        val fine = doc.getJSONObject("extras").getJSONObject("fineDetails")
        assertEquals(9, fine.getInt("chandelierPartCount"))
        assertTrue(fine.getBoolean("chandelierCarcassOmitted"))
    }

    @Test
    fun knownFinishesMapToExpectedMaterialClass() {
        // Wood: catalogue woods and wood floors.
        assertEquals("wood", GltfCloudExporter.materialClassOf(MaterialFinish.NATURAL_OAK, false))
        assertEquals("wood", GltfCloudExporter.materialClassOf(MaterialFinish.WALNUT_DARK, false))
        assertEquals("wood", GltfCloudExporter.materialClassOf(MaterialFinish.PARQUET_OAK_FLOOR, false))
        // Marble: veined stones.
        assertEquals("marble", GltfCloudExporter.materialClassOf(MaterialFinish.CARRARA_MARBLE, false))
        assertEquals("marble", GltfCloudExporter.materialClassOf(MaterialFinish.CALACATTA_GOLD, false))
        assertEquals("marble", GltfCloudExporter.materialClassOf(MaterialFinish.MARBLE_WHITE_FLOOR, false))
        // Stone: speckled / flecked stones, no veins.
        assertEquals("stone", GltfCloudExporter.materialClassOf(MaterialFinish.BLACK_GRANITE, false))
        assertEquals("stone", GltfCloudExporter.materialClassOf(MaterialFinish.TERRAZZO, false))
        assertEquals("stone", GltfCloudExporter.materialClassOf(MaterialFinish.GREY_SLATE_FLOOR, false))
        // Metal: brushed steel and brass.
        assertEquals("metal", GltfCloudExporter.materialClassOf(MaterialFinish.STAINLESS_STEEL, false))
        assertEquals("metal", GltfCloudExporter.materialClassOf(MaterialFinish.BRUSHED_BRASS, false))
        // Glass: smoked glass, whatever its category says.
        assertEquals("glass", GltfCloudExporter.materialClassOf(MaterialFinish.SMOKED_GLASS_ALU, false))
        // Painted: solid acrylic / matte paints.
        assertEquals("painted", GltfCloudExporter.materialClassOf(MaterialFinish.WHITE_HIGH_GLOSS, false))
        assertEquals("painted", GltfCloudExporter.materialClassOf(MaterialFinish.CHARCOAL_MATTE, false))
        assertEquals("painted", GltfCloudExporter.materialClassOf(MaterialFinish.NAVY_BLUE, false))
        // Any finish becomes glass when the part is a real glass panel.
        assertEquals("glass", GltfCloudExporter.materialClassOf(MaterialFinish.WHITE_HIGH_GLOSS, true))
        // A hand-built part with no finish falls back to painted.
        assertEquals("painted", GltfCloudExporter.materialClassOf(null, false))
    }

    @Test
    fun everyExportedPartCarriesFinishIdentity() {
        val doc = export(sampleProject())
        val allowed = setOf("wood", "marble", "metal", "glass", "painted", "stone")
        val nodes = doc.getJSONArray("nodes")
        var partCount = 0
        for (i in 0 until nodes.length()) {
            val node = nodes.getJSONObject(i)
            if (!node.has("extras")) continue
            val extras = node.getJSONObject("extras")
            if (extras.optString("kind") != "live_part") continue
            partCount++
            val name = node.optString("name")
            assertFalse("null finishId on $name", extras.isNull("finishId"))
            assertTrue("empty finishId on $name", extras.getString("finishId").isNotEmpty())
            assertFalse("null finishName on $name", extras.isNull("finishName"))
            assertTrue("empty finishName on $name", extras.getString("finishName").isNotEmpty())
            assertTrue("unknown class on $name", extras.getString("materialClass") in allowed)
        }
        assertTrue(partCount > 0)
        // The same triple rides on every glTF material.
        val materials = doc.getJSONArray("materials")
        assertTrue(materials.length() > 0)
        for (i in 0 until materials.length()) {
            val m = materials.getJSONObject(i)
            assertTrue(m.has("extras"))
            val e = m.getJSONObject("extras")
            assertTrue(e.getString("finishId").isNotEmpty())
            assertTrue(e.getString("finishName").isNotEmpty())
            assertTrue(e.getString("materialClass") in allowed)
        }
    }

    @Test
    fun elementPartsArraysCarryFinishIdentity() {
        val doc = export(sampleProject())
        val allowed = setOf("wood", "marble", "metal", "glass", "painted", "stone")
        val elements = doc.getJSONObject("extras").getJSONArray("kitchenElements")
        assertEquals(3, elements.length())
        for (i in 0 until elements.length()) {
            val el = elements.getJSONObject(i)
            val parts = el.getJSONArray("parts")
            assertTrue("no parts for ${el.getString("id")}", parts.length() > 0)
            for (j in 0 until parts.length()) {
                val p = parts.getJSONObject(j)
                assertFalse(p.isNull("finishId"))
                assertTrue(p.getString("finishId").isNotEmpty())
                assertTrue(p.getString("finishName").isNotEmpty())
                assertTrue(p.getString("materialClass") in allowed)
                assertEquals(3, p.getJSONArray("centerMm").length())
                assertEquals(3, p.getJSONArray("sizeMm").length())
                assertTrue(p.getString("node").startsWith(el.getString("id") + ":"))
                assertEquals(p.getString("node").substringAfter(':'), p.getString("part"))
            }
        }
        // The sink: oak carcass (wood), black-granite countertop (stone).
        val sink = elements.getJSONObject(0)
        assertEquals("wood", sink.getString("materialClass"))
        assertEquals("stone", sink.getString("countertopMaterialClass"))
        val sinkParts = sink.getJSONArray("parts")
        val carcass = (0 until sinkParts.length()).map { sinkParts.getJSONObject(it) }
            .first { it.getString("part") == "carcass" }
        assertEquals("oak", carcass.getString("finishId"))
        assertEquals("wood", carcass.getString("materialClass"))
        val top = (0 until sinkParts.length()).map { sinkParts.getJSONObject(it) }
            .first { it.getString("part") == "countertop" }
        assertEquals("black_granite", top.getString("finishId"))
        assertEquals("stone", top.getString("materialClass"))
        // The wall cabinet: white-gloss door (painted), stainless handle (metal).
        val wallCab = elements.getJSONObject(1)
        val cabParts = wallCab.getJSONArray("parts")
        val door = (0 until cabParts.length()).map { cabParts.getJSONObject(it) }
            .first { it.getString("part") == "door" }
        assertEquals("white_gloss", door.getString("finishId"))
        assertEquals("painted", door.getString("materialClass"))
        val handle = (0 until cabParts.length()).map { cabParts.getJSONObject(it) }
            .first { it.getString("part") == "handle" }
        assertEquals("stainless", handle.getString("finishId"))
        assertEquals("metal", handle.getString("materialClass"))
    }

    @Test
    fun linearTemplateExportsAllFineDetails() {
        // The Linear template is the project Abd screenshotted: sink +
        // faucet, under-oven with brown glass door, induction cooktop
        // with red burners, grey fridge, blue window, ceiling LED cove
        // strips, black backsplash band. Every one of those details
        // must now be a real node in the export.
        val template = KitchenProjectRepositoryImpl.createLinearTemplate()
        val doc = export(template)
        val names = nodeNames(doc)

        // Faucet: the live view's HIGH gooseneck, 4 stainless boxes.
        for (part in listOf("faucet-base", "faucet-riser", "faucet-spout", "faucet-tip")) {
            assertTrue("missing lin_sink:$part", "lin_sink:$part" in names)
        }
        val faucetBase = nodeNamed(doc, "lin_sink:faucet-base")!!
        assertEquals("metal", faucetBase.getJSONObject("extras").getString("materialClass"))
        assertEquals("stainless", faucetBase.getJSONObject("extras").getString("finishId"))

        // Oven glass: dark glass inset on the under-oven door.
        val glass = nodeNamed(doc, "lin_under_oven:oven-glass")
        assertNotNull("missing oven glass", glass)
        glass!!
        assertEquals("glass", glass.getJSONObject("extras").getString("materialClass"))
        assertEquals("smoked_glass", glass.getJSONObject("extras").getString("finishId"))
        // The glass panel's material is BLEND (real glass, like glass
        // fronts). Meshes are built one per material in order, so the
        // node mesh index IS the material index.
        val glassMat = doc.getJSONArray("materials").getJSONObject(glass.getInt("mesh"))
        assertEquals("BLEND", glassMat.getString("alphaMode"))

        // Cooktop burners: exactly 4 for induction.
        val burners = names.filter { it.startsWith("lin_cooktop:burner-") }
        assertEquals(4, burners.size)
        val burner0 = nodeNamed(doc, "lin_cooktop:burner-0")!!
        assertEquals("stone", burner0.getJSONObject("extras").getString("materialClass"))
        assertEquals("black_granite", burner0.getJSONObject("extras").getString("finishId"))

        // Fridge detail: FROST gets split doors at HIGH tier.
        assertTrue(names.any { it.startsWith("lin_fridge:fridge-door-") })

        // Ceiling: slab bottom sits exactly at the room height.
        val ceiling = nodeNamed(doc, "ceiling")
        assertNotNull("missing ceiling", ceiling)
        ceiling!!
        val ct = jsonArrayDoubles(ceiling, "translation")
        val cs = jsonArrayDoubles(ceiling, "scale")
        assertEquals(2.6, ct[1] - cs[1] / 2.0, 0.001) // bottom = room height 2600 mm
        assertEquals(0.02, cs[1], 0.001)

        // Backsplash: north band present, split around the window.
        assertTrue(names.any { it.startsWith("backsplash-north:seg-") })
        assertTrue(names.any { it.startsWith("backsplash-west:seg-") })
        assertTrue(names.any { it.startsWith("backsplash-east:seg-") })

        // Ceiling cove: LED rectangle + tray + 8 spots (room is big enough).
        assertEquals(4, names.count { it.startsWith("ceiling-cove-led-") })
        assertNotNull(nodeNamed(doc, "ceiling-tray"))
        assertEquals(8, names.count { it.startsWith("ceiling-spot-") })

        // The Linear project has NO wall cabinets and NO island, so it
        // has NO under-cabinet LED strips — and none is invented.
        assertEquals(0, names.count { it.endsWith(":ledstrip") })

        // Extras summary agrees with the nodes.
        val fine = doc.getJSONObject("extras").getJSONObject("fineDetails")
        assertEquals(4, fine.getInt("faucetCount"))
        assertEquals(1, fine.getInt("ovenGlassCount"))
        assertEquals(4, fine.getInt("burnerCount"))
        assertEquals(0, fine.getInt("underCabinetLedStripCount"))
        assertEquals(4, fine.getInt("ceilingCoveLedCount"))
        assertEquals(8, fine.getInt("ceilingSpotCount"))
        assertEquals(2600.0, fine.getDouble("ceilingBottomMm"), 0.001)
        assertEquals(850.0, fine.getDouble("backsplashBottomMm"), 0.001)
        assertEquals(1450.0, fine.getDouble("backsplashTopMm"), 0.001)
    }

    @Test
    fun ovenGlassAndBurnersOnlyForMatchingTypes() {
        // The sample project has a sink but no oven and no cooktop:
        // no oven glass, no burners — the details are type-gated.
        val doc = export(sampleProject())
        val names = nodeNames(doc)
        assertFalse(names.any { it.endsWith(":oven-glass") })
        assertFalse(names.any { it.contains(":burner-") })
        // ...but the sink DOES get its faucet.
        assertNotNull(nodeNamed(doc, "base_sink_1:faucet-base"))
        // ...and the wall cabinet DOES get its under-cabinet LED strip
        // (already in the export since v1.2 via mapLedStrips).
        assertNotNull(nodeNamed(doc, "wall_cab_1:ledstrip"))
    }

    @Test
    fun gasCooktopHasFiveBurners() {
        val base = sampleProject()
        val project = KitchenProject(
            id = "gas-1",
            name = "Gas test",
            room = base.room,
            elements = listOf(
                KitchenElement(
                    id = "gas_1",
                    name = "Gas 90",
                    type = KitchenElementType.COOKTOP_GAS_90,
                    position = Vector3(1000f, 850f, 600f),
                    rotationY = 0f,
                    dimensions = Vector3(900f, 60f, 520f),
                    material = MaterialFinish.BLACK_GRANITE
                )
            )
        )
        val doc = export(project)
        assertEquals(5, nodeNames(doc).count { it.startsWith("gas_1:burner-") })
    }

    @Test
    fun backsplashDoesNotBlockWindow() {
        // The Linear north wall has a window at x 1500–2700 mm, sill
        // 1000 mm: no backsplash segment may cover the window area
        // (x 1500–2700, y 1000–1450).
        val doc = export(KitchenProjectRepositoryImpl.createLinearTemplate())
        val nodes = doc.getJSONArray("nodes")
        for (i in 0 until nodes.length()) {
            val node = nodes.getJSONObject(i)
            if (!node.optString("name").startsWith("backsplash-north:")) continue
            val t = jsonArrayDoubles(node, "translation")
            val s = jsonArrayDoubles(node, "scale")
            val xMin = t[0] - s[0] / 2.0
            val xMax = t[0] + s[0] / 2.0
            val yMin = t[1] - s[1] / 2.0
            val yMax = t[1] + s[1] / 2.0
            assertFalse(
                "backsplash covers window: $xMin..$xMax x $yMin..$yMax",
                xMin < 1.5 && xMax > 2.7 && yMin < 1.45 && yMax > 1.0
            )
        }
        // The strip under the window sill IS there: 850–1000 mm tall.
        val underSill = (0 until nodes.length())
            .map { nodes.getJSONObject(it) }
            .firstOrNull {
                it.optString("name").startsWith("backsplash-north:") &&
                    jsonArrayDoubles(it, "translation")[0] in 1.5..2.7
            }
        assertNotNull("missing under-sill backsplash strip", underSill)
        underSill!!
        assertEquals(0.15, jsonArrayDoubles(underSill, "scale")[1], 0.001)
    }

    @Test
    fun ceilingHeightEqualsRoomHeight() {
        // Sample project room height is 2700 mm: the ceiling slab's
        // bottom face sits exactly there, top at 2720 mm.
        val doc = export(sampleProject())
        val ceiling = nodeNamed(doc, "ceiling")
        assertNotNull(ceiling)
        ceiling!!
        val t = jsonArrayDoubles(ceiling, "translation")
        val s = jsonArrayDoubles(ceiling, "scale")
        assertEquals(2.7, t[1] - s[1] / 2.0, 0.001)
        assertEquals(
            2700.0,
            doc.getJSONObject("extras").getJSONObject("fineDetails")
                .getDouble("ceilingBottomMm"),
            0.001
        )
    }

    @Test
    fun roomFinishesCarryMaterialClass() {
        val doc = export(sampleProject())
        val room = doc.getJSONObject("extras").getJSONObject("room")
        assertEquals("floor_parquet", room.getString("floorMaterialId"))
        assertEquals("wood", room.getString("floorMaterialClass"))
        assertEquals("white_gloss", room.getString("wallFinishId"))
        assertEquals("painted", room.getString("wallFinishClass"))
        val classes = doc.getJSONObject("extras").getJSONArray("materialClasses")
        val used = (0 until classes.length()).map { classes.getString(it) }
        assertTrue("wood" in used)
        assertTrue("stone" in used)
        assertTrue("metal" in used)
        assertTrue("painted" in used)
    }
}
