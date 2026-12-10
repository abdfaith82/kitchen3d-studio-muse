package com.example.core.export

import com.example.core.filament.live.FilamentLiveSceneMapper
import com.example.core.filament.live.LiveCamera
import com.example.core.filament.live.LivePart
import com.example.core.filament.live.PhotorealQuality
import com.example.domain.model.FinishCategory
import com.example.domain.model.KitchenElementType
import com.example.domain.model.MaterialFinish
import com.example.domain.model.RoomStructure
import com.example.domain.repository.KitchenProject
import com.example.presentation.viewmodel.CameraState
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.json.JSONArray
import org.json.JSONObject

/**
 * Phase B — cloud-render export (glTF 2.0).
 *
 * Format decision: glTF 2.0 (`.gltf`, one self-contained file: JSON +
 * embedded base64 buffer). Blender imports glTF natively — no importer
 * script to ship or run — and it carries exactly what the cloud render
 * needs: meshes, PBR materials and the camera. No glTF writer existed
 * in the codebase (gltfio is load-only, [GlbParser] is import-only), so
 * this file is the writer; it is deliberately small and core-spec only
 * (no extensions) so any Blender version opens it.
 *
 * Geometry source: the SAME parts the Filament live view renders —
 * [FilamentLiveSceneMapper.buildSceneParts] at LOW quality, i.e. plain
 * boxes with real finishes. That gives the export the live view's
 * fidelity for free: the floor, wall segments split around real window
 * / door openings (a window stays a hole, not a solid wall), cabinet
 * carcasses + countertop slabs, and LED strips. One shared unit-cube
 * mesh (24 vertices, flat normals) is instanced per part through node
 * translation / rotation-Y / scale, so the file stays tiny.
 *
 * Conventions (documented in the file's `extras` too):
 * - Units are METRES (glTF standard); the app works in millimetres,
 *   converted with [FilamentLiveSceneMapper.MM_TO_M].
 * - Room-corner origin, Y up, same axes as the live view: app X -> glTF
 *   X, app Y -> glTF Y, app Z -> glTF Z. Rotation about +Y uses the
 *   same right-handed Ry as the live view's `composeTransform`
 *   (local +X maps to (cos, 0, -sin)), so a node quaternion
 *   (0, sin(t/2), 0, cos(t/2)) reproduces the live orientation exactly.
 * - Materials carry the finish's linear base colour, metallic and
 *   roughness; glass parts — a real glass part OR any part whose
 *   finish is a glass finish (v1.6, [isExportGlass]) — export as
 *   BLEND with 0.45 alpha; LED strips carry their warm emissive
 *   colour (HDR values clamped to 1.0).
 * - The camera is a real glTF perspective camera at the live eye
 *   position looking at the live target, with the app's yaw / pitch /
 *   zoom / mode in `extras` so the Blender side can reproduce the view.
 * - Dollhouse cutaway (Phase C follow-up): the walls on the camera
 *   side are omitted — derived from the exported camera eye and
 *   target, never hardcoded — and listed in `extras`
 *   `cutawayOmittedWalls`, so the default orbit view is not blocked
 *   by the near wall; a camera inside the room omits nothing.
 * - Structured data rides along in `extras`: every element (id, name,
 *   type, position / rotation / dimensions in mm, finish ids + names),
 *   the room (dimensions, layout shape, walls + openings) and the sun
 *   (azimuth / elevation / lux) — so Phase C can drive Blender from
 *   either the meshes or the data.
 * - v1.2 finish identity: EVERY live part carries its finish in its
 *   node `extras` (`finishId`, `finishName`, `materialClass`), every
 *   glTF material carries the same triple in its own `extras`, and
 *   every element in `extras.kitchenElements` carries a `parts` array
 *   — one entry per box part of that element, keyed by the part
 *   suffix after the colon in the node name (`carcass`,
 *   `countertop`, `door`, `handle`, `door-a`, `countertop-b`,
 *   `ledstrip`, …) with its own finish triple plus centre / size in
 *   mm. `materialClass` is a closed set — "wood", "marble", "metal",
 *   "glass", "painted", "stone" — mapped from the catalogue finish
 *   by [materialClassOf] (same classification the live view's
 *   procedural textures use); "fabric" is NOT emitted — no finish in
 *   the catalogue needs it. The room's floor / wall finishes carry
 *   their class too (`floorMaterialClass`, `wallFinishClass`), and
 *   `extras.materialClasses` lists the distinct classes actually
 *   used in this export. The v1.1 fields (`positionMm`,
 *   `dimensionsMm`, `materialId`, `materialName`,
 *   `countertopMaterialId/Name`) are unchanged — they were already
 *   emitted; the v1.1 phone file's missing dims/pos was a key-name
 *   mismatch on the render side, not missing data.
 *
 * v1.3 fine details: the LOW boxes above PLUS the live view's own
 * detail geometry — the ceiling slab
 * ([FilamentLiveSceneMapper.mapCeiling], bottom at the real room
 * height), the MEDIUM/HIGH detail assemblies at HIGH tier
 * ([FilamentLiveSceneMapper.fineDetailParts]: faucet, fridge doors,
 * hood, chandelier, LED panel), the oven glass inset
 * ([FilamentLiveSceneMapper.ovenGlassParts]), cooktop burners
 * ([FilamentLiveSceneMapper.cooktopBurnerParts]), the backsplash band
 * ([FilamentLiveSceneMapper.backsplashParts]) and the ceiling cove
 * LEDs + tray + spots ([FilamentLiveSceneMapper.ceilingCoveParts]).
 * Under-cabinet LED strips were already in the LOW parts via
 * [FilamentLiveSceneMapper.mapLedStrips]; a project with no wall
 * cabinets and no island (the Linear template) has none, and none is
 * invented — its only LED is the ceiling cove, driven by the real
 * room dimensions. `extras.fineDetails` counts each detail so the
 * render side can verify the export. WARNING for the render side:
 * the ceiling slab is solid, so from the default orbit camera (above
 * the room) it hides the interior — hide node "ceiling" for the
 * exterior orbit shot, keep it for interior shots.
 *
 * v1.5 texture seed + validation: every node and every entry of
 * `extras.kitchenElements[].parts` carries `textureSeed` (the
 * deterministic per-element seed from [FilamentLiveSceneMapper],
 * 0 = legacy) so the Blender driver can offset its wood/marble
 * sampling per element; `extras.validation` (added by the
 * pre-export validator) reports the validation issues found for
 * this export. Node/material format is otherwise v1.4-identical.
 *
 * v1.6 glass finishes export BLEND (bug proven by Abd's v1.5 file):
 * the v2.1 validator flagged 8 EXPORT_SETTINGS issues — parts with
 * a glass finish (live_glass_front / smoked_glass) that are not
 * glass parts and exported OPAQUE instead of BLEND — and the only
 * BLEND material in that file was material 14, the oven-glass inset.
 * Root cause: the material key used only [LivePart.isGlass], but the
 * export builds at LOW quality, where glassEnabled(LOW) is false, so
 * glass-front doors and window panes are glossy panels
 * (isGlass = false) — correct for the live view, wrong for a cloud
 * render. Only the oven-glass inset sets isGlass = true
 * unconditionally. Since v1.6 the export's glass decision is
 * [isExportGlass]: a part exports BLEND whenever its material class
 * is "glass" — a real transmission-glass part OR any part whose
 * finish id is a glass finish — regardless of part type (door,
 * carcass, shelf, window pane). The window pane gets the same
 * treatment: the export is a render source, not the LOW live view,
 * so a window must be transparent in Blender too; there is no
 * window-glass exemption any more (the validator's old exemption
 * for ":window-glass-" parts is removed with it).
 *
 * v1.4 chandelier body: the v2 royal stills showed the chandelier as
 * a big brass block dominating the frame. Cause: the generic LOW
 * carcass box ([FilamentLiveSceneMapper.mapElement] emits one
 * full-dimensions box per element) gave CEILING_CHANDELIER_MODERN a
 * 600x550x600 brass box, while the live view's own chandelier
 * geometry ([FilamentLiveSceneMapper.chandelierDetailParts]: mount +
 * rod + bar + 3 shades + 3 bulbs) and the Canvas renderer
 * ([RealisticKitchenRenderer3D.renderChandelier3D]: top plate + 3
 * cords + globes) have NO body box at all. So for
 * CEILING_CHANDELIER_MODERN the carcass node is OMITTED entirely —
 * no slimmer replacement body is invented; the mount (80x40x80
 * stainless, at the ceiling) is the canopy. Mount / rod / bar /
 * shades / bulbs / ledstrip are kept exactly as v1.3, and every
 * other element's export is unchanged.
 *
 * Deliberate v1 limits (see the report, not hidden): hero glTF models
 * (MEDIUM/HIGH islands, stools) are NOT embedded — the export always
 * uses LOW-quality box parts, so every element is present as a box and
 * no external .glb asset is needed; lights are NOT emitted as
 * KHR_lights_punctual — the sun position is in `extras` and Blender
 * lighting is set up on the render side.
 */
object GltfCloudExporter {

    const val EXPORTER_VERSION = "1.6"
    const val GENERATOR = "Kitchen3D Studio 2.0 - cloud render export"

    // -- Unit cube (24 vertices, flat per-face normals) -----------------------
    // Six faces, four vertices each; two CCW triangles per face.
    private val CUBE_POSITIONS = floatArrayOf(
        // +Z
        -0.5f, -0.5f, 0.5f, 0.5f, -0.5f, 0.5f, 0.5f, 0.5f, 0.5f, -0.5f, 0.5f, 0.5f,
        // -Z
        0.5f, -0.5f, -0.5f, -0.5f, -0.5f, -0.5f, -0.5f, 0.5f, -0.5f, 0.5f, 0.5f, -0.5f,
        // +X
        0.5f, -0.5f, 0.5f, 0.5f, -0.5f, -0.5f, 0.5f, 0.5f, -0.5f, 0.5f, 0.5f, 0.5f,
        // -X
        -0.5f, -0.5f, -0.5f, -0.5f, -0.5f, 0.5f, -0.5f, 0.5f, 0.5f, -0.5f, 0.5f, -0.5f,
        // +Y
        -0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f, -0.5f, -0.5f, 0.5f, -0.5f,
        // -Y
        -0.5f, -0.5f, -0.5f, 0.5f, -0.5f, -0.5f, 0.5f, -0.5f, 0.5f, -0.5f, -0.5f, 0.5f
    )
    private val CUBE_NORMALS = floatArrayOf(
        // +Z
        0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f,
        // -Z
        0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f, -1f,
        // +X
        1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f,
        // -X
        -1f, 0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f,
        // +Y
        0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f,
        // -Y
        0f, -1f, 0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f, -1f, 0f
    )
    private val CUBE_INDICES = shortArrayOf(
        0, 1, 2, 0, 2, 3,
        4, 5, 6, 4, 6, 7,
        8, 9, 10, 8, 10, 11,
        12, 13, 14, 12, 14, 15,
        16, 17, 18, 16, 18, 19,
        20, 21, 22, 20, 22, 23
    )

    /** One glTF material per distinct live-part finish. */
    private data class MaterialKey(
        val colorHex: Long,
        val metallic: Float,
        val roughness: Float,
        val emissiveR: Float,
        val emissiveG: Float,
        val emissiveB: Float,
        val isGlass: Boolean
    )

    /**
     * v1.6 — the export's glass decision, and the single source of
     * truth for it. A part exports BLEND when its material class is
     * "glass": a real transmission-glass part ([LivePart.isGlass]) OR
     * any part whose finish id is a glass finish (live_glass_front,
     * smoked_glass — the only glass finish ids in the catalogue; both
     * contain "glass", which is exactly what [materialClassOf] keys
     * on). The decision is the same classification the node's and
     * material's `extras.materialClass` already carried, so a part
     * can no longer claim to be "glass" in extras while its material
     * is OPAQUE. [ExportValidator] uses this same predicate, so the
     * two can never drift apart again.
     */
    internal fun isExportGlass(part: LivePart): Boolean {
        return materialClassOf(part.finish, part.isGlass) == "glass"
    }

    private fun materialKeyOf(part: LivePart): MaterialKey {
        // LED emissive is HDR (2.5 / 2.0 / 1.4); glTF emissiveFactor is
        // 0..1, so clamp — the strip still reads as a warm light source.
        // v1.6: the key's isGlass is the export glass decision
        // ([isExportGlass]), not the live view's isGlass — a
        // glass-finish door / carcass / shelf / window pane gets the
        // BLEND glass material (alpha 0.45, low roughness) whatever
        // its part type; a non-glass finish still gets OPAQUE.
        return MaterialKey(
            colorHex = part.colorHex,
            metallic = part.metallic,
            roughness = part.roughness,
            emissiveR = part.emissive[0].coerceIn(0f, 1f),
            emissiveG = part.emissive[1].coerceIn(0f, 1f),
            emissiveB = part.emissive[2].coerceIn(0f, 1f),
            isGlass = isExportGlass(part)
        )
    }

    private fun materialNameOf(key: MaterialKey, index: Int): String {
        val base = "finish_%06x".format(key.colorHex and 0xFFFFFF)
        val suffix = when {
            key.isGlass -> "_glass"
            key.emissiveR > 0f || key.emissiveG > 0f || key.emissiveB > 0f -> "_led"
            else -> ""
        }
        return base + suffix + "_$index"
    }

    /**
     * v1.2 — the closed material-class set the cloud render's PBR
     * library keys on. Mirrors the live view's own classification
     * ([com.example.core.filament.ProceduralTexture.textureKindForFinish]):
     * wood grain, marble veins and brushed metal are the same finishes
     * the live view already textures procedurally. Granite / terrazzo /
     * slate / concrete are "stone" (speckled, no veins); solid acrylic
     * and matte paints are "painted"; anything glass — a real
     * transmission-glass part ([LivePart.isGlass]) or a glass finish
     * id (smoked glass, glass front) — is "glass". A null finish
     * (hand-built parts only, never from the mapper) falls back to
     * "painted". "fabric" is deliberately NOT in this set: no finish
     * in the catalogue needs it.
     */
    internal fun materialClassOf(finish: MaterialFinish?, isGlass: Boolean): String {
        if (isGlass) return "glass"
        if (finish == null) return "painted"
        val id = finish.id.lowercase()
        return when {
            id.contains("glass") -> "glass"
            id.contains("granite") || id.contains("terrazzo") ||
                id.contains("slate") || id.contains("concrete") -> "stone"
            finish.category == FinishCategory.WOOD -> "wood"
            finish.category == FinishCategory.STONE -> "marble"
            finish.category == FinishCategory.METAL -> "metal"
            id.contains("oak") || id.contains("walnut") || id.contains("ash") ||
                id.contains("elm") || id.contains("parquet") ||
                id.contains("herringbone") -> "wood"
            id.contains("marble") || id.contains("carrara") ||
                id.contains("calacatta") || id.contains("travertine") ||
                id.contains("emperador") -> "marble"
            id.contains("stainless") || id.contains("brass") -> "metal"
            else -> "painted"
        }
    }

    /** v1.2 — one entry of an element's `parts` array in `extras`. */
    private fun partFinishJson(part: LivePart): JSONObject {
        val finish = part.finish
        return JSONObject().apply {
            put("node", part.label)
            put("part", part.label.substringAfter(':', part.label))
            if (finish != null) {
                put("finishId", finish.id)
                put("finishName", finish.name)
            } else {
                put("finishId", JSONObject.NULL)
                put("finishName", JSONObject.NULL)
            }
            put("materialClass", materialClassOf(finish, part.isGlass))
            put("centerMm", floatArrayJson(floatArrayOf(part.centerM[0] * 1000f, part.centerM[1] * 1000f, part.centerM[2] * 1000f)))
            put("sizeMm", floatArrayJson(floatArrayOf(part.sizeM[0] * 1000f, part.sizeM[1] * 1000f, part.sizeM[2] * 1000f)))
            put("rotationYDeg", part.rotationYDeg.toDouble())
            put("colorHex", "#%06x".format(part.colorHex and 0xFFFFFF))
            // v1.5 — per-element texture seed (FNV-1a of the element
            // id, 0 = legacy shared texture): the Blender driver
            // offsets its wood/marble sampling by it so adjacent
            // cabinets do not repeat the same grain tile.
            put("textureSeed", part.textureSeed)
        }
    }

    /** The parts an export would write, plus the cutaway wall ids derived from the camera. */
    internal data class BuiltExportParts(
        val parts: List<LivePart>,
        val cutawayWallIds: Set<String>
    )

    /**
     * Builds exactly the parts [exportScene] writes: the LOW scene
     * parts ([FilamentLiveSceneMapper.buildSceneParts]) PLUS the v1.3
     * fine details, minus the dollhouse-cutaway walls and minus the
     * v1.4 chandelier carcass. Extracted so [validateForExport] (and
     * the screen) can validate precisely what would be exported,
     * without writing a file.
     *
     * [camera] is nullable: with no camera there is no cutaway (no
     * wall is omitted) and the validator flags the missing camera.
     */
    internal fun buildExportParts(
        project: KitchenProject,
        camera: LiveCamera?,
        sunAzimuthDeg: Float,
        sunElevationDeg: Float,
        sunIntensityLux: Float
    ): BuiltExportParts {
        val sceneParts = FilamentLiveSceneMapper.buildSceneParts(
            room = project.room,
            elements = project.elements,
            sunAzimuthDeg = sunAzimuthDeg,
            sunElevationDeg = sunElevationDeg,
            sunIntensityLux = sunIntensityLux,
            includeCeiling = false,
            quality = PhotorealQuality.LOW
        )
        // v1.3 — fine details, from the same live-view geometry the
        // export already mirrors: the ceiling slab ([mapCeiling],
        // bottom at the real room height), the MEDIUM/HIGH detail
        // assemblies at HIGH tier ([fineDetailParts]: faucet, fridge
        // doors, hood, chandelier, LED panel), the oven glass inset
        // ([ovenGlassParts]), cooktop burners ([cooktopBurnerParts]),
        // the backsplash band ([backsplashParts]) and the ceiling cove
        // LEDs + tray + spots ([ceilingCoveParts]). Under-cabinet LED
        // strips were already in the LOW parts via [mapLedStrips]; a
        // project with no wall cabinets and no island (the Linear
        // template) has none — the cove is its only LED, and nothing
        // is invented to fill the gap.
        val detailParts = ArrayList<LivePart>()
        detailParts.add(FilamentLiveSceneMapper.mapCeiling(project.room))
        for (element in project.elements) {
            detailParts.addAll(FilamentLiveSceneMapper.fineDetailParts(element))
            detailParts.addAll(FilamentLiveSceneMapper.ovenGlassParts(element))
            detailParts.addAll(FilamentLiveSceneMapper.cooktopBurnerParts(element))
        }
        detailParts.addAll(FilamentLiveSceneMapper.backsplashParts(project.room))
        detailParts.addAll(FilamentLiveSceneMapper.ceilingCoveParts(project.room))
        // Phase C follow-up — dollhouse cutaway: omit the wall segments
        // on the camera side (the exported eye sits outside the room
        // for the default orbit view, so the near walls would hide the
        // island). Derived from the exported camera, never hardcoded
        // to one wall; a camera inside the room omits nothing.
        val cutawayIds = if (camera != null) {
            cutawayWallIds(sceneParts.parts, project.room, camera)
        } else {
            emptySet()
        }
        // v1.4 — chandelier carcass omission (see the file header):
        // the live view's chandelier has no body box, so the generic
        // LOW carcass (full element dims — 600x550x600 brass in the
        // royal project) is dropped for CEILING_CHANDELIER_MODERN
        // only. The detail parts (mount/rod/bar/shades/bulbs) and the
        // ledstrip stay; every other element keeps its carcass.
        val chandelierIds = project.elements
            .filter { it.type == KitchenElementType.CEILING_CHANDELIER_MODERN }
            .map { it.id }
            .toSet()
        val parts = (sceneParts.parts + detailParts).filterNot { part ->
            (part.label.startsWith("wall_") && part.label.substringBefore(':') in cutawayIds) ||
                (part.label.substringAfter(':') == "carcass" && part.label.substringBefore(':') in chandelierIds)
        }
        return BuiltExportParts(parts = parts, cutawayWallIds = cutawayIds)
    }

    /**
     * Runs [ExportValidator] on exactly the parts [exportScene] would
     * write for this project + camera. Call this BEFORE writing the
     * .gltf; pass the result to [exportScene] as `validationIssues`
     * (with `exportConfirmedWithWarnings = true` when the user chose
     * to export despite the warnings) so the file records it.
     */
    fun validateForExport(
        project: KitchenProject,
        camera: LiveCamera?,
        sunAzimuthDeg: Float,
        sunElevationDeg: Float,
        sunIntensityLux: Float
    ): List<ExportValidator.ExportIssue> {
        val built = buildExportParts(
            project = project,
            camera = camera,
            sunAzimuthDeg = sunAzimuthDeg,
            sunElevationDeg = sunElevationDeg,
            sunIntensityLux = sunIntensityLux
        )
        return ExportValidator.validateExport(project, built.parts, camera)
    }

    /**
     * Builds the complete glTF 2.0 document for [project] as seen from
     * [camera] (built with [FilamentLiveSceneMapper.buildCamera] from
     * the same [cameraState] the live view uses). Pure function of its
     * inputs — safe to call from a unit test. Never throws for an empty
     * project: floor + walls + camera are still exported.
     */
    fun exportScene(
        project: KitchenProject,
        camera: LiveCamera,
        cameraState: CameraState,
        sunAzimuthDeg: Float,
        sunElevationDeg: Float,
        sunIntensityLux: Float,
        // Pre-export validation (ExportValidator): the issues found
        // before this export, recorded in extras.validation so the
        // Blender side can see them. Empty by default — direct callers
        // that skip validation keep the old behaviour; the screen
        // always passes the validator's result. Node / material
        // format is otherwise byte-identical to v1.4.
        validationIssues: List<ExportValidator.ExportIssue> = emptyList(),
        exportConfirmedWithWarnings: Boolean = false
    ): String {
        val built = buildExportParts(
            project = project,
            camera = camera,
            sunAzimuthDeg = sunAzimuthDeg,
            sunElevationDeg = sunElevationDeg,
            sunIntensityLux = sunIntensityLux
        )
        val parts = built.parts
        // v1.2 — parts grouped by their source id (element id, wall id,
        // "floor") for the per-element `parts` arrays in extras.
        val partsBySourceId = parts.groupBy { it.label.substringBefore(':') }
        // Dollhouse cutaway ids, for extras.
        val cutawayWallIds = built.cutawayWallIds

        // -- Materials: dedupe live parts by finish --------------------------
        val materialKeys = ArrayList<MaterialKey>()
        val materialIndexByKey = HashMap<MaterialKey, Int>()
        // v1.2 — first catalogue finish seen for each material key, so
        // the material's own extras can carry its finish identity.
        val materialFinishByKey = HashMap<MaterialKey, MaterialFinish>()
        val partMaterialIndex = IntArray(parts.size)
        for (i in parts.indices) {
            val key = materialKeyOf(parts[i])
            val index = materialIndexByKey.getOrPut(key) {
                materialKeys.add(key)
                materialKeys.size - 1
            }
            if (!materialFinishByKey.containsKey(key)) {
                parts[i].finish?.let { materialFinishByKey[key] = it }
            }
            partMaterialIndex[i] = index
        }

        val root = JSONObject()

        // -- asset ------------------------------------------------------------
        root.put("asset", JSONObject().apply {
            put("version", "2.0")
            put("generator", GENERATOR)
        })
        root.put("scene", 0)

        // -- buffer: one 648-byte unit cube, base64 data URI ------------------
        val cubeBytes = buildCubeBufferBytes()
        val bufferBase64 = Base64.getEncoder().encodeToString(cubeBytes)
        root.put("buffers", JSONArray().apply {
            put(JSONObject().apply {
                put("byteLength", cubeBytes.size)
                put("uri", "data:application/octet-stream;base64,$bufferBase64")
            })
        })
        root.put("bufferViews", JSONArray().apply {
            // 0: positions (24 vec3 float = 288 bytes)
            put(JSONObject().apply { put("buffer", 0); put("byteOffset", 0); put("byteLength", 288) })
            // 1: normals (24 vec3 float = 288 bytes)
            put(JSONObject().apply { put("buffer", 0); put("byteOffset", 288); put("byteLength", 288) })
            // 2: indices (36 uint16 = 72 bytes)
            put(JSONObject().apply { put("buffer", 0); put("byteOffset", 576); put("byteLength", 72) })
        })
        root.put("accessors", JSONArray().apply {
            put(JSONObject().apply {
                put("bufferView", 0); put("componentType", 5126); put("count", 24); put("type", "VEC3")
                put("min", JSONArray().apply { put(-0.5); put(-0.5); put(-0.5) })
                put("max", JSONArray().apply { put(0.5); put(0.5); put(0.5) })
            })
            put(JSONObject().apply {
                put("bufferView", 1); put("componentType", 5126); put("count", 24); put("type", "VEC3")
                put("min", JSONArray().apply { put(-1); put(-1); put(-1) })
                put("max", JSONArray().apply { put(1); put(1); put(1) })
            })
            put(JSONObject().apply {
                put("bufferView", 2); put("componentType", 5123); put("count", 36); put("type", "SCALAR")
            })
        })

        // -- materials ----------------------------------------------------------
        root.put("materials", JSONArray().apply {
            for ((index, key) in materialKeys.withIndex()) {
                val linear = FilamentLiveSceneMapper.linearizeColor(key.colorHex)
                put(JSONObject().apply {
                    put("name", materialNameOf(key, index))
                    put("pbrMetallicRoughness", JSONObject().apply {
                        val alpha = if (key.isGlass) 0.45 else 1.0
                        put("baseColorFactor", JSONArray().apply {
                            put(linear[0].toDouble()); put(linear[1].toDouble()); put(linear[2].toDouble()); put(alpha)
                        })
                        put("metallicFactor", key.metallic.toDouble())
                        put("roughnessFactor", key.roughness.toDouble())
                    })
                    if (key.emissiveR > 0f || key.emissiveG > 0f || key.emissiveB > 0f) {
                        put("emissiveFactor", JSONArray().apply {
                            put(key.emissiveR.toDouble()); put(key.emissiveG.toDouble()); put(key.emissiveB.toDouble())
                        })
                    }
                    if (key.isGlass) put("alphaMode", "BLEND")
                    // v1.2 — finish identity of the first part using this
                    // material (materials dedupe by colour, so several
                    // finishes could share one key only if their PBR
                    // triplet is identical; per-part identity lives on
                    // the nodes and in extras.kitchenElements[].parts).
                    val firstFinish = materialFinishByKey[key]
                    if (firstFinish != null) {
                        put("extras", JSONObject().apply {
                            put("finishId", firstFinish.id)
                            put("finishName", firstFinish.name)
                            put("materialClass", materialClassOf(firstFinish, key.isGlass))
                        })
                    }
                })
            }
        })

        // -- meshes: one per material, all sharing the cube accessors ---------
        root.put("meshes", JSONArray().apply {
            for ((index, key) in materialKeys.withIndex()) {
                put(JSONObject().apply {
                    put("name", "unit_cube_${materialNameOf(key, index)}")
                    put("primitives", JSONArray().apply {
                        put(JSONObject().apply {
                            put("attributes", JSONObject().apply {
                                put("POSITION", 0)
                                put("NORMAL", 1)
                            })
                            put("indices", 2)
                            put("material", index)
                        })
                    })
                })
            }
        })

        // -- cameras ------------------------------------------------------------
        val yfovRad = Math.toRadians(camera.fovDeg.toDouble())
        root.put("cameras", JSONArray().apply {
            put(JSONObject().apply {
                put("name", "kitchen_camera")
                put("type", "perspective")
                put("perspective", JSONObject().apply {
                    put("yfov", yfovRad)
                    put("znear", 0.05)
                    put("zfar", 100.0)
                })
            })
        })

        // -- nodes: one per live part + the camera ------------------------------
        val nodeIndices = ArrayList<Int>()
        val nodesJson = JSONArray()
        for (i in parts.indices) {
            val part = parts[i]
            nodeIndices.add(nodesJson.length())
            nodesJson.put(JSONObject().apply {
                put("name", part.label)
                put("mesh", partMaterialIndex[i])
                put("translation", floatArrayJson(part.centerM))
                put("rotation", quatYJson(part.rotationYDeg))
                put("scale", floatArrayJson(part.sizeM))
                put("extras", JSONObject().apply {
                    put("label", part.label)
                    put("sourceId", part.label.substringBefore(':'))
                    put("kind", "live_part")
                    // v1.2 — finish identity of THIS part: the carcass
                    // is wood, its countertop marble, its handle metal.
                    val finish = part.finish
                    if (finish != null) {
                        put("finishId", finish.id)
                        put("finishName", finish.name)
                    } else {
                        put("finishId", JSONObject.NULL)
                        put("finishName", JSONObject.NULL)
                    }
                    put("materialClass", materialClassOf(finish, part.isGlass))
                    // v1.5 — per-element texture seed (see partFinishJson).
                    put("textureSeed", part.textureSeed)
                })
            })
        }
        val cameraNodeIndex = nodesJson.length()
        nodeIndices.add(cameraNodeIndex)
        val eyeMm = floatArrayOf(
            camera.eyeM[0] * 1000f, camera.eyeM[1] * 1000f, camera.eyeM[2] * 1000f
        )
        val targetMm = floatArrayOf(
            camera.targetM[0] * 1000f, camera.targetM[1] * 1000f, camera.targetM[2] * 1000f
        )
        nodesJson.put(JSONObject().apply {
            put("name", "kitchen_camera")
            put("camera", 0)
            put("translation", floatArrayJson(camera.eyeM))
            put("rotation", lookAtQuatJson(camera.eyeM, camera.targetM))
            put("extras", JSONObject().apply {
                put("kind", "camera")
                put("mode", cameraState.cameraMode.name)
                put("yawDeg", cameraState.cameraYaw.toDouble())
                put("pitchDeg", cameraState.cameraPitch.toDouble())
                put("zoom", cameraState.cameraZoom.toDouble())
                put("panXMm", cameraState.cameraPanX.toDouble())
                put("panYMm", cameraState.cameraPanY.toDouble())
                put("eyeMm", floatArrayJson(eyeMm))
                put("targetMm", floatArrayJson(targetMm))
                put("fovDeg", camera.fovDeg.toDouble())
            })
        })
        root.put("nodes", nodesJson)

        root.put("scenes", JSONArray().apply {
            put(JSONObject().apply {
                put("name", project.name)
                put("nodes", JSONArray().apply {
                    for (index in nodeIndices) put(index)
                })
            })
        })

        // -- extras: structured project data for the Blender side --------------
        root.put("extras", JSONObject().apply {
            put("generator", GENERATOR)
            put("exporterVersion", EXPORTER_VERSION)
            put("materialClasses", JSONArray().apply {
                for (cls in parts.map { materialClassOf(it.finish, it.isGlass) }.distinct().sorted()) put(cls)
            })
            put("cutawayOmittedWalls", JSONArray().apply {
                for (id in cutawayWallIds) put(id)
            })
            // Pre-export validation (ExportValidator): what the
            // validator found before this export, so the Blender side
            // can see it. The only extras addition over v1.4 — nodes
            // and materials are byte-identical otherwise.
            put("validation", JSONObject().apply {
                put("issueCount", validationIssues.size)
                put("confirmedWithWarnings", exportConfirmedWithWarnings)
                put("categories", JSONArray().apply {
                    for (category in validationIssues.map { it.category.name }.distinct().sorted()) put(category)
                })
                put("issues", JSONArray().apply {
                    for (issue in validationIssues) {
                        put(JSONObject().apply {
                            put("category", issue.category.name)
                            put("label", issue.label)
                            put("messageEn", issue.messageEn)
                            put("fixable", issue.fixable)
                        })
                    }
                })
            })
            // v1.3 — fine-detail summary so the render side can verify
            // the export without counting nodes by hand.
            put("fineDetails", JSONObject().apply {
                put("faucetCount", parts.count { it.label.contains(":faucet-") })
                put("ovenGlassCount", parts.count { it.label.endsWith(":oven-glass") })
                put("burnerCount", parts.count { it.label.contains(":burner-") })
                put("underCabinetLedStripCount", parts.count { it.label.endsWith(":ledstrip") })
                put("ceilingCoveLedCount", parts.count { it.label.startsWith("ceiling-cove-led-") })
                put("ceilingSpotCount", parts.count { it.label.startsWith("ceiling-spot-") })
                // v1.4 — chandelier detail count (mount + rod + bar +
                // 3 shades + 3 bulbs = 9); the carcass node is omitted
                // for chandeliers, so it is counted separately here.
                put("chandelierPartCount", parts.count { it.label.contains(":chandelier-") })
                put("chandelierCarcassOmitted", true)
                put("ceilingBottomMm", project.room.heightMm.toDouble())
                put("backsplashBottomMm", FilamentLiveSceneMapper.BACKSPLASH_BOTTOM_MM.toDouble())
                put("backsplashTopMm", FilamentLiveSceneMapper.BACKSPLASH_TOP_MM.toDouble())
                put("note", "Node 'ceiling' is a solid slab: from the default orbit camera (above the room) it hides the interior - hide it for the exterior orbit shot, keep it for interior shots.")
            })
            put("units", "meters")
            put("projectName", project.name)
            put("room", JSONObject().apply {
                put("widthMm", project.room.widthMm.toDouble())
                put("depthMm", project.room.depthMm.toDouble())
                put("heightMm", project.room.heightMm.toDouble())
                put("layoutShape", project.room.layoutShape.name)
                put("floorMaterialId", project.room.floorMaterial.id)
                put("floorMaterialName", project.room.floorMaterial.name)
                put("floorMaterialClass", materialClassOf(project.room.floorMaterial, false))
                put("wallFinishId", project.room.wallFinish.id)
                put("wallFinishName", project.room.wallFinish.name)
                put("wallFinishClass", materialClassOf(project.room.wallFinish, false))
                put("walls", JSONArray().apply {
                    for (wall in project.room.walls) {
                        put(JSONObject().apply {
                            put("id", wall.id)
                            put("side", wall.side.name)
                            put("lengthMm", wall.lengthMm.toDouble())
                            put("heightMm", wall.heightMm.toDouble())
                            put("thicknessMm", wall.thicknessMm.toDouble())
                            put("isEnabled", wall.isEnabled)
                            put("openings", JSONArray().apply {
                                for (opening in wall.openings) {
                                    put(JSONObject().apply {
                                        put("id", opening.id)
                                        put("type", opening.type.name)
                                        put("offsetMm", opening.offsetMm.toDouble())
                                        put("widthMm", opening.widthMm.toDouble())
                                        put("heightMm", opening.heightMm.toDouble())
                                        put("sillHeightMm", opening.sillHeightMm.toDouble())
                                    })
                                }
                            })
                        })
                    }
                })
            })
            put("sun", JSONObject().apply {
                put("azimuthDeg", sunAzimuthDeg.toDouble())
                put("elevationDeg", sunElevationDeg.toDouble())
                put("intensityLux", sunIntensityLux.toDouble())
            })
            put("kitchenElements", JSONArray().apply {
                for (element in project.elements) {
                    put(JSONObject().apply {
                        put("id", element.id)
                        put("name", element.name)
                        put("type", element.type.name)
                        put("positionMm", floatArrayJson(floatArrayOf(element.position.x, element.position.y, element.position.z)))
                        put("rotationYDeg", element.rotationY.toDouble())
                        put("dimensionsMm", floatArrayJson(floatArrayOf(element.dimensions.x, element.dimensions.y, element.dimensions.z)))
                        put("materialId", element.material.id)
                        put("materialName", element.material.name)
                        put("materialClass", materialClassOf(element.material, false))
                        put("countertopMaterialId", element.countertopMaterial?.id ?: JSONObject.NULL)
                        put("countertopMaterialName", element.countertopMaterial?.name ?: JSONObject.NULL)
                        put("countertopMaterialClass", element.countertopMaterial?.let { materialClassOf(it, false) } ?: JSONObject.NULL)
                        // v1.2 — one entry per box part of this element,
                        // each with its own finish triple: the carcass
                        // keeps the element finish, the countertop the
                        // countertop finish, the handle stainless steel.
                        put("parts", JSONArray().apply {
                            for (part in partsBySourceId[element.id].orEmpty()) {
                                put(partFinishJson(part))
                            }
                        })
                        put("isVisible", element.isVisible)
                    })
                }
            })
        })

        return root.toString(2)
    }

    /**
     * Phase C follow-up — dollhouse cutaway.
     *
     * Returns the ids of the walls whose segments lie between the
     * exported camera [eyeM] and [targetM]: the eye→target segment is
     * tested against each wall part's axis-aligned box (slab method).
     * A wall is omitted whole when the ray crosses any of its segments
     * — the same cutaway Phase A applied render-side — so the default
     * orbit camera (outside the room to the south-east) no longer has
     * the south wall hiding the island. Derived from the camera, never
     * hardcoded: a camera inside the room omits nothing (the walls are
     * the room you stand in), far walls beyond the target are
     * untouched, and a view through a window hole omits nothing either
     * (the segments are already split around openings).
     */
    internal fun cutawayWallIds(
        parts: List<LivePart>,
        room: RoomStructure,
        camera: LiveCamera
    ): Set<String> {
        // Eye inside the room footprint (walls included): no cutaway.
        val thicknessM = room.wallThicknessMm / 1000f
        val widthM = room.widthMm / 1000f
        val depthM = room.depthMm / 1000f
        val eye = camera.eyeM
        if (eye[0] in -thicknessM..(widthM + thicknessM) &&
            eye[2] in -thicknessM..(depthM + thicknessM)
        ) return emptySet()
        val ids = HashSet<String>()
        for (part in parts) {
            // Wall segments only: element labels like
            // "wall_cab_1:carcass" also start with "wall_", and a ray
            // crossing one must never omit the whole element.
            if (!part.label.startsWith("wall_") || ":seg-" !in part.label) continue
            if (segmentIntersectsBox(camera.eyeM, camera.targetM, part.centerM, part.sizeM)) {
                ids.add(part.label.substringBefore(':'))
            }
        }
        return ids
    }

    /**
     * Slab-method test: does the segment [a]→[b] touch the
     * axis-aligned box centred at [center] with full [size]?
     */
    internal fun segmentIntersectsBox(
        a: FloatArray,
        b: FloatArray,
        center: FloatArray,
        size: FloatArray
    ): Boolean {
        var tMin = 0f
        var tMax = 1f
        for (axis in 0..2) {
            val origin = a[axis]
            val dir = b[axis] - a[axis]
            val min = center[axis] - size[axis] / 2f
            val max = center[axis] + size[axis] / 2f
            if (abs(dir) < 1e-9f) {
                if (origin < min || origin > max) return false
            } else {
                var t1 = (min - origin) / dir
                var t2 = (max - origin) / dir
                if (t1 > t2) {
                    val tmp = t1
                    t1 = t2
                    t2 = tmp
                }
                tMin = maxOf(tMin, t1)
                tMax = minOf(tMax, t2)
                if (tMin > tMax) return false
            }
        }
        return true
    }

    /** 648 little-endian bytes: positions, normals, indices of the unit cube. */
    internal fun buildCubeBufferBytes(): ByteArray {
        val buffer = ByteBuffer.allocate(288 + 288 + 72).order(ByteOrder.LITTLE_ENDIAN)
        for (v in CUBE_POSITIONS) buffer.putFloat(v)
        for (v in CUBE_NORMALS) buffer.putFloat(v)
        for (v in CUBE_INDICES) buffer.putShort(v)
        return buffer.array()
    }

    /** Right-handed rotation about +Y — same convention as the live view. */
    internal fun quatY(degrees: Float): FloatArray {
        val half = Math.toRadians(degrees.toDouble()).toFloat() / 2f
        return floatArrayOf(0f, sin(half), 0f, cos(half))
    }

    private fun quatYJson(degrees: Float): JSONArray = floatArrayJson(quatY(degrees))

    /**
     * Node rotation for a glTF camera at [eye] looking at [target].
     * glTF cameras look down -Z, so the node +Z axis points from the
     * target back to the eye; +X is right, +Y is up.
     */
    internal fun lookAtQuat(eye: FloatArray, target: FloatArray): FloatArray {
        val fwd = normalize(
            floatArrayOf(target[0] - eye[0], target[1] - eye[1], target[2] - eye[2])
        )
        if (fwd[0] == 0f && fwd[1] == 0f && fwd[2] == 0f) return floatArrayOf(0f, 0f, 0f, 1f)
        // Node +Z = eye - target direction (opposite of the look direction).
        val z = floatArrayOf(-fwd[0], -fwd[1], -fwd[2])
        var x = normalize(cross(floatArrayOf(0f, 1f, 0f), z))
        if (x[0] == 0f && x[1] == 0f && x[2] == 0f) {
            x = normalize(cross(floatArrayOf(1f, 0f, 0f), z))
        }
        if (x[0] == 0f && x[1] == 0f && x[2] == 0f) {
            x = normalize(cross(floatArrayOf(0f, 0f, 1f), z))
        }
        val y = cross(z, x)
        return matrixToQuat(x, y, z)
    }

    private fun lookAtQuatJson(eye: FloatArray, target: FloatArray): JSONArray =
        floatArrayJson(lookAtQuat(eye, target))

    /** Columns [x], [y], [z] form the rotation matrix; returns (x, y, z, w). */
    internal fun matrixToQuat(x: FloatArray, y: FloatArray, z: FloatArray): FloatArray {
        val m00 = x[0]; val m10 = x[1]; val m20 = x[2]
        val m01 = y[0]; val m11 = y[1]; val m21 = y[2]
        val m02 = z[0]; val m12 = z[1]; val m22 = z[2]
        val trace = m00 + m11 + m22
        return when {
            trace > 0f -> {
                val s = sqrt(trace + 1f) * 2f
                floatArrayOf((m21 - m12) / s, (m02 - m20) / s, (m10 - m01) / s, 0.25f * s)
            }
            m00 > m11 && m00 > m22 -> {
                val s = sqrt(1f + m00 - m11 - m22) * 2f
                floatArrayOf(0.25f * s, (m01 + m10) / s, (m02 + m20) / s, (m21 - m12) / s)
            }
            m11 > m22 -> {
                val s = sqrt(1f + m11 - m00 - m22) * 2f
                floatArrayOf((m01 + m10) / s, 0.25f * s, (m12 + m21) / s, (m02 - m20) / s)
            }
            else -> {
                val s = sqrt(1f + m22 - m00 - m11) * 2f
                floatArrayOf((m02 + m20) / s, (m12 + m21) / s, 0.25f * s, (m10 - m01) / s)
            }
        }
    }

    internal fun normalize(v: FloatArray): FloatArray {
        val len = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
        if (len < 1e-6f) return floatArrayOf(0f, 0f, 0f)
        return floatArrayOf(v[0] / len, v[1] / len, v[2] / len)
    }

    internal fun cross(a: FloatArray, b: FloatArray): FloatArray = floatArrayOf(
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0]
    )

    private fun floatArrayJson(values: FloatArray): JSONArray {
        return JSONArray().apply {
            for (v in values) put(v.toDouble())
        }
    }
}
