package com.example.presentation.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.example.core.geometry.CornerCabinetGeometry
import com.example.core.math.NearPlaneClipper
import com.example.core.math.OBB
import com.example.core.math.Vector3
import com.example.domain.model.*
import kotlin.math.*

/**
 * Phase B Slice 6 — camera-space projector for near-plane clipping.
 *
 * The old Canvas projector dropped a whole face when any vertex fell
 * behind the camera (project() returns null past -400 mm). The live
 * view now hands drawQuad3D this projector so a straddling face is
 * clipped at the near plane instead of vanishing: walk up close to a
 * cabinet, orbit-zoom inside the room, or look up at the ceiling and
 * the faces stay visible. Filament's own live view is untouched —
 * Filament clips natively. Callers without a camera basis (the AR
 * overlay) pass null and keep the old behaviour.
 */
class CameraSpaceProjector(
    /** World point -> camera space (x = right, y = up, z = depth along forward). */
    val toCameraSpace: (Vector3) -> Vector3,
    /** Camera-space point -> screen offset + clamped depth (null only far behind). */
    val projectCameraSpace: (Vector3) -> Pair<Offset, Float>?,
    /** Near-plane distance in mm; the projector's own clamp uses the same value. */
    val nearMm: Float = 25f
)

/**
 * Projects a world-space polygon through the near-plane clipper and
 * returns its screen points, or null when the whole polygon is behind
 * the near plane (fewer than 3 vertices survive the clip).
 */
fun projectClippedPolygon(
    points: List<Vector3>,
    cameraSpace: CameraSpaceProjector
): List<Offset>? {
    val clipped = NearPlaneClipper.clipPolygon(
        points.map(cameraSpace.toCameraSpace),
        cameraSpace.nearMm
    )
    if (clipped.size < 3) return null
    val projected = ArrayList<Offset>(clipped.size)
    for (p in clipped) {
        projected.add(cameraSpace.projectCameraSpace(p)?.first ?: return null)
    }
    return projected
}

/**
 * Architectural 3D Visualization (ArchViz) rendering style modes for the real-time 3D viewport.
 */
enum class ArchVizRenderMode(val labelAr: String, val badgeAr: String) {
    PHOTOREAL_DAYLIGHT("واقعي PBR نهاري", "PBR Daylight"),
    LUXURY_NIGHT_3000K("إضاءة ليلية 3000K", "Night 3000K LED"),
    ARCHITECTURAL_CLAY("ماكيت معماري Clay", "Clay + AO Maquette"),
    TECHNICAL_XRAY("مخطط شفاف X-Ray", "CAD Wireframe X-Ray")
}

/**
 * Photorealistic 3D architectural renderer for kitchen interiors, ceiling lighting,
 * backsplash LED washes, directional cast shadows, and detailed cabinet sub-components.
 *
 * Phase B Slice 5 — the fixed-alpha fakes are gone from this file: the 3x3
 * floor-reflection circles, the flat window sun patch, the fixed-alpha
 * penumbra/core contact shadows and the countertop clearcoat reflection.
 * What remains is flat shading plus the geometry-based directional cast
 * shadow (footprints projected along the sun vector). Real light lives
 * in the Filament live view and the CPU ray tracer.
 */
object RealisticKitchenRenderer3D {

    /**
     * Helper to project a 3D quad onto the 2D Canvas and fill/stroke it if visible.
     */
    fun DrawScope.drawQuad3D(
        p0: Vector3,
        p1: Vector3,
        p2: Vector3,
        p3: Vector3,
        project: (Vector3) -> Pair<Offset, Float>?,
        fillColor: Color,
        strokeColor: Color? = null,
        strokeWidth: Float = 1f,
        // Phase B Slice 6 — with a camera-space projector a quad
        // straddling the near plane is clipped, not dropped whole.
        // Null keeps the old behaviour (callers without a camera basis).
        cameraSpace: CameraSpaceProjector? = null
    ) {
        if (cameraSpace != null) {
            val pts = projectClippedPolygon(listOf(p0, p1, p2, p3), cameraSpace) ?: return
            val path = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
                close()
            }
            drawPath(path, color = fillColor)
            if (strokeColor != null) {
                drawPath(path, color = strokeColor, style = Stroke(width = strokeWidth))
            }
            return
        }
        val s0 = project(p0)?.first ?: return
        val s1 = project(p1)?.first ?: return
        val s2 = project(p2)?.first ?: return
        val s3 = project(p3)?.first ?: return

        val path = Path().apply {
            moveTo(s0.x, s0.y)
            lineTo(s1.x, s1.y)
            lineTo(s2.x, s2.y)
            lineTo(s3.x, s3.y)
            close()
        }
        drawPath(path, color = fillColor)
        if (strokeColor != null) {
            drawPath(path, color = strokeColor, style = Stroke(width = strokeWidth))
        }
    }

    /**
     * Helper to project a 3D line segment onto the 2D Canvas.
     */
    fun DrawScope.drawLine3D(
        a: Vector3,
        b: Vector3,
        project: (Vector3) -> Pair<Offset, Float>?,
        color: Color,
        strokeWidth: Float = 2f,
        // Phase B Slice 7 — with a camera-space projector the segment is
        // clipped at the near plane instead of being dropped whole when
        // one endpoint sits behind the camera. Null keeps the old
        // behaviour (callers without a camera basis).
        cameraSpace: CameraSpaceProjector? = null
    ) {
        if (cameraSpace != null) {
            val clipped = NearPlaneClipper.clipSegment(
                cameraSpace.toCameraSpace(a),
                cameraSpace.toCameraSpace(b),
                cameraSpace.nearMm
            ) ?: return
            val sa = cameraSpace.projectCameraSpace(clipped.first)?.first ?: return
            val sb = cameraSpace.projectCameraSpace(clipped.second)?.first ?: return
            drawLine(color = color, start = sa, end = sb, strokeWidth = strokeWidth)
            return
        }
        val sa = project(a)?.first ?: return
        val sb = project(b)?.first ?: return
        drawLine(color = color, start = sa, end = sb, strokeWidth = strokeWidth)
    }

    /**
     * Converts local coordinates on an element's front face:
     * u in [-0.5, 0.5] along width (X),
     * v in [-0.5, 0.5] along height (Y),
     * depthOffsetMm outward from the front face (+Z).
     */
    private fun frontPoint(obb: OBB, u: Float, v: Float, depthOffsetMm: Float = 3f): Vector3 {
        return obb.center +
                (obb.axisX * (u * obb.dimensions.x)) +
                (obb.axisY * (v * obb.dimensions.y)) +
                (obb.axisZ * (obb.halfExtents.z + depthOffsetMm))
    }

    /**
     * Converts local coordinates on an element's top face:
     * u in [-0.5, 0.5] along width (X),
     * w in [-0.5, 0.5] along depth (Z),
     * heightOffsetMm above the top face (+Y).
     */
    private fun topPoint(obb: OBB, u: Float, w: Float, heightOffsetMm: Float = 3f): Vector3 {
        return obb.center +
                (obb.axisX * (u * obb.dimensions.x)) +
                (obb.axisY * (obb.halfExtents.y + heightOffsetMm)) +
                (obb.axisZ * (w * obb.dimensions.z))
    }

    /**
     * 1. Renders the realistic floor slab with 600x600mm porcelain tiles, Calacatta marble veins,
     * real-time planar cabinet reflections, specular reflections of ceiling/under-cabinet lights,
     * window daylight sun patches, directional cast shadows, and multi-layer soft Ambient Occlusion (AO).
     */
    fun DrawScope.renderRealisticFloor(
        room: RoomStructure,
        elements: List<KitchenElement>,
        project: (Vector3) -> Pair<Offset, Float>?,
        archVizMode: ArchVizRenderMode = ArchVizRenderMode.PHOTOREAL_DAYLIGHT,
        // v1.12 fix (run #15): the sun-driven floor patches referenced bare
        // sunAzimuthDeg/sunElevationDeg that don't exist in this scope — they
        // are parameters now (defaults = the UiState defaults 42°/55°).
        sunAzimuthDeg: Float = 42f,
        sunElevationDeg: Float = 55f,
        // Phase B Slice 6 — near-plane clipping for the floor + all quads below.
        cameraSpace: CameraSpaceProjector? = null
    ) {
        val rawFloorColor = Color(room.floorMaterial.colorHex)
        val floorColor = when (archVizMode) {
            ArchVizRenderMode.ARCHITECTURAL_CLAY -> Color(0xFFDAD4C8)
            ArchVizRenderMode.TECHNICAL_XRAY -> Color(0xFF0B1528)
            ArchVizRenderMode.LUXURY_NIGHT_3000K -> rawFloorColor.copy(
                red = (rawFloorColor.red * 0.62f).coerceIn(0f, 1f),
                green = (rawFloorColor.green * 0.60f).coerceIn(0f, 1f),
                blue = (rawFloorColor.blue * 0.65f).coerceIn(0f, 1f)
            )
            ArchVizRenderMode.PHOTOREAL_DAYLIGHT -> rawFloorColor
        }
        // Phase B Slice 6 — the floor is the face most likely to straddle
        // the near plane in walk mode (its far corners fall behind the eye
        // when you stand in the room and turn): with a projector it is
        // clipped instead of dropped whole; without one the old
        // all-or-nothing projection stays.
        val floorCorners = listOf(
            Vector3(0f, 0f, 0f),
            Vector3(room.widthMm, 0f, 0f),
            Vector3(room.widthMm, 0f, room.depthMm),
            Vector3(0f, 0f, room.depthMm)
        )
        val floorPath: Path? = if (cameraSpace != null) {
            projectClippedPolygon(floorCorners, cameraSpace)?.let { pts ->
                Path().apply {
                    moveTo(pts[0].x, pts[0].y)
                    for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
                    close()
                }
            }
        } else {
            val p00 = project(floorCorners[0])
            val p10 = project(floorCorners[1])
            val p11 = project(floorCorners[2])
            val p01 = project(floorCorners[3])
            if (p00 != null && p10 != null && p11 != null && p01 != null) {
                Path().apply {
                    moveTo(p00.first.x, p00.first.y)
                    lineTo(p10.first.x, p10.first.y)
                    lineTo(p11.first.x, p11.first.y)
                    lineTo(p01.first.x, p01.first.y)
                    close()
                }
            } else null
        }

        if (floorPath != null) {
            // Rich directional gradient across the floor slab
            val darkerFloor = floorColor.copy(
                red = (floorColor.red * 0.82f).coerceIn(0f, 1f),
                green = (floorColor.green * 0.82f).coerceIn(0f, 1f),
                blue = (floorColor.blue * 0.82f).coerceIn(0f, 1f)
            )
            val floorBounds = floorPath.getBounds()
            val floorGradStart = Offset(floorBounds.left, floorBounds.top)
            val floorGradEnd = Offset(floorBounds.right, floorBounds.bottom)
            drawPath(
                floorPath,
                brush = Brush.linearGradient(
                    colors = listOf(darkerFloor, floorColor, darkerFloor),
                    start = floorGradStart,
                    end = floorGradEnd
                )
            )

            // Subtle specular sheen across glossy porcelain floor
            if (room.floorMaterial.roughness <= 0.28f && archVizMode != ArchVizRenderMode.ARCHITECTURAL_CLAY) {
                drawPath(
                    floorPath,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.06f),
                            AppColors.WarningBg.copy(alpha = if (archVizMode == ArchVizRenderMode.LUXURY_NIGHT_3000K) 0.26f else 0.20f),
                            AppColors.AccentPale.copy(alpha = 0.08f)
                        ),
                        start = floorGradStart,
                        end = floorGradEnd
                    )
                )
            }

            // Real-Time Planar Floor Reflections of Base & Tall Cabinets on Glossy Porcelain
            if (room.floorMaterial.roughness <= 0.30f &&
                (archVizMode == ArchVizRenderMode.PHOTOREAL_DAYLIGHT || archVizMode == ArchVizRenderMode.LUXURY_NIGHT_3000K)
            ) {
                elements.filter { it.position.y <= 60f }.forEach { elem ->
                    val obb = elem.getOBB()
                    val reflColor = Color(elem.material.colorHex).copy(
                        alpha = if (archVizMode == ArchVizRenderMode.LUXURY_NIGHT_3000K) 0.22f else 0.16f
                    )
                    val fBL = frontPoint(obb, -0.48f, -0.48f, 4f).copy(y = 1.2f)
                    val fBR = frontPoint(obb, 0.48f, -0.48f, 4f).copy(y = 1.2f)
                    val reflReachMm = (elem.dimensions.y * 0.28f).coerceIn(140f, 380f)
                    val fOutL = (fBL + (obb.axisZ * reflReachMm)).copy(y = 1.2f)
                    val fOutR = (fBR + (obb.axisZ * reflReachMm)).copy(y = 1.2f)
                    drawQuad3D(
                        fBL, fBR, fOutR, fOutL,
                        project = project,
                        cameraSpace = cameraSpace,
                        fillColor = reflColor
                    )
                }
            }

            // 600mm Porcelain Tile Joints & Subtle Calacatta Gold/Grey Veins
            val tileGridColor = when (archVizMode) {
                ArchVizRenderMode.TECHNICAL_XRAY -> AppColors.Accent.copy(alpha = 0.27f)
                ArchVizRenderMode.ARCHITECTURAL_CLAY -> AppColors.Border.copy(alpha = 0.16f)
                else -> AppColors.Disabled.copy(alpha = 0.2f)
            }
            val tileStep = 600f
            var gx = tileStep
            while (gx < room.widthMm) {
                drawLine3D(
                    Vector3(gx, 1f, 0f),
                    Vector3(gx, 1f, room.depthMm),
                    project,
                    tileGridColor,
                    1.2f
                , cameraSpace = cameraSpace)
                gx += tileStep
            }
            var gz = tileStep
            while (gz < room.depthMm) {
                drawLine3D(
                    Vector3(0f, 1f, gz),
                    Vector3(room.widthMm, 1f, gz),
                    project,
                    tileGridColor,
                    1.2f
                , cameraSpace = cameraSpace)
                gz += tileStep
            }

            // Calacatta Gold / Marble Veins on floor tiles (in Photoreal & Night modes)
            if ((archVizMode == ArchVizRenderMode.PHOTOREAL_DAYLIGHT || archVizMode == ArchVizRenderMode.LUXURY_NIGHT_3000K) &&
                (room.floorMaterial.id.contains("marble") || room.floorMaterial.id.contains("travertine") || room.floorMaterial.roughness <= 0.22f)
            ) {
                var vx = 180f
                while (vx < room.widthMm - 360f) {
                    var vz = 140f
                    while (vz < room.depthMm - 360f) {
                        drawLine3D(
                            Vector3(vx, 1.5f, vz),
                            Vector3(vx + 340f, 1.5f, vz + 250f),
                            project,
                            Color(0x2EB48A4E), // Warm Calacatta gold vein
                            1.6f
                        , cameraSpace = cameraSpace)
                        drawLine3D(
                            Vector3(vx + 150f, 1.5f, vz + 110f),
                            Vector3(vx + 400f, 1.5f, vz + 80f),
                            project,
                            AppColors.Border.copy(alpha = 0.14f),
                            1.1f
                        , cameraSpace = cameraSpace)
                        vz += 600f
                    }
                    vx += 600f
                }
            }

            // Phase B Slice 5 — the sun angles feed the geometry-based
            // directional cast shadow below (the only sun-driven fake
            // left in the old view: a real projection of each footprint
            // along the sun vector, length = height / tan(elevation)).
            val sunElRad = Math.toRadians(sunElevationDeg.toDouble()).toFloat()
            val sunAzRad = Math.toRadians(sunAzimuthDeg.toDouble()).toFloat()

            // Directional Sun Cast Shadows underneath floor-standing cabinets
            // (geometry-based: each footprint is projected along the sun
            // vector — the only shadow the old view still draws, now that
            // the fixed-alpha penumbra/core contact shadows are gone).
            elements.filter { it.position.y <= 50f }.forEach { elem ->
                val corners = elem.getFloorCorners()
                if (corners.size == 4) {
                    // 1. Directional Sun Cast Shadow (v1.12: follows the sun — the
                    // shadow falls along the light's floor travel, length =
                    // height / tan(elevation), instead of fixed constants).
                    if (archVizMode != ArchVizRenderMode.TECHNICAL_XRAY) {
                        val shadowLen = (elem.dimensions.y / tan(sunElRad).coerceAtLeast(0.15f)).coerceIn(0f, 600f)
                        val shadowShiftX = shadowLen * -sin(sunAzRad)
                        val shadowShiftZ = shadowLen * -cos(sunAzRad)
                        val castCorners = corners.map { c ->
                            Vector3(
                                (c.x + shadowShiftX).coerceIn(0f, room.widthMm),
                                1.9f,
                                (c.z + shadowShiftZ).coerceIn(0f, room.depthMm)
                            )
                        }
                        drawQuad3D(
                            castCorners[0],
                            castCorners[1],
                            castCorners[2],
                            castCorners[3],
                            project = project,
                            cameraSpace = cameraSpace,
                            fillColor = if (archVizMode == ArchVizRenderMode.ARCHITECTURAL_CLAY) AppColors.Background.copy(alpha = 0.21f) else AppColors.BackgroundDeepest.copy(alpha = 0.16f)
                        )
                    }

                }
            }

            // Wall-Floor Baseboard Ambient Occlusion Shadow Lines
            val aoColor = if (archVizMode == ArchVizRenderMode.TECHNICAL_XRAY) AppColors.Accent.copy(alpha = 0.53f) else AppColors.BackgroundDeepest.copy(alpha = 0.4f)
            drawLine3D(Vector3(0f, 3f, 0f), Vector3(room.widthMm, 3f, 0f), project, aoColor, 3.5f, cameraSpace = cameraSpace)
            drawLine3D(Vector3(0f, 3f, 0f), Vector3(0f, 3f, room.depthMm), project, aoColor, 3.5f, cameraSpace = cameraSpace)
            drawLine3D(Vector3(room.widthMm, 3f, 0f), Vector3(room.widthMm, 3f, room.depthMm), project, aoColor, 3.5f, cameraSpace = cameraSpace)

            drawPath(floorPath, color = if (archVizMode == ArchVizRenderMode.TECHNICAL_XRAY) AppColors.Accent else AppColors.Disabled, style = Stroke(width = 2f))
        }
    }

    /**
     * 2. Renders the gypsum drop ceiling, recessed warm spotlights, linear LED channels,
     * vertical corner Ambient Occlusion, and Calacatta marble backsplash cladding with warm 3000K LED wash.
     * (Phase B Slice 5: the "volumetric window sunbeams" — flat floor sun patches — were deleted with the other fakes.)
     */
    fun DrawScope.renderCeilingAndBacksplashLighting(
        room: RoomStructure,
        elements: List<KitchenElement>,
        project: (Vector3) -> Pair<Offset, Float>?,
        archVizMode: ArchVizRenderMode = ArchVizRenderMode.PHOTOREAL_DAYLIGHT,
        // Phase B Slice 6 — near-plane clipping for the ceiling + backsplash quads.
        cameraSpace: CameraSpaceProjector? = null
    ) {
        val h = room.heightMm
        val w = room.widthMm
        val d = room.depthMm

        // Vertical Wall-Corner Ambient Occlusion (AO) creases for realistic room depth
        drawLine3D(Vector3(2f, 0f, 2f), Vector3(2f, h, 2f), project, AppColors.Background.copy(alpha = 0.33f), 4f, cameraSpace = cameraSpace)
        drawLine3D(Vector3(w - 2f, 0f, 2f), Vector3(w - 2f, h, 2f), project, AppColors.Background.copy(alpha = 0.33f), 4f, cameraSpace = cameraSpace)

        // A. Calacatta Marble Backsplash Slab (between y=850mm and y=1450mm on North, West, East walls)
        val backsplashBottom = 850f
        val backsplashTop = 1450f

        // North Wall Backsplash Slab
        drawQuad3D(
            Vector3(0f, backsplashBottom, 4f),
            Vector3(w, backsplashBottom, 4f),
            Vector3(w, backsplashTop, 4f),
            Vector3(0f, backsplashTop, 4f),
            project = project,
            cameraSpace = cameraSpace,
            fillColor = Color(0xFF1F242D).copy(alpha = 0.88f),
            strokeColor = AppColors.TextSecondary.copy(alpha = 0.4f),
            strokeWidth = 1.2f
        )

        // Porcelain / Calacatta Gold Diagonal Veining on North Backsplash
        var bx = 220f
        while (bx < w - 350f) {
            drawLine3D(
                Vector3(bx, backsplashBottom + 40f, 5.5f),
                Vector3(bx + 290f, backsplashTop - 50f, 5.5f),
                project,
                AppColors.Gold.copy(alpha = 0.27f), // Warm gold Calacatta vein
                1.6f
            , cameraSpace = cameraSpace)
            drawLine3D(
                Vector3(bx + 110f, backsplashBottom + 120f, 5.5f),
                Vector3(bx + 340f, backsplashTop - 160f, 5.5f),
                project,
                AppColors.TextSecondary.copy(alpha = 0.2f),
                1.0f
            , cameraSpace = cameraSpace)
            bx += 520f
        }

        // West Wall Backsplash Slab + Veining
        drawQuad3D(
            Vector3(4f, backsplashBottom, 0f),
            Vector3(4f, backsplashBottom, d),
            Vector3(4f, backsplashTop, d),
            Vector3(4f, backsplashTop, 0f),
            project = project,
            cameraSpace = cameraSpace,
            fillColor = Color(0xFF1B2028).copy(alpha = 0.84f),
            strokeColor = AppColors.TextSecondary.copy(alpha = 0.33f),
            strokeWidth = 1.1f
        )
        var bz = 220f
        while (bz < d - 350f) {
            drawLine3D(
                Vector3(5.5f, backsplashBottom + 50f, bz),
                Vector3(5.5f, backsplashTop - 60f, bz + 280f),
                project,
                AppColors.Gold.copy(alpha = 0.24f),
                1.4f
            , cameraSpace = cameraSpace)
            bz += 540f
        }

        // East Wall Backsplash Slab + Veining
        drawQuad3D(
            Vector3(w - 4f, backsplashBottom, 0f),
            Vector3(w - 4f, backsplashBottom, d),
            Vector3(w - 4f, backsplashTop, d),
            Vector3(w - 4f, backsplashTop, 0f),
            project = project,
            cameraSpace = cameraSpace,
            fillColor = Color(0xFF1B2028).copy(alpha = 0.84f),
            strokeColor = AppColors.TextSecondary.copy(alpha = 0.33f),
            strokeWidth = 1.1f
        )
        var ez = 240f
        while (ez < d - 350f) {
            drawLine3D(
                Vector3(w - 5.5f, backsplashBottom + 45f, ez),
                Vector3(w - 5.5f, backsplashTop - 55f, ez + 270f),
                project,
                AppColors.Gold.copy(alpha = 0.24f),
                1.4f
            , cameraSpace = cameraSpace)
            drawLine3D(
                Vector3(w - 5.5f, backsplashBottom + 130f, ez + 80f),
                Vector3(w - 5.5f, backsplashTop - 140f, ez + 310f),
                project,
                AppColors.TextSecondary.copy(alpha = 0.18f),
                1.0f
            , cameraSpace = cameraSpace)
            ez += 540f
        }

        // Global Illumination (GI) Soft Warm Indirect Bounce at Wall-Ceiling & Backsplash Junctions
        drawLine3D(Vector3(0f, backsplashBottom + 2f, 6f), Vector3(w, backsplashBottom + 2f, 6f), project, AppColors.WarningPale.copy(alpha = 0.27f), 2.4f, cameraSpace = cameraSpace)
        drawLine3D(Vector3(6f, backsplashBottom + 2f, 0f), Vector3(6f, backsplashBottom + 2f, d), project, AppColors.WarningPale.copy(alpha = 0.22f), 2.2f, cameraSpace = cameraSpace)

        // Warm 3000K Volumetric Under-Cabinet LED Wash on Wall behind every Wall Cabinet
        elements.filter { it.type.category == ElementCategory.WALL_CABINET }.forEach { wallCab ->
            val obb = wallCab.getOBB()
            val washTopY = wallCab.position.y - 4f
            val washBottomY = (wallCab.position.y - 520f).coerceAtLeast(850f)
            val leftBottom = obb.center - (obb.axisX * (obb.halfExtents.x * 0.96f)) - (obb.axisZ * (obb.halfExtents.z - 8f))
            val rightBottom = obb.center + (obb.axisX * (obb.halfExtents.x * 0.96f)) - (obb.axisZ * (obb.halfExtents.z - 8f))

            // Multi-layered warm 3000K volumetric wash
            drawQuad3D(
                leftBottom.copy(y = washBottomY),
                rightBottom.copy(y = washBottomY),
                rightBottom.copy(y = washTopY),
                leftBottom.copy(y = washTopY),
                project = project,
                cameraSpace = cameraSpace,
                fillColor = AppColors.Warning.copy(alpha = 0.22f)
            )
            drawQuad3D(
                leftBottom.copy(y = (washTopY - 220f).coerceAtLeast(850f)),
                rightBottom.copy(y = (washTopY - 220f).coerceAtLeast(850f)),
                rightBottom.copy(y = washTopY),
                leftBottom.copy(y = washTopY),
                project = project,
                cameraSpace = cameraSpace,
                fillColor = AppColors.Yellow.copy(alpha = 0.33f)
            )
            // Bright LED emitter core strip at top of backsplash
            drawQuad3D(
                leftBottom.copy(y = washTopY - 65f),
                rightBottom.copy(y = washTopY - 65f),
                rightBottom.copy(y = washTopY),
                leftBottom.copy(y = washTopY),
                project = project,
                cameraSpace = cameraSpace,
                fillColor = Color(0x99FEF9C3)
            )
        }

        // v1.5 — Full ceiling plane: the tray + LED lines floated in the
        // dark background with no surface under them (the "floating LED
        // frame" in the v1.4 video). A subtle ceiling slab now anchors the
        // tray and the spotlights, and the tray itself is less transparent.
        drawQuad3D(
            Vector3(0f, h - 1f, 0f),
            Vector3(w, h - 1f, 0f),
            Vector3(w, h - 1f, d),
            Vector3(0f, h - 1f, d),
            project = project,
            cameraSpace = cameraSpace,
            fillColor = AppColors.TextPrimary.copy(alpha = 0.42f)
        )

        // B. Gypsum Ceiling Tray & Recessed LED Spotlights + Linear LED Channels
        val trayMargin = 550f
        if (w > trayMargin * 2 && d > trayMargin * 2) {
            // Central Gypsum Tray with Hidden Cove Warm LED Glow
            drawQuad3D(
                Vector3(trayMargin, h - 40f, trayMargin),
                Vector3(w - trayMargin, h - 40f, trayMargin),
                Vector3(w - trayMargin, h - 40f, d - trayMargin),
                Vector3(trayMargin, h - 40f, d - trayMargin),
                project = project,
                cameraSpace = cameraSpace,
                fillColor = AppColors.TextPrimary.copy(alpha = 0.35f),
                strokeColor = AppColors.YellowLight.copy(alpha = 0.8f), // Hidden cove LED strip glow
                strokeWidth = 3.5f
            )

            // Geometric Linear LED Ceiling Strip Channels
            val linMargin = trayMargin + 220f
            if (w > linMargin * 2 && d > linMargin * 2) {
                drawLine3D(
                    Vector3(linMargin, h - 42f, linMargin),
                    Vector3(w - linMargin, h - 42f, linMargin),
                    project,
                    Color.White.copy(alpha = 0.93f),
                    3.8f
                , cameraSpace = cameraSpace)
                drawLine3D(
                    Vector3(w - linMargin, h - 42f, linMargin),
                    Vector3(w - linMargin, h - 42f, d - linMargin),
                    project,
                    Color.White.copy(alpha = 0.93f),
                    3.8f
                , cameraSpace = cameraSpace)
                drawLine3D(
                    Vector3(w - linMargin, h - 42f, d - linMargin),
                    Vector3(linMargin, h - 42f, d - linMargin),
                    project,
                    Color.White.copy(alpha = 0.93f),
                    3.8f
                , cameraSpace = cameraSpace)
                drawLine3D(
                    Vector3(linMargin, h - 42f, d - linMargin),
                    Vector3(linMargin, h - 42f, linMargin),
                    project,
                    Color.White.copy(alpha = 0.93f),
                    3.8f
                , cameraSpace = cameraSpace)
            }
        }

        // Perimeter Recessed Downlight Spotlights (سبوتات الإضاءة الغاطسة بالسقف)
        val spotPositions = listOf(
            Vector3(w * 0.20f, h - 10f, 350f),
            Vector3(w * 0.50f, h - 10f, 350f),
            Vector3(w * 0.80f, h - 10f, 350f),
            Vector3(350f, h - 10f, d * 0.35f),
            Vector3(350f, h - 10f, d * 0.70f),
            Vector3(w - 350f, h - 10f, d * 0.35f),
            Vector3(w - 350f, h - 10f, d * 0.70f),
            Vector3(w * 0.50f, h - 45f, d * 0.50f)
        )
        spotPositions.forEach { spotPos ->
            val sp = project(spotPos)?.first
            if (sp != null) {
                // Soft warm spotlight bloom halo
                drawCircle(color = AppColors.YellowLight.copy(alpha = 0.27f), radius = 22f, center = sp)
                drawCircle(color = Color(0x99FEF9C3), radius = 11f, center = sp)
                // Bright LED emitter core
                drawCircle(color = Color.White, radius = 5.5f, center = sp)
            }
        }

        // A2. Render 3D MEP Utility Points (Electrical sockets in 60cm backsplash zone, Plumbing, Gas, Ventilation)
        room.walls.filter { it.isEnabled }.forEach { wall ->
            wall.utilityPoints.forEach { util ->
                val uPos = when (wall.side) {
                    WallSide.NORTH -> Vector3(util.offsetFromWallStartMm, util.elevationFromFloorMm, 12f)
                    WallSide.SOUTH -> Vector3(util.offsetFromWallStartMm, util.elevationFromFloorMm, d - 12f)
                    WallSide.WEST -> Vector3(12f, util.elevationFromFloorMm, util.offsetFromWallStartMm)
                    WallSide.EAST -> Vector3(w - 12f, util.elevationFromFloorMm, util.offsetFromWallStartMm)
                }
                val screenPt = project(uPos)?.first
                if (screenPt != null) {
                    val utilColor = when (util.type) {
                        UtilityPointType.ELECTRICAL_SOCKET -> AppColors.Warning // Amber socket in 60cm zone
                        UtilityPointType.PLUMBING_DRAIN -> AppColors.AccentLight   // Blue water/drain
                        UtilityPointType.GAS_OUTLET -> AppColors.Error       // Red gas valve
                        UtilityPointType.VENTILATION_DUCT -> AppColors.Success // Green vent duct
                    }
                    drawCircle(color = AppColors.Background.copy(alpha = 0.87f), radius = 9f, center = screenPt)
                    drawCircle(color = utilColor, radius = 6.5f, center = screenPt)
                    drawCircle(color = Color.White, radius = 2.5f, center = screenPt)
                }
            }
        }
    }

    /**
     * 3. Renders realistic cabinet sub-components:
     * - Dark recessed toe-kick plinth (وزرة سفلية 10 سم) with warm LED toe-kick glow
     * - Overhanging marble/granite countertop slab with Calacatta veining, specular edge & rear backsplash lip
     * - Recessed Gola aluminum profile channel under the countertop
     * - Door seams, multi-drawer fronts, handles, Gola channels
     * - Smoked black glass doors with internal glowing warm LED strips & shelves
     * - Illuminated decorative cubby niches (عمود النيش المضاء والبار المضاء)
     * - Oven glass window, control knobs, ventilation louver grilles, sink + faucet, cooktop burners
     * - Instant 3D back-panel hollowing when `elem.hasBackPanel == false`
     */
    fun DrawScope.renderCabinetRealisticDetails(
        elem: KitchenElement,
        cameraEye: Vector3,
        lightDir: Vector3,
        isSelected: Boolean,
        project: (Vector3) -> Pair<Offset, Float>?,
        isColliding: Boolean = false,
        archVizMode: ArchVizRenderMode = ArchVizRenderMode.PHOTOREAL_DAYLIGHT,
        // Phase B Slice 6 — near-plane clipping for the cabinet quads.
        cameraSpace: CameraSpaceProjector? = null
    ) {
        // Corner-cabinet L-shape (2026-12-02, Abd: "خزانة الزاوية يجب ان
        // تكون كورنر"): an L-Corner unit renders as its two wing boxes,
        // not one plain box — the L footprint is what makes it read as a
        // corner. Each wing goes through this same function, so the
        // carcass, countertop, toe-kick, doors and props all follow the
        // L, and the selection / collision outlines wrap both wings.
        // A wing copy is degenerate for wingBoxes (one side equals the
        // wing depth), so the split never recurses. This also fixes the
        // Render Studio preview and the AR overlay, which call this
        // same function.
        CornerCabinetGeometry.wingElements(elem)?.let { wings ->
            wings.forEach { wing ->
                renderCabinetRealisticDetails(
                    elem = wing,
                    cameraEye = cameraEye,
                    lightDir = lightDir,
                    isSelected = isSelected,
                    project = project,
                    isColliding = isColliding,
                    archVizMode = archVizMode,
                    cameraSpace = cameraSpace
                )
            }
            return
        }
        val obb = elem.getOBB()
        val rawColor = when (archVizMode) {
            ArchVizRenderMode.ARCHITECTURAL_CLAY -> Color(0xFFE6E1D7)
            ArchVizRenderMode.TECHNICAL_XRAY -> Color(0xFF0F2942)
            ArchVizRenderMode.LUXURY_NIGHT_3000K -> {
                val c = Color(elem.material.colorHex)
                c.copy(
                    red = (c.red * 0.85f).coerceIn(0f, 1f),
                    green = (c.green * 0.82f).coerceIn(0f, 1f),
                    blue = (c.blue * 0.78f).coerceIn(0f, 1f)
                )
            }
            ArchVizRenderMode.PHOTOREAL_DAYLIGHT -> Color(elem.material.colorHex)
        }
        val baseColor = if (isColliding) {
            Color(
                red = (rawColor.red * 0.45f + 0.55f).coerceIn(0f, 1f),
                green = (rawColor.green * 0.25f + 0.08f).coerceIn(0f, 1f),
                blue = (rawColor.blue * 0.25f + 0.08f).coerceIn(0f, 1f),
                alpha = rawColor.alpha
            )
        } else {
            rawColor
        }
        val corners = obb.getCorners()
        val projectedCorners = corners.map { project(it) }
        if (!projectedCorners.all { it != null }) return
        val pts = projectedCorners.map { it!!.first }

        // Special rendering for Ceiling Chandelier & Ceiling Linear LED Panel
        if (elem.type == KitchenElementType.CEILING_CHANDELIER_MODERN) {
            renderChandelier3D(obb, project, cameraSpace = cameraSpace)
            return
        }
        if (elem.type == KitchenElementType.CEILING_LINEAR_LED_PANEL) {
            renderCeilingLinearPanel3D(obb, project, cameraSpace = cameraSpace)
            return
        }

        // A. Draw Main 6-Sided Shaded Carcass Box (Hollowing out Back Face if !elem.hasBackPanel)
        val faces = listOf(
            listOf(0, 1, 3, 2), // 0: Bottom
            listOf(4, 5, 7, 6), // 1: Top
            listOf(0, 1, 5, 4), // 2: Back (-Z)
            listOf(2, 3, 7, 6), // 3: Front (+Z)
            listOf(0, 2, 6, 4), // 4: Left (-X)
            listOf(1, 3, 7, 5)  // 5: Right (+X)
        )

        val isGlassUnit = elem.type == KitchenElementType.TALL_GLASS_VITRINE_LED ||
                elem.type == KitchenElementType.TALL_DOUBLE_VITRINE_LED ||
                elem.type == KitchenElementType.WALL_GLASS_DOOR ||
                elem.type == KitchenElementType.WALL_GLASS_BLACK_FRAME ||
                elem.type == KitchenElementType.BRIDGE_GLASS_LED_90 ||
                elem.type == KitchenElementType.WALL_CORNER_DIAGONAL_65

        val sideRawColor = elem.sidePanelMaterial?.let { Color(it.colorHex) } ?: baseColor
        val sidePanelColor = if (isColliding) baseColor else sideRawColor

        // Sort all 6 faces back-to-front by distance from cameraEye (Painter's algorithm)
        // so that rotating 360° around any cabinet always renders a complete, solid 6-sided enclosure
        // with full left/right side gable panels and a full rear back panel.
        val sortedFaces = faces.mapIndexed { faceIdx, idxList ->
            val center3D = (corners[idxList[0]] + corners[idxList[1]] + corners[idxList[2]] + corners[idxList[3]]) * 0.25f
            val distSq = (center3D - cameraEye).lengthSquared()
            Triple(faceIdx, idxList, distSq)
        }.sortedByDescending { it.third }

        sortedFaces.forEach { (faceIdx, idxList, _) ->
            // Section 4.3: If back panel is disabled (!elem.hasBackPanel), hollow out the back face in 3D immediately
            if (faceIdx == 2 && !elem.hasBackPanel) {
                val hollowFramePath = Path().apply {
                    moveTo(pts[idxList[0]].x, pts[idxList[0]].y)
                    for (i in 1 until idxList.size) {
                        lineTo(pts[idxList[i]].x, pts[idxList[i]].y)
                    }
                    close()
                }
                drawPath(hollowFramePath, color = if (isColliding) AppColors.Error else AppColors.Accent.copy(alpha = 0.67f), style = Stroke(width = 2.4f))
                return@forEach
            }

            val faceCenter = (corners[idxList[0]] + corners[idxList[1]] + corners[idxList[2]] + corners[idxList[3]]) * 0.25f
            // Outward-pointing normal away from OBB center
            val outwardNormal = (faceCenter - obb.center).normalized()

            val facePath = Path().apply {
                moveTo(pts[idxList[0]].x, pts[idxList[0]].y)
                for (i in 1 until idxList.size) {
                    lineTo(pts[idxList[i]].x, pts[idxList[i]].y)
                }
                close()
            }

            // Physically inspired Lambert + Fresnel multi-stop gradient shading on all 6 faces
            val nDotL = kotlin.math.abs(outwardNormal.dot(lightDir)).coerceIn(0.18f, 1.0f)
            val ambient = if (elem.type.category == ElementCategory.BRIDGE_CABINET) 0.48f else 0.56f
            val diffuse = 0.46f * nDotL
            val sideFactor = when (faceIdx) {
                2 -> 0.84f // Rear Back Panel (ظهر الخزانة الكامل)
                4, 5 -> if (elem.hasFullSidePanels) 0.94f else 0.86f // Full Left/Right Side Gable Panels (جنب كامل يمين ويسار)
                0 -> 0.72f // Bottom Carcass Panel
                else -> 1.0f
            }
            val topShade = ((ambient + diffuse * 1.06f) * sideFactor).coerceIn(0.28f, 1.12f)
            val bottomShade = (((ambient + diffuse) * 0.82f) * sideFactor).coerceIn(0.22f, 0.98f)
            val faceAlpha = when {
                archVizMode == ArchVizRenderMode.TECHNICAL_XRAY -> 0.28f
                isGlassUnit && faceIdx == 3 -> 0.86f
                else -> 1.0f
            }

            val activeFaceBaseColor = if (faceIdx == 4 || faceIdx == 5 || faceIdx == 2) sidePanelColor else baseColor

            val topFaceColor = activeFaceBaseColor.copy(
                red = (activeFaceBaseColor.red * topShade).coerceIn(0f, 1f),
                green = (activeFaceBaseColor.green * topShade).coerceIn(0f, 1f),
                blue = (activeFaceBaseColor.blue * topShade).coerceIn(0f, 1f),
                alpha = faceAlpha
            )
            val bottomFaceColor = activeFaceBaseColor.copy(
                red = (activeFaceBaseColor.red * bottomShade).coerceIn(0f, 1f),
                green = (activeFaceBaseColor.green * bottomShade).coerceIn(0f, 1f),
                blue = (activeFaceBaseColor.blue * bottomShade).coerceIn(0f, 1f),
                alpha = faceAlpha
            )

            drawPath(
                facePath,
                brush = Brush.linearGradient(
                    colors = listOf(topFaceColor, bottomFaceColor),
                    start = pts[idxList[2]],
                    end = pts[idxList[0]]
                )
            )

            // Full Back Panel structural groove & stretcher details when viewing from behind (ظهر كامل محكم)
            if (faceIdx == 2 && elem.hasBackPanel && archVizMode != ArchVizRenderMode.TECHNICAL_XRAY) {
                val p0 = pts[idxList[0]]
                val p1 = pts[idxList[1]]
                val p2 = pts[idxList[2]]
                val p3 = pts[idxList[3]]
                val inset = 0.06f
                val g0 = Offset(p0.x + (p2.x - p0.x) * inset, p0.y + (p2.y - p0.y) * inset)
                val g1 = Offset(p1.x + (p3.x - p1.x) * inset, p1.y + (p3.y - p1.y) * inset)
                val g2 = Offset(p2.x + (p0.x - p2.x) * inset, p2.y + (p0.y - p2.y) * inset)
                val g3 = Offset(p3.x + (p1.x - p3.x) * inset, p3.y + (p1.y - p3.y) * inset)
                val backGroovePath = Path().apply {
                    moveTo(g0.x, g0.y)
                    lineTo(g1.x, g1.y)
                    lineTo(g2.x, g2.y)
                    lineTo(g3.x, g3.y)
                    close()
                }
                drawPath(backGroovePath, color = AppColors.Background.copy(alpha = 0.33f), style = Stroke(width = 1.6f))
            }

            // Full Left & Right Side Gable 18mm structural edge-banding highlight (جنب كامل يمين ويسار)
            if ((faceIdx == 4 || faceIdx == 5) && elem.hasFullSidePanels && archVizMode != ArchVizRenderMode.TECHNICAL_XRAY) {
                drawPath(
                    facePath,
                    color = AppColors.Background.copy(alpha = 0.27f),
                    style = Stroke(width = 2.0f)
                )
            }

            // Red translucent collision / ergonomic clearance warning wash
            if (isColliding) {
                drawPath(facePath, color = AppColors.Error.copy(alpha = 0.33f))
            }

            // High-gloss specular reflection highlight for Acrylic / Glossy / Metallic doors & side gables
            if (archVizMode != ArchVizRenderMode.ARCHITECTURAL_CLAY &&
                archVizMode != ArchVizRenderMode.TECHNICAL_XRAY &&
                (elem.material.roughness <= 0.26f || elem.material.metallic >= 0.4f) &&
                (faceIdx == 3 || faceIdx == 4 || faceIdx == 5)
            ) {
                drawPath(
                    facePath,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (faceIdx == 3) 0.22f else 0.12f),
                            Color.Transparent,
                            AppColors.WarningBg.copy(alpha = 0.08f)
                        ),
                        start = pts[idxList[0]],
                        end = pts[idxList[2]]
                    )
                )
            }

            val outlineColor = when {
                isColliding -> AppColors.Error
                isSelected -> AppColors.Cyan
                archVizMode == ArchVizRenderMode.TECHNICAL_XRAY -> AppColors.Accent.copy(alpha = 0.8f)
                archVizMode == ArchVizRenderMode.ARCHITECTURAL_CLAY -> AppColors.Disabled.copy(alpha = 0.53f)
                else -> AppColors.Background.copy(alpha = 0.4f)
            }
            val outlineWidth = when {
                isColliding -> 4.2f
                isSelected -> 3.4f
                archVizMode == ArchVizRenderMode.TECHNICAL_XRAY -> 1.8f
                else -> 1.4f
            }
            drawPath(facePath, color = outlineColor, style = Stroke(width = outlineWidth))
        }

        // Draw 3D Red Collision Hazard Perimeter & Diagonal Cross on Floor/Base when colliding
        if (isColliding) {
            val fCorners = elem.getFloorCorners()
            if (fCorners.size == 4) {
                val c0 = fCorners[0].copy(y = 4f)
                val c1 = fCorners[1].copy(y = 4f)
                val c2 = fCorners[2].copy(y = 4f)
                val c3 = fCorners[3].copy(y = 4f)
                drawQuad3D(
                    c0, c1, c2, c3,
                    project = project,
                    cameraSpace = cameraSpace,
                    fillColor = AppColors.Error.copy(alpha = 0.27f),
                    strokeColor = AppColors.Error,
                    strokeWidth = 3.8f
                )
                drawLine3D(c0, c2, project, AppColors.Error, 3.0f, cameraSpace = cameraSpace)
                drawLine3D(c1, c3, project, AppColors.Error, 3.0f, cameraSpace = cameraSpace)
            }
        }

        // B. Recessed Black Matte Toe-Kick Plinth (وزرة سفلية سوداء 10 سم) + Recessed Gola Channel for floor units
        if (elem.position.y <= 20f && elem.type.category != ElementCategory.APPLIANCE) {
            val toeRatio = (95f / elem.dimensions.y).coerceIn(0.04f, 0.14f)
            val vBottom = -0.5f
            val vToeTop = -0.5f + toeRatio
            drawQuad3D(
                frontPoint(obb, -0.495f, vBottom, 2f),
                frontPoint(obb, 0.495f, vBottom, 2f),
                frontPoint(obb, 0.495f, vToeTop, 2f),
                frontPoint(obb, -0.495f, vToeTop, 2f),
                project = project,
                cameraSpace = cameraSpace,
                fillColor = Color(0xFF0B0F17), // Deep matte black aluminum plinth
                strokeColor = AppColors.BackgroundDeepest,
                strokeWidth = 1.2f
            )
            // Subtle warm LED toe-kick ambient line at top of plinth
            drawLine3D(
                frontPoint(obb, -0.48f, vToeTop, 3f),
                frontPoint(obb, 0.48f, vToeTop, 3f),
                project,
                AppColors.Yellow.copy(alpha = 0.33f),
                1.8f
            , cameraSpace = cameraSpace)
            // Brushed dark Gola shadow channel directly below countertop (قناة جولا العلوية)
            drawQuad3D(
                frontPoint(obb, -0.495f, 0.455f, 2.5f),
                frontPoint(obb, 0.495f, 0.455f, 2.5f),
                frontPoint(obb, 0.495f, 0.495f, 2.5f),
                frontPoint(obb, -0.495f, 0.495f, 2.5f),
                project = project,
                cameraSpace = cameraSpace,
                fillColor = Color(0xFF18181B)
            )
        }

        // C. Realistic 38mm Countertop Slab with Calacatta Veining, Polished Specular Edge & Rear Upstand Lip
        elem.countertopMaterial?.let { topMat ->
            val topColor = Color(topMat.colorHex)
            val t0 = topPoint(obb, -0.51f, -0.50f, 4f)
            val t1 = topPoint(obb, 0.51f, -0.50f, 4f)
            val t2 = topPoint(obb, 0.51f, 0.53f, 4f)  // 3% front overhang
            val t3 = topPoint(obb, -0.51f, 0.53f, 4f)

            // Countertop surface
            drawQuad3D(
                t0, t1, t2, t3,
                project = project,
                cameraSpace = cameraSpace,
                fillColor = topColor,
                strokeColor = AppColors.TextSecondary.copy(alpha = 0.6f),
                strokeWidth = 1.4f
            )

            // Calacatta Gold / Grey Veining across marble countertops + Black Galaxy Granite Crystal Flecks
            if (topMat.colorHex > 0xFF555555) {
                drawLine3D(
                    topPoint(obb, -0.42f, -0.38f, 5f),
                    topPoint(obb, 0.22f, 0.44f, 5f),
                    project,
                    Color(0x52B48A4E),
                    1.6f
                , cameraSpace = cameraSpace)
                drawLine3D(
                    topPoint(obb, -0.18f, -0.32f, 5f),
                    topPoint(obb, 0.04f, 0.12f, 5f),
                    project,
                    AppColors.Gold.copy(alpha = 0.22f),
                    1.1f
                , cameraSpace = cameraSpace)
                drawLine3D(
                    topPoint(obb, -0.05f, -0.15f, 5f),
                    topPoint(obb, 0.44f, 0.28f, 5f),
                    project,
                    AppColors.Border.copy(alpha = 0.26f),
                    1.2f
                , cameraSpace = cameraSpace)
            } else {
                // Polished Black Galaxy Granite subtle bronze/silver crystal flecks & clearcoat reflection
                drawLine3D(
                    topPoint(obb, -0.32f, -0.20f, 5f),
                    topPoint(obb, 0.28f, 0.30f, 5f),
                    project,
                    AppColors.WarningPale.copy(alpha = 0.16f),
                    1.2f
                , cameraSpace = cameraSpace)
            }


            // Front 38mm thick granite/marble edge band
            val e0 = topPoint(obb, -0.51f, 0.53f, -32f)
            val e1 = topPoint(obb, 0.51f, 0.53f, -32f)
            drawQuad3D(
                e0, e1, t2, t3,
                project = project,
                cameraSpace = cameraSpace,
                fillColor = topColor.copy(
                    red = (topColor.red * 0.78f).coerceIn(0f, 1f),
                    green = (topColor.green * 0.78f).coerceIn(0f, 1f),
                    blue = (topColor.blue * 0.78f).coerceIn(0f, 1f)
                ),
                strokeColor = Color.White.copy(alpha = 0.73f), // Specular bevel highlight on granite/marble edge
                strokeWidth = 1.7f
            )

            // Rear backsplash marble upstand lip (وزرة الرخام الخلفية 5 سم) for wall-backed base cabinets
            if (elem.type.category == ElementCategory.BASE_CABINET) {
                val u0 = topPoint(obb, -0.50f, -0.48f, 4f)
                val u1 = topPoint(obb, 0.50f, -0.48f, 4f)
                val u2 = topPoint(obb, 0.50f, -0.48f, 55f)
                val u3 = topPoint(obb, -0.50f, -0.48f, 55f)
                drawQuad3D(u0, u1, u2, u3, project = project, cameraSpace = cameraSpace, fillColor = topColor, strokeColor = AppColors.TextSecondary.copy(alpha = 0.33f), strokeWidth = 1f)
            }

            // Subtle, Tasteful Countertop Staging Props (Minimalist Kettle, Small Indoor Plant, Glass Jars)
            if (!isColliding) {
                renderCountertopStagingProps(elem, obb, project, cameraSpace = cameraSpace)
            }
        }

        // D. Natural Wood Grain Fibers & Cathedral Grain Arches on Wooden Cabinets
        if (elem.material.category == FinishCategory.WOOD && !isGlassUnit) {
            val grainColorDark = Color(0x363E2723)
            val grainColorWarm = AppColors.WarningDeep.copy(alpha = 0.15f)
            val satinHighlight = Color(0x18FEF3C7)
            for (g in -4..4) {
                val u = g * 0.102f
                drawLine3D(
                    frontPoint(obb, u, -0.37f, 2.5f),
                    frontPoint(obb, u + 0.014f, 0.44f, 2.5f),
                    project,
                    if (g % 2 == 0) grainColorDark else grainColorWarm,
                    1.25f
                , cameraSpace = cameraSpace)
            }
            // Subtle organic cathedral wood grain arch & satin sheen
            drawLine3D(
                frontPoint(obb, -0.22f, -0.28f, 2.8f),
                frontPoint(obb, 0.0f, 0.26f, 2.8f),
                project,
                grainColorDark,
                1.1f
            , cameraSpace = cameraSpace)
            drawLine3D(
                frontPoint(obb, 0.0f, 0.26f, 2.8f),
                frontPoint(obb, 0.22f, -0.28f, 2.8f),
                project,
                grainColorDark,
                1.1f
            , cameraSpace = cameraSpace)
            drawLine3D(
                frontPoint(obb, -0.32f, -0.20f, 3.0f),
                frontPoint(obb, 0.30f, 0.32f, 3.0f),
                project,
                satinHighlight,
                2.2f
            , cameraSpace = cameraSpace)
        }

        // E. Type-Specific Architectural Front & Top Details
        val handleColor = if (elem.material.category == FinishCategory.WOOD || elem.material.colorHex > 0xFF888888) {
            Color(0xFF18181B) // Sleek matte black architectural handle on oak/light doors
        } else {
            AppColors.TextBright // Brushed chrome/champagne handle on dark doors
        }

        when (elem.type) {
            // --- GLASS VITRINES & LED WALL/BRIDGE GLASS CABINETS ---
            KitchenElementType.TALL_GLASS_VITRINE_LED,
            KitchenElementType.TALL_DOUBLE_VITRINE_LED,
            KitchenElementType.WALL_GLASS_DOOR,
            KitchenElementType.WALL_GLASS_BLACK_FRAME,
            KitchenElementType.BRIDGE_GLASS_LED_90 -> {
                val isDouble = elem.dimensions.x >= 750f
                val bottomV = if (elem.position.y <= 20f) -0.40f else -0.46f
                val topV = 0.46f

                // Outer Matte Black Aluminum Frame
                drawQuad3D(
                    frontPoint(obb, -0.46f, bottomV, 4f),
                    frontPoint(obb, 0.46f, bottomV, 4f),
                    frontPoint(obb, 0.46f, topV, 4f),
                    frontPoint(obb, -0.46f, topV, 4f),
                    project = project,
                    cameraSpace = cameraSpace,
                    fillColor = AppColors.SurfaceDark.copy(alpha = 0.87f), // Dark smoked glass interior
                    strokeColor = AppColors.BackgroundDeep, // Thick black aluminum frame
                    strokeWidth = 3.5f
                )

                // Warm Golden Interior Ambient Wash inside the Vitrine
                drawQuad3D(
                    frontPoint(obb, -0.42f, bottomV + 0.03f, 4.5f),
                    frontPoint(obb, 0.42f, bottomV + 0.03f, 4.5f),
                    frontPoint(obb, 0.42f, topV - 0.03f, 4.5f),
                    frontPoint(obb, -0.42f, topV - 0.03f, 4.5f),
                    project = project,
                    cameraSpace = cameraSpace,
                    fillColor = AppColors.Warning.copy(alpha = 0.22f)
                )

                // Vertical Warm 3000K LED Strips inside Left & Right Frame Edges
                drawLine3D(
                    frontPoint(obb, -0.41f, bottomV + 0.03f, 5.5f),
                    frontPoint(obb, -0.41f, topV - 0.03f, 5.5f),
                    project,
                    AppColors.Yellow,
                    3.8f
                , cameraSpace = cameraSpace)
                drawLine3D(
                    frontPoint(obb, 0.41f, bottomV + 0.03f, 5.5f),
                    frontPoint(obb, 0.41f, topV - 0.03f, 5.5f),
                    project,
                    AppColors.Yellow,
                    3.8f
                , cameraSpace = cameraSpace)

                // Internal Illuminated Glass Shelves
                val shelfCount = if (elem.dimensions.y > 1500f) 4 else 2
                for (s in 1..shelfCount) {
                    val sv = bottomV + ((topV - bottomV) / (shelfCount + 1)) * s
                    drawLine3D(
                        frontPoint(obb, -0.42f, sv, 5f),
                        frontPoint(obb, 0.42f, sv, 5f),
                        project,
                        AppColors.YellowLight.copy(alpha = 0.67f),
                        1.8f
                    , cameraSpace = cameraSpace)
                }

                // Center Mullion if Double Door Glass Vitrine
                if (isDouble) {
                    drawLine3D(
                        frontPoint(obb, 0f, bottomV, 6f),
                        frontPoint(obb, 0f, topV, 6f),
                        project,
                        AppColors.BackgroundDeep,
                        3.0f
                    , cameraSpace = cameraSpace)
                }

                // Diagonal Glass Reflection Streak
                drawLine3D(
                    frontPoint(obb, -0.30f, bottomV + 0.12f, 6f),
                    frontPoint(obb, 0.25f, topV - 0.10f, 6f),
                    project,
                    Color.White.copy(alpha = 0.27f),
                    2.2f
                , cameraSpace = cameraSpace)
            }

            // --- TALL ILLUMINATED 4-NICHE DISPLAY COLUMN (photo 3) ---
            KitchenElementType.TALL_NICHE_DISPLAY_COLUMN -> {
                val nicheCount = 4
                val startV = -0.38f
                val endV = 0.44f
                val band = (endV - startV) / nicheCount
                for (i in 0 until nicheCount) {
                    val nb = startV + i * band + 0.025f
                    val nt = startV + (i + 1) * band - 0.025f
                    // Recessed dark wood cubby box
                    drawQuad3D(
                        frontPoint(obb, -0.38f, nb, 4f),
                        frontPoint(obb, 0.38f, nb, 4f),
                        frontPoint(obb, 0.38f, nt, 4f),
                        frontPoint(obb, -0.38f, nt, 4f),
                        project = project,
                        cameraSpace = cameraSpace,
                        fillColor = Color(0xFF3E2F20),
                        strokeColor = Color(0xFF1E1610),
                        strokeWidth = 2f
                    )
                    // Warm spotlight glow inside niche
                    drawQuad3D(
                        frontPoint(obb, -0.34f, nb + 0.01f, 5f),
                        frontPoint(obb, 0.34f, nb + 0.01f, 5f),
                        frontPoint(obb, 0.34f, nt - 0.01f, 5f),
                        frontPoint(obb, -0.34f, nt - 0.01f, 5f),
                        project = project,
                        cameraSpace = cameraSpace,
                        fillColor = AppColors.Yellow.copy(alpha = 0.33f)
                    )
                    // Top LED Puck Emitter
                    val spotPt = project(frontPoint(obb, 0f, nt - 0.015f, 6f))?.first
                    if (spotPt != null) {
                        drawCircle(AppColors.WarningBg, radius = 4.5f, center = spotPt)
                    }
                }
            }

            // --- PENINSULA WITH ILLUMINATED RECESSED NICHES (photo 4) ---
            KitchenElementType.PENINSULA_LIT_NICHES -> {
                // Upper staggered horizontal lit niche
                drawQuad3D(
                    frontPoint(obb, -0.25f, 0.05f, 4f),
                    frontPoint(obb, 0.42f, 0.05f, 4f),
                    frontPoint(obb, 0.42f, 0.32f, 4f),
                    frontPoint(obb, -0.25f, 0.32f, 4f),
                    project = project,
                    cameraSpace = cameraSpace,
                    fillColor = Color(0xFF4A3728),
                    strokeColor = Color(0xFF1F2937),
                    strokeWidth = 2f
                )
                drawLine3D(
                    frontPoint(obb, -0.23f, 0.30f, 5.5f),
                    frontPoint(obb, 0.40f, 0.30f, 5.5f),
                    project,
                    AppColors.Yellow,
                    3.5f
                , cameraSpace = cameraSpace)

                // Lower wide horizontal lit niche
                drawQuad3D(
                    frontPoint(obb, -0.42f, -0.30f, 4f),
                    frontPoint(obb, 0.42f, -0.30f, 4f),
                    frontPoint(obb, 0.42f, -0.04f, 4f),
                    frontPoint(obb, -0.42f, -0.04f, 4f),
                    project = project,
                    cameraSpace = cameraSpace,
                    fillColor = Color(0xFF4A3728),
                    strokeColor = Color(0xFF1F2937),
                    strokeWidth = 2f
                )
                drawLine3D(
                    frontPoint(obb, -0.40f, -0.06f, 5.5f),
                    frontPoint(obb, 0.40f, -0.06f, 5.5f),
                    project,
                    AppColors.Yellow,
                    3.5f
                , cameraSpace = cameraSpace)
            }

            // --- TALL OVEN & MICROWAVE TOWER WITH VENTILATION LOUVERS (photos 1, 2, 3) ---
            KitchenElementType.TALL_OVEN_TOWER -> {
                // 1. Upper 2-door storage above microwave (v = 0.16 .. 0.48)
                drawLine3D(
                    frontPoint(obb, 0f, 0.16f, 4f),
                    frontPoint(obb, 0f, 0.48f, 4f),
                    project,
                    AppColors.Background.copy(alpha = 0.67f),
                    1.8f
                , cameraSpace = cameraSpace)
                drawLine3D(
                    frontPoint(obb, -0.48f, 0.16f, 4f),
                    frontPoint(obb, 0.48f, 0.16f, 4f),
                    project,
                    AppColors.Background.copy(alpha = 0.67f),
                    1.8f
                , cameraSpace = cameraSpace)

                // 2. Microwave Nook / Alcove (v = -0.02 .. 0.15)
                drawQuad3D(
                    frontPoint(obb, -0.40f, -0.01f, 4f),
                    frontPoint(obb, 0.40f, -0.01f, 4f),
                    frontPoint(obb, 0.40f, 0.14f, 4f),
                    frontPoint(obb, -0.40f, 0.14f, 4f),
                    project = project,
                    cameraSpace = cameraSpace,
                    fillColor = AppColors.Surface,
                    strokeColor = AppColors.TextSecondary,
                    strokeWidth = 1.5f
                )

                // 3. Built-in Oven with Black Glass & Stainless Control Panel (v = -0.30 .. -0.03)
                drawQuad3D(
                    frontPoint(obb, -0.44f, -0.30f, 4.5f),
                    frontPoint(obb, 0.44f, -0.30f, 4.5f),
                    frontPoint(obb, 0.44f, -0.03f, 4.5f),
                    frontPoint(obb, -0.44f, -0.03f, 4.5f),
                    project = project,
                    cameraSpace = cameraSpace,
                    fillColor = AppColors.BackgroundDeep,
                    strokeColor = AppColors.TextSecondary,
                    strokeWidth = 2f
                )
                // Oven stainless handle bar
                drawLine3D(
                    frontPoint(obb, -0.34f, -0.07f, 7f),
                    frontPoint(obb, 0.34f, -0.07f, 7f),
                    project,
                    AppColors.TextBright,
                    3.0f
                , cameraSpace = cameraSpace)
                // Glowing warm oven interior indicator
                drawQuad3D(
                    frontPoint(obb, -0.32f, -0.26f, 5.5f),
                    frontPoint(obb, 0.32f, -0.26f, 5.5f),
                    frontPoint(obb, 0.32f, -0.11f, 5.5f),
                    frontPoint(obb, -0.32f, -0.11f, 5.5f),
                    project = project,
                    cameraSpace = cameraSpace,
                    fillColor = AppColors.Warning.copy(alpha = 0.27f)
                )

                // 4. Dual Black Ventilation Grilles on Bottom Panel (فتحات التهوية السوداء كما بالصور 1 و 3)
                drawQuad3D(
                    frontPoint(obb, -0.38f, -0.39f, 5f),
                    frontPoint(obb, -0.08f, -0.39f, 5f),
                    frontPoint(obb, -0.08f, -0.34f, 5f),
                    frontPoint(obb, -0.38f, -0.34f, 5f),
                    project = project,
                    cameraSpace = cameraSpace,
                    fillColor = AppColors.BackgroundDeep
                )
                drawQuad3D(
                    frontPoint(obb, 0.08f, -0.39f, 5f),
                    frontPoint(obb, 0.38f, -0.39f, 5f),
                    frontPoint(obb, 0.38f, -0.34f, 5f),
                    frontPoint(obb, 0.08f, -0.34f, 5f),
                    project = project,
                    cameraSpace = cameraSpace,
                    fillColor = AppColors.BackgroundDeep
                )
            }

            // --- MULTI-DRAWER BASE UNITS (2, 3, and 4 Drawers) ---
            KitchenElementType.BASE_2_DEEP_DRAWERS,
            KitchenElementType.BASE_3_DRAWERS,
            KitchenElementType.BASE_3_DRAWERS_90,
            KitchenElementType.BASE_4_DRAWERS -> {
                val drawerCount = when (elem.type) {
                    KitchenElementType.BASE_2_DEEP_DRAWERS -> 2
                    KitchenElementType.BASE_4_DRAWERS -> 4
                    else -> 3
                }
                val bottomV = -0.38f
                val topV = 0.45f
                val step = (topV - bottomV) / drawerCount

                for (i in 0 until drawerCount) {
                    val dBottom = bottomV + i * step
                    val dTop = dBottom + step
                    val dMid = (dBottom + dTop) * 0.5f

                    // Drawer horizontal reveal seam
                    if (i > 0) {
                        drawLine3D(
                            frontPoint(obb, -0.48f, dBottom, 4f),
                            frontPoint(obb, 0.48f, dBottom, 4f),
                            project,
                            AppColors.Background.copy(alpha = 0.73f),
                            2.0f
                        , cameraSpace = cameraSpace)
                    }
                    // Centered horizontal architectural bar handle
                    drawLine3D(
                        frontPoint(obb, -0.16f, dMid, 7f),
                        frontPoint(obb, 0.16f, dMid, 7f),
                        project,
                        handleColor,
                        3.0f
                    , cameraSpace = cameraSpace)
                }
            }

            // --- BASE UNDER-OVEN & BUILT-IN OVEN ---
            KitchenElementType.BASE_UNDER_OVEN,
            KitchenElementType.BUILTIN_OVEN,
            KitchenElementType.BUILTIN_MICROWAVE -> {
                drawQuad3D(
                    frontPoint(obb, -0.44f, -0.26f, 5f),
                    frontPoint(obb, 0.44f, -0.26f, 5f),
                    frontPoint(obb, 0.44f, 0.38f, 5f),
                    frontPoint(obb, -0.44f, 0.38f, 5f),
                    project = project,
                    cameraSpace = cameraSpace,
                    fillColor = AppColors.BackgroundDeep,
                    strokeColor = AppColors.TextSecondary,
                    strokeWidth = 2f
                )
                // Stainless bar handle
                drawLine3D(
                    frontPoint(obb, -0.34f, 0.30f, 8f),
                    frontPoint(obb, 0.34f, 0.30f, 8f),
                    project,
                    AppColors.TextBright,
                    3.0f
                , cameraSpace = cameraSpace)
                // Crisp diagonal black-glass specular reflection + warm oven interior glow
                drawQuad3D(
                    frontPoint(obb, -0.32f, -0.18f, 5.5f),
                    frontPoint(obb, 0.32f, -0.18f, 5.5f),
                    frontPoint(obb, 0.32f, 0.18f, 5.5f),
                    frontPoint(obb, -0.32f, 0.18f, 5.5f),
                    project = project,
                    cameraSpace = cameraSpace,
                    fillColor = AppColors.Warning.copy(alpha = 0.21f)
                )
                drawLine3D(
                    frontPoint(obb, -0.28f, -0.16f, 6.2f),
                    frontPoint(obb, 0.24f, 0.22f, 6.2f),
                    project,
                    Color.White.copy(alpha = 0.28f),
                    2.2f
                , cameraSpace = cameraSpace)
                // Bottom ventilation grille slot
                drawQuad3D(
                    frontPoint(obb, -0.30f, -0.38f, 5f),
                    frontPoint(obb, 0.30f, -0.38f, 5f),
                    frontPoint(obb, 0.30f, -0.31f, 5f),
                    frontPoint(obb, -0.30f, -0.31f, 5f),
                    project = project,
                    cameraSpace = cameraSpace,
                    fillColor = AppColors.SurfaceDark
                )
            }

            // --- SINK UNITS WITH BASIN, GOOSENECK FAUCET & VENT LOUVERS ---
            KitchenElementType.BASE_SINK_UNIT,
            KitchenElementType.BASE_SINK_VENTED_100 -> {
                // Double door split + handles
                drawLine3D(
                    frontPoint(obb, 0f, -0.38f, 4f),
                    frontPoint(obb, 0f, 0.45f, 4f),
                    project,
                    AppColors.Background.copy(alpha = 0.73f),
                    2.0f
                , cameraSpace = cameraSpace)
                drawLine3D(
                    frontPoint(obb, -0.06f, 0.05f, 7f),
                    frontPoint(obb, -0.06f, 0.32f, 7f),
                    project,
                    handleColor,
                    2.8f
                , cameraSpace = cameraSpace)
                drawLine3D(
                    frontPoint(obb, 0.06f, 0.05f, 7f),
                    frontPoint(obb, 0.06f, 0.32f, 7f),
                    project,
                    handleColor,
                    2.8f
                , cameraSpace = cameraSpace)

                // Vented louver slots near top of sink doors (as in photo 4)
                drawLine3D(
                    frontPoint(obb, -0.34f, 0.36f, 5f),
                    frontPoint(obb, -0.14f, 0.36f, 5f),
                    project,
                    AppColors.Surface,
                    3.0f
                , cameraSpace = cameraSpace)
                drawLine3D(
                    frontPoint(obb, 0.14f, 0.36f, 5f),
                    frontPoint(obb, 0.34f, 0.36f, 5f),
                    project,
                    AppColors.Surface,
                    3.0f
                , cameraSpace = cameraSpace)

                // Recessed Dark Undermount Sink Basin on Countertop
                drawQuad3D(
                    topPoint(obb, -0.36f, -0.30f, 6f),
                    topPoint(obb, 0.36f, -0.30f, 6f),
                    topPoint(obb, 0.36f, 0.28f, 6f),
                    topPoint(obb, -0.36f, 0.28f, 6f),
                    project = project,
                    cameraSpace = cameraSpace,
                    fillColor = AppColors.Background,
                    strokeColor = AppColors.TextSecondary,
                    strokeWidth = 2f
                )

                // High-Arc Gooseneck Faucet (خلاط حوض عالي)
                val faucetBase = topPoint(obb, 0f, -0.36f, 8f)
                val faucetTop = topPoint(obb, 0f, -0.36f, 290f)
                val faucetSpout = topPoint(obb, 0f, -0.08f, 220f)
                drawLine3D(faucetBase, faucetTop, project, AppColors.TextBright, 3.5f, cameraSpace = cameraSpace)
                drawLine3D(faucetTop, faucetSpout, project, AppColors.TextBright, 3.2f, cameraSpace = cameraSpace)
            }

            // --- INDUCTION & GAS COOKTOPS ---
            KitchenElementType.COOKTOP_INDUCTION,
            KitchenElementType.COOKTOP_GAS_90 -> {
                val burnerOffsets = if (elem.type == KitchenElementType.COOKTOP_GAS_90) {
                    listOf(
                        Pair(-0.30f, -0.20f),
                        Pair(-0.30f, 0.20f),
                        Pair(0f, 0f),
                        Pair(0.30f, -0.20f),
                        Pair(0.30f, 0.20f)
                    )
                } else {
                    listOf(
                        Pair(-0.24f, -0.20f),
                        Pair(-0.24f, 0.20f),
                        Pair(0.24f, -0.20f),
                        Pair(0.24f, 0.20f)
                    )
                }
                burnerOffsets.forEach { (bx, bz) ->
                    val bp = project(topPoint(obb, bx, bz, 5f))?.first
                    if (bp != null) {
                        drawCircle(AppColors.Error.copy(alpha = 0.65f), radius = 10f, center = bp)
                        drawCircle(AppColors.TextSecondary, radius = 11f, center = bp, style = Stroke(width = 1.8f))
                    }
                }
            }

            // --- AVENTOS HORIZONTAL LIFT-UP WALL CABINET (photo 3) ---
            KitchenElementType.WALL_LIFT_AVENTOS -> {
                // Horizontal center split
                drawLine3D(
                    frontPoint(obb, -0.48f, 0f, 4f),
                    frontPoint(obb, 0.48f, 0f, 4f),
                    project,
                    AppColors.Background.copy(alpha = 0.8f),
                    2.2f
                , cameraSpace = cameraSpace)
                // Upper & lower wide horizontal handles
                drawLine3D(
                    frontPoint(obb, -0.18f, 0.12f, 7f),
                    frontPoint(obb, 0.18f, 0.12f, 7f),
                    project,
                    handleColor,
                    2.8f
                , cameraSpace = cameraSpace)
                drawLine3D(
                    frontPoint(obb, -0.18f, -0.34f, 7f),
                    frontPoint(obb, 0.18f, -0.34f, 7f),
                    project,
                    handleColor,
                    2.8f
                , cameraSpace = cameraSpace)
            }

            // --- REFRIGERATORS (2-Door & 4-Door French Door) ---
            KitchenElementType.REFRIGERATOR_FROST,
            KitchenElementType.REFRIGERATOR_FRENCH_DOOR -> {
                if (elem.type == KitchenElementType.REFRIGERATOR_FRENCH_DOOR) {
                    // Vertical & Horizontal Cross Split
                    drawLine3D(frontPoint(obb, 0f, -0.48f, 5f), frontPoint(obb, 0f, 0.48f, 5f), project, AppColors.Background, 2.5f, cameraSpace = cameraSpace)
                    drawLine3D(frontPoint(obb, -0.48f, -0.05f, 5f), frontPoint(obb, 0.48f, -0.05f, 5f), project, AppColors.Background, 2.5f, cameraSpace = cameraSpace)
                } else {
                    // Freezer split + ice dispenser
                    drawLine3D(frontPoint(obb, -0.48f, 0.12f, 5f), frontPoint(obb, 0.48f, 0.12f, 5f), project, AppColors.Background, 2.5f, cameraSpace = cameraSpace)
                }
                // Ice & Water Dispenser Recess
                drawQuad3D(
                    frontPoint(obb, -0.32f, 0.18f, 5.5f),
                    frontPoint(obb, -0.12f, 0.18f, 5.5f),
                    frontPoint(obb, -0.12f, 0.34f, 5.5f),
                    frontPoint(obb, -0.32f, 0.34f, 5.5f),
                    project = project,
                    cameraSpace = cameraSpace,
                    fillColor = AppColors.Background,
                    strokeColor = AppColors.Border,
                    strokeWidth = 1.2f
                )
                // Brushed Stainless Steel Anisotropic Vertical Sheen & Specular Edge Reflections
                drawLine3D(
                    frontPoint(obb, 0.22f, -0.44f, 6f),
                    frontPoint(obb, 0.22f, 0.44f, 6f),
                    project,
                    Color.White.copy(alpha = 0.22f),
                    3.5f
                , cameraSpace = cameraSpace)
                drawLine3D(
                    frontPoint(obb, -0.04f, -0.36f, 7.5f),
                    frontPoint(obb, -0.04f, 0.36f, 7.5f),
                    project,
                    AppColors.TextBright,
                    2.6f
                , cameraSpace = cameraSpace)
                drawLine3D(
                    frontPoint(obb, 0.04f, -0.36f, 7.5f),
                    frontPoint(obb, 0.04f, 0.36f, 7.5f),
                    project,
                    AppColors.TextBright,
                    2.6f
                , cameraSpace = cameraSpace)
            }

            // --- CORNER CABINETS (UPPER & LOWER) & STANDARD SINGLE, DOUBLE & TRIPLE DOOR CABINETS ---
            else -> {
                val bottomV = if (elem.position.y <= 20f) -0.38f else -0.46f
                val topV = 0.46f

                when {
                    elem.type.isCornerUnit -> {
                        // L-Corner / Diagonal 45° Corner vertical recess & twin corner doors
                        drawLine3D(frontPoint(obb, 0f, bottomV, 4.5f), frontPoint(obb, 0f, topV, 4.5f), project, AppColors.Background.copy(alpha = 0.87f), 2.6f, cameraSpace = cameraSpace)
                        drawLine3D(frontPoint(obb, -0.46f, topV, 4.5f), frontPoint(obb, 0f, topV - 0.06f, 4.5f), project, AppColors.Accent.copy(alpha = 0.53f), 1.8f, cameraSpace = cameraSpace)
                        drawLine3D(frontPoint(obb, 0.46f, topV, 4.5f), frontPoint(obb, 0f, topV - 0.06f, 4.5f), project, AppColors.Accent.copy(alpha = 0.53f), 1.8f, cameraSpace = cameraSpace)
                        val hV1 = if (elem.type.category == ElementCategory.WALL_CABINET) -0.36f else 0.15f
                        val hV2 = if (elem.type.category == ElementCategory.WALL_CABINET) -0.15f else 0.36f
                        drawLine3D(frontPoint(obb, -0.08f, hV1, 7f), frontPoint(obb, -0.08f, hV2, 7f), project, handleColor, 2.8f, cameraSpace = cameraSpace)
                        drawLine3D(frontPoint(obb, 0.08f, hV1, 7f), frontPoint(obb, 0.08f, hV2, 7f), project, handleColor, 2.8f, cameraSpace = cameraSpace)
                    }
                    elem.customDivisionsCount >= 2 -> {
                        val divs = elem.customDivisionsCount.coerceIn(2, 4)
                        for (d in 1 until divs) {
                            val u = -0.5f + (d.toFloat() / divs.toFloat())
                            drawLine3D(frontPoint(obb, u, bottomV, 4f), frontPoint(obb, u, topV, 4f), project, AppColors.Background.copy(alpha = 0.73f), 2.0f, cameraSpace = cameraSpace)
                        }
                        val hV1 = if (elem.type.category == ElementCategory.WALL_CABINET) -0.36f else 0.15f
                        val hV2 = if (elem.type.category == ElementCategory.WALL_CABINET) -0.15f else 0.36f
                        drawLine3D(frontPoint(obb, -0.06f, hV1, 7f), frontPoint(obb, -0.06f, hV2, 7f), project, handleColor, 2.8f, cameraSpace = cameraSpace)
                        drawLine3D(frontPoint(obb, 0.06f, hV1, 7f), frontPoint(obb, 0.06f, hV2, 7f), project, handleColor, 2.8f, cameraSpace = cameraSpace)
                    }
                    elem.dimensions.x >= 1100f -> {
                        // 3-Door Unit (120cm)
                        drawLine3D(frontPoint(obb, -0.166f, bottomV, 4f), frontPoint(obb, -0.166f, topV, 4f), project, AppColors.Background.copy(alpha = 0.73f), 1.8f, cameraSpace = cameraSpace)
                        drawLine3D(frontPoint(obb, 0.166f, bottomV, 4f), frontPoint(obb, 0.166f, topV, 4f), project, AppColors.Background.copy(alpha = 0.73f), 1.8f, cameraSpace = cameraSpace)
                    }
                    elem.dimensions.x >= 750f -> {
                        // 2-Door Unit (80cm / 90cm)
                        drawLine3D(frontPoint(obb, 0f, bottomV, 4f), frontPoint(obb, 0f, topV, 4f), project, AppColors.Background.copy(alpha = 0.73f), 2.0f, cameraSpace = cameraSpace)
                        val hV1 = if (elem.type.category == ElementCategory.WALL_CABINET) -0.36f else 0.15f
                        val hV2 = if (elem.type.category == ElementCategory.WALL_CABINET) -0.15f else 0.36f
                        if (elem.type.category != ElementCategory.BRIDGE_CABINET) {
                            drawLine3D(frontPoint(obb, -0.06f, hV1, 7f), frontPoint(obb, -0.06f, hV2, 7f), project, handleColor, 2.8f, cameraSpace = cameraSpace)
                            drawLine3D(frontPoint(obb, 0.06f, hV1, 7f), frontPoint(obb, 0.06f, hV2, 7f), project, handleColor, 2.8f, cameraSpace = cameraSpace)
                        }
                    }
                    else -> {
                        // Single-Door Unit (15cm / 30cm / 40cm / 60cm)
                        val hV1 = if (elem.type.category == ElementCategory.WALL_CABINET) -0.36f else 0.12f
                        val hV2 = if (elem.type.category == ElementCategory.WALL_CABINET) -0.14f else 0.36f
                        if (elem.type.category != ElementCategory.BRIDGE_CABINET) {
                            drawLine3D(frontPoint(obb, 0.36f, hV1, 7f), frontPoint(obb, 0.36f, hV2, 7f), project, handleColor, 2.8f, cameraSpace = cameraSpace)
                        }
                    }
                }
            }
        }

        // F. Warm 3200K Under-Cabinet LED Strip Emitter Bar for all Wall Cabinets
        if (elem.type.category == ElementCategory.WALL_CABINET || (elem.position.y in 1200f..1700f)) {
            val ledLeft = frontPoint(obb, -0.48f, -0.49f, -40f)
            val ledRight = frontPoint(obb, 0.48f, -0.49f, -40f)
            // Soft outer golden halo
            drawLine3D(ledLeft, ledRight, project, AppColors.Warning.copy(alpha = 0.4f), 9.0f, cameraSpace = cameraSpace)
            // Bright warm LED strip core
            drawLine3D(ledLeft, ledRight, project, AppColors.YellowLight, 3.8f, cameraSpace = cameraSpace)
        }
    }

    /**
     * Renders a modern triple-pendant chandelier (نجفة سقف ثلاثية/كريستال معلقة).
     */
    private fun DrawScope.renderChandelier3D(
        obb: OBB,
        project: (Vector3) -> Pair<Offset, Float>?,
        // Phase B Slice 7 — threaded so its lines clip at the near plane too.
        cameraSpace: CameraSpaceProjector? = null
    ) {
        val topPlateCenter = obb.center + (obb.axisY * obb.halfExtents.y)
        val topProj = project(topPlateCenter)?.first
        if (topProj != null) {
            drawCircle(Color(0xFF18181B), radius = 14f, center = topProj)
        }

        val drops = listOf(
            Triple(-140f, -obb.halfExtents.y * 0.55f, -90f),
            Triple(140f, -obb.halfExtents.y * 0.75f, -70f),
            Triple(0f, -obb.halfExtents.y * 0.95f, 110f)
        )
        drops.forEach { (dx, dy, dz) ->
            val cordStart = Vector3(topPlateCenter.x + dx * 0.4f, topPlateCenter.y, topPlateCenter.z + dz * 0.4f)
            val globePos = Vector3(obb.center.x + dx, obb.center.y + dy, obb.center.z + dz)
            drawLine3D(cordStart, globePos, project, Color(0xFF18181B), 2.0f, cameraSpace = cameraSpace)
            val gp = project(globePos)?.first
            if (gp != null) {
                // Warm pendant glow halo
                drawCircle(AppColors.Yellow.copy(alpha = 0.27f), radius = 24f, center = gp)
                drawCircle(Color(0xFF18181B), radius = 11f, center = gp)
                drawCircle(AppColors.WarningBg, radius = 8f, center = Offset(gp.x, gp.y + 4f))
            }
        }
    }

    /**
     * Renders a geometric ceiling linear LED light frame (وحدة إضاءة سقفية خطية هندسية LED).
     */
    private fun DrawScope.renderCeilingLinearPanel3D(
        obb: OBB,
        project: (Vector3) -> Pair<Offset, Float>?,
        // Phase B Slice 7 — threaded so its lines clip at the near plane too.
        cameraSpace: CameraSpaceProjector? = null
    ) {
        val c0 = topPoint(obb, -0.48f, -0.48f, -10f)
        val c1 = topPoint(obb, 0.48f, -0.48f, -10f)
        val c2 = topPoint(obb, 0.48f, 0.48f, -10f)
        val c3 = topPoint(obb, -0.48f, 0.48f, -10f)
        // Outer glow
        drawLine3D(c0, c1, project, AppColors.YellowLight.copy(alpha = 0.4f), 9f, cameraSpace = cameraSpace)
        drawLine3D(c1, c2, project, AppColors.YellowLight.copy(alpha = 0.4f), 9f, cameraSpace = cameraSpace)
        drawLine3D(c2, c3, project, AppColors.YellowLight.copy(alpha = 0.4f), 9f, cameraSpace = cameraSpace)
        drawLine3D(c3, c0, project, AppColors.YellowLight.copy(alpha = 0.4f), 9f, cameraSpace = cameraSpace)
        // Core white-warm LED tubes
        drawLine3D(c0, c1, project, Color.White, 3.8f, cameraSpace = cameraSpace)
        drawLine3D(c1, c2, project, Color.White, 3.8f, cameraSpace = cameraSpace)
        drawLine3D(c2, c3, project, Color.White, 3.8f, cameraSpace = cameraSpace)
        drawLine3D(c3, c0, project, Color.White, 3.8f, cameraSpace = cameraSpace)
    }

    /**
     * Renders subtle, tasteful 3D architectural countertop staging props (Minimalist Pour-Over Kettle,
     * Small Indoor Botanical Plant in a Ceramic Pot, and Tinted Glass Canister Jars with Oak Lids)
     * on free base and island countertops without altering any cabinet/appliance geometry.
     */
    private fun DrawScope.renderCountertopStagingProps(
        elem: KitchenElement,
        obb: OBB,
        project: (Vector3) -> Pair<Offset, Float>?,
        // Phase B Slice 7 — threaded so the kettle prop lines clip too.
        cameraSpace: CameraSpaceProjector? = null
    ) {
        val type = elem.type
        // Never place staging props on top of cooktops, hoods, or upper/tall units
        if (type == KitchenElementType.COOKTOP_INDUCTION ||
            type == KitchenElementType.COOKTOP_GAS_90 ||
            type == KitchenElementType.BASE_UNDER_OVEN
        ) return

        val isIslandOrPeninsula = type == KitchenElementType.ISLAND_COUNTER ||
                type == KitchenElementType.PENINSULA_LIT_NICHES ||
                type == KitchenElementType.BREAKFAST_BAR
        val isSinkUnit = type == KitchenElementType.BASE_SINK_UNIT ||
                type == KitchenElementType.BASE_SINK_VENTED_100

        // Deterministic hash from element ID & position so staging props stay stable across frames
        val slotVariant = kotlin.math.abs(elem.id.hashCode() + (elem.position.x.toInt() / 100)) % 3

        if (isIslandOrPeninsula) {
            // Island / Peninsula Staging: Small Indoor Botanical Plant + Minimalist Kettle
            drawIndoorPlantProp3D(obb, u = -0.24f, w = 0.0f, project = project)
            drawMinimalistKettleProp3D(obb, u = 0.22f, w = 0.06f, project = project, cameraSpace = cameraSpace)
            return
        }

        if (isSinkUnit) {
            // On wide sink units (>= 80cm), place a small indoor plant on the right wing of the countertop
            if (elem.dimensions.x >= 800f) {
                drawIndoorPlantProp3D(obb, u = 0.39f, w = -0.18f, project = project)
            }
            return
        }

        if (type.category == ElementCategory.BASE_CABINET && elem.dimensions.x >= 450f) {
            when (slotVariant) {
                0 -> drawMinimalistKettleProp3D(obb, u = 0.16f, w = -0.08f, project = project, cameraSpace = cameraSpace)
                1 -> drawGlassJarsTrioProp3D(obb, u = -0.12f, w = -0.14f, project = project)
                else -> {
                    drawIndoorPlantProp3D(obb, u = -0.22f, w = -0.12f, project = project)
                    if (elem.dimensions.x >= 750f) {
                        drawGlassJarsTrioProp3D(obb, u = 0.20f, w = -0.14f, project = project)
                    }
                }
            }
        }
    }

    private fun DrawScope.drawMinimalistKettleProp3D(
        obb: OBB,
        u: Float,
        w: Float,
        project: (Vector3) -> Pair<Offset, Float>?,
        // Phase B Slice 7 — threaded so its spout/handle lines clip too.
        cameraSpace: CameraSpaceProjector? = null
    ) {
        val basePt = topPoint(obb, u, w, 6f)
        val topPt = topPoint(obb, u, w, 175f)
        val spoutTip = topPoint(obb, u + 0.11f, w + 0.04f, 155f)
        val handleTop = topPoint(obb, u - 0.09f, w, 145f)
        val handleBot = topPoint(obb, u - 0.09f, w, 55f)

        val pBase = project(basePt)?.first ?: return
        val pTop = project(topPt)?.first ?: return

        // Soft contact Ambient Occlusion shadow on marble countertop
        drawCircle(color = AppColors.BackgroundDeepest.copy(alpha = 0.33f), radius = 11f, center = Offset(pBase.x + 2f, pBase.y + 3f))
        // Brushed stainless base ring
        drawCircle(color = AppColors.TextSecondary, radius = 9.5f, center = pBase)
        // Sleek Matte Black / Brushed Anthracite Kettle Body
        drawLine(color = AppColors.Surface, start = pBase, end = pTop, strokeWidth = 16f)
        // Anisotropic specular highlight along kettle body
        drawLine(
            color = AppColors.TextPrimary.copy(alpha = 0.4f),
            start = Offset(pBase.x - 3f, pBase.y - 2f),
            end = Offset(pTop.x - 3f, pTop.y + 2f),
            strokeWidth = 3.2f
        )
        // Warm Walnut/Oak lid knob
        drawCircle(color = AppColors.SurfaceVariant, radius = 7.5f, center = pTop)
        drawCircle(color = Color(0xFFB45309), radius = 3.6f, center = Offset(pTop.x, pTop.y - 2f))
        // Gooseneck pour-over spout & minimalist handle
        drawLine3D(topPoint(obb, u + 0.04f, w, 65f), spoutTip, project, AppColors.TextSecondary, 2.6f, cameraSpace = cameraSpace)
        drawLine3D(topPoint(obb, u - 0.04f, w, 145f), handleTop, project, AppColors.Surface, 2.5f, cameraSpace = cameraSpace)
        drawLine3D(handleTop, handleBot, project, AppColors.Surface, 2.5f, cameraSpace = cameraSpace)
    }

    private fun DrawScope.drawIndoorPlantProp3D(
        obb: OBB,
        u: Float,
        w: Float,
        project: (Vector3) -> Pair<Offset, Float>?
    ) {
        val potBase = topPoint(obb, u, w, 6f)
        val potRim = topPoint(obb, u, w, 115f)
        val foliageCenter = topPoint(obb, u, w, 195f)

        val pBase = project(potBase)?.first ?: return
        val pRim = project(potRim)?.first ?: return
        val pFoliage = project(foliageCenter)?.first ?: return

        // Soft contact AO shadow on countertop
        drawCircle(color = AppColors.BackgroundDeepest.copy(alpha = 0.33f), radius = 11f, center = Offset(pBase.x + 2f, pBase.y + 3f))
        // Matte White Ceramic Pot with subtle warm shading
        drawLine(color = AppColors.TextPrimary, start = pBase, end = pRim, strokeWidth = 14f)
        drawCircle(color = AppColors.TextBright, radius = 7f, center = pRim)
        // Lush Multi-Toned Botanical Leaves
        drawCircle(color = AppColors.SuccessBg, radius = 11f, center = Offset(pFoliage.x - 5f, pFoliage.y + 2f))
        drawCircle(color = AppColors.SuccessDark, radius = 10f, center = Offset(pFoliage.x + 5f, pFoliage.y + 1f))
        drawCircle(color = AppColors.Success, radius = 8.5f, center = Offset(pFoliage.x, pFoliage.y - 4f))
        drawCircle(color = AppColors.SuccessPalest.copy(alpha = 0.33f), radius = 4f, center = Offset(pFoliage.x - 2f, pFoliage.y - 6f))
    }

    private fun DrawScope.drawGlassJarsTrioProp3D(
        obb: OBB,
        u: Float,
        w: Float,
        project: (Vector3) -> Pair<Offset, Float>?
    ) {
        val offsets = listOf(
            Triple(-0.09f, 0.0f, 135f),
            Triple(0.0f, -0.04f, 165f),
            Triple(0.09f, 0.02f, 115f)
        )
        offsets.forEach { (du, dw, heightMm) ->
            val jBase = topPoint(obb, u + du, w + dw, 6f)
            val jTop = topPoint(obb, u + du, w + dw, heightMm)
            val pBase = project(jBase)?.first ?: return@forEach
            val pTop = project(jTop)?.first ?: return@forEach

            // Soft contact shadow
            drawCircle(color = AppColors.BackgroundDeepest.copy(alpha = 0.25f), radius = 7.5f, center = Offset(pBase.x + 1.5f, pBase.y + 2f))
            // Translucent tinted glass body
            drawLine(color = AppColors.TextSecondary.copy(alpha = 0.53f), start = pBase, end = pTop, strokeWidth = 10.5f)
            // Crisp vertical glass specular reflection
            drawLine(
                color = Color.White.copy(alpha = 0.73f),
                start = Offset(pBase.x - 2f, pBase.y - 1f),
                end = Offset(pTop.x - 2f, pTop.y + 1f),
                strokeWidth = 2.0f
            )
            // Natural Oak wooden airtight lid
            drawCircle(color = Color(0xFFB45309), radius = 5.5f, center = pTop)
            drawCircle(color = AppColors.WarningDark, radius = 4.0f, center = Offset(pTop.x, pTop.y - 1f))
        }
    }
}
