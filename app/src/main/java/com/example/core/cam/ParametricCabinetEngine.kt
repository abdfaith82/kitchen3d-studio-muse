package com.example.core.cam

import androidx.annotation.StringRes
import com.example.R
import com.example.domain.model.MaterialFinish
import kotlin.math.ceil

/**
 * Optional locale-aware resolver helper (Phase E Batch 12): resolves a
 * string resource when a resolver is supplied, else formats the Arabic
 * fallback literal (pure-Kotlin callers such as the exporters and
 * NestingEngine pass no resolver and keep the Arabic data values).
 */
private fun pcabFmt(
    resolve: ((Int, Array<out Any>) -> String)?,
    @StringRes resId: Int,
    fallback: String,
    vararg args: Any
): String =
    resolve?.invoke(resId, args) ?: String.format(java.util.Locale.US, fallback, *args)

enum class DoorStyle(val title: String, val titleRes: Int, val description: String, val descriptionRes: Int) {
    SLAB_MODERN("مودرن ناعم (Slab Modern)", R.string.pcab_door_slab, "درفة مسطحة ملساء بحواف مستقيمة", R.string.pcab_door_slab_desc),
    SHAKER_BEVEL("شيكر شطف (Shaker Beveled)", R.string.pcab_door_shaker, "إطار 45° غائر كلاسيكي معاصر", R.string.pcab_door_shaker_desc),
    CLASSIC_RAISED("كلاسيك إطار بارز (Classic Raised)", R.string.pcab_door_classic, "بانيل بارز بحليات وتجاويف كلاسيكية", R.string.pcab_door_classic_desc),
    ALUMINUM_GLASS("إطار ألمنيوم وزجاج (Aluminum Frame)", R.string.pcab_door_alu, "بروفيل ألمنيوم نحيف مع واجهة زجاجية", R.string.pcab_door_alu_desc),
    FLUTED_REEDED("مضلع رائع (Fluted / Ribbed)", R.string.pcab_door_fluted, "أخاديد خشبية رأسية حديثة وعصرية", R.string.pcab_door_fluted_desc)
}

enum class HandleStyle(val title: String, val titleRes: Int) {
    BAR_PULL("مقبض طولي ستانلس (Bar Pull)", R.string.pcab_handle_bar),
    J_PULL_GOLA("مجرى ألمنيوم غولا (Gola / J-Pull)", R.string.pcab_handle_gola),
    EDGE_FINGER_PULL("مقبض حافة علوية (Edge Grip)", R.string.pcab_handle_edge),
    MINIMAL_KNOB("زرار دائري مودرن (Knob)", R.string.pcab_handle_knob),
    PUSH_TO_OPEN("نظام لمس بدون مقابض (Push to Open)", R.string.pcab_handle_push)
}

enum class PanelMaterial(val displayName: String, val displayNameRes: Int, val thicknessMm: Float, val costPerSheet: Float) {
    MDF_18MM("MDF ميلامين 18 مم (جسم الخزانة)", R.string.pcab_mat_mdf18, 18f, 45.0f),
    MDF_16MM("MDF ميلامين 16 مم (أوروبي)", R.string.pcab_mat_mdf16, 16f, 41.0f),
    MDF_8MM("MDF ميلامين 8 مم (ظهر الخزانة)", R.string.pcab_mat_mdf8, 8f, 25.0f),
    MDF_6MM("MDF ميلامين 6 مم (ظهر مجرى)", R.string.pcab_mat_mdf6, 6f, 21.0f),
    CHIPBOARD_18MM("شيب بورد مقاوم للرطوبة 18 مم", R.string.pcab_mat_chip, 18f, 38.0f),
    PLYWOOD_18MM("خشب كونتر / بليود 18 مم", R.string.pcab_mat_ply, 18f, 65.0f),
    ALUMINUM_CLAD_4MM("كلادينج ألمنيوم 4 مم (ظهر مقاوم للماء)", R.string.pcab_mat_clad, 4f, 52.0f)
}

/**
 * Semantic category of each cut part for Section 4 detailed breakdown:
 * Melamine Sides, Melamine Bottoms & Shelves, Melamine Top Stretchers, Back Panel, Facade, or Plinth.
 */
enum class CutPartCategory(val titleAr: String, val titleRes: Int) {
    MELAMINE_SIDE("جوانب الميلامين (الجنب الأيمن والأيسر)", R.string.pcab_cat_side),
    MELAMINE_BOTTOM_AND_SHELF("أرضيات الميلامين والرفوف الداخلية", R.string.pcab_cat_bottom),
    MELAMINE_TOP_STRETCHER("سخات الميلامين العلوية الرابطة (Top Stretchers)", R.string.pcab_cat_stretcher),
    CABINET_BACK_PANEL("ظهر الخزانة (Cabinet Backing)", R.string.pcab_cat_back),
    DRAWER_BOX("صناديق الأدراج الداخلية", R.string.pcab_cat_drawer),
    FACADE_DOOR("الواجهات والضلف الخارجية", R.string.pcab_cat_facade),
    TOE_KICK("الوزرة الأرضية (Toe-Kick)", R.string.pcab_cat_toe);

    val arabicTitle: String get() = titleAr
}

/**
 * Saved Custom Material & Deduction Preset (قالب تشكيلة خامات وخصومات مخصص)
 * created via the Manual Override UI.
 */
data class CustomMaterialOverridePreset(
    val id: String,
    val nameAr: String,
    val nameRes: Int = 0,
    val melamineThicknessMm: Float = 18f,
    val aluminumProfileThicknessMm: Float = 1.8f,
    val aluminumProfileSectionSizeMm: Float = 45f,
    val aluminumWastePercentage: Float = 8f,
    val topStretcherWidthMm: Float = 100f,
    val hasBackPanel: Boolean = true,
    val backPanelMaterialName: String = "MDF ميلامين 8 مم",
    val backPanelThicknessMm: Float = 8f,
    val backGrooveInsetMm: Float = 10f, // نسبة التداخل للمجرى (الريشة)
    val customWidthDeductionMm: Float = 36f // خصم سمك اللوح يدوياً (2 × 18 مم افتراضياً)
) {
    val name: String get() = nameAr
    val backPanelMaterialType: String get() = backPanelMaterialName
    val aluminumProfileWidthMm: Float get() = aluminumProfileSectionSizeMm
    val manualBoardWidthDeductionMm: Float get() = customWidthDeductionMm

    companion object {
        val DEFAULT_PRESETS = listOf(
            CustomMaterialOverridePreset(
                id = "preset_std_18",
                nameAr = "قياسي ميلامين 18مم + ألمنيوم 45مم (بظهر 8مم)",
                nameRes = R.string.pcab_preset_std,
                melamineThicknessMm = 18f,
                aluminumProfileThicknessMm = 1.8f,
                aluminumProfileSectionSizeMm = 45f,
                aluminumWastePercentage = 8f,
                topStretcherWidthMm = 100f,
                hasBackPanel = true,
                backPanelMaterialName = "MDF ميلامين 8 مم",
                backPanelThicknessMm = 8f,
                backGrooveInsetMm = 10f,
                customWidthDeductionMm = 36f
            ),
            CustomMaterialOverridePreset(
                id = "preset_euro_16",
                nameAr = "أوروبي ميلامين 16مم + سخات 80مم (بظهر 6مم ريشة 8مم)",
                nameRes = R.string.pcab_preset_euro,
                melamineThicknessMm = 16f,
                aluminumProfileThicknessMm = 1.6f,
                aluminumProfileSectionSizeMm = 40f,
                aluminumWastePercentage = 7f,
                topStretcherWidthMm = 80f,
                hasBackPanel = true,
                backPanelMaterialName = "MDF ميلامين 6 مم",
                backPanelThicknessMm = 6f,
                backGrooveInsetMm = 8f,
                customWidthDeductionMm = 32f
            ),
            CustomMaterialOverridePreset(
                id = "preset_sink_backless",
                nameAr = "وحدة مجلى/خدمات بدون ظهر (تفريغ 3D + كلادينج)",
                nameRes = R.string.pcab_preset_sink,
                melamineThicknessMm = 18f,
                aluminumProfileThicknessMm = 2.0f,
                aluminumProfileSectionSizeMm = 50f,
                aluminumWastePercentage = 10f,
                topStretcherWidthMm = 120f,
                hasBackPanel = false,
                backPanelMaterialName = "بدون ظهر (مفرغ)",
                backPanelThicknessMm = 0f,
                backGrooveInsetMm = 0f,
                customWidthDeductionMm = 36f
            )
        )
    }
}

/**
 * Individual rectangular cut part of a cabinet carcass or facade.
 */
data class CutPart(
    val partName: String,
    val widthMm: Float,
    val lengthMm: Float,
    val thicknessMm: Float,
    val quantity: Int = 1,
    val material: PanelMaterial = PanelMaterial.MDF_18MM,
    val edgeBandingSides: Int = 2, // Number of edges receiving PVC/ABS edge tape (0..4)
    val isGrainDirectionMatters: Boolean = true,
    val category: CutPartCategory = CutPartCategory.MELAMINE_SIDE,
    val formulaNoteAr: String = "",
    val cabinetName: String = ""
) {
    val areaSqMm: Float get() = widthMm * lengthMm * quantity
    val areaSqM: Float get() = areaSqMm / 1_000_000f
    val perimeterMm: Float get() = (widthMm + lengthMm) * 2f
    val edgeBandingMeters: Float get() = (perimeterMm * (edgeBandingSides / 4f) * quantity) / 1000f
}

/**
 * Orientation of an aluminum extrusion profile bar on the cabinet structure.
 */
enum class AluminumBarOrientation(val labelAr: String, val labelRes: Int) {
    HORIZONTAL("قضيب أفقي (Horizontal)", R.string.pcab_orient_h),
    VERTICAL("قضيب عمودي (Vertical)", R.string.pcab_orient_v)
}

/**
 * Aluminum extrusion cut requirement (structural frame bars, Gola profile, glass door frame).
 */
data class AluminumProfileCut(
    val profileName: String,
    val lengthMm: Float,
    val quantity: Int = 1,
    val profileTypeCode: String = "ALU_FRAME", // e.g. ALU_FRAME_H, ALU_FRAME_V, GOLA_L, GLASS_FRAME
    val orientation: AluminumBarOrientation = AluminumBarOrientation.HORIZONTAL,
    val profileThicknessMm: Float = 1.8f,
    val profileSectionSizeMm: Float = 45f
) {
    val totalLengthMeters: Float get() = (lengthMm * quantity) / 1000f
}

/**
 * Detailed Aluminum Profile summary for a cabinet or project including horizontal/vertical breakdown,
 * total linear meters, waste percentage, and standard 6m bar count.
 */
data class AluminumCalculationSummary(
    val cuts: List<AluminumProfileCut>,
    val horizontalTotalMeters: Float,
    val verticalTotalMeters: Float,
    val netLinearMeters: Float,
    val wastePercentage: Float,
    val grossLinearMetersWithWaste: Float,
    val standardBarLengthMeters: Float = 6.0f,
    val requiredStandardBarsCount: Int
) {
    val totalHorizontalMeters: Float get() = horizontalTotalMeters
    val totalVerticalMeters: Float get() = verticalTotalMeters
    val netTotalLinearMeters: Float get() = netLinearMeters
    val totalMetersWithWaste: Float get() = grossLinearMetersWithWaste
}

/**
 * Procedural Parametric Cabinet Model implementing Section 4 of the Blueprint Specification:
 * - Aluminum profiles calculation (horizontal & vertical bars, linear meters, standard bars with waste %)
 * - Melamine sides (Right/Left net dimensions from Depth & Height)
 * - Melamine bottoms & shelves (Internal net width & depth with manual board thickness deduction)
 * - Melamine top stretchers (سخات الميلامين العلوية الرابطة لهيكل الألمنيوم والميلامين)
 * - Interactive Cabinet Backing System (نعم يوجد ظهر / لا يوجد ظهر with router groove inset الريشة and 3D hollowing)
 * - Manual Override UI support for board thickness, aluminum profile size/thickness, and custom presets.
 */
data class ParametricCabinet(
    val id: String,
    val name: String,
    val widthMm: Float = 600f,
    val heightMm: Float = 850f,
    val depthMm: Float = 600f,
    val panelThicknessMm: Float = 18f, // سمك لوح الميلامين (قابل للتعديل يدوياً)
    val backPanelThicknessMm: Float = 8f,
    val toeKickHeightMm: Float = 100f, // Plinth / legs height
    val numberOfShelves: Int = 1,
    val numberOfDrawers: Int = 0,
    val doorStyle: DoorStyle = DoorStyle.SLAB_MODERN,
    val handleStyle: HandleStyle = HandleStyle.BAR_PULL,
    val carcassMaterial: PanelMaterial = PanelMaterial.MDF_18MM,
    val facadeMaterial: MaterialFinish = MaterialFinish.NATURAL_OAK,
    // Section 4 Engineering Additions:
    val hasBackPanel: Boolean = true, // نظام التحكم بالظهر (نعم يوجد ظهر / لا يوجد ظهر)
    val backPanelMaterialName: String = "MDF ميلامين 8 مم",
    val backGrooveInsetMm: Float = 10f, // نسبة التداخل للمجرى (الريشة) من كل طرف
    val CustomBackWidthMm: Float? = null, // حقل إدخال يدوي لمقاس الظهر (اختياري)
    val CustomBackHeightMm: Float? = null,
    val topStretcherWidthMm: Float = 100f, // مقاس وعرض سخات الميلامين العلوية الرابطة
    val topStretcherCount: Int = 2,
    val manualWidthDeductionMm: Float? = null, // خصم سمك اللوح يدوياً (إذا ترك فارغاً يخصم 2 × سمك اللوح)
    val aluminumProfileThicknessMm: Float = 1.8f, // سمك بروفايل الألمنيوم يدوياً
    val aluminumProfileSectionSizeMm: Float = 45f, // حجم مقطع بروفايل الألمنيوم يدوياً (مم)
    val aluminumWastePercentage: Float = 8f, // نسبة الهدر في قضبان الألمنيوم (%)
    val includeStructuralAluminumFrame: Boolean = true // حساب قضبان هيكل الألمنيوم الأفقية والعمودية للخزانة
) {
    /** Effective width deduction (خصم سمك اللوح يدوياً أو تلقائياً 2 × سمك اللوح) */
    val effectiveWidthDeductionMm: Float
        get() = manualWidthDeductionMm ?: (panelThicknessMm * 2f)

    val boardThicknessMm: Float get() = panelThicknessMm
    val backPanelMaterialType: String get() = backPanelMaterialName
    val aluminumProfileWidthMm: Float get() = aluminumProfileSectionSizeMm

    /** Net Carcass Height excluding plinth/toe-kick */
    val carcassHeightMm: Float
        get() = (heightMm - toeKickHeightMm).coerceAtLeast(150f)

    /** Internal usable cabinet dimensions (Joinery deductions) */
    val internalWidthMm: Float
        get() = (widthMm - effectiveWidthDeductionMm).coerceAtLeast(80f)

    val internalHeightMm: Float
        get() = (carcassHeightMm - (panelThicknessMm * 2f)).coerceAtLeast(80f)

    val internalDepthMm: Float
        get() = (depthMm - (if (hasBackPanel) backPanelThicknessMm else 0f) - 20f).coerceAtLeast(80f)

    /** Net Back Panel Width & Height including router groove inset (نسبة التداخل للمجرى / الريشة) */
    val netBackPanelWidthMm: Float
        get() = if (!hasBackPanel) 0f else (CustomBackWidthMm ?: (internalWidthMm + backGrooveInsetMm * 2f))

    val netBackPanelHeightMm: Float
        get() = if (!hasBackPanel) 0f else (CustomBackHeightMm ?: (internalHeightMm + backGrooveInsetMm * 2f))

    /**
     * Decomposes the parametric cabinet into exact Melamine panels & Cut-List parts:
     * 1. جوانب الميلامين (Left & Right Sides)
     * 2. أرضيات الميلامين والرفوف (Bottom Deck & Internal Shelves with manual thickness deduction)
     * 3. سخات الميلامين (Upper Structural Top Stretchers)
     * 4. ظهر الخزانة (Interactive Back Panel — zeroed out immediately when hasBackPanel == false)
     * 5. الأدراج والواجهات والوزرة
     */
    fun generateCarcassCutParts(
        resolve: ((Int, Array<out Any>) -> String)? = null
    ): List<CutPart> {
        val parts = mutableListOf<CutPart>()
        val carcassH = carcassHeightMm

        // 1. جوانب الميلامين (Left & Right Side Gables): Net Depth × Carcass Height
        parts.add(
            CutPart(
                partName = pcabFmt(resolve, R.string.pcab_part_side, "جنب خزانة ميلامين (الأيمن والأيسر)"),
                widthMm = depthMm,
                lengthMm = carcassH,
                thicknessMm = panelThicknessMm,
                quantity = 2,
                material = carcassMaterial,
                edgeBandingSides = 1,
                category = CutPartCategory.MELAMINE_SIDE,
                formulaNoteAr = pcabFmt(resolve, R.string.pcab_formula_side_fmt, "العمق الصافي (%1${'$'}d مم) × ارتفاع الجنب (%2${'$'}d مم)", depthMm.toInt(), carcassH.toInt())
            )
        )

        // 2. أرضيات الميلامين (Bottom Deck): Net Internal Width (after manual thickness deduction) × Depth
        parts.add(
            CutPart(
                partName = pcabFmt(resolve, R.string.pcab_part_bottom, "أرضية ميلامين (قاعدة الخزانة الصافية)"),
                widthMm = internalWidthMm,
                lengthMm = depthMm,
                thicknessMm = panelThicknessMm,
                quantity = 1,
                material = carcassMaterial,
                edgeBandingSides = 1,
                category = CutPartCategory.MELAMINE_BOTTOM_AND_SHELF,
                formulaNoteAr = pcabFmt(resolve, R.string.pcab_formula_bottom_fmt, "العرض الداخلي (%1${'$'}d - خصم %2${'$'}d = %3${'$'}d مم) × العمق (%4${'$'}d مم)", widthMm.toInt(), effectiveWidthDeductionMm.toInt(), internalWidthMm.toInt(), depthMm.toInt())
            )
        )

        // 3. سخات الميلامين (Top Stretchers linking Aluminum & Melamine carcass)
        if (topStretcherCount > 0 && topStretcherWidthMm > 0f) {
            parts.add(
                CutPart(
                    partName = pcabFmt(resolve, R.string.pcab_part_stretcher, "سخات ميلامين علوية رابطة (Top Stretchers)"),
                    widthMm = topStretcherWidthMm,
                    lengthMm = internalWidthMm,
                    thicknessMm = panelThicknessMm,
                    quantity = topStretcherCount,
                    material = carcassMaterial,
                    edgeBandingSides = 1,
                    category = CutPartCategory.MELAMINE_TOP_STRETCHER,
                    formulaNoteAr = pcabFmt(resolve, R.string.pcab_formula_stretcher_fmt, "عرض السخة (%1${'$'}d مم) × العرض الداخلي الصافي (%2${'$'}d مم) × عدد %3${'$'}d", topStretcherWidthMm.toInt(), internalWidthMm.toInt(), topStretcherCount)
                )
            )
        }

        // 4. نظام التحكم بالظهر (Cabinet Backing Options):
        // Only added when hasBackPanel == true; when disabled, back panel calculations are zeroed out immediately.
        if (hasBackPanel && backPanelThicknessMm > 0f) {
            val backMat = when {
                backPanelThicknessMm <= 5f -> PanelMaterial.ALUMINUM_CLAD_4MM
                backPanelThicknessMm <= 6.5f -> PanelMaterial.MDF_6MM
                backPanelThicknessMm >= 15f -> PanelMaterial.MDF_16MM
                else -> PanelMaterial.MDF_8MM
            }
            parts.add(
                CutPart(
                    partName = pcabFmt(resolve, R.string.pcab_part_back_fmt, "ظهر الخزانة (%1${'$'}s - ريشة %2${'$'}dمم)", backPanelMaterialName, backGrooveInsetMm.toInt()),
                    widthMm = netBackPanelWidthMm,
                    lengthMm = netBackPanelHeightMm,
                    thicknessMm = backPanelThicknessMm,
                    quantity = 1,
                    material = backMat,
                    edgeBandingSides = 0,
                    category = CutPartCategory.CABINET_BACK_PANEL,
                    formulaNoteAr = pcabFmt(resolve, R.string.pcab_formula_back_fmt, "الداخلي + (2 × تداخل الريشة %1${'$'}d مم) = %2${'$'}d × %3${'$'}d مم", backGrooveInsetMm.toInt(), netBackPanelWidthMm.toInt(), netBackPanelHeightMm.toInt())
                )
            )
        }

        // 5. الرفوف الداخلية (Melamine Adjustable Shelves)
        if (numberOfShelves > 0 && numberOfDrawers == 0) {
            val shelfClearance = 2f
            val netShelfWidth = (internalWidthMm - shelfClearance).coerceAtLeast(60f)
            val netShelfDepth = (internalDepthMm - 10f).coerceAtLeast(60f)
            parts.add(
                CutPart(
                    partName = pcabFmt(resolve, R.string.pcab_part_shelf, "رف داخلي ميلامين صافي"),
                    widthMm = netShelfWidth,
                    lengthMm = netShelfDepth,
                    thicknessMm = panelThicknessMm,
                    quantity = numberOfShelves,
                    material = carcassMaterial,
                    edgeBandingSides = 1,
                    category = CutPartCategory.MELAMINE_BOTTOM_AND_SHELF,
                    formulaNoteAr = pcabFmt(resolve, R.string.pcab_formula_shelf_fmt, "العرض الداخلي الصافي (%1${'$'}d مم) × العمق الداخلي (%2${'$'}d مم)", netShelfWidth.toInt(), netShelfDepth.toInt())
                )
            )
        }

        // 6. Drawers Boxes Breakdown (أدراج السحب الداخلية)
        if (numberOfDrawers > 0) {
            val drawerSlideDeduction = 25f
            val drawerWidth = internalWidthMm - drawerSlideDeduction
            val drawerDepth = (depthMm - 50f).coerceAtLeast(300f)
            val drawerHeight = (internalHeightMm / numberOfDrawers) - 35f

            parts.add(
                CutPart(
                    partName = pcabFmt(resolve, R.string.pcab_part_drawer_side, "جنب درج داخلي"),
                    widthMm = drawerDepth,
                    lengthMm = drawerHeight,
                    thicknessMm = panelThicknessMm,
                    quantity = numberOfDrawers * 2,
                    material = carcassMaterial,
                    edgeBandingSides = 1,
                    category = CutPartCategory.DRAWER_BOX
                )
            )

            parts.add(
                CutPart(
                    partName = pcabFmt(resolve, R.string.pcab_part_drawer_back, "ظهر ومقدمة صندوق الدرج"),
                    widthMm = (drawerWidth - (panelThicknessMm * 2f)).coerceAtLeast(80f),
                    lengthMm = drawerHeight,
                    thicknessMm = panelThicknessMm,
                    quantity = numberOfDrawers * 2,
                    material = carcassMaterial,
                    edgeBandingSides = 1,
                    category = CutPartCategory.DRAWER_BOX
                )
            )

            parts.add(
                CutPart(
                    partName = pcabFmt(resolve, R.string.pcab_part_drawer_bottom, "قاع الدرج (MDF 8 مم)"),
                    widthMm = drawerWidth - 5f,
                    lengthMm = drawerDepth - 5f,
                    thicknessMm = 8f,
                    quantity = numberOfDrawers,
                    material = PanelMaterial.MDF_8MM,
                    edgeBandingSides = 0,
                    category = CutPartCategory.DRAWER_BOX
                )
            )
        }

        // 7. Doors or Drawer Front Facades (الواجهات والأبواب الخارجية)
        val doorRevealGap = 3f
        val facadeH = carcassH - (doorRevealGap * 2f)

        if (numberOfDrawers > 0) {
            val drawerFrontH = (facadeH / numberOfDrawers) - doorRevealGap
            parts.add(
                CutPart(
                    partName = pcabFmt(resolve, R.string.pcab_part_drawer_front, "وجه درج خارجي (Facade)"),
                    widthMm = widthMm - (doorRevealGap * 2f),
                    lengthMm = drawerFrontH,
                    thicknessMm = panelThicknessMm,
                    quantity = numberOfDrawers,
                    material = carcassMaterial,
                    edgeBandingSides = 4,
                    category = CutPartCategory.FACADE_DOOR
                )
            )
        } else {
            if (widthMm > 650f) {
                val halfWidth = (widthMm * 0.5f) - doorRevealGap
                parts.add(
                    CutPart(
                        partName = pcabFmt(resolve, R.string.pcab_part_door_double, "درفة باب خارجية (مزدوج)"),
                        widthMm = halfWidth,
                        lengthMm = facadeH,
                        thicknessMm = panelThicknessMm,
                        quantity = 2,
                        material = carcassMaterial,
                        edgeBandingSides = 4,
                        category = CutPartCategory.FACADE_DOOR
                    )
                )
            } else {
                parts.add(
                    CutPart(
                        partName = pcabFmt(resolve, R.string.pcab_part_door_single, "درفة باب خارجية (مفرد)"),
                        widthMm = widthMm - (doorRevealGap * 2f),
                        lengthMm = facadeH,
                        thicknessMm = panelThicknessMm,
                        quantity = 1,
                        material = carcassMaterial,
                        edgeBandingSides = 4,
                        category = CutPartCategory.FACADE_DOOR
                    )
                )
            }
        }

        // 8. Plinth / Toe Kick Board (وزرة أسفل الخزانة)
        if (toeKickHeightMm > 0f) {
            parts.add(
                CutPart(
                    partName = pcabFmt(resolve, R.string.pcab_part_toe, "وزرة أرضية (Toe Kick Plinth)"),
                    widthMm = widthMm,
                    lengthMm = toeKickHeightMm,
                    thicknessMm = panelThicknessMm,
                    quantity = 1,
                    material = carcassMaterial,
                    edgeBandingSides = 1,
                    category = CutPartCategory.TOE_KICK
                )
            )
        }

        return parts.map { it.copy(cabinetName = name) }
    }

    /**
     * Section 4.1: Aluminum Profiles Calculation (حساب بروفايلات الألمنيوم):
     * Treats dimensions as linear bars cut geometrically, calculating horizontal and vertical
     * bars for each cabinet (structural frame rails, Gola handle profiles, and glass door frames).
     */
    fun generateAluminumCuts(
        resolve: ((Int, Array<out Any>) -> String)? = null
    ): List<AluminumProfileCut> {
        val cuts = mutableListOf<AluminumProfileCut>()
        val carcassH = carcassHeightMm

        // 1. Structural Aluminum Frame Bars (القضبان الأفقية والعمودية لهيكل الخزانة)
        if (includeStructuralAluminumFrame) {
            // 4 Vertical Corner Posts (قوائم عمودية)
            cuts.add(
                AluminumProfileCut(
                    profileName = pcabFmt(resolve, R.string.pcab_prof_post_fmt, "قائم ألمنيوم عمودي هيكل (%1${'$'}dمم × %2${'$'}sمم)", aluminumProfileSectionSizeMm.toInt(), aluminumProfileThicknessMm),
                    lengthMm = carcassH,
                    quantity = 4,
                    profileTypeCode = "ALU_POST_V",
                    orientation = AluminumBarOrientation.VERTICAL,
                    profileThicknessMm = aluminumProfileThicknessMm,
                    profileSectionSizeMm = aluminumProfileSectionSizeMm
                )
            )
            // 4 Horizontal Front/Back Crossbars (عوارض أفقية عرضية)
            cuts.add(
                AluminumProfileCut(
                    profileName = pcabFmt(resolve, R.string.pcab_prof_cross_fmt, "عارضة ألمنيوم أفقية أمامية/خلفية (%1${'$'}dمم)", aluminumProfileSectionSizeMm.toInt()),
                    lengthMm = widthMm,
                    quantity = 4,
                    profileTypeCode = "ALU_CROSS_H",
                    orientation = AluminumBarOrientation.HORIZONTAL,
                    profileThicknessMm = aluminumProfileThicknessMm,
                    profileSectionSizeMm = aluminumProfileSectionSizeMm
                )
            )
            // 4 Horizontal Depth Side Bars (عوارض أفقية جانبية للعمق)
            cuts.add(
                AluminumProfileCut(
                    profileName = pcabFmt(resolve, R.string.pcab_prof_depth_fmt, "عارضة ألمنيوم أفقية للعمق (%1${'$'}dمم)", aluminumProfileSectionSizeMm.toInt()),
                    lengthMm = depthMm,
                    quantity = 4,
                    profileTypeCode = "ALU_DEPTH_H",
                    orientation = AluminumBarOrientation.HORIZONTAL,
                    profileThicknessMm = aluminumProfileThicknessMm,
                    profileSectionSizeMm = aluminumProfileSectionSizeMm
                )
            )
        }

        // 2. Gola Handleless Profiles
        if (handleStyle == HandleStyle.J_PULL_GOLA) {
            cuts.add(
                AluminumProfileCut(
                    profileName = pcabFmt(resolve, R.string.pcab_prof_gola_l, "بروفيل ألمنيوم غولا علوي أفقي (Gola L-Profile)"),
                    lengthMm = widthMm,
                    quantity = 1,
                    profileTypeCode = "GOLA_L",
                    orientation = AluminumBarOrientation.HORIZONTAL,
                    profileThicknessMm = aluminumProfileThicknessMm,
                    profileSectionSizeMm = aluminumProfileSectionSizeMm
                )
            )
            if (numberOfDrawers > 1) {
                cuts.add(
                    AluminumProfileCut(
                        profileName = pcabFmt(resolve, R.string.pcab_prof_gola_c, "بروفيل ألمنيوم غولا وسطي أفقي (Gola C-Profile)"),
                        lengthMm = widthMm,
                        quantity = numberOfDrawers - 1,
                        profileTypeCode = "GOLA_C",
                        orientation = AluminumBarOrientation.HORIZONTAL,
                        profileThicknessMm = aluminumProfileThicknessMm,
                        profileSectionSizeMm = aluminumProfileSectionSizeMm
                    )
                )
            }
        }

        // 3. Aluminum Glass Door Frame Profiles
        if (doorStyle == DoorStyle.ALUMINUM_GLASS) {
            val doorH = carcassH - 6f
            val doorW = if (widthMm > 650f) (widthMm * 0.5f) - 6f else widthMm - 6f
            val count = if (widthMm > 650f) 2 else 1

            cuts.add(
                AluminumProfileCut(
                    profileName = pcabFmt(resolve, R.string.pcab_prof_glass_v, "بروفيل إطار زجاج عمودي (Vertical Glass Frame)"),
                    lengthMm = doorH,
                    quantity = count * 2,
                    profileTypeCode = "GLASS_FRAME_V",
                    orientation = AluminumBarOrientation.VERTICAL,
                    profileThicknessMm = aluminumProfileThicknessMm,
                    profileSectionSizeMm = aluminumProfileSectionSizeMm
                )
            )
            cuts.add(
                AluminumProfileCut(
                    profileName = pcabFmt(resolve, R.string.pcab_prof_glass_h, "بروفيل إطار زجاج أفقي (Horizontal Glass Frame)"),
                    lengthMm = doorW,
                    quantity = count * 2,
                    profileTypeCode = "GLASS_FRAME_H",
                    orientation = AluminumBarOrientation.HORIZONTAL,
                    profileThicknessMm = aluminumProfileThicknessMm,
                    profileSectionSizeMm = aluminumProfileSectionSizeMm
                )
            )
        }

        return cuts
    }

    /**
     * Computes the complete Aluminum Profile summary for this cabinet (or across multiple cabinets via companion).
     */
    fun calculateAluminumSummary(
        standardBarLengthMeters: Float = 6.0f,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ): AluminumCalculationSummary {
        return calculateAluminumSummaryForCabinets(
            cabinets = listOf(this),
            wastePercentageOverride = aluminumWastePercentage,
            standardBarLengthMeters = standardBarLengthMeters,
            resolve = resolve
        )
    }

    /**
     * Hardware inventory calculation (Hinges, drawer slides, shelf pins, handles).
     */
    fun calculateHardwareRequirements(
        resolve: ((Int, Array<out Any>) -> String)? = null
    ): Map<String, Int> {
        val hardware = mutableMapOf<String, Int>()

        if (numberOfDrawers > 0) {
            hardware[pcabFmt(resolve, R.string.pcab_hw_slides_fmt, "أطقم مجاري أدراج تلسكوبية Soft-Close (%1${'$'}d مم)", (depthMm - 50f).toInt())] = numberOfDrawers
            if (handleStyle != HandleStyle.J_PULL_GOLA && handleStyle != HandleStyle.PUSH_TO_OPEN) {
                hardware[pcabFmt(resolve, R.string.pcab_hw_drawer_handles, "مقابض أدراج")] = numberOfDrawers
            }
            if (handleStyle == HandleStyle.PUSH_TO_OPEN) {
                hardware[pcabFmt(resolve, R.string.pcab_hw_push, "مكبس فتح باللمس (Push Latch)")] = numberOfDrawers
            }
        } else {
            val doorCount = if (widthMm > 650f) 2 else 1
            val carcassH = carcassHeightMm
            val hingesPerDoor = when {
                carcassH <= 1000f -> 2
                carcassH <= 1600f -> 3
                carcassH <= 2000f -> 4
                else -> 5
            }
            hardware[pcabFmt(resolve, R.string.pcab_hw_hinges, "مفصلات هيدروليك Soft-Close 110°")] = doorCount * hingesPerDoor

            if (handleStyle != HandleStyle.J_PULL_GOLA && handleStyle != HandleStyle.PUSH_TO_OPEN) {
                hardware[pcabFmt(resolve, R.string.pcab_hw_door_handles, "مقابض أبواب")] = doorCount
            }
            if (handleStyle == HandleStyle.PUSH_TO_OPEN) {
                hardware[pcabFmt(resolve, R.string.pcab_hw_push, "مكبس فتح باللمس (Push Latch)")] = doorCount
            }

            if (numberOfShelves > 0) {
                hardware[pcabFmt(resolve, R.string.pcab_hw_pins, "حوامل أرفف نيكل (Shelf Support Pins)")] = numberOfShelves * 4
            }
        }

        if (toeKickHeightMm > 0f) {
            hardware[pcabFmt(resolve, R.string.pcab_hw_legs_fmt, "أرجل بلاستيك إيطالي قابلة للتعديل %1${'$'}d مم", toeKickHeightMm.toInt())] = 4
        }

        return hardware
    }

    companion object {
        fun calculateAluminumSummaryForCabinets(
            cabinets: List<ParametricCabinet>,
            wastePercentageOverride: Float? = null,
            standardBarLengthMeters: Float = 6.0f,
            resolve: ((Int, Array<out Any>) -> String)? = null
        ): AluminumCalculationSummary {
            val allCuts = cabinets.flatMap { it.generateAluminumCuts(resolve) }
            val horizMeters = allCuts
                .filter { it.orientation == AluminumBarOrientation.HORIZONTAL }
                .sumOf { it.totalLengthMeters.toDouble() }
                .toFloat()
            val vertMeters = allCuts
                .filter { it.orientation == AluminumBarOrientation.VERTICAL }
                .sumOf { it.totalLengthMeters.toDouble() }
                .toFloat()
            val netMeters = horizMeters + vertMeters
            val avgWastePct = wastePercentageOverride
                ?: cabinets.map { it.aluminumWastePercentage }.average().toFloat().takeIf { !it.isNaN() }
                ?: 8f
            val grossMeters = netMeters * (1f + (avgWastePct.coerceAtLeast(0f) / 100f))
            val barCount = if (grossMeters <= 0f) 0 else ceil(grossMeters / standardBarLengthMeters.coerceAtLeast(1f)).toInt()

            return AluminumCalculationSummary(
                cuts = allCuts,
                horizontalTotalMeters = horizMeters,
                verticalTotalMeters = vertMeters,
                netLinearMeters = netMeters,
                wastePercentage = avgWastePct,
                grossLinearMetersWithWaste = grossMeters,
                standardBarLengthMeters = standardBarLengthMeters,
                requiredStandardBarsCount = barCount
            )
        }
    }
}

/**
 * Standard factory Melamine / MDF board dimensions available in workshops.
 */
data class StandardMelamineSheetSize(
    val id: String,
    val titleAr: String,
    val lengthMm: Float,
    val widthMm: Float,
    val titleRes: Int = 0
) {
    val areaSqM: Float get() = (lengthMm * widthMm) / 1_000_000f

    companion object {
        val DEFAULT_SIZES = listOf(
            StandardMelamineSheetSize(
                id = "std_244_122",
                titleAr = "قياسي عالمي 244×122 سم (2440×1220 مم)",
                titleRes = R.string.pcab_sheet_std,
                lengthMm = 2440f,
                widthMm = 1220f
            ),
            StandardMelamineSheetSize(
                id = "jumbo_280_207",
                titleAr = "جامبو أوروبي 280×207 سم (2800×2070 مم)",
                titleRes = R.string.pcab_sheet_jumbo,
                lengthMm = 2800f,
                widthMm = 2070f
            ),
            StandardMelamineSheetSize(
                id = "long_305_122",
                titleAr = "لوح طويل 305×122 سم (3050×1220 مم)",
                titleRes = R.string.pcab_sheet_long,
                lengthMm = 3050f,
                widthMm = 1220f
            ),
            StandardMelamineSheetSize(
                id = "wide_244_183",
                titleAr = "لوح عريض 244×183 سم (2440×1830 مم)",
                titleRes = R.string.pcab_sheet_wide,
                lengthMm = 2440f,
                widthMm = 1830f
            ),
            StandardMelamineSheetSize(
                id = "med_210_170",
                titleAr = "لوح متوسط 210×170 سم (2100×1700 مم)",
                titleRes = R.string.pcab_sheet_mid,
                lengthMm = 2100f,
                widthMm = 1700f
            )
        )
    }
}

/**
 * Workshop configuration for controlling the standard raw stock dimensions of
 * Aluminum Profile Bars and Melamine / MDF Boards.
 */
data class StandardMaterialDimensionsConfig(
    val melamineSheetLengthMm: Float = 2440f,
    val melamineSheetWidthMm: Float = 1220f,
    val melamineBoardThicknessMm: Float = 18f,
    val backPanelThicknessMm: Float = 8f,
    val sheetEdgeTrimMm: Float = 10f,
    val woodSawKerfMm: Float = 3.2f,
    val aluminumStandardBarLengthMm: Float = 6000f,
    val aluminumProfileSectionMm: Float = 45f,
    val aluminumWallThicknessMm: Float = 1.8f,
    val aluminumSawKerfMm: Float = 4.0f,
    val aluminumBarEndTrimMm: Float = 10f
) {
    val singleMelamineSheetAreaSqM: Float
        get() = (melamineSheetLengthMm * melamineSheetWidthMm) / 1_000_000f
}

