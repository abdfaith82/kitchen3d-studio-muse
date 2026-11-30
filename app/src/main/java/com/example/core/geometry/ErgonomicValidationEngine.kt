package com.example.core.geometry

import androidx.annotation.StringRes
import com.example.R
import com.example.core.i18n.KitchenRegion
import com.example.core.math.OBB
import com.example.core.math.Vector3
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import com.example.domain.model.RoomStructure
import com.example.domain.repository.KitchenProject
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Severity levels for real-time ergonomic & architectural validation rules.
 */
enum class ValidationSeverity(
    val labelRes: Int,
    val labelEn: String,
    val penaltyPoints: Int
) {
    ERROR(R.string.sev_error, "Critical Design Error", 25),
    WARNING(R.string.sev_warning, "Ergonomic Warning", 12),
    INFO(R.string.sev_info, "Optimization Tip", 5)
}

/**
 * Standardized rule identifiers based on NKBA / architectural kitchen ergonomics.
 */
enum class ErgonomicRuleCode(
    val defaultTitleRes: Int,
    val defaultTitleEn: String
) {
    SINK_TOO_FAR_FROM_STOVE(
        R.string.rule_sink_far,
        "Sink too far from stove"
    ),
    SINK_TOO_CLOSE_TO_STOVE(
        R.string.rule_sink_close,
        "Sink too close to stove (insufficient landing counter)"
    ),
    INSUFFICIENT_DOOR_CLEARANCE(
        R.string.rule_door_clearance,
        "Insufficient clearance for cabinet doors"
    ),
    CORNER_DOOR_INTERFERENCE(
        R.string.rule_corner_door,
        "Insufficient clearance for cabinet doors at corner"
    ),
    DOOR_SWING_ARC_COLLISION(
        R.string.rule_door_swing,
        "Cabinet door hits a side obstacle while opening"
    ),
    DRAWER_PULL_OUT_BLOCKED(
        R.string.rule_drawer_blocked,
        "Cabinet drawer hits an obstacle while pulling out"
    ),
    WORK_TRIANGLE_PERIMETER(
        R.string.rule_triangle,
        "Work triangle perimeter out of ergonomic range"
    ),
    WORK_TRIANGLE_OBSTRUCTED(
        R.string.rule_triangle_blocked,
        "Work triangle path obstructed"
    ),
    DISHWASHER_FAR_FROM_SINK(
        R.string.rule_dw_far,
        "Dishwasher too far from sink"
    ),
    HOOD_CLEARANCE_HEIGHT(
        R.string.rule_hood,
        "Range hood clearance height mismatch"
    ),
    ELEMENT_OVERLAP_COLLISION(
        R.string.rule_overlap,
        "Cabinet overlap collision or room boundary breach"
    )
}

/**
 * Represents the projected front door-swing / walkway clearance zone of a cabinet or appliance.
 */
data class DoorClearanceZone(
    val elementId: String,
    val elementName: String,
    val frontOriginMm: Vector3,
    val frontNormal: Vector3,
    val widthMm: Float,
    val requiredDoorSwingMm: Float,
    val recommendedWalkwayMm: Float,
    val availableClearanceMm: Float,
    val isInsufficient: Boolean,
    val isCriticalSwingBlocked: Boolean,
    val blockingTargetName: String? = null
)

/**
 * Computed metrics for the Kitchen Work Triangle (Sink – Stove – Refrigerator).
 */
data class WorkTriangleMetrics(
    val sinkElementId: String,
    val stoveElementId: String,
    val fridgeElementId: String? = null,
    val sinkPositionMm: Vector3,
    val stovePositionMm: Vector3,
    val fridgePositionMm: Vector3? = null,
    val sinkToStoveCenterMm: Float,
    val sinkToStoveEdgeGapMm: Float,
    val sinkToFridgeCenterMm: Float? = null,
    val stoveToFridgeCenterMm: Float? = null,
    val totalPerimeterMm: Float? = null,
    val isSinkStoveOptimal: Boolean,
    val isTriangleOptimal: Boolean
)

/**
 * Single actionable design or ergonomic issue flagged in real time.
 */
data class ErgonomicIssue(
    val id: String,
    val code: ErgonomicRuleCode,
    val severity: ValidationSeverity,
    val titleAr: String,
    val titleEn: String,
    val descriptionAr: String,
    val descriptionEn: String,
    val recommendationAr: String,
    val measuredValueMm: Float,
    val standardRangeLabel: String,
    val affectedElementIds: List<String>,
    val markerPositionMm: Vector3
)

/**
 * Complete real-time ergonomic validation report for the active kitchen layout.
 */
data class ErgonomicValidationReport(
    val score: Int = 100,
    val issues: List<ErgonomicIssue> = emptyList(),
    val workTriangle: WorkTriangleMetrics? = null,
    val doorClearanceZones: List<DoorClearanceZone> = emptyList(),
    val errorCount: Int = 0,
    val warningCount: Int = 0,
    val infoCount: Int = 0,
    val isCompliant: Boolean = true
)

/**
 * Real-time Architectural & Ergonomic Validation Engine (NKBA / ISO Kitchen Standards).
 *
 * Phase D Slice 4 — region standards: the walkway WARNING threshold now
 * comes from the active [KitchenRegion] ([KitchenRegion.minWalkwayMm]:
 * 1200 mm MENA/Europe/Brazil, 1067 mm North America, 1100 mm East Asia)
 * instead of the single legacy [MIN_ERGONOMIC_WALKWAY_MM] (850 mm).
 * Pass `region = null` (the default) to keep the exact legacy behaviour —
 * every pre-existing caller and test does that, so nothing regresses.
 * The door-swing ERROR thresholds ([MIN_CRITICAL_DOOR_SWING_MM] 650 mm /
 * [MIN_APPLIANCE_DOOR_SWING_MM] 750 mm) stay constants: they are physical
 * door geometry, and no region in [KitchenRegion] defines a door-swing
 * number. Likewise the upper-cabinet clearance (500 mm), sink/stove
 * distances, work-triangle perimeter (3400–7900 mm), dishwasher gap
 * (1200 mm) and hood band (600–880 mm) have no region-specific number in
 * the data, so they stay region-independent constants (documented, not
 * silently conflated with the walkway numbers).
 */
object ErgonomicValidationEngine {

    /**
     * Optional locale-aware resolver, threaded from the ViewModel (the UI
     * path). Null = Arabic fallback literals (pure-Kotlin callers such as
     * CollisionDetector / SmartSnapper / DxfExporter only use
     * doorClearanceZones / work-triangle geometry, never issue text).
     */
    private fun fmt(
        resolve: ((Int, Array<out Any>) -> String)?,
        @StringRes resId: Int,
        fallback: String,
        vararg args: Any
    ): String =
        resolve?.invoke(resId, args) ?: String.format(java.util.Locale.US, fallback, *args)

    // NKBA / Architectural Ergonomic Constants (in mm)
    const val MAX_SINK_STOVE_DISTANCE_MM = 2700f
    const val CRITICAL_SINK_STOVE_DISTANCE_MM = 3200f
    const val MIN_SINK_STOVE_LANDING_GAP_MM = 400f

    const val MIN_WORK_TRIANGLE_PERIMETER_MM = 3400f
    const val MAX_WORK_TRIANGLE_PERIMETER_MM = 7900f

    const val MIN_CRITICAL_DOOR_SWING_MM = 650f
    const val MIN_APPLIANCE_DOOR_SWING_MM = 750f
    const val MIN_ERGONOMIC_WALKWAY_MM = 850f
    const val MIN_UPPER_CABINET_CLEARANCE_MM = 500f

    const val MAX_DISHWASHER_TO_SINK_GAP_MM = 1200f
    const val MIN_HOOD_ABOVE_COUNTER_MM = 600f
    const val MAX_HOOD_ABOVE_COUNTER_MM = 880f

    private val SINK_TYPES: Set<KitchenElementType> = setOf(
        KitchenElementType.BASE_SINK_UNIT,
        KitchenElementType.BASE_SINK_VENTED_100
    )

    private val PRIMARY_STOVE_TYPES: Set<KitchenElementType> = setOf(
        KitchenElementType.COOKTOP_INDUCTION,
        KitchenElementType.COOKTOP_GAS_90,
        KitchenElementType.BASE_UNDER_OVEN
    )

    private val SECONDARY_OVEN_TYPES: Set<KitchenElementType> = setOf(
        KitchenElementType.BUILTIN_OVEN,
        KitchenElementType.TALL_OVEN_TOWER
    )

    private val FRIDGE_TYPES: Set<KitchenElementType> = setOf(
        KitchenElementType.REFRIGERATOR_FROST,
        KitchenElementType.REFRIGERATOR_FRENCH_DOOR,
        KitchenElementType.TALL_FRIDGE_HOUSING
    )

    /**
     * Runs all real-time ergonomic and geometric checks on a [KitchenProject].
     *
     * @param region when non-null, the walkway threshold comes from the
     * region ([KitchenRegion.minWalkwayMm]); when null, the legacy
     * [MIN_ERGONOMIC_WALKWAY_MM] (850 mm) is used exactly as before.
     */
    fun validateProject(
        project: KitchenProject,
        region: KitchenRegion? = null,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ): ErgonomicValidationReport {
        return validate(project.room, project.elements, region, resolve)
    }

    /**
     * Runs all real-time ergonomic and geometric checks on [room] and [elements].
     */
    fun validate(
        room: RoomStructure,
        elements: List<KitchenElement>,
        region: KitchenRegion? = null,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ): ErgonomicValidationReport {
        val visibleElements = elements.filter { it.isVisible }
        if (visibleElements.isEmpty()) {
            return ErgonomicValidationReport()
        }

        val issues = mutableListOf<ErgonomicIssue>()

        // 1. Evaluate Sink-to-Stove distance & Kitchen Work Triangle
        val workTriangle = evaluateWorkTriangleAndSinkStove(visibleElements, issues, resolve)

        // 2. Evaluate Cabinet Door Swing & Walkway Clearances
        // Phase D Slice 4 — the walkway WARNING threshold is the active
        // region's minimum; a null region keeps the legacy 850 mm.
        val regionWalkwayMm = region?.minWalkwayMm ?: MIN_ERGONOMIC_WALKWAY_MM
        val doorClearanceZones = evaluateDoorClearances(room, visibleElements, issues, regionWalkwayMm, resolve)

        // 2b. v1.15 — Door-Swing ARC Interference (Kujiale/Sanweijia 干涉检测):
        // the swept quarter-disc of each hinged leaf vs side obstacles the
        // straight-line corridor check misses (lateral overlap <= 80 mm).
        evaluateDoorSwingArcs(visibleElements, issues, resolve)

        // 2c. v1.15 — Drawer Pull-Out Blockage: drawers travel straight
        // forward; a narrow obstacle mostly outside the corridor still
        // sits in the drawer's path.
        evaluateDrawerPullOuts(visibleElements, issues, resolve)

        // 3. Evaluate Dishwasher-to-Sink Distance
        evaluateDishwasherProximity(visibleElements, issues, resolve)

        // 4. Evaluate Range Hood Mounting Height
        evaluateHoodClearance(visibleElements, issues, resolve)

        // 5. Evaluate Physical Collisions & Out-of-Bounds Placement
        evaluatePhysicalCollisions(room, visibleElements, issues, resolve)

        // Deduplicate & sort issues by severity (ERROR first, then WARNING, then INFO)
        val sortedIssues = issues.sortedBy { it.severity.ordinal }

        val errorCount = sortedIssues.count { it.severity == ValidationSeverity.ERROR }
        val warningCount = sortedIssues.count { it.severity == ValidationSeverity.WARNING }
        val infoCount = sortedIssues.count { it.severity == ValidationSeverity.INFO }

        val totalPenalty = sortedIssues.sumOf { it.severity.penaltyPoints }
        val score = (100 - totalPenalty).coerceIn(0, 100)

        return ErgonomicValidationReport(
            score = score,
            issues = sortedIssues,
            workTriangle = workTriangle,
            doorClearanceZones = doorClearanceZones,
            errorCount = errorCount,
            warningCount = warningCount,
            infoCount = infoCount,
            isCompliant = errorCount == 0 && warningCount == 0
        )
    }

    /**
     * Evaluates Sink-to-Stove proximity ('sink too far from stove' / 'sink too close to stove')
     * and the 3-point Kitchen Work Triangle (Sink – Stove – Fridge).
     */
    private fun evaluateWorkTriangleAndSinkStove(
        elements: List<KitchenElement>,
        issues: MutableList<ErgonomicIssue>,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ): WorkTriangleMetrics? {
        val sinks = elements.filter { it.type in SINK_TYPES }
        val stoves = elements.filter { it.type in PRIMARY_STOVE_TYPES }
            .ifEmpty { elements.filter { it.type in SECONDARY_OVEN_TYPES } }
        val fridges = elements.filter { it.type in FRIDGE_TYPES }

        val sink = sinks.firstOrNull() ?: return null
        val stove = stoves.minByOrNull { horizontalCenterDistanceMm(sink, it) } ?: return null
        val fridge = fridges.minByOrNull { horizontalCenterDistanceMm(sink, it) }

        val sinkToStoveCenterMm = horizontalCenterDistanceMm(sink, stove)
        val sinkToStoveEdgeGapMm = horizontalEdgeGapMm(sink, stove)

        var isSinkStoveOptimal = true

        // Check 1A: Sink too far from stove (> 2700 mm)
        if (sinkToStoveCenterMm > MAX_SINK_STOVE_DISTANCE_MM) {
            isSinkStoveOptimal = false
            val isCritical = sinkToStoveCenterMm > CRITICAL_SINK_STOVE_DISTANCE_MM
            val severity = if (isCritical) ValidationSeverity.ERROR else ValidationSeverity.WARNING
            val distCm = (sinkToStoveCenterMm / 10f).roundToInt()
            val maxCm = (MAX_SINK_STOVE_DISTANCE_MM / 10f).roundToInt()

            issues.add(
                ErgonomicIssue(
                    id = "sink_far_stove_${sink.id}_${stove.id}",
                    code = ErgonomicRuleCode.SINK_TOO_FAR_FROM_STOVE,
                    severity = severity,
                    titleAr = fmt(resolve, R.string.ergox_sink_far_title_fmt, "الحوض بعيد جداً عن الموقد (%1${'$'}d سم)", distCm),
                    titleEn = "Sink too far from stove (${sinkToStoveCenterMm.roundToInt()} mm)",
                    descriptionAr = fmt(resolve, R.string.ergox_sink_far_desc_fmt, "المسافة بين الحوض (%1${'$'}s) والموقد (%2${'$'}s) تبلغ %3${'$'}d ملم (%4${'$'}d سم)، وهي تتجاوز الحد الإرجونومي الأقصى (%5${'$'}d سم) مما يرهق الحركة أثناء الطبخ وتصفية المياه.", sink.name, stove.name, sinkToStoveCenterMm.roundToInt(), distCm, maxCm),
                    descriptionEn = "Sink too far from stove: distance between ${sink.name} and ${stove.name} is ${sinkToStoveCenterMm.roundToInt()} mm, exceeding the ${MAX_SINK_STOVE_DISTANCE_MM.roundToInt()} mm ergonomic standard.",
                    recommendationAr = fmt(resolve, R.string.ergox_sink_far_rec, "قرّب وحدة الحوض أو الموقد لتكون المسافة بينهما بين 120 سم و270 سم."),
                    measuredValueMm = sinkToStoveCenterMm,
                    standardRangeLabel = "1200 – 2700 mm",
                    affectedElementIds = listOf(sink.id, stove.id),
                    markerPositionMm = midpointFloor(sink.position, stove.position)
                )
            )
        } else if (sinkToStoveEdgeGapMm < MIN_SINK_STOVE_LANDING_GAP_MM) {
            // Check 1B: Sink too close to stove without counter prep landing zone (< 400 mm edge gap)
            isSinkStoveOptimal = false
            val gapCm = (sinkToStoveEdgeGapMm / 10f).roundToInt()
            issues.add(
                ErgonomicIssue(
                    id = "sink_close_stove_${sink.id}_${stove.id}",
                    code = ErgonomicRuleCode.SINK_TOO_CLOSE_TO_STOVE,
                    severity = ValidationSeverity.WARNING,
                    titleAr = fmt(resolve, R.string.ergox_sink_close_title_fmt, "الحوض ملاصق للموقد بدون سطح تحضير كافٍ (%1${'$'}d سم)", gapCm),
                    titleEn = "Sink too close to stove (${sinkToStoveEdgeGapMm.roundToInt()} mm landing gap)",
                    descriptionAr = fmt(resolve, R.string.ergox_sink_close_desc_fmt, "المسافة الفاصلة بين حافة الحوض وحافة الموقد %1${'$'}d ملم فقط. يُنصح بترك خزانة تحضير لا تقل عن 40 إلى 60 سم لفصل الماء عن الحرارة.", sinkToStoveEdgeGapMm.roundToInt()),
                    descriptionEn = "Insufficient counter landing space (${sinkToStoveEdgeGapMm.roundToInt()} mm) between sink and stove; minimum 400–600 mm is recommended for safety and prep.",
                    recommendationAr = fmt(resolve, R.string.ergox_sink_close_rec, "أضف خزانة تحضير أو وحدة أدراج بعرض 60 سم على الأقل بين الحوض والموقد."),
                    measuredValueMm = sinkToStoveEdgeGapMm,
                    standardRangeLabel = fmt(resolve, R.string.ergox_sink_close_range, "≥ 400 mm edge gap"),
                    affectedElementIds = listOf(sink.id, stove.id),
                    markerPositionMm = midpointFloor(sink.position, stove.position)
                )
            )
        }

        var sinkToFridgeMm: Float? = null
        var stoveToFridgeMm: Float? = null
        var totalPerimeterMm: Float? = null
        var isTriangleOptimal = isSinkStoveOptimal

        if (fridge != null) {
            sinkToFridgeMm = horizontalCenterDistanceMm(sink, fridge)
            stoveToFridgeMm = horizontalCenterDistanceMm(stove, fridge)
            val perimeter = sinkToStoveCenterMm + sinkToFridgeMm + stoveToFridgeMm
            totalPerimeterMm = perimeter

            if (perimeter > MAX_WORK_TRIANGLE_PERIMETER_MM || perimeter < MIN_WORK_TRIANGLE_PERIMETER_MM) {
                isTriangleOptimal = false
                val perimMeters = String.format(java.util.Locale.US, "%.2f", perimeter / 1000f)
                val isTooLarge = perimeter > MAX_WORK_TRIANGLE_PERIMETER_MM
                issues.add(
                    ErgonomicIssue(
                        id = "work_triangle_perimeter_${sink.id}_${stove.id}_${fridge.id}",
                        code = ErgonomicRuleCode.WORK_TRIANGLE_PERIMETER,
                        severity = ValidationSeverity.INFO,
                        titleAr = if (isTooLarge) fmt(resolve, R.string.ergox_triangle_title_large_fmt, "محيط مثلث العمل كبير (%1${'$'}s م)", perimMeters) else fmt(resolve, R.string.ergox_triangle_title_small_fmt, "محيط مثلث العمل ضيق (%1${'$'}s م)", perimMeters),
                        titleEn = "Work triangle perimeter (${perimeter.roundToInt()} mm) outside 3400–7900 mm standard",
                        descriptionAr = fmt(resolve, R.string.ergox_triangle_desc_fmt, "مجموع أضلاع مثلث العمل (الحوض – الموقد – الثلاجة) يبلغ %1${'$'}d ملم (%2${'$'}s متر). النطاق القياسي العالمي يتراوح بين 3.4 و 7.9 متر.", perimeter.roundToInt(), perimMeters),
                        descriptionEn = "Total Kitchen Work Triangle perimeter is ${perimeter.roundToInt()} mm. Optimal NKBA range is 3400 mm to 7900 mm.",
                        recommendationAr = fmt(resolve, R.string.ergox_triangle_rec, "أعد توزيع مواقع الثلاجة والحوض والموقد لتقليل المسافات المهدرة."),
                        measuredValueMm = perimeter,
                        standardRangeLabel = "3400 – 7900 mm",
                        affectedElementIds = listOf(sink.id, stove.id, fridge.id),
                        markerPositionMm = Vector3(
                            (sink.position.x + stove.position.x + fridge.position.x) / 3f,
                            0f,
                            (sink.position.z + stove.position.z + fridge.position.z) / 3f
                        )
                    )
                )
            }
        }

        return WorkTriangleMetrics(
            sinkElementId = sink.id,
            stoveElementId = stove.id,
            fridgeElementId = fridge?.id,
            sinkPositionMm = sink.position,
            stovePositionMm = stove.position,
            fridgePositionMm = fridge?.position,
            sinkToStoveCenterMm = sinkToStoveCenterMm,
            sinkToStoveEdgeGapMm = sinkToStoveEdgeGapMm,
            sinkToFridgeCenterMm = sinkToFridgeMm,
            stoveToFridgeCenterMm = stoveToFridgeMm,
            totalPerimeterMm = totalPerimeterMm,
            isSinkStoveOptimal = isSinkStoveOptimal,
            isTriangleOptimal = isTriangleOptimal
        )
    }

    /**
     * Evaluates front door-swing & walkway clearance in front of every cabinet and appliance
     * ('insufficient clearance for cabinet doors').
     */
    private fun evaluateDoorClearances(
        room: RoomStructure,
        elements: List<KitchenElement>,
        issues: MutableList<ErgonomicIssue>,
        minWalkwayMm: Float,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ): List<DoorClearanceZone> {
        val zones = mutableListOf<DoorClearanceZone>()
        val flaggedPairKeys = mutableSetOf<String>()

        for (elem in elements) {
            if (!hasFrontOpeningDoors(elem.type)) continue

            val obb = elem.getOBB()
            val frontNormal = obb.axisZ // Local +Z points out of the cabinet front doors
            val frontCenter = obb.center + (frontNormal * obb.halfExtents.z)

            val isElevatedWallUnit = elem.position.y >= 1100f
            val isApplianceOrTall = elem.type in FRIDGE_TYPES ||
                    elem.type == KitchenElementType.DISHWASHER_INTEGRATED ||
                    elem.type == KitchenElementType.WASHING_MACHINE_FRONT ||
                    elem.type == KitchenElementType.BUILTIN_OVEN ||
                    elem.type == KitchenElementType.BASE_UNDER_OVEN ||
                    elem.type == KitchenElementType.TALL_OVEN_TOWER

            val requiredDoorSwingMm = when {
                isElevatedWallUnit -> MIN_UPPER_CABINET_CLEARANCE_MM
                isApplianceOrTall -> MIN_APPLIANCE_DOOR_SWING_MM
                else -> MIN_CRITICAL_DOOR_SWING_MM
            }

            val recommendedWalkwayMm = if (isElevatedWallUnit) {
                // No region defines an upper-cabinet clearance: the region's
                // upperCabinetDepthMm is a depth, not a clearance — stays 500 mm.
                MIN_UPPER_CABINET_CLEARANCE_MM
            } else {
                minWalkwayMm
            }

            // 1. Calculate distance from front face to the room's opposing wall along frontNormal
            var minAvailableMm = distanceToWallAlongRay(frontCenter, frontNormal, room)
            var blockingName: String? = "جدار الغرفة المقابل / Opposing Wall"

            // 2. Check all other elements that lie in the front door-opening corridor of `elem`
            val elemBottomY = obb.center.y - obb.halfExtents.y
            val elemTopY = obb.center.y + obb.halfExtents.y

            // Inset lateral corridor slightly so side-by-side cabinets never trigger false positives
            val corridorHalfWidth = max(100f, obb.halfExtents.x - 50f)

            for (other in elements) {
                if (other.id == elem.id) continue
                if (isCountertopInsertOn(other, elem)) continue
                if (other.type == KitchenElementType.CEILING_CHANDELIER_MODERN ||
                    other.type == KitchenElementType.CEILING_LINEAR_LED_PANEL ||
                    other.type == KitchenElementType.RANGE_HOOD_BOX
                ) continue
                // Elevated wall/bridge cabinets (>= 1350mm) do not block floor base cabinets
                if (elem.position.y < 500f && other.position.y >= 1350f) continue

                val otherOBB = other.getOBB()
                val otherBottomY = otherOBB.center.y - otherOBB.halfExtents.y
                val otherTopY = otherOBB.center.y + otherOBB.halfExtents.y

                // Require vertical overlap (> 120mm) in the main door-opening band
                val effectiveElemTopY = min(elemTopY, elemBottomY + 2050f)
                val verticalOverlap = min(effectiveElemTopY, otherTopY) - max(elemBottomY, otherBottomY)
                if (verticalOverlap <= 120f) continue

                // Project `other` floor corners into `elem`'s local frame (origin = obb.center)
                var otherMinLocalX = Float.MAX_VALUE
                var otherMaxLocalX = -Float.MAX_VALUE
                var otherMinLocalZ = Float.MAX_VALUE
                var otherMaxLocalZ = -Float.MAX_VALUE

                for (corner in otherOBB.getBottomCorners()) {
                    val rel = corner - obb.center
                    val lx = rel.dot(obb.axisX)
                    val lz = rel.dot(obb.axisZ)
                    otherMinLocalX = min(otherMinLocalX, lx)
                    otherMaxLocalX = max(otherMaxLocalX, lx)
                    otherMinLocalZ = min(otherMinLocalZ, lz)
                    otherMaxLocalZ = max(otherMaxLocalZ, lz)
                }

                // Must be in front of `elem`'s front face (with small tolerance for minor overlap)
                if (otherMaxLocalZ <= obb.halfExtents.z + 15f) continue

                // Lateral overlap with `elem`'s door swing corridor
                val lateralOverlap = min(otherMaxLocalX, corridorHalfWidth) - max(otherMinLocalX, -corridorHalfWidth)
                if (lateralOverlap <= 80f) continue

                // Special handling for perpendicular L-corners:
                // When an L-corner cabinet (BASE_CORNER_L or WALL_CORNER_L) connects to a perpendicular run,
                // one half of its width is the blind return wall connection.
                val dotNormals = obb.axisZ.dot(otherOBB.axisZ)
                val isPerpendicular = abs(dotNormals) < 0.25f
                if (isPerpendicular && (elem.type == KitchenElementType.BASE_CORNER_L ||
                            other.type == KitchenElementType.BASE_CORNER_L ||
                            elem.type == KitchenElementType.BASE_MAGIC_CORNER ||
                            other.type == KitchenElementType.BASE_MAGIC_CORNER ||
                            elem.type == KitchenElementType.WALL_CORNER_L ||
                            other.type == KitchenElementType.WALL_CORNER_L)
                ) {
                    val forwardGap = max(0f, otherMinLocalZ - obb.halfExtents.z)
                    if (forwardGap <= 350f) {
                        // Normal L-corner junction with a dedicated corner unit
                        continue
                    }
                }

                val forwardClearanceMm = max(0f, otherMinLocalZ - obb.halfExtents.z)
                if (forwardClearanceMm < minAvailableMm) {
                    minAvailableMm = forwardClearanceMm
                    blockingName = other.name
                }
            }

            val isCriticalSwingBlocked = minAvailableMm < requiredDoorSwingMm
            val isWalkwayNarrow = minAvailableMm < recommendedWalkwayMm
            val isInsufficient = isCriticalSwingBlocked || isWalkwayNarrow

            zones.add(
                DoorClearanceZone(
                    elementId = elem.id,
                    elementName = elem.name,
                    frontOriginMm = frontCenter,
                    frontNormal = frontNormal,
                    widthMm = elem.dimensions.x,
                    requiredDoorSwingMm = requiredDoorSwingMm,
                    recommendedWalkwayMm = recommendedWalkwayMm,
                    availableClearanceMm = minAvailableMm,
                    isInsufficient = isInsufficient,
                    isCriticalSwingBlocked = isCriticalSwingBlocked,
                    blockingTargetName = if (isInsufficient) blockingName else null
                )
            )

            if (isInsufficient) {
                val pairKey = "${elem.id}_${blockingName ?: "wall"}"
                if (flaggedPairKeys.add(pairKey)) {
                    val availCm = (minAvailableMm / 10f).roundToInt()
                    val reqMm = if (isCriticalSwingBlocked) requiredDoorSwingMm else recommendedWalkwayMm
                    val reqCm = (reqMm / 10f).roundToInt()
                    val severity = if (isCriticalSwingBlocked) {
                        ValidationSeverity.ERROR
                    } else {
                        ValidationSeverity.WARNING
                    }

                    val markerPos = frontCenter + (frontNormal * (minAvailableMm * 0.5f).coerceAtMost(450f))

                    issues.add(
                        ErgonomicIssue(
                            id = "door_clearance_${elem.id}",
                            code = ErgonomicRuleCode.INSUFFICIENT_DOOR_CLEARANCE,
                            severity = severity,
                            titleAr = fmt(resolve, R.string.ergox_door_title_fmt, "مسافة غير كافية لفتح باب «%1${'$'}s» (%2${'$'}d سم متاحة)", elem.name, availCm),
                            titleEn = "Insufficient clearance for cabinet doors: ${elem.name} (${minAvailableMm.roundToInt()} mm)",
                            descriptionAr = fmt(resolve, R.string.ergox_door_desc_fmt, "المسافة الفارغة أمام «%1${'$'}s» تبلغ %2${'$'}d ملم (%3${'$'}d سم) فقط باتجاه (%4${'$'}s)، بينما الحد الأدنى لفتح الأبواب والممر الإرجونومي هو %5${'$'}d سم (%6${'$'}d ملم).", elem.name, minAvailableMm.roundToInt(), availCm, blockingName ?: "العائق المقابل", reqCm, reqMm.roundToInt()),
                            descriptionEn = "Insufficient clearance for cabinet doors in front of ${elem.name}: only ${minAvailableMm.roundToInt()} mm available before ${blockingName ?: "obstacle"} (minimum ${reqMm.roundToInt()} mm required).",
                            recommendationAr = fmt(resolve, R.string.ergox_door_rec_fmt, "أبعد العائق المقابل أو انقل الخزانة لتوفير خلوص أمامي لا يقل عن %1${'$'}d سم لفتح الضلف والأدراج بحرية.", reqCm),
                            measuredValueMm = minAvailableMm,
                            standardRangeLabel = fmt(resolve, R.string.ergox_door_range_fmt, "≥ %1${'$'}d mm", reqMm.roundToInt()),
                            affectedElementIds = listOf(elem.id),
                            markerPositionMm = Vector3(markerPos.x, 0f, markerPos.z)
                        )
                    )
                }
            }
        }

        return zones
    }

    /**
     * Evaluates proximity between Dishwasher and Sink (recommended <= 1200mm edge-to-edge).
     */
    private fun evaluateDishwasherProximity(
        elements: List<KitchenElement>,
        issues: MutableList<ErgonomicIssue>,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ) {
        val dishwashers = elements.filter { it.type == KitchenElementType.DISHWASHER_INTEGRATED }
        val sinks = elements.filter { it.type in SINK_TYPES }
        if (dishwashers.isEmpty() || sinks.isEmpty()) return

        for (dw in dishwashers) {
            val nearestSink = sinks.minByOrNull { horizontalEdgeGapMm(dw, it) } ?: continue
            val edgeGapMm = horizontalEdgeGapMm(dw, nearestSink)
            if (edgeGapMm > MAX_DISHWASHER_TO_SINK_GAP_MM) {
                val gapCm = (edgeGapMm / 10f).roundToInt()
                issues.add(
                    ErgonomicIssue(
                        id = "dishwasher_sink_${dw.id}_${nearestSink.id}",
                        code = ErgonomicRuleCode.DISHWASHER_FAR_FROM_SINK,
                        severity = ValidationSeverity.WARNING,
                        titleAr = fmt(resolve, R.string.ergox_dw_title_fmt, "غسالة الصحون بعيدة عن الحوض (%1${'$'}d سم)", gapCm),
                        titleEn = "Dishwasher too far from sink (${edgeGapMm.roundToInt()} mm)",
                        descriptionAr = fmt(resolve, R.string.ergox_dw_desc_fmt, "تبعد غسالة الصحون (%1${'$'}s) مسافة %2${'$'}d ملم عن الحوض (%3${'$'}s)، مما يصعّب شطف الأطباق وتمديد خراطيم الصرف والمياه.", dw.name, edgeGapMm.roundToInt(), nearestSink.name),
                        descriptionEn = "Dishwasher is ${edgeGapMm.roundToInt()} mm away from the nearest sink (recommended ≤ 1200 mm for plumbing and ergonomic loading).",
                        recommendationAr = fmt(resolve, R.string.ergox_dw_rec, "ضع غسالة الصحون مجاورة مباشرة لوحدة الحوض (مسافة أقل من 120 سم)."),
                        measuredValueMm = edgeGapMm,
                        standardRangeLabel = "≤ 1200 mm",
                        affectedElementIds = listOf(dw.id, nearestSink.id),
                        markerPositionMm = midpointFloor(dw.position, nearestSink.position)
                    )
                )
            }
        }
    }

    /**
     * Evaluates vertical clearance between Range Hood and Cooktop/Oven counter.
     */
    private fun evaluateHoodClearance(
        elements: List<KitchenElement>,
        issues: MutableList<ErgonomicIssue>,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ) {
        val hoods = elements.filter { it.type == KitchenElementType.RANGE_HOOD_BOX }
        val stoves = elements.filter { it.type in PRIMARY_STOVE_TYPES }
        if (hoods.isEmpty() || stoves.isEmpty()) return

        for (hood in hoods) {
            val stove = stoves.minByOrNull { horizontalCenterDistanceMm(hood, it) } ?: continue
            val horizDist = horizontalCenterDistanceMm(hood, stove)
            if (horizDist <= 900f) {
                val counterTopY = if (stove.position.y > 400f) {
                    stove.position.y
                } else {
                    stove.position.y + stove.dimensions.y
                }
                val verticalGapMm = hood.position.y - counterTopY
                if (verticalGapMm < MIN_HOOD_ABOVE_COUNTER_MM || verticalGapMm > MAX_HOOD_ABOVE_COUNTER_MM) {
                    val gapCm = (verticalGapMm / 10f).roundToInt()
                    issues.add(
                        ErgonomicIssue(
                            id = "hood_height_${hood.id}_${stove.id}",
                            code = ErgonomicRuleCode.HOOD_CLEARANCE_HEIGHT,
                            severity = ValidationSeverity.INFO,
                            titleAr = fmt(resolve, R.string.ergox_hood_title_fmt, "ارتفاع الشفاط عن سطح الموقد غير قياسي (%1${'$'}d سم)", gapCm),
                            titleEn = "Range hood vertical clearance (${verticalGapMm.roundToInt()} mm) outside 600–880 mm",
                            descriptionAr = fmt(resolve, R.string.ergox_hood_desc_fmt, "المسافة الرأسية بين سطح الموقد وأسفل الشفاط تبلغ %1${'$'}d ملم (%2${'$'}d سم). الارتفاع القياسي للشفاط يتراوح بين 65 و 85 سم فوق سطح الطهي.", verticalGapMm.roundToInt(), gapCm),
                            descriptionEn = "Vertical distance between cooking surface and range hood is ${verticalGapMm.roundToInt()} mm (recommended 600–880 mm).",
                            recommendationAr = fmt(resolve, R.string.ergox_hood_rec, "اضبط ارتفاع الشفاط ليكون على ارتفاع 150 إلى 170 سم من الأرضية (65–85 سم فوق الرخامة)."),
                            measuredValueMm = verticalGapMm,
                            standardRangeLabel = "600 – 880 mm",
                            affectedElementIds = listOf(hood.id, stove.id),
                            markerPositionMm = Vector3(hood.position.x, 0f, hood.position.z)
                        )
                    )
                }
            }
        }
    }

    /**
     * Checks physical cabinet overlaps and room boundary breaches using [CollisionDetector].
     */
    private fun evaluatePhysicalCollisions(
        room: RoomStructure,
        elements: List<KitchenElement>,
        issues: MutableList<ErgonomicIssue>,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ) {
        val reportedCollisions = mutableSetOf<String>()

        for (elem in elements) {
            val result = CollisionDetector.checkCollision(elem, elements, room, toleranceMm = 5.0f)
            if (result.isOutOfBounds) {
                issues.add(
                    ErgonomicIssue(
                        id = "oob_${elem.id}",
                        code = ErgonomicRuleCode.ELEMENT_OVERLAP_COLLISION,
                        severity = ValidationSeverity.ERROR,
                        titleAr = fmt(resolve, R.string.ergox_oob_title_fmt, "تجاوز «%1${'$'}s» لحدود جدران الغرفة", elem.name),
                        titleEn = "${elem.name} exceeds room wall boundaries",
                        descriptionAr = fmt(resolve, R.string.ergox_oob_desc_fmt, "الوحدة «%1${'$'}s» تتجاوز أبعاد الغرفة (%2${'$'}d×%3${'$'}d ملم).", elem.name, room.widthMm.roundToInt(), room.depthMm.roundToInt()),
                        descriptionEn = "${elem.name} extends outside the room boundaries.",
                        recommendationAr = fmt(resolve, R.string.ergox_oob_rec, "اسحب الوحدة للداخل لتكون ضمن حدود الجدران الأربعة."),
                        measuredValueMm = 0f,
                        standardRangeLabel = fmt(resolve, R.string.ergox_oob_range, "Within Room Bounds"),
                        affectedElementIds = listOf(elem.id),
                        markerPositionMm = Vector3(elem.position.x, 0f, elem.position.z)
                    )
                )
            }

            for (otherId in result.collidingElementIds) {
                val other = elements.find { it.id == otherId } ?: continue
                if (isCountertopInsertOn(elem, other) || isCountertopInsertOn(other, elem)) continue

                val key = if (elem.id < otherId) "${elem.id}_$otherId" else "${otherId}_${elem.id}"
                if (reportedCollisions.add(key)) {
                    issues.add(
                        ErgonomicIssue(
                            id = "collision_$key",
                            code = ErgonomicRuleCode.ELEMENT_OVERLAP_COLLISION,
                            severity = ValidationSeverity.ERROR,
                            titleAr = fmt(resolve, R.string.ergox_collision_title_fmt, "تداخل هندسي بين «%1${'$'}s» و«%2${'$'}s»", elem.name, other.name),
                            titleEn = "Physical collision between ${elem.name} and ${other.name}",
                            descriptionAr = fmt(resolve, R.string.ergox_collision_desc_fmt, "يوجد تقاطع في الحيز الهندسي بين «%1${'$'}s» و«%2${'$'}s» يمنع التركيب الواقعي.", elem.name, other.name),
                            descriptionEn = "Bounding boxes of ${elem.name} and ${other.name} overlap.",
                            recommendationAr = fmt(resolve, R.string.ergox_collision_rec, "حرّك إحدى الوحدتين بمحاذاة الأخرى دون تداخل."),
                            measuredValueMm = 0f,
                            standardRangeLabel = fmt(resolve, R.string.ergox_collision_range, "0 mm overlap"),
                            affectedElementIds = listOf(elem.id, other.id),
                            markerPositionMm = midpointFloor(elem.position, other.position)
                        )
                    )
                }
            }
        }
    }

    /**
     * Determines whether an element type has front-opening doors, drawers, or pull-outs
     * that require front swing and user access clearance.
     */
    fun hasFrontOpeningDoors(type: KitchenElementType): Boolean {
        return when (type) {
            KitchenElementType.COOKTOP_INDUCTION,
            KitchenElementType.COOKTOP_GAS_90,
            KitchenElementType.RANGE_HOOD_BOX,
            KitchenElementType.WALL_OPEN_SHELF,
            KitchenElementType.TALL_NICHE_DISPLAY_COLUMN,
            KitchenElementType.CEILING_CHANDELIER_MODERN,
            KitchenElementType.CEILING_LINEAR_LED_PANEL -> false
            else -> true
        }
    }

    private fun isCountertopInsertOn(a: KitchenElement, b: KitchenElement): Boolean {
        val insertTypes = setOf(
            KitchenElementType.COOKTOP_INDUCTION,
            KitchenElementType.COOKTOP_GAS_90
        )
        return a.type in insertTypes || b.type in insertTypes
    }

    private fun horizontalCenterDistanceMm(a: KitchenElement, b: KitchenElement): Float {
        val dx = a.position.x - b.position.x
        val dz = a.position.z - b.position.z
        return hypot(dx, dz)
    }

    private fun horizontalEdgeGapMm(a: KitchenElement, b: KitchenElement): Float {
        val aabbA = a.getAABB()
        val aabbB = b.getAABB()
        val gapX = max(0f, max(aabbA.min.x - aabbB.max.x, aabbB.min.x - aabbA.max.x))
        val gapZ = max(0f, max(aabbA.min.z - aabbB.max.z, aabbB.min.z - aabbA.max.z))
        return hypot(gapX, gapZ)
    }

    private fun midpointFloor(a: Vector3, b: Vector3): Vector3 {
        return Vector3((a.x + b.x) * 0.5f, 0f, (a.z + b.z) * 0.5f)
    }

    /**
     * Computes the distance from [origin] along unit horizontal vector [dir] to the inner walls of [room].
     */
    // v1.15 — door-swing ARC interference (干涉检测, Kujiale/Sanweijia).
    // The corridor check above measures straight-line clearance in front
    // of a door, but a hinged leaf sweeps a quarter-disc of radius = leaf
    // width around its hinge. An obstacle that sits mostly outside the
    // front corridor (lateral overlap <= 80 mm, so the corridor check
    // ignores it) can still sit inside that disc and stop the door from
    // opening. This pass models the swept quarter-disc per hinge, and the
    // straight pull-out rectangle for drawer units (same blind spot).
    // Honest scope: wall hits need no separate check — for rectangular
    // rooms the opposing-wall distance in the corridor check already
    // covers them, and the disc never reaches a side wall (it stays
    // inside the cabinet's own width span).
    private val DROP_DOWN_DOOR_TYPES: Set<KitchenElementType> = setOf(
        KitchenElementType.DISHWASHER_INTEGRATED,
        KitchenElementType.BUILTIN_OVEN,
        KitchenElementType.BASE_UNDER_OVEN,
        KitchenElementType.TALL_OVEN_TOWER,
        KitchenElementType.WASHING_MACHINE_FRONT
    )

    private val CORNER_DOOR_TYPES: Set<KitchenElementType> = setOf(
        KitchenElementType.BASE_CORNER_L,
        KitchenElementType.BASE_MAGIC_CORNER,
        KitchenElementType.WALL_CORNER_L
    )

    private val DRAWER_ONLY_TYPES: Set<KitchenElementType> = setOf(
        KitchenElementType.BASE_2_DEEP_DRAWERS,
        KitchenElementType.BASE_3_DRAWERS,
        KitchenElementType.BASE_3_DRAWERS_90,
        KitchenElementType.BASE_4_DRAWERS,
        KitchenElementType.BASE_MICROWAVE_DRAWER_60,
        KitchenElementType.BASE_BOTTLE_RACK_15,
        KitchenElementType.BASE_NARROW_30_SPICE
    )

    /** How far a footprint must intrude into the swept disc / pull-out rectangle to count (kills grazing false positives at normal L-junctions). */
    private const val ARC_PENETRATION_MM = 25f

    /** A leaf that sweeps a horizontal quarter-disc while opening. */
    private fun isArcSwingDoor(type: KitchenElementType): Boolean {
        if (!hasFrontOpeningDoors(type)) return false
        if (type in DROP_DOWN_DOOR_TYPES) return false // drops down: no plan sweep
        if (type in CORNER_DOOR_TYPES) return false // diagonal / blind-corner leaf
        if (type in DRAWER_ONLY_TYPES) return false // slides straight out: see evaluateDrawerPullOuts
        return true
    }

    /** Width of one hinged leaf: full width, halved for two-leaf units. */
    private fun doorLeafWidthMm(elem: KitchenElement): Float {
        val leaves = when {
            elem.customDivisionsCount > 0 -> elem.customDivisionsCount
            elem.dimensions.x >= 750f -> 2
            else -> 1
        }
        return elem.dimensions.x / leaves.toFloat()
    }

    /** Full-extension travel of a base drawer (mm). */
    private fun drawerTravelMm(elem: KitchenElement): Float =
        min(elem.dimensions.z, 500f).coerceAtLeast(300f)

    private fun evaluateDoorSwingArcs(
        elements: List<KitchenElement>,
        issues: MutableList<ErgonomicIssue>,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ) {
        for (elem in elements) {
            if (!isArcSwingDoor(elem.type)) continue
            val obb = elem.getOBB()
            val leafR = doorLeafWidthMm(elem)
            if (leafR < 150f) continue
            // The swept disc is shrunk by ARC_PENETRATION_MM: a neighbour
            // whose corner merely grazes the arc (a normal L-junction) is
            // not a collision; only a real intrusion counts.
            val discR = leafR - ARC_PENETRATION_MM
            if (discR <= 0f) continue
            val frontNormal = obb.axisZ
            val frontCenter = obb.center + (frontNormal * obb.halfExtents.z)
            val elemBottomY = obb.center.y - obb.halfExtents.y
            val elemTopY = obb.center.y + obb.halfExtents.y
            val doorBandTopY = min(elemTopY, elemBottomY + 2050f)

            // Hinges: the two front corners; each sweeps toward the centre.
            val hinges = listOf(
                (frontCenter - (obb.axisX * obb.halfExtents.x)) to obb.axisX,
                (frontCenter + (obb.axisX * obb.halfExtents.x)) to -obb.axisX
            )

            for (other in elements) {
                if (other.id == elem.id) continue
                if (isCountertopInsertOn(other, elem)) continue
                if (other.type == KitchenElementType.CEILING_CHANDELIER_MODERN ||
                    other.type == KitchenElementType.CEILING_LINEAR_LED_PANEL ||
                    other.type == KitchenElementType.RANGE_HOOD_BOX
                ) continue
                // Elevated wall/bridge cabinets do not block floor base cabinets.
                if (elem.position.y < 500f && other.position.y >= 1350f) continue

                val otherOBB = other.getOBB()
                val otherBottomY = otherOBB.center.y - otherOBB.halfExtents.y
                val otherTopY = otherOBB.center.y + otherOBB.halfExtents.y
                val verticalOverlap = min(doorBandTopY, otherTopY) - max(elemBottomY, otherBottomY)
                if (verticalOverlap <= 120f) continue

                val corners = otherOBB.getBottomCorners()
                var nearestMm = Float.MAX_VALUE
                var hit = false
                for ((hinge, inward) in hinges) {
                    if (quarterDiscHitsRect(hinge, inward, frontNormal, discR, corners, otherOBB)) {
                        hit = true
                        nearestMm = min(nearestMm, distanceHingeToRect(hinge, corners))
                    }
                }
                if (!hit) continue
                val gapCm = (nearestMm / 10f).roundToInt()
                issues.add(
                    ErgonomicIssue(
                        id = "door_swing_arc_${elem.id}_${other.id}",
                        code = ErgonomicRuleCode.DOOR_SWING_ARC_COLLISION,
                        severity = ValidationSeverity.ERROR,
                        titleAr = fmt(resolve, R.string.ergox_swing_title_fmt, "باب «%1${'$'}s» يصطدم بـ«%2${'$'}s» أثناء الفتح", elem.name, other.name),
                        titleEn = "Door of ${elem.name} hits ${other.name} while opening",
                        descriptionAr = fmt(resolve, R.string.ergox_swing_desc_fmt, "ضلفة باب «%1${'$'}s» (عرض الضلفة %3${'$'}d ملم) تجتاح قوساً يصطدم بـ«%2${'$'}s» — أقرب نقطة على بعد %4${'$'}d ملم (%5${'$'}d سم) من المفصلة. انقل العائق الجانبي أو بدّل جهة المفصلة.", elem.name, other.name, leafR.roundToInt(), nearestMm.roundToInt(), gapCm),
                        descriptionEn = "The door leaf of ${elem.name} (leaf ${leafR.roundToInt()} mm) sweeps an arc that hits ${other.name} (${nearestMm.roundToInt()} mm from the hinge).",
                        recommendationAr = fmt(resolve, R.string.ergox_swing_rec_fmt, "أبعد «%1${'$'}s» عن مسار قوس الباب، أو انقل «%2${'$'}s» بعيداً عن العائق الجانبي.", other.name, elem.name),
                        measuredValueMm = nearestMm,
                        standardRangeLabel = fmt(resolve, R.string.ergox_swing_range_fmt, "خلوص ≥ %1${'$'}d mm من المفصلة", leafR.roundToInt()),
                        affectedElementIds = listOf(elem.id, other.id),
                        markerPositionMm = Vector3(frontCenter.x, 0f, frontCenter.z)
                    )
                )
            }
        }
    }

    private fun evaluateDrawerPullOuts(
        elements: List<KitchenElement>,
        issues: MutableList<ErgonomicIssue>,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ) {
        for (elem in elements) {
            if (elem.type !in DRAWER_ONLY_TYPES) continue
            val obb = elem.getOBB()
            val travel = drawerTravelMm(elem)
            val frontNormal = obb.axisZ
            val frontCenter = obb.center + (frontNormal * obb.halfExtents.z)
            val elemBottomY = obb.center.y - obb.halfExtents.y
            val elemTopY = obb.center.y + obb.halfExtents.y

            for (other in elements) {
                if (other.id == elem.id) continue
                if (isCountertopInsertOn(other, elem)) continue
                if (other.type == KitchenElementType.CEILING_CHANDELIER_MODERN ||
                    other.type == KitchenElementType.CEILING_LINEAR_LED_PANEL ||
                    other.type == KitchenElementType.RANGE_HOOD_BOX
                ) continue
                if (elem.position.y < 500f && other.position.y >= 1350f) continue

                val otherOBB = other.getOBB()
                val otherBottomY = otherOBB.center.y - otherOBB.halfExtents.y
                val otherTopY = otherOBB.center.y + otherOBB.halfExtents.y
                val verticalOverlap = min(elemTopY, otherTopY) - max(elemBottomY, otherBottomY)
                if (verticalOverlap <= 120f) continue

                // Project the other's footprint into elem's local frame:
                // the pull-out zone is x in [-hx, hx], z in [hz, hz + travel].
                var otherMinLocalX = Float.MAX_VALUE
                var otherMaxLocalX = -Float.MAX_VALUE
                var otherMinLocalZ = Float.MAX_VALUE
                var otherMaxLocalZ = -Float.MAX_VALUE
                for (corner in otherOBB.getBottomCorners()) {
                    val rel = corner - obb.center
                    val lx = rel.dot(obb.axisX)
                    val lz = rel.dot(obb.axisZ)
                    otherMinLocalX = min(otherMinLocalX, lx)
                    otherMaxLocalX = max(otherMaxLocalX, lx)
                    otherMinLocalZ = min(otherMinLocalZ, lz)
                    otherMaxLocalZ = max(otherMaxLocalZ, lz)
                }
                val overlapX = min(otherMaxLocalX, obb.halfExtents.x) - max(otherMinLocalX, -obb.halfExtents.x)
                val overlapZ = min(otherMaxLocalZ, obb.halfExtents.z + travel) - max(otherMinLocalZ, obb.halfExtents.z)
                if (overlapX < ARC_PENETRATION_MM || overlapZ < ARC_PENETRATION_MM) continue

                val forwardGapMm = max(0f, otherMinLocalZ - obb.halfExtents.z)
                val gapCm = (forwardGapMm / 10f).roundToInt()
                issues.add(
                    ErgonomicIssue(
                        id = "drawer_pullout_${elem.id}_${other.id}",
                        code = ErgonomicRuleCode.DRAWER_PULL_OUT_BLOCKED,
                        severity = ValidationSeverity.ERROR,
                        titleAr = fmt(resolve, R.string.ergox_drawer_title_fmt, "درج «%1${'$'}s» يصطدم بـ«%2${'$'}s» أثناء السحب", elem.name, other.name),
                        titleEn = "Drawer of ${elem.name} hits ${other.name} while pulling out",
                        descriptionAr = fmt(resolve, R.string.ergox_drawer_desc_fmt, "مسار سحب درج «%1${'$'}s» (سحب %3${'$'}d ملم) مسدود بـ«%2${'$'}s» على بعد %4${'$'}d ملم (%5${'$'}d سم) من الواجهة. أبعد العائق من أمام الدرج.", elem.name, other.name, travel.roundToInt(), forwardGapMm.roundToInt(), gapCm),
                        descriptionEn = "The pull-out path of the ${elem.name} drawer (${travel.roundToInt()} mm travel) is blocked by ${other.name} (${forwardGapMm.roundToInt()} mm from the front).",
                        recommendationAr = fmt(resolve, R.string.ergox_drawer_rec_fmt, "أبعد «%1${'$'}s» من أمام «%2${'$'}s» ليفتح الدرج كاملاً، أو انقل وحدة الأدراج.", other.name, elem.name),
                        measuredValueMm = forwardGapMm,
                        standardRangeLabel = fmt(resolve, R.string.ergox_drawer_range_fmt, "سحب حر %1${'$'}d mm", travel.roundToInt()),
                        affectedElementIds = listOf(elem.id, other.id),
                        markerPositionMm = Vector3(frontCenter.x, 0f, frontCenter.z)
                    )
                )
            }
        }
    }

    /**
     * Does the quarter-disc swept by a door leaf (centre [hinge], radius
     * [radius], between the inward lateral direction and the forward
     * direction) intersect the plan footprint of [otherOBB] (its 4 bottom
     * [corners])? True when a corner lies inside the sector disc, a
     * footprint edge crosses the arc, or an arc endpoint lies inside the
     * rectangle.
     */
    private fun quarterDiscHitsRect(
        hinge: Vector3,
        inward: Vector3,
        forward: Vector3,
        radius: Float,
        corners: List<Vector3>,
        otherOBB: OBB
    ): Boolean {
        val r2 = radius * radius
        for (c in corners) {
            val rel = c - hinge
            val u = rel.dot(inward)
            val v = rel.dot(forward)
            if (u >= 0f && v >= 0f && u * u + v * v <= r2) return true
        }
        for (i in corners.indices) {
            val a = corners[i]
            val b = corners[(i + 1) % corners.size]
            if (segmentCrossesArc(hinge, a, b, radius, inward, forward)) return true
        }
        val endClosed = hinge + (inward * radius)
        val endOpen = hinge + (forward * radius)
        if (pointInObbPlan(endClosed, otherOBB, 0f)) return true
        if (pointInObbPlan(endOpen, otherOBB, 0f)) return true
        return false
    }

    /** True when segment AB crosses the circle of [radius] around [hinge] at a point inside the swept sector. */
    private fun segmentCrossesArc(
        hinge: Vector3,
        a: Vector3,
        b: Vector3,
        radius: Float,
        inward: Vector3,
        forward: Vector3
    ): Boolean {
        val d = b - a
        val f = a - hinge
        val aa = d.dot(d)
        if (aa < 1e-6f) return false
        val bb = 2f * f.dot(d)
        val cc = f.dot(f) - radius * radius
        var disc = bb * bb - 4f * aa * cc
        if (disc < 0f) return false
        disc = sqrt(disc)
        val t1 = (-bb - disc) / (2f * aa)
        val t2 = (-bb + disc) / (2f * aa)
        for (t in listOf(t1, t2)) {
            if (t < 0f || t > 1f) continue
            val p = a + (d * t)
            val rel = p - hinge
            if (rel.dot(inward) >= 0f && rel.dot(forward) >= 0f) return true
        }
        return false
    }

    /** Plan (X/Z) point-in-OBB test. */
    private fun pointInObbPlan(p: Vector3, obb: OBB, toleranceMm: Float): Boolean {
        val rel = p - obb.center
        return abs(rel.dot(obb.axisX)) <= obb.halfExtents.x + toleranceMm &&
            abs(rel.dot(obb.axisZ)) <= obb.halfExtents.z + toleranceMm
    }

    /** Shortest plan distance from [hinge] to a footprint given by its 4 [corners]. */
    private fun distanceHingeToRect(hinge: Vector3, corners: List<Vector3>): Float {
        var best = Float.MAX_VALUE
        for (c in corners) {
            val rel = c - hinge
            best = min(best, sqrt(rel.x * rel.x + rel.z * rel.z))
        }
        for (i in corners.indices) {
            val a = corners[i]
            val b = corners[(i + 1) % corners.size]
            best = min(best, distancePointToSegmentPlan(hinge, a, b))
        }
        return best
    }

    private fun distancePointToSegmentPlan(p: Vector3, a: Vector3, b: Vector3): Float {
        val abx = b.x - a.x
        val abz = b.z - a.z
        val len2 = abx * abx + abz * abz
        if (len2 < 1e-6f) {
            val dx = p.x - a.x
            val dz = p.z - a.z
            return sqrt(dx * dx + dz * dz)
        }
        var t = ((p.x - a.x) * abx + (p.z - a.z) * abz) / len2
        t = t.coerceIn(0f, 1f)
        val dx = p.x - (a.x + abx * t)
        val dz = p.z - (a.z + abz * t)
        return sqrt(dx * dx + dz * dz)
    }

    private fun distanceToWallAlongRay(origin: Vector3, dir: Vector3, room: RoomStructure): Float {
        var minT = Float.MAX_VALUE
        if (dir.x > 1e-4f) {
            val tEast = (room.widthMm - origin.x) / dir.x
            if (tEast >= -50f) minT = min(minT, max(0f, tEast))
        } else if (dir.x < -1e-4f) {
            val tWest = (0f - origin.x) / dir.x
            if (tWest >= -50f) minT = min(minT, max(0f, tWest))
        }

        if (dir.z > 1e-4f) {
            val tSouth = (room.depthMm - origin.z) / dir.z
            if (tSouth >= -50f) minT = min(minT, max(0f, tSouth))
        } else if (dir.z < -1e-4f) {
            val tNorth = (0f - origin.z) / dir.z
            if (tNorth >= -50f) minT = min(minT, max(0f, tNorth))
        }

        return if (minT == Float.MAX_VALUE) max(room.widthMm, room.depthMm) else minT
    }
}
