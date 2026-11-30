package com.example.core.geometry

import androidx.annotation.StringRes
import com.example.R
import com.example.core.math.MathUtils
import com.example.core.math.Vector3
import com.example.domain.model.ElementCategory
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import com.example.domain.model.LayerType
import com.example.domain.model.MaterialFinish
import com.example.domain.model.RoomStructure
import com.example.domain.model.WallSide
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * High-precision 1mm CAD Automatic Cabinet Filler & Spacer Engine.
 * Given a user-defined wall length (in mm), analyzes existing cabinets along the selected wall
 * and fills the remaining gap with customizable filler strips (شرائح فيلر) or spacers (فواصل)
 * quantized strictly to the 1mm snapping geometry.
 */
object AutomaticFillerEngine {

    /**
     * Optional locale-aware resolver helper (Phase E Batch 12): resolves a
     * string resource when a resolver is supplied, else formats the Arabic
     * fallback literal (the dialog passes a resolver).
     */
    private fun fillFmt(
        resolve: ((Int, Array<out Any>) -> String)?,
        @StringRes resId: Int,
        fallback: String,
        vararg args: Any
    ): String =
        resolve?.invoke(resId, args) ?: String.format(java.util.Locale.US, fallback, *args)

    enum class FillerTargetTier(val titleAr: String, val titleRes: Int, val subtitleAr: String, val subtitleRes: Int) {
        BASE_ROW("الخزائن السفلية (Base)", R.string.fill_tier_base, "ملء فراغات الصف السفلي والأبراج", R.string.fill_tier_base_sub),
        UPPER_WALL_ROW("الخزائن العلوية (Wall)", R.string.fill_tier_upper, "ملء فراغات الصف العلوي الجداري", R.string.fill_tier_upper_sub),
        TOP_BRIDGE_ROW("خزائن التاج (Bridge)", R.string.fill_tier_bridge, "ملء فراغات خزائن التاج العلوية", R.string.fill_tier_bridge_sub),
        ALL_TIERS("جميع المستويات (سفلي + علوي)", R.string.fill_tier_all, "ملء الفراغات تلقائياً لكل صفوف الجدار", R.string.fill_tier_all_sub)
    }

    enum class FillerDistributionStrategy(val titleAr: String, val titleRes: Int, val descriptionAr: String, val descriptionRes: Int) {
        SYMMETRIC_BOTH_ENDS(
            "فيلر متماثل بالطرفين (يمين + يسار)",
            R.string.fill_strat_sym,
            "توسيط الخزائن متلاصقة (0 مم) ووضع شريحتي فيلر متساويتين في بداية ونهاية الجدار بدقة 1 مم",
            R.string.fill_strat_sym_desc
        ),
        LEFT_START_WALL_END(
            "شريحة فيلر في بداية الجدار (اليسار/الشمال)",
            R.string.fill_strat_left,
            "رصّ الخزائن حتى نهاية الجدار ووضع كامل المساحة المتبقية كشريحة فيلر في البداية",
            R.string.fill_strat_left_desc
        ),
        RIGHT_END_WALL_END(
            "شريحة فيلر في نهاية الجدار (اليمين/الجنوب)",
            R.string.fill_strat_right,
            "رصّ الخزائن من نقطة الصفر (0 مم) ووضع كامل المساحة المتبقية كشريحة فيلر في النهاية",
            R.string.fill_strat_right_desc
        ),
        FILL_INTERNAL_GAPS(
            "سد الفراغات الحالية في أماكنها",
            R.string.fill_strat_internal,
            "الحفاظ على أماكن الخزائن الحالية وسد أي فراغ بينها أو عند أطراف الجدار بشرائح فيلر مفصلة",
            R.string.fill_strat_internal_desc
        ),
        EVEN_SPACERS_BETWEEN_CABINETS(
            "فواصل متساوية بين الخزائن (Spacers)",
            R.string.fill_strat_spacers,
            "توزيع المسافة المتبقية كفواصل متساوية بين الخزائن والأطراف بدقة 1 مم",
            R.string.fill_strat_spacers_desc
        )
    }

    data class FillerRequestConfig(
        val wallSide: WallSide = WallSide.NORTH,
        val userWallLengthMm: Float = 4000f,
        val targetTier: FillerTargetTier = FillerTargetTier.BASE_ROW,
        val strategy: FillerDistributionStrategy = FillerDistributionStrategy.SYMMETRIC_BOTH_ENDS,
        val minFillerWidthMm: Float = 10f,
        val maxSingleFillerWidthMm: Float = 600f,
        val splitWideGapsIntoModularStrips: Boolean = false,
        val flushWithCabinetFront: Boolean = true,
        val recessDepthOffsetMm: Float = 20f,
        val includeCountertopOnBaseFiller: Boolean = true,
        val customMaterial: MaterialFinish? = null,
        val alsoUpdateRoomWallLength: Boolean = false
    )

    data class WallSegmentPreviewItem(
        val id: String,
        val label: String,
        val startOffsetMm: Float,
        val endOffsetMm: Float,
        val widthMm: Float,
        val heightMm: Float,
        val depthMm: Float,
        val elevationY: Float,
        val isFillerStrip: Boolean,
        val colorHex: Long
    )

    data class WallTierFillerAnalysis(
        val tier: FillerTargetTier,
        val wallSide: WallSide,
        val userWallLengthMm: Float,
        val cabinetCount: Int,
        val totalCabinetsWidthMm: Float,
        val remainingGapMm: Float,
        val generatedFillersCount: Int,
        val generatedFillerWidthsMm: List<Float>,
        val segments: List<WallSegmentPreviewItem>,
        val isOverfilled: Boolean,
        val statusMessageAr: String
    )

    data class FillerLayoutResult(
        val updatedElements: List<KitchenElement>,
        val addedFillers: List<KitchenElement>,
        val removedOldFillersCount: Int,
        val repositionedCabinetIds: Set<String>,
        val tierAnalyses: List<WallTierFillerAnalysis>,
        val totalGapFilledMm: Float,
        val summaryAr: String
    )

    /**
     * Checks if an element is a previously generated or catalog filler strip.
     */
    fun isFillerElement(element: KitchenElement): Boolean {
        // Slice 4: the name checks are gone — a filler is a filler by
        // TYPE (or by its generated "filler_…" id), so renaming a plain
        // cabinet to contain "فيلر" no longer makes the engine delete it.
        return element.type.isFillerStrip ||
            element.id.startsWith("filler_")
    }

    /**
     * Determines whether an element is mounted along the given [wallSide] within a generous proximity window.
     */
    fun isElementOnWall(
        element: KitchenElement,
        wallSide: WallSide,
        room: RoomStructure,
        maxWallDistanceMm: Float = 360f
    ): Boolean {
        if (!element.isVisible) return false
        if (element.type.category == ElementCategory.ISLAND_AND_SURFACE) return false

        val aabb = element.getAABB()
        return when (wallSide) {
            WallSide.NORTH -> aabb.min.z <= maxWallDistanceMm
            WallSide.SOUTH -> (room.depthMm - aabb.max.z) <= maxWallDistanceMm
            WallSide.WEST -> aabb.min.x <= maxWallDistanceMm
            WallSide.EAST -> (room.widthMm - aabb.max.x) <= maxWallDistanceMm
        }
    }

    /**
     * Determines if an element belongs to a specific vertical tier.
     */
    fun matchesSingleTier(element: KitchenElement, singleTier: FillerTargetTier): Boolean {
        return when (singleTier) {
            FillerTargetTier.BASE_ROW -> {
                element.type.category == ElementCategory.BASE_CABINET ||
                    element.type.category == ElementCategory.TALL_UNIT ||
                    (element.type.category == ElementCategory.APPLIANCE && element.position.y < 400f)
            }
            FillerTargetTier.UPPER_WALL_ROW -> {
                element.type.category == ElementCategory.WALL_CABINET ||
                    (element.type.category == ElementCategory.APPLIANCE && element.position.y in 1100f..1950f)
            }
            FillerTargetTier.TOP_BRIDGE_ROW -> {
                element.type.category == ElementCategory.BRIDGE_CABINET ||
                    element.position.y >= 1950f
            }
            FillerTargetTier.ALL_TIERS -> true
        }
    }

    /**
     * Computes the full automatic filler layout and 1mm-snapped preview for [config].
     */
    fun computeFillerLayout(
        elements: List<KitchenElement>,
        room: RoomStructure,
        config: FillerRequestConfig,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ): FillerLayoutResult {
        val targetWallLengthMm = MathUtils.roundToMillimeter(config.userWallLengthMm.coerceIn(400f, 15000f))
        val minStripMm = MathUtils.roundToMillimeter(config.minFillerWidthMm.coerceIn(1f, 300f))
        val maxSingleStripMm = MathUtils.roundToMillimeter(config.maxSingleFillerWidthMm.coerceIn(50f, 2400f))

        val tiersToProcess = if (config.targetTier == FillerTargetTier.ALL_TIERS) {
            listOf(FillerTargetTier.BASE_ROW, FillerTargetTier.UPPER_WALL_ROW, FillerTargetTier.TOP_BRIDGE_ROW)
        } else {
            listOf(config.targetTier)
        }

        // Remove any previous filler strips on the same wall and target tiers so re-applying is clean and idempotent
        val removedOldFillers = elements.filter { elem ->
            isFillerElement(elem) &&
                isElementOnWall(elem, config.wallSide, room) &&
                tiersToProcess.any { tier -> matchesSingleTier(elem, tier) }
        }
        val removedIds = removedOldFillers.map { it.id }.toSet()

        val workingElements = elements
            .filter { it.id !in removedIds }
            .toMutableList()

        val allAddedFillers = mutableListOf<KitchenElement>()
        val repositionedIds = mutableSetOf<String>()
        val tierAnalyses = mutableListOf<WallTierFillerAnalysis>()

        for (tier in tiersToProcess) {
            val wallCabinetsInTier = workingElements.filter { elem ->
                !elem.isLocked &&
                    isElementOnWall(elem, config.wallSide, room) &&
                    matchesSingleTier(elem, tier)
            }

            if (wallCabinetsInTier.isEmpty() && config.targetTier == FillerTargetTier.ALL_TIERS && tier == FillerTargetTier.TOP_BRIDGE_ROW) {
                continue
            }

            val tierResult = computeSingleTierFillers(
                tier = tier,
                wallCabinets = wallCabinetsInTier,
                room = room,
                targetWallLengthMm = targetWallLengthMm,
                minStripMm = minStripMm,
                maxSingleStripMm = maxSingleStripMm,
                config = config,
                resolve = resolve
            )

            // Update repositioned cabinets in workingElements
            tierResult.repositionedCabinets.forEach { updatedCab ->
                val idx = workingElements.indexOfFirst { it.id == updatedCab.id }
                if (idx != -1) {
                    if (workingElements[idx].position != updatedCab.position ||
                        workingElements[idx].rotationY != updatedCab.rotationY
                    ) {
                        repositionedIds.add(updatedCab.id)
                    }
                    workingElements[idx] = updatedCab
                }
            }

            allAddedFillers.addAll(tierResult.generatedFillers)
            tierAnalyses.add(tierResult.analysis)
        }

        val finalElements = workingElements + allAddedFillers
        val totalGapFilled = allAddedFillers.sumOf { it.dimensions.x.toDouble() }.toFloat()

        val summaryAr = if (allAddedFillers.isNotEmpty()) {
            val widthsText = allAddedFillers.joinToString(" + ") { fillFmt(resolve, R.string.fill_width_mm_fmt, "%1${'$'}d مم", it.dimensions.x.roundToInt()) }
            fillFmt(resolve, R.string.fill_summary_generated_fmt, "✅ تم توليد %1${'$'}d شريحة فيلر/فاصل (%2${'$'}s) لتغطية طول الجدار (%3${'$'}d مم) بدقة 1 مم", allAddedFillers.size, widthsText, targetWallLengthMm.roundToInt())
        } else {
            val primaryAnalysis = tierAnalyses.firstOrNull()
            primaryAnalysis?.statusMessageAr ?: fillFmt(resolve, R.string.fill_no_gaps, "لا توجد فراغات متبقية تتطلب شرائح فيلر على هذا الجدار")
        }

        return FillerLayoutResult(
            updatedElements = finalElements,
            addedFillers = allAddedFillers,
            removedOldFillersCount = removedOldFillers.size,
            repositionedCabinetIds = repositionedIds,
            tierAnalyses = tierAnalyses,
            totalGapFilledMm = MathUtils.roundToMillimeter(totalGapFilled),
            summaryAr = summaryAr
        )
    }

    private data class SingleTierComputation(
        val repositionedCabinets: List<KitchenElement>,
        val generatedFillers: List<KitchenElement>,
        val analysis: WallTierFillerAnalysis
    )

    private data class CabinetSpanAlongWall(
        val element: KitchenElement,
        val startMm: Float,
        val endMm: Float,
        val spanWidthMm: Float,
        val depthFromWallMm: Float
    )

    private fun computeSingleTierFillers(
        tier: FillerTargetTier,
        wallCabinets: List<KitchenElement>,
        room: RoomStructure,
        targetWallLengthMm: Float,
        minStripMm: Float,
        maxSingleStripMm: Float,
        config: FillerRequestConfig,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ): SingleTierComputation {
        val isHorizontalWall = config.wallSide == WallSide.NORTH || config.wallSide == WallSide.SOUTH
        val wallAlignedRotation = when (config.wallSide) {
            WallSide.NORTH -> 0f
            WallSide.SOUTH -> 180f
            WallSide.WEST -> 90f
            WallSide.EAST -> 270f
        }

        // Sort cabinets along the wall axis (X for North/South, Z for West/East)
        val sortedSpans = wallCabinets.map { elem ->
            val aabb = elem.getAABB()
            val (effW, effD) = CollisionDetector.getEffectiveFootprint(elem)
            val startCoord = if (isHorizontalWall) aabb.min.x else aabb.min.z
            val endCoord = if (isHorizontalWall) aabb.max.x else aabb.max.z
            val spanW = MathUtils.roundToMillimeter(if (isHorizontalWall) effW else effD)
            val depthD = MathUtils.roundToMillimeter(if (isHorizontalWall) effD else effW)
            CabinetSpanAlongWall(
                element = elem,
                startMm = MathUtils.roundToMillimeter(startCoord),
                endMm = MathUtils.roundToMillimeter(endCoord),
                spanWidthMm = spanW,
                depthFromWallMm = depthD
            )
        }.sortedBy { it.startMm }

        val totalCabinetsWidthMm = MathUtils.roundToMillimeter(
            sortedSpans.sumOf { it.spanWidthMm.toDouble() }.toFloat()
        )
        val rawRemainingGapMm = MathUtils.roundToMillimeter(targetWallLengthMm - totalCabinetsWidthMm)

        // Determine reference height, depth, elevation, and material for generated filler strips in this tier
        val referenceCab = sortedSpans.firstOrNull()?.element
        val defaultFillerType = when (tier) {
            FillerTargetTier.BASE_ROW -> KitchenElementType.BASE_FILLER_STRIP
            FillerTargetTier.UPPER_WALL_ROW -> KitchenElementType.WALL_FILLER_STRIP
            FillerTargetTier.TOP_BRIDGE_ROW -> KitchenElementType.WALL_FILLER_STRIP
            FillerTargetTier.ALL_TIERS -> KitchenElementType.BASE_FILLER_STRIP
        }

        val fillerHeightMm = MathUtils.roundToMillimeter(
            referenceCab?.dimensions?.y ?: when (tier) {
                FillerTargetTier.BASE_ROW -> 850f
                FillerTargetTier.UPPER_WALL_ROW -> 720f
                FillerTargetTier.TOP_BRIDGE_ROW -> 500f
                FillerTargetTier.ALL_TIERS -> 850f
            }
        )

        val baseCabinetDepthMm = referenceCab?.let { cab ->
            val (effW, effD) = CollisionDetector.getEffectiveFootprint(cab)
            if (isHorizontalWall) effD else effW
        } ?: when (tier) {
            FillerTargetTier.BASE_ROW -> 600f
            FillerTargetTier.UPPER_WALL_ROW -> 350f
            FillerTargetTier.TOP_BRIDGE_ROW -> 580f
            FillerTargetTier.ALL_TIERS -> 600f
        }

        val fillerDepthMm = MathUtils.roundToMillimeter(
            if (config.flushWithCabinetFront) {
                baseCabinetDepthMm
            } else {
                (baseCabinetDepthMm - config.recessDepthOffsetMm).coerceAtLeast(100f)
            }
        )

        val fillerElevationY = MathUtils.roundToMillimeter(
            referenceCab?.position?.y ?: when (tier) {
                FillerTargetTier.BASE_ROW -> 0f
                FillerTargetTier.UPPER_WALL_ROW -> 1450f
                FillerTargetTier.TOP_BRIDGE_ROW -> 2170f
                FillerTargetTier.ALL_TIERS -> 0f
            }
        )

        val fillerMaterial = config.customMaterial
            ?: referenceCab?.material
            ?: MaterialFinish.WHITE_HIGH_GLOSS

        val fillerCountertop = if (tier == FillerTargetTier.BASE_ROW && config.includeCountertopOnBaseFiller) {
            referenceCab?.countertopMaterial ?: MaterialFinish.CARRARA_MARBLE
        } else null

        // Helper to place a cabinet at [startOffsetMm..startOffsetMm + spanW] flush against [config.wallSide]
        fun placeCabinetAtOffset(span: CabinetSpanAlongWall, newStartOffsetMm: Float): KitchenElement {
            val snappedStart = MathUtils.roundToMillimeter(newStartOffsetMm)
            val halfSpan = span.spanWidthMm * 0.5f
            val halfDepth = span.depthFromWallMm * 0.5f
            val centerAlongWall = MathUtils.roundToMillimeter(snappedStart + halfSpan)

            val newPos = when (config.wallSide) {
                WallSide.NORTH -> Vector3(centerAlongWall, span.element.position.y, halfDepth)
                WallSide.SOUTH -> Vector3(centerAlongWall, span.element.position.y, room.depthMm - halfDepth)
                WallSide.WEST -> Vector3(halfDepth, span.element.position.y, centerAlongWall)
                WallSide.EAST -> Vector3(room.widthMm - halfDepth, span.element.position.y, centerAlongWall)
            }.roundTo1mm()

            return span.element.copy(position = newPos)
        }

        // Helper to create one or more filler strips spanning [gapStartMm..gapEndMm]
        val generatedFillers = mutableListOf<KitchenElement>()
        val previewSegments = mutableListOf<WallSegmentPreviewItem>()

        fun addFillerSpan(gapStartMm: Float, gapWidthMm: Float, labelPrefix: String) {
            val roundedGap = MathUtils.roundToMillimeter(gapWidthMm)
            if (roundedGap < minStripMm) return

            // Split into modular pieces if requested and gap exceeds maxSingleStripMm
            val stripWidths = mutableListOf<Float>()
            if (config.splitWideGapsIntoModularStrips && roundedGap > maxSingleStripMm) {
                val count = kotlin.math.ceil(roundedGap / maxSingleStripMm).toInt().coerceAtLeast(1)
                val baseW = (roundedGap.roundToInt() / count).toFloat()
                var remainder = roundedGap.roundToInt() - (baseW.roundToInt() * count)
                for (i in 0 until count) {
                    val extra = if (remainder > 0) {
                        remainder -= 1
                        1f
                    } else 0f
                    stripWidths.add(baseW + extra)
                }
            } else {
                stripWidths.add(roundedGap)
            }

            var cursorMm = MathUtils.roundToMillimeter(gapStartMm)
            stripWidths.forEachIndexed { idx, wMm ->
                val stripW = MathUtils.roundToMillimeter(wMm)
                val halfW = stripW * 0.5f
                val halfD = fillerDepthMm * 0.5f
                val centerAlongWall = MathUtils.roundToMillimeter(cursorMm + halfW)

                val pos = when (config.wallSide) {
                    WallSide.NORTH -> Vector3(centerAlongWall, fillerElevationY, halfD)
                    WallSide.SOUTH -> Vector3(centerAlongWall, fillerElevationY, room.depthMm - halfD)
                    WallSide.WEST -> Vector3(halfD, fillerElevationY, centerAlongWall)
                    WallSide.EAST -> Vector3(room.widthMm - halfD, fillerElevationY, centerAlongWall)
                }.roundTo1mm()

                val stripIndexLabel = if (stripWidths.size > 1) " #${idx + 1}" else ""
                val fillerName = fillFmt(resolve, R.string.fill_name_fmt, "%1${'$'}s (%2${'$'}d مم)%3${'$'}s", labelPrefix, stripW.roundToInt(), stripIndexLabel)
                val fillerElem = KitchenElement(
                    id = "filler_${UUID.randomUUID().toString().take(8)}",
                    name = fillerName,
                    type = defaultFillerType,
                    layer = if (tier == FillerTargetTier.UPPER_WALL_ROW || tier == FillerTargetTier.TOP_BRIDGE_ROW) {
                        LayerType.WALL_CABINETS
                    } else {
                        LayerType.BASE_CABINETS
                    },
                    position = pos,
                    rotationY = wallAlignedRotation,
                    dimensions = Vector3(stripW, fillerHeightMm, fillerDepthMm).roundTo1mm(),
                    material = fillerMaterial,
                    countertopMaterial = fillerCountertop,
                    hasBackPanel = true
                )
                generatedFillers.add(fillerElem)
                previewSegments.add(
                    WallSegmentPreviewItem(
                        id = fillerElem.id,
                        label = fillFmt(resolve, R.string.fill_strip_label_fmt, "فيلر %1${'$'}dمم", stripW.roundToInt()),
                        startOffsetMm = cursorMm,
                        endOffsetMm = MathUtils.roundToMillimeter(cursorMm + stripW),
                        widthMm = stripW,
                        heightMm = fillerHeightMm,
                        depthMm = fillerDepthMm,
                        elevationY = fillerElevationY,
                        isFillerStrip = true,
                        colorHex = 0xFFF59E0B
                    )
                )
                cursorMm = MathUtils.roundToMillimeter(cursorMm + stripW)
            }
        }

        val repositionedCabinets = mutableListOf<KitchenElement>()

        if (rawRemainingGapMm < 0f && config.strategy != FillerDistributionStrategy.FILL_INTERNAL_GAPS) {
            // Overfilled wall: keep cabinets as-is and report overfill
            sortedSpans.forEach { span ->
                repositionedCabinets.add(span.element)
                previewSegments.add(
                    WallSegmentPreviewItem(
                        id = span.element.id,
                        label = fillFmt(resolve, R.string.fill_span_label_fmt, "%1${'$'}s (%2${'$'}dمم)", span.element.name, span.spanWidthMm.roundToInt()),
                        startOffsetMm = span.startMm,
                        endOffsetMm = span.endMm,
                        widthMm = span.spanWidthMm,
                        heightMm = span.element.dimensions.y,
                        depthMm = span.depthFromWallMm,
                        elevationY = span.element.position.y,
                        isFillerStrip = false,
                        colorHex = span.element.material.colorHex
                    )
                )
            }
            val overMm = abs(rawRemainingGapMm).roundToInt()
            return SingleTierComputation(
                repositionedCabinets = repositionedCabinets,
                generatedFillers = emptyList(),
                analysis = WallTierFillerAnalysis(
                    tier = tier,
                    wallSide = config.wallSide,
                    userWallLengthMm = targetWallLengthMm,
                    cabinetCount = sortedSpans.size,
                    totalCabinetsWidthMm = totalCabinetsWidthMm,
                    remainingGapMm = rawRemainingGapMm,
                    generatedFillersCount = 0,
                    generatedFillerWidthsMm = emptyList(),
                    segments = previewSegments.sortedBy { it.startOffsetMm },
                    isOverfilled = true,
                    statusMessageAr = fillFmt(resolve, R.string.fill_overfilled_fmt, "⚠️ مجموع عرض الخزائن (%1${'$'}d مم) يتجاوز طول الجدار المحدد (%2${'$'}d مم) بمقدار %3${'$'}d مم", totalCabinetsWidthMm.roundToInt(), targetWallLengthMm.roundToInt(), overMm)
                )
            )
        }

        if (sortedSpans.isEmpty()) {
            // No cabinets on this wall/tier yet: generate a single or modular filler only if user wants to see the wall span
            val msg = fillFmt(resolve, R.string.fill_no_cabinets_fmt, "لا توجد خزائن حالية في «%1${'$'}s» على %2${'$'}s", resolve?.invoke(tier.titleRes, emptyArray<Any>()) ?: tier.titleAr, config.wallSide.title)
            return SingleTierComputation(
                repositionedCabinets = emptyList(),
                generatedFillers = emptyList(),
                analysis = WallTierFillerAnalysis(
                    tier = tier,
                    wallSide = config.wallSide,
                    userWallLengthMm = targetWallLengthMm,
                    cabinetCount = 0,
                    totalCabinetsWidthMm = 0f,
                    remainingGapMm = targetWallLengthMm,
                    generatedFillersCount = 0,
                    generatedFillerWidthsMm = emptyList(),
                    segments = emptyList(),
                    isOverfilled = false,
                    statusMessageAr = msg
                )
            )
        }

        when (config.strategy) {
            FillerDistributionStrategy.SYMMETRIC_BOTH_ENDS -> {
                val totalGapInt = rawRemainingGapMm.roundToInt().coerceAtLeast(0)
                val leftGapMm = (totalGapInt / 2).toFloat()
                val rightGapMm = (totalGapInt - leftGapMm.roundToInt()).toFloat()

                var cursorMm = 0f
                if (leftGapMm >= minStripMm) {
                    addFillerSpan(0f, leftGapMm, fillFmt(resolve, R.string.fill_span_right_start, "شريحة فيلر يمين/بداية"))
                    cursorMm = leftGapMm
                } else {
                    cursorMm = 0f
                }

                sortedSpans.forEach { span ->
                    val placed = placeCabinetAtOffset(span, cursorMm)
                    repositionedCabinets.add(placed)
                    previewSegments.add(
                        WallSegmentPreviewItem(
                            id = placed.id,
                            label = fillFmt(resolve, R.string.fill_span_label_fmt, "%1${'$'}s (%2${'$'}dمم)", placed.name, span.spanWidthMm.roundToInt()),
                            startOffsetMm = cursorMm,
                            endOffsetMm = cursorMm + span.spanWidthMm,
                            widthMm = span.spanWidthMm,
                            heightMm = placed.dimensions.y,
                            depthMm = span.depthFromWallMm,
                            elevationY = placed.position.y,
                            isFillerStrip = false,
                            colorHex = placed.material.colorHex
                        )
                    )
                    cursorMm = MathUtils.roundToMillimeter(cursorMm + span.spanWidthMm)
                }

                val remainingEndMm = MathUtils.roundToMillimeter(targetWallLengthMm - cursorMm)
                if (remainingEndMm >= minStripMm) {
                    addFillerSpan(cursorMm, remainingEndMm, fillFmt(resolve, R.string.fill_span_left_end, "شريحة فيلر يسار/نهاية"))
                } else if (rightGapMm >= minStripMm) {
                    addFillerSpan(cursorMm, rightGapMm, fillFmt(resolve, R.string.fill_span_left_end, "شريحة فيلر يسار/نهاية"))
                }
            }

            FillerDistributionStrategy.LEFT_START_WALL_END -> {
                var cursorMm = 0f
                if (rawRemainingGapMm >= minStripMm) {
                    addFillerSpan(0f, rawRemainingGapMm, fillFmt(resolve, R.string.fill_span_start, "شريحة فيلر بداية الجدار"))
                    cursorMm = rawRemainingGapMm
                }
                sortedSpans.forEach { span ->
                    val placed = placeCabinetAtOffset(span, cursorMm)
                    repositionedCabinets.add(placed)
                    previewSegments.add(
                        WallSegmentPreviewItem(
                            id = placed.id,
                            label = fillFmt(resolve, R.string.fill_span_label_fmt, "%1${'$'}s (%2${'$'}dمم)", placed.name, span.spanWidthMm.roundToInt()),
                            startOffsetMm = cursorMm,
                            endOffsetMm = cursorMm + span.spanWidthMm,
                            widthMm = span.spanWidthMm,
                            heightMm = placed.dimensions.y,
                            depthMm = span.depthFromWallMm,
                            elevationY = placed.position.y,
                            isFillerStrip = false,
                            colorHex = placed.material.colorHex
                        )
                    )
                    cursorMm = MathUtils.roundToMillimeter(cursorMm + span.spanWidthMm)
                }
            }

            FillerDistributionStrategy.RIGHT_END_WALL_END -> {
                var cursorMm = 0f
                sortedSpans.forEach { span ->
                    val placed = placeCabinetAtOffset(span, cursorMm)
                    repositionedCabinets.add(placed)
                    previewSegments.add(
                        WallSegmentPreviewItem(
                            id = placed.id,
                            label = fillFmt(resolve, R.string.fill_span_label_fmt, "%1${'$'}s (%2${'$'}dمم)", placed.name, span.spanWidthMm.roundToInt()),
                            startOffsetMm = cursorMm,
                            endOffsetMm = cursorMm + span.spanWidthMm,
                            widthMm = span.spanWidthMm,
                            heightMm = placed.dimensions.y,
                            depthMm = span.depthFromWallMm,
                            elevationY = placed.position.y,
                            isFillerStrip = false,
                            colorHex = placed.material.colorHex
                        )
                    )
                    cursorMm = MathUtils.roundToMillimeter(cursorMm + span.spanWidthMm)
                }
                val endGapMm = MathUtils.roundToMillimeter(targetWallLengthMm - cursorMm)
                if (endGapMm >= minStripMm) {
                    addFillerSpan(cursorMm, endGapMm, fillFmt(resolve, R.string.fill_span_end, "شريحة فيلر نهاية الجدار"))
                }
            }

            FillerDistributionStrategy.FILL_INTERNAL_GAPS -> {
                var cursorMm = 0f
                sortedSpans.forEachIndexed { idx, span ->
                    val clampedStart = max(cursorMm, span.startMm.coerceAtLeast(0f))
                    val gapBefore = MathUtils.roundToMillimeter(clampedStart - cursorMm)
                    if (gapBefore >= minStripMm) {
                        val label = if (idx == 0) fillFmt(resolve, R.string.fill_span_edge, "شريحة فيلر طرفية") else fillFmt(resolve, R.string.fill_span_inner, "فاصل فيلر داخلي")
                        addFillerSpan(cursorMm, gapBefore, label)
                        cursorMm = MathUtils.roundToMillimeter(cursorMm + gapBefore)
                    } else if (gapBefore > 0f) {
                        // Snap cabinet flush by closing sub-minimum gap
                        cursorMm = clampedStart
                    }

                    val placed = placeCabinetAtOffset(span, cursorMm)
                    repositionedCabinets.add(placed)
                    previewSegments.add(
                        WallSegmentPreviewItem(
                            id = placed.id,
                            label = fillFmt(resolve, R.string.fill_span_label_fmt, "%1${'$'}s (%2${'$'}dمم)", placed.name, span.spanWidthMm.roundToInt()),
                            startOffsetMm = cursorMm,
                            endOffsetMm = cursorMm + span.spanWidthMm,
                            widthMm = span.spanWidthMm,
                            heightMm = placed.dimensions.y,
                            depthMm = span.depthFromWallMm,
                            elevationY = placed.position.y,
                            isFillerStrip = false,
                            colorHex = placed.material.colorHex
                        )
                    )
                    cursorMm = MathUtils.roundToMillimeter(cursorMm + span.spanWidthMm)
                }

                val trailingGap = MathUtils.roundToMillimeter(targetWallLengthMm - cursorMm)
                if (trailingGap >= minStripMm) {
                    addFillerSpan(cursorMm, trailingGap, fillFmt(resolve, R.string.fill_span_end, "شريحة فيلر نهاية الجدار"))
                }
            }

            FillerDistributionStrategy.EVEN_SPACERS_BETWEEN_CABINETS -> {
                val slotsCount = sortedSpans.size + 1
                val totalGapInt = rawRemainingGapMm.roundToInt().coerceAtLeast(0)
                val baseSlotInt = totalGapInt / slotsCount
                var remainderInt = totalGapInt - (baseSlotInt * slotsCount)

                var cursorMm = 0f
                for (slotIndex in 0 until slotsCount) {
                    val extraMm = if (remainderInt > 0) {
                        remainderInt -= 1
                        1f
                    } else 0f
                    val slotWidthMm = (baseSlotInt + extraMm.roundToInt()).toFloat()

                    if (slotWidthMm >= minStripMm) {
                        val label = when (slotIndex) {
                            0 -> fillFmt(resolve, R.string.fill_slot_first, "فاصل طرفي أول")
                            slotsCount - 1 -> fillFmt(resolve, R.string.fill_slot_last, "فاصل طرفي أخير")
                            else -> fillFmt(resolve, R.string.fill_slot_mid_fmt, "فاصل بيني #%1${'$'}d", slotIndex)
                        }
                        addFillerSpan(cursorMm, slotWidthMm, label)
                        cursorMm = MathUtils.roundToMillimeter(cursorMm + slotWidthMm)
                    }

                    if (slotIndex < sortedSpans.size) {
                        val span = sortedSpans[slotIndex]
                        val placed = placeCabinetAtOffset(span, cursorMm)
                        repositionedCabinets.add(placed)
                        previewSegments.add(
                            WallSegmentPreviewItem(
                                id = placed.id,
                                label = fillFmt(resolve, R.string.fill_span_label_fmt, "%1${'$'}s (%2${'$'}dمم)", placed.name, span.spanWidthMm.roundToInt()),
                                startOffsetMm = cursorMm,
                                endOffsetMm = cursorMm + span.spanWidthMm,
                                widthMm = span.spanWidthMm,
                                heightMm = placed.dimensions.y,
                                depthMm = span.depthFromWallMm,
                                elevationY = placed.position.y,
                                isFillerStrip = false,
                                colorHex = placed.material.colorHex
                            )
                        )
                        cursorMm = MathUtils.roundToMillimeter(cursorMm + span.spanWidthMm)
                    }
                }
            }
        }

        val generatedWidths = generatedFillers.map { it.dimensions.x }
        val statusMsg = when {
            generatedFillers.isNotEmpty() -> {
                val stripsDesc = generatedWidths.joinToString(" + ") { fillFmt(resolve, R.string.fill_width_mm_fmt, "%1${'$'}d مم", it.roundToInt()) }
                fillFmt(resolve, R.string.fill_status_generated_fmt, "تم توليد %1${'$'}d شريحة فيلر (%2${'$'}s) لسد فراغ %3${'$'}d مم بدقة 1 مم", generatedFillers.size, stripsDesc, rawRemainingGapMm.roundToInt())
            }
            rawRemainingGapMm == 0f -> {
                fillFmt(resolve, R.string.fill_status_full_fmt, "الخزائن تغطي طول الجدار بالكامل (%1${'$'}d مم) بدون أي فراغ متبقٍ (0 مم)", targetWallLengthMm.roundToInt())
            }
            else -> {
                fillFmt(resolve, R.string.fill_status_small_fmt, "الفراغ المتبقي (%1${'$'}d مم) أقل من الحد الأدنى لعرض الفيلر (%2${'$'}d مم)", rawRemainingGapMm.roundToInt(), minStripMm.roundToInt())
            }
        }

        return SingleTierComputation(
            repositionedCabinets = repositionedCabinets,
            generatedFillers = generatedFillers,
            analysis = WallTierFillerAnalysis(
                tier = tier,
                wallSide = config.wallSide,
                userWallLengthMm = targetWallLengthMm,
                cabinetCount = sortedSpans.size,
                totalCabinetsWidthMm = totalCabinetsWidthMm,
                remainingGapMm = rawRemainingGapMm,
                generatedFillersCount = generatedFillers.size,
                generatedFillerWidthsMm = generatedWidths,
                segments = previewSegments.sortedBy { it.startOffsetMm },
                isOverfilled = false,
                statusMessageAr = statusMsg
            )
        )
    }
}
