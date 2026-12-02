package com.example.core.filament.live

import com.example.core.camera.CameraMode
import com.example.core.filament.ProceduralTexture
import com.example.core.filament.ProceduralTextureKind
import com.example.core.math.Vector3
import com.example.domain.model.ElementCategory
import com.example.domain.model.KitchenElement
import com.example.domain.model.MaterialFinish
import com.example.domain.model.RoomStructure
import com.example.domain.model.Wall
import com.example.domain.model.WallSide
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Phase B Slice 3 — pure-Kotlin mapping from the Room/project model to
 * Filament live-view scene data. No Filament classes here on purpose, so
 * unit tests can check every mapping without native code.
 *
 * Conventions (mirror the old Viewport3D Canvas projector exactly, so the
 * two views agree on where things are):
 *  - All project dimensions are millimetres; Filament works in metres
 *    (mm * 0.001). Y is up, the room corner (0, 0, 0) is the floor origin.
 *  - An element's [KitchenElement.position] is the centre of its floor
 *    footprint; position.y is the bottom elevation from the floor.
 *  - An element's front faces local +Z rotated by rotationY — i.e. the
 *    front direction is (sin θ, 0, cos θ). A cabinet against the north
 *    wall (z ≈ 0, rotation 0) therefore faces +Z, into the room.
 *  - The orbit camera formula is copied from Viewport3D (distance =
 *    max(room) * 1.38 / zoom, target = room centre + pan, eye Y clamped
 *    to ≥ 180 mm) so switching views does not jump the camera.
 *
 * What a part is: every part is one unit box placed by a transform —
 * carcass, countertop slab, door/drawer front panel, handle, floor slab
 * and wall segments. Parts carry the real [MaterialFinish] roughness and
 * metallic (audit findings 6/7: the old live view ignored both).
 *
 * Known limits of this slice (documented, not hidden):
 *  - Ceiling: the orbit view is a cutaway — it deliberately has no
 *    ceiling, so the camera can look down into the room. In
 *    first-person walk mode ([buildSceneParts] with
 *    `includeCeiling = true`) the ceiling IS there (see [mapCeiling]):
 *    a shadow-casting slab at room height, so the directional sun can
 *    only enter through the window/door openings in the walls — the
 *    sun-through-window model. Without it the sun would shine
 *    straight through the missing ceiling onto the floor as if the
 *    room had no roof. The orbit cutaway keeps that dishonesty
 *    visible (open sky above the walls) instead of hiding it behind
 *    a ceiling the camera cannot see through; the walk view is the
 *    honest one.
 *  - Wall corner angles are ignored (walls stay axis-aligned); openings
 *    ARE honoured — each wall is split into solid segments around its
 *    windows/doors, so a window stays a hole, not a solid wall.
 *  - No toe-kick recess, no staging props. Slice 4 added textures:
 *    every part carries a procedural texture kind (wood grain, marble
 *    veins, granite flecks, brushed metal) generated once per finish
 *    and a glass-like glossy front for [KitchenElementType.isGlassFront]
 *    types — but true glass transmission still needs a second material
 *    (a later slice), so a vitrine reads as bright glossy glass, not
 *    see-through.
 */
data class LivePart(
    /** Centre of the part in metres (room corner origin, Y up). */
    val centerM: FloatArray,
    /** Full size of the part in metres (width, height, depth). */
    val sizeM: FloatArray,
    /** Rotation about Y in degrees (same convention as [KitchenElement.rotationY]). */
    val rotationYDeg: Float,
    /** Source finish colour (for the renderer's material-instance cache key). */
    val colorHex: Long,
    /** sRGB colour converted to linear RGB for Filament. */
    val baseColorLinear: FloatArray,
    /** Honoured by the live material (old view ignored it). */
    val roughness: Float,
    /** Honoured by the live material (old view ignored it). */
    val metallic: Float,
    val castShadows: Boolean,
    val receiveShadows: Boolean,
    /** Debug label, e.g. "elem-12:carcass" or "wall_north:seg-1". */
    val label: String,
    /** Slice 4: which procedural texture the renderer uploads for this part. */
    val textureKind: ProceduralTextureKind = ProceduralTextureKind.PLAIN,
    /** Slice 4: directional brushed reflection, honoured by the live material. */
    val anisotropy: Float = 0f,
    /** Slice 4: relief depth, honoured by the live roughness texture. */
    val bumpDepth: Float = 0f,
    /**
     * Phase F Slice 1 — HDR emissive colour (linear RGB, may exceed 1.0).
     * (0,0,0) for ordinary parts. The LED-strip parts carry a warm white
     * HDR value; the view's bloom (MEDIUM tier and up) turns it into the
     * D5 glow. The strip's base colour is black so it reads as light.
     */
    val emissive: FloatArray = floatArrayOf(0f, 0f, 0f),
)

enum class LiveLightKind { SUN, LED }

data class LiveLight(
    val kind: LiveLightKind,
    /** For LED: position in metres. For SUN: direction *from* the sun, unused for placement. */
    val positionM: FloatArray,
    /** Direction the light travels (Filament convention). Null for LED. */
    val directionM: FloatArray?,
    /** Linear RGB. */
    val color: FloatArray,
    /** SUN: lux. LED: candela. */
    val intensity: Float,
    /** LED falloff radius in metres (0 for SUN). */
    val falloffM: Float,
    val castShadows: Boolean,
)

/** Camera pose in metres, ready for `Camera.lookAt`. */
data class LiveCamera(
    val eyeM: FloatArray,
    val targetM: FloatArray,
    val fovDeg: Float,
)

/** Everything the renderer needs except the camera (rebuilt on project edits). */
data class LiveSceneParts(
    val parts: List<LivePart>,
    val sun: LiveLight,
    val leds: List<LiveLight>,
)

object FilamentLiveSceneMapper {

    const val MM_TO_M: Float = 0.001f

    /** 38 mm countertop slab, matching the old renderer's slab. */
    const val COUNTERTOP_THICKNESS_MM: Float = 38f

    /** Countertop overhang beyond the carcass on each side. */
    const val COUNTERTOP_OVERHANG_MM: Float = 20f

    /** Door/drawer front panel thickness. */
    const val DOOR_PANEL_THICKNESS_MM: Float = 18f

    /** Sun intensity, same as the Slice 1 spike (bright daylight). */
    const val SUN_INTENSITY_LUX: Float = 100_000f

    /** LED point-light intensity in candela (a bright under-cabinet strip). */
    const val LED_INTENSITY_CANDELA: Float = 60f

    /**
     * Phase F Slice 1 — emissive LED strip: warm white HDR colour. Values
     * above 1.0 are what the bloom threshold (MEDIUM tier and up) picks
     * up, so the strip glows instead of just looking pale.
     */
    val LED_STRIP_EMISSIVE: FloatArray = floatArrayOf(2.5f, 2.0f, 1.4f)

    /** LED strip cross-section: 8 mm tall, 12 mm deep (a real strip profile). */
    const val LED_STRIP_HEIGHT_MM: Float = 8f
    const val LED_STRIP_DEPTH_MM: Float = 12f

    /** LED falloff radius in metres. */
    const val LED_FALLOFF_M: Float = 6f

    /** Vertical field of view — the old projector's "~48° architectural lens". */
    const val CAMERA_FOV_DEG: Float = 48f

    /** At most this many shadow-casting LED point lights (each costs a cubemap shadow pass). */
    const val MAX_LED_LIGHTS: Int = 2

    /**
     * Slice 4 — the glass-like door finish for [KitchenElementType.isGlassFront]
     * types: pale blue-grey, near-mirror roughness, no metal, no texture.
     * True transmission needs a second Filament material (a later slice);
     * until then a vitrine reads as bright glossy glass.
     */
    val GLASS_FRONT_FINISH: MaterialFinish = MaterialFinish(
        id = "live_glass_front",
        name = "واجهة زجاجية (عرض حي)",
        category = com.example.domain.model.FinishCategory.METAL,
        colorHex = 0xFFD7E3EA,
        roughness = 0.05f,
        metallic = 0.0f,
    )

    private val CABINET_CATEGORIES: Set<ElementCategory> = setOf(
        ElementCategory.BASE_CABINET,
        ElementCategory.WALL_CABINET,
        ElementCategory.BRIDGE_CABINET,
        ElementCategory.TALL_UNIT,
    )

    // -- Scene ------------------------------------------------------------------

    fun buildSceneParts(
        room: RoomStructure,
        elements: List<KitchenElement>,
        sunAzimuthDeg: Float,
        sunElevationDeg: Float,
        // Phase B Slice 5 — live sun lux (0 at night: the sun and its
        // shadows switch off, LEDs only).
        sunIntensityLux: Float = SUN_INTENSITY_LUX,
        // Phase B Slice 5 — ceiling: true only for the first-person
        // walk camera (inside the room), where the ceiling is the
        // sun-through-window model — the shadow-casting slab lets the
        // sun in only via the wall openings. The orbit view stays a
        // ceiling-less cutaway so the camera can look in from above.
        includeCeiling: Boolean = false,
    ): LiveSceneParts {
        val parts = ArrayList<LivePart>()
        parts.add(mapFloor(room))
        parts.addAll(mapWalls(room))
        if (includeCeiling) parts.add(mapCeiling(room))
        for (element in elements) parts.addAll(mapElement(element))
        // Phase F Slice 1 — emissive LED strips (under wall cabinets +
        // under the island countertop). They are parts, not lights: the
        // point lights in [mapLeds] do the illumination, the strips are
        // the visible glowing source the bloom picks up.
        parts.addAll(mapLedStrips(elements))
        return LiveSceneParts(
            parts = parts,
            sun = mapSun(sunAzimuthDeg, sunElevationDeg, sunIntensityLux),
            leds = mapLeds(room, elements),
        )
    }

    fun buildCamera(
        room: RoomStructure,
        cameraMode: CameraMode,
        yawDeg: Float,
        pitchDeg: Float,
        zoom: Float,
        panXMm: Float,
        panYMm: Float,
        walkPositionMm: Vector3,
        walkLookYawDeg: Float,
        walkLookPitchDeg: Float,
        isTweening: Boolean,
    ): LiveCamera {
        return if (cameraMode == CameraMode.FIRST_PERSON_WALK) {
            val yawRad = Math.toRadians(walkLookYawDeg.toDouble()).toFloat()
            val pitchRad = Math.toRadians(walkLookPitchDeg.toDouble()).toFloat()
            val eye = walkPositionMm
            val forward = Vector3(
                x = cos(pitchRad) * sin(yawRad),
                y = sin(pitchRad),
                z = cos(pitchRad) * cos(yawRad),
            ).normalized()
            val target = eye + (forward * 1000f)
            LiveCamera(
                eyeM = toMeters(eye),
                targetM = toMeters(target),
                fovDeg = CAMERA_FOV_DEG,
            )
        } else {
            // Orbit formula copied from Viewport3D so the camera does not
            // jump when switching between the old and the Filament view.
            val yawRad = Math.toRadians(yawDeg.toDouble()).toFloat()
            val pitchRad = Math.toRadians(pitchDeg.toDouble()).toFloat()
            val distanceMm = (max(room.widthMm, room.depthMm) * 1.38f) / zoom.coerceAtLeast(0.05f)
            val targetMm = Vector3(
                room.widthMm * 0.5f + panXMm,
                room.heightMm * 0.34f + panYMm * 0.6f,
                room.depthMm * 0.5f,
            )
            val eyeMm = if (isTweening) {
                walkPositionMm
            } else {
                Vector3(
                    targetMm.x + distanceMm * cos(pitchRad) * sin(yawRad),
                    (targetMm.y + distanceMm * sin(pitchRad)).coerceAtLeast(180f),
                    targetMm.z + distanceMm * cos(pitchRad) * cos(yawRad),
                )
            }
            LiveCamera(
                eyeM = toMeters(eyeMm),
                targetM = toMeters(targetMm),
                fovDeg = CAMERA_FOV_DEG,
            )
        }
    }

    // -- Elements ---------------------------------------------------------------

    fun mapElement(element: KitchenElement): List<LivePart> {
        val parts = ArrayList<LivePart>()
        val w = element.dimensions.x
        val h = element.dimensions.y
        val d = element.dimensions.z
        val centerMm = Vector3(
            element.position.x,
            element.position.y + h * 0.5f,
            element.position.z,
        )
        parts.add(partFromFinish(element.material, centerMm, Vector3(w, h, d), element.rotationY, true, true, "${element.id}:carcass"))

        // Countertop slab on top of the carcass (38 mm, 20 mm overhang).
        element.countertopMaterial?.let { topMat ->
            val slabCenterMm = Vector3(
                element.position.x,
                element.position.y + h + COUNTERTOP_THICKNESS_MM * 0.5f,
                element.position.z,
            )
            val slabSizeMm = Vector3(
                w + COUNTERTOP_OVERHANG_MM * 2f,
                COUNTERTOP_THICKNESS_MM,
                d + COUNTERTOP_OVERHANG_MM * 2f,
            )
            parts.add(partFromFinish(topMat, slabCenterMm, slabSizeMm, element.rotationY, true, true, "${element.id}:countertop"))
        }

        // Cabinet front: a separate door/drawer panel, 18 mm proud of the
        // carcass front, plus a metallic handle bar. Appliances and islands
        // keep a single box — they have no cabinet door in the model.
        // Slice 4: a glass-front type (KitchenElementType.isGlassFront)
        // gets a bright, near-mirror door panel instead of a wood one —
        // the same explicit property the exporter uses, never the name.
        if (element.type.category in CABINET_CATEGORIES && w - 30f >= 100f && h - 40f >= 100f) {
            val theta = Math.toRadians(element.rotationY.toDouble()).toFloat()
            val frontDir = Vector3(sin(theta), 0f, cos(theta))
            val panelCenterMm = centerMm + (frontDir * (d * 0.5f + DOOR_PANEL_THICKNESS_MM * 0.5f))
            val panelSizeMm = Vector3(w - 30f, h - 40f, DOOR_PANEL_THICKNESS_MM)
            val doorFinish = if (element.type.isGlassFront) {
                GLASS_FRONT_FINISH
            } else {
                element.material
            }
            parts.add(
                partFromFinish(
                    doorFinish,
                    panelCenterMm,
                    panelSizeMm,
                    element.rotationY,
                    true,
                    true,
                    "${element.id}:door",
                    textureKindOverride = if (element.type.isGlassFront) {
                        ProceduralTextureKind.PLAIN
                    } else {
                        null
                    },
                )
            )
            val handleLengthMm = minOf(w * 0.5f, 320f)
            val handleYmm = when (element.type.category) {
                ElementCategory.BASE_CABINET -> element.position.y + h - 90f
                ElementCategory.WALL_CABINET, ElementCategory.BRIDGE_CABINET -> element.position.y + 90f
                else -> element.position.y + h * 0.55f
            }
            val handleCenterMm = Vector3(panelCenterMm.x, handleYmm, panelCenterMm.z) +
                (frontDir * (DOOR_PANEL_THICKNESS_MM * 0.5f + 9f))
            parts.add(
                partFromFinish(
                    MaterialFinish.STAINLESS_STEEL,
                    handleCenterMm,
                    Vector3(handleLengthMm, 14f, 18f),
                    element.rotationY,
                    true,
                    true,
                    "${element.id}:handle",
                )
            )
        }
        return parts
    }

    // -- Room -------------------------------------------------------------------

    /**
     * Phase B Slice 5 — the ceiling slab (walk mode only, see
     * [buildSceneParts]). Same geometry as the exporter's ceiling
     * collider: a 20 mm white-gypsum slab whose BOTTOM sits at the
     * room height. It casts shadows, so the directional sun can only
     * reach the interior through the window/door openings in the
     * walls — the sun-through-window model. Without it the sun would
     * shine through the missing roof onto the floor.
     */
    fun mapCeiling(room: RoomStructure): LivePart {
        return partFromFinish(
            MaterialFinish(
                id = "live_ceiling",
                name = "سقف جبس بورد أبيض",
                category = com.example.domain.model.FinishCategory.SOLID_COLOR,
                colorHex = 0xFFF2F2F5,
                roughness = 0.78f,
                metallic = 0.0f,
            ),
            Vector3(room.widthMm * 0.5f, room.heightMm + 10f, room.depthMm * 0.5f),
            Vector3(room.widthMm, 20f, room.depthMm),
            0f,
            true,
            true,
            "ceiling",
        )
    }

    fun mapFloor(room: RoomStructure): LivePart {
        // 20 mm slab whose TOP sits at y = 0 (centre at y = -10 mm).
        return partFromFinish(
            room.floorMaterial,
            Vector3(room.widthMm * 0.5f, -10f, room.depthMm * 0.5f),
            Vector3(room.widthMm, 20f, room.depthMm),
            0f,
            false,
            true,
            "floor",
        )
    }

    fun mapWalls(room: RoomStructure): List<LivePart> {
        val parts = ArrayList<LivePart>()
        for (wall in room.walls) {
            if (!wall.isEnabled) continue
            parts.addAll(mapWallSegments(room, wall))
        }
        return parts
    }

    /**
     * Splits one wall into solid boxes around its openings (windows/doors),
     * so a window stays a hole. A wall of length L with one opening yields
     * up to 4 boxes: left, right, below-sill, above-opening.
     */
    fun mapWallSegments(room: RoomStructure, wall: Wall): List<LivePart> {
        val t = wall.thicknessMm
        val lengthMm = wall.lengthMm
        val heightMm = wall.heightMm
        val openings = wall.openings.sortedBy { it.offsetMm }
        // Solid runs along the wall axis: (startMm, endMm, bottomMm, topMm).
        val runs = ArrayList<FloatArray>()
        var cursor = 0f
        for (opening in openings) {
            val off = opening.offsetMm.coerceIn(0f, lengthMm)
            val end = (opening.offsetMm + opening.widthMm).coerceIn(0f, lengthMm)
            if (off > cursor) runs.add(floatArrayOf(cursor, off, 0f, heightMm))
            val sill = opening.sillHeightMm.coerceIn(0f, heightMm)
            val top = (opening.sillHeightMm + opening.heightMm).coerceIn(0f, heightMm)
            if (sill > 0f) runs.add(floatArrayOf(off, end, 0f, sill))
            if (top < heightMm) runs.add(floatArrayOf(off, end, top, heightMm))
            cursor = max(cursor, end)
        }
        if (cursor < lengthMm) runs.add(floatArrayOf(cursor, lengthMm, 0f, heightMm))

        val parts = ArrayList<LivePart>()
        var index = 0
        for (run in runs) {
            val start = run[0]
            val end = run[1]
            val bottom = run[2]
            val top = run[3]
            if (end - start <= 0f || top - bottom <= 0f) continue
            val mid = (start + end) * 0.5f
            val midY = (bottom + top) * 0.5f
            val centerMm: Vector3
            val sizeMm: Vector3
            when (wall.side) {
                WallSide.NORTH -> {
                    centerMm = Vector3(mid, midY, -t * 0.5f)
                    sizeMm = Vector3(end - start, top - bottom, t)
                }
                WallSide.SOUTH -> {
                    centerMm = Vector3(mid, midY, room.depthMm + t * 0.5f)
                    sizeMm = Vector3(end - start, top - bottom, t)
                }
                WallSide.WEST -> {
                    centerMm = Vector3(-t * 0.5f, midY, mid)
                    sizeMm = Vector3(t, top - bottom, end - start)
                }
                WallSide.EAST -> {
                    centerMm = Vector3(room.widthMm + t * 0.5f, midY, mid)
                    sizeMm = Vector3(t, top - bottom, end - start)
                }
            }
            // Walls cast shadows: that is what stops the sun and the LED
            // from shining through them into the room (audit finding 3).
            parts.add(partFromFinish(room.wallFinish, centerMm, sizeMm, 0f, true, true, "${wall.id}:seg-$index"))
            index++
        }
        return parts
    }

    // -- Lights -----------------------------------------------------------------

    /**
     * Phase B Slice 5 — [intensityLux] is the live sun's lux (0 at
     * night). A 0-lux sun contributes nothing and casts no shadows
     * (castShadows = false), so at night only the LEDs remain.
     */
    fun mapSun(sunAzimuthDeg: Float, sunElevationDeg: Float, intensityLux: Float = SUN_INTENSITY_LUX): LiveLight {
        // Direction TO the sun, same formula as Viewport3D's lightDir;
        // Filament wants the direction the light TRAVELS, i.e. its negation.
        val azRad = Math.toRadians(sunAzimuthDeg.toDouble()).toFloat()
        val elRad = Math.toRadians(sunElevationDeg.toDouble()).toFloat()
        val toSun = Vector3(
            cos(elRad) * sin(azRad),
            sin(elRad).coerceAtLeast(0.12f),
            cos(elRad) * cos(azRad),
        ).normalized()
        return LiveLight(
            kind = LiveLightKind.SUN,
            positionM = floatArrayOf(toSun.x * 10f, toSun.y * 10f, toSun.z * 10f),
            directionM = floatArrayOf(-toSun.x, -toSun.y, -toSun.z),
            color = floatArrayOf(1f, 0.98f, 0.92f),
            intensity = intensityLux.coerceAtLeast(0f),
            falloffM = 0f,
            castShadows = intensityLux > 0f,
        )
    }

    fun mapLeds(room: RoomStructure, elements: List<KitchenElement>): List<LiveLight> {
        val leds = ArrayList<LiveLight>()
        val ceilingYM = (room.heightMm - 150f) * MM_TO_M
        fun ledAt(xMm: Float, zMm: Float): LiveLight = LiveLight(
            kind = LiveLightKind.LED,
            positionM = floatArrayOf(xMm * MM_TO_M, ceilingYM, zMm * MM_TO_M),
            directionM = null,
            color = floatArrayOf(1f, 0.88f, 0.7f),
            intensity = LED_INTENSITY_CANDELA,
            falloffM = LED_FALLOFF_M,
            // Shadow-casting point light: the LED must not shine through
            // walls or cabinets (audit finding 3). Each one costs a
            // cubemap shadow pass, hence the MAX_LED_LIGHTS cap.
            castShadows = true,
        )
        leds.add(ledAt(room.widthMm * 0.5f, room.depthMm * 0.5f))
        if (leds.size < MAX_LED_LIGHTS) {
            elements.firstOrNull { it.type.category == ElementCategory.ISLAND_AND_SURFACE }
                ?.let { island -> leds.add(ledAt(island.position.x, island.position.z)) }
        }
        return leds
    }

    /**
     * Phase F Slice 1 — the visible LED strips: one thin emissive box
     * under each wall/bridge cabinet (just below its bottom, recessed
     * 8 mm from the front edge) and one under the island countertop's
     * front overhang. The strip's base colour is black and it does not
     * cast shadows — it IS the light source, and the matching point
     * light from [mapLeds] does the illumination. A cabinet narrower
     * than 100 mm gets no strip (the box would be degenerate).
     */
    fun mapLedStrips(elements: List<KitchenElement>): List<LivePart> {
        val strips = ArrayList<LivePart>()
        val stripFinish = MaterialFinish(
            id = "live_led_strip",
            name = "شريط LED (عرض حي)",
            category = com.example.domain.model.FinishCategory.SOLID_COLOR,
            colorHex = 0xFF000000,
            roughness = 0.4f,
            metallic = 0.0f,
        )
        for (element in elements) {
            val w = element.dimensions.x
            val h = element.dimensions.y
            val d = element.dimensions.z
            if (w - 40f < 100f) continue
            val theta = Math.toRadians(element.rotationY.toDouble()).toFloat()
            val frontDir = Vector3(sin(theta), 0f, cos(theta))
            when (element.type.category) {
                ElementCategory.WALL_CABINET, ElementCategory.BRIDGE_CABINET -> {
                    val centerMm = Vector3(
                        element.position.x,
                        element.position.y - LED_STRIP_HEIGHT_MM * 0.5f,
                        element.position.z,
                    ) + (frontDir * (d * 0.5f - 8f))
                    strips.add(
                        partFromFinish(
                            stripFinish, centerMm,
                            Vector3(w - 40f, LED_STRIP_HEIGHT_MM, LED_STRIP_DEPTH_MM),
                            element.rotationY, false, true, "${element.id}:ledstrip",
                            emissive = LED_STRIP_EMISSIVE,
                        )
                    )
                }
                ElementCategory.ISLAND_AND_SURFACE -> {
                    // Under the countertop slab (its bottom sits at y + h).
                    val centerMm = Vector3(
                        element.position.x,
                        element.position.y + h - LED_STRIP_HEIGHT_MM * 0.5f,
                        element.position.z,
                    ) + (frontDir * (d * 0.5f + COUNTERTOP_OVERHANG_MM - 8f))
                    strips.add(
                        partFromFinish(
                            stripFinish, centerMm,
                            Vector3(w - 40f, LED_STRIP_HEIGHT_MM, LED_STRIP_DEPTH_MM),
                            element.rotationY, false, true, "${element.id}:ledstrip",
                            emissive = LED_STRIP_EMISSIVE,
                        )
                    )
                }
                else -> Unit
            }
        }
        return strips
    }

    // -- Colour / math helpers ---------------------------------------------------

    /** sRGB 0xAARRGGBB → linear RGB floats in 0..1 (Filament wants linear). */
    fun linearizeColor(colorHex: Long): FloatArray {
        val r = ((colorHex shr 16) and 0xFF).toInt() / 255f
        val g = ((colorHex shr 8) and 0xFF).toInt() / 255f
        val b = (colorHex and 0xFF).toInt() / 255f
        return floatArrayOf(srgbToLinear(r), srgbToLinear(g), srgbToLinear(b))
    }

    internal fun srgbToLinear(c: Float): Float =
        if (c <= 0.04045f) c / 12.92f else Math.pow(((c + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()

    /**
     * Column-major 4×4 matrix for translation × rotation-Y × scale, ready
     * for `TransformManager.setTransform`. Rotation uses the standard
     * right-handed Ry: local +X maps to (cos θ, 0, -sin θ).
     */
    fun composeTransform(centerM: FloatArray, sizeM: FloatArray, rotationYDeg: Float): FloatArray {
        val rad = Math.toRadians(rotationYDeg.toDouble()).toFloat()
        val c = cos(rad)
        val s = sin(rad)
        val sx = sizeM[0]
        val sy = sizeM[1]
        val sz = sizeM[2]
        return floatArrayOf(
            c * sx, 0f, -s * sx, 0f,
            0f, sy, 0f, 0f,
            s * sz, 0f, c * sz, 0f,
            centerM[0], centerM[1], centerM[2], 1f,
        )
    }

    private fun partFromFinish(
        finish: MaterialFinish,
        centerMm: Vector3,
        sizeMm: Vector3,
        rotationYDeg: Float,
        castShadows: Boolean,
        receiveShadows: Boolean,
        label: String,
        textureKindOverride: ProceduralTextureKind? = null,
        emissive: FloatArray = floatArrayOf(0f, 0f, 0f),
    ): LivePart {
        return LivePart(
            centerM = toMeters(centerMm),
            sizeM = toMeters(sizeMm),
            rotationYDeg = rotationYDeg,
            colorHex = finish.colorHex,
            baseColorLinear = linearizeColor(finish.colorHex),
            // Roughness/metallic are clamped to Filament's valid 0..1 range;
            // the catalogue values already live there.
            roughness = finish.roughness.coerceIn(0f, 1f),
            metallic = finish.metallic.coerceIn(0f, 1f),
            castShadows = castShadows,
            receiveShadows = receiveShadows,
            label = label,
            textureKind = textureKindOverride ?: ProceduralTexture.textureKindForFinish(finish),
            anisotropy = finish.anisotropy.coerceIn(-1f, 1f),
            bumpDepth = finish.bumpDepth.coerceIn(0f, 1f),
            emissive = emissive,
        )
    }

    private fun toMeters(v: Vector3): FloatArray =
        floatArrayOf(v.x * MM_TO_M, v.y * MM_TO_M, v.z * MM_TO_M)

    /** Half-extents of the axis-aligned bounding box of a (possibly rotated) part. */
    fun aabbHalfExtentsM(part: LivePart): FloatArray {
        val rad = Math.toRadians(part.rotationYDeg.toDouble()).toFloat()
        val c = abs(cos(rad))
        val s = abs(sin(rad))
        val sx = part.sizeM[0]
        val sy = part.sizeM[1]
        val sz = part.sizeM[2]
        return floatArrayOf((c * sx + s * sz) * 0.5f, sy * 0.5f, (s * sx + c * sz) * 0.5f)
    }
}
