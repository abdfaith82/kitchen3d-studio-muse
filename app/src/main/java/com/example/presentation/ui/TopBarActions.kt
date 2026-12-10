package com.example.presentation.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R
import com.example.presentation.viewmodel.ViewMode

/**
 * Phase C Slice 1 — Top bar redesign (audit F1).
 *
 * The old top bar held 29 IconButtons plus a live-cost badge, a guest chip,
 * a unit-system pill and a 3-segment view-mode switcher inside the
 * non-scrollable TopAppBar.actions slot — 35 invokable targets, of which the
 * guest chip and the upgrade button were two entry points to the same
 * "upgrade to account" action, i.e. 34 DISTINCT actions. On a portrait
 * phone only ~4 of them were reachable; the rest were clipped off-screen.
 *
 * The new bar shows at most 4 core controls (Undo, Redo, Clean Canvas, live
 * cost badge) plus an overflow menu (⋮) holding every other action. This
 * file is the single source of truth for ALL top-bar actions: the screen
 * renders its core buttons and its overflow menu from [buildTopBarActions],
 * and [com.example.TopBarActionsTest] asserts the hard invariant —
 * old distinct count (34) + the v2.0 camera-reset action (1) + the
 * Phase B cloud-render glTF export (1) == core (4) + menu (32) — so no
 * feature can become unreachable.
 *
 * Nothing here calls the ViewModel directly: each descriptor dispatches its
 * [TopBarActionIds] id through `onAction`, and KitchenStudioScreen maps the
 * id to exactly the call the old IconButton performed.
 */
object TopBarActionIds {
    const val UNDO = "undo"
    const val REDO = "redo"
    const val CLEAN_CANVAS = "clean_canvas"
    const val LIVE_COST_BADGE = "live_cost_badge"
    const val PROJECTS_MANAGER = "projects_manager"
    const val UPGRADE_TO_ACCOUNT = "upgrade_to_account"
    const val SIGN_OUT = "sign_out"
    const val TOGGLE_SIDEBAR = "toggle_sidebar"
    const val GEMINI_AI_DESIGNER = "gemini_ai_designer"
    const val SMART_ACCESSORIES = "smart_accessories"
    const val UNIT_SYSTEM_TOGGLE = "unit_system_toggle"
    const val CABINET_FILLER = "cabinet_filler"
    const val ALU_MELAMINE_CALCULATOR = "alu_melamine_calculator"
    const val ALUMINUM_BAR_NESTING = "aluminum_bar_nesting"
    const val VIEW_MODE_3D = "view_mode_3d"
    const val VIEW_MODE_2D = "view_mode_2d"
    const val VIEW_MODE_SPLIT = "view_mode_split"
    const val RESET_CAMERA_VIEW = "reset_camera_view"
    const val SKETCH_CANVAS = "sketch_canvas"
    const val PERSPECTIVE_OVERLAY = "perspective_overlay"
    const val MODEL_IMPORTER = "model_importer"
    const val PARAMETRIC_CABINET = "parametric_cabinet"
    const val SMART_LAYOUT = "smart_layout"
    const val SMART_TILING = "smart_tiling"
    const val GROWTH_TOUR = "growth_tour"
    const val WATER_ELECTRIC = "water_electric"
    const val CUT_LIST = "cut_list"
    const val NESTING_OPTIMIZER = "nesting_optimizer"
    const val RENDER_STUDIO = "render_studio"
    const val CINEMATIC_PRO = "cinematic_pro"
    const val GLOBAL_STUDIO = "global_studio"
    const val GLOBAL_OPTIONS = "global_options"
    const val BILL_OF_MATERIALS = "bill_of_materials"
    const val EXPORT_JSON = "export_json"
    const val EXPORT_STUDIO = "export_studio"
    const val CLOUD_GLTF_EXPORT = "export_cloud_gltf"
    // v2.3 — Gemini quick preview: captures the live Filament view and
    // turns the screenshot into a photorealistic image via Gemini image
    // generation. An AI preview, never an accurate render — the dialog
    // labels it so, and only the screenshot leaves the device.
    const val GEMINI_QUICK_PREVIEW = "gemini_quick_preview"

    /** Distinct actions in the OLD top bar (see file header). */
    const val TOTAL_ACTION_COUNT = 37

    /** The 4 core controls that stay visible in the bar (badge included). */
    val CORE_IDS: List<String> = listOf(UNDO, REDO, CLEAN_CANVAS, LIVE_COST_BADGE)

    /** Every distinct old action id, in display order (core first, then menu). */
    val ALL_IDS: List<String> = listOf(
        UNDO,
        REDO,
        CLEAN_CANVAS,
        LIVE_COST_BADGE,
        PROJECTS_MANAGER,
        UPGRADE_TO_ACCOUNT,
        SIGN_OUT,
        TOGGLE_SIDEBAR,
        GEMINI_AI_DESIGNER,
        SMART_ACCESSORIES,
        UNIT_SYSTEM_TOGGLE,
        CABINET_FILLER,
        ALU_MELAMINE_CALCULATOR,
        ALUMINUM_BAR_NESTING,
        VIEW_MODE_3D,
        VIEW_MODE_2D,
        VIEW_MODE_SPLIT,
        // v2.0 viewport fix — full camera reset ("fit to screen"), added
        // after the view-mode actions it belongs with. This is the 35th
        // action: the old bar's 34 + this recovery action.
        RESET_CAMERA_VIEW,
        SKETCH_CANVAS,
        PERSPECTIVE_OVERLAY,
        MODEL_IMPORTER,
        PARAMETRIC_CABINET,
        SMART_LAYOUT,
        SMART_TILING,
        GROWTH_TOUR,
        WATER_ELECTRIC,
        CUT_LIST,
        NESTING_OPTIMIZER,
        RENDER_STUDIO,
        CINEMATIC_PRO,
        GLOBAL_STUDIO,
        GLOBAL_OPTIONS,
        BILL_OF_MATERIALS,
        EXPORT_JSON,
        EXPORT_STUDIO,
        // Phase B — cloud-render glTF export (36th action: the old 34 +
        // the v2.0 camera-reset + this export).
        CLOUD_GLTF_EXPORT,
        // v2.3 — Gemini quick preview (37th action).
        GEMINI_QUICK_PREVIEW
    )
}

/** Dynamic state the top-bar actions depend on (from KitchenEditorUiState). */
data class TopBarActionInput(
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isCleanCanvasMode: Boolean = false,
    val isSidebarOpen: Boolean = false,
    val isMetric: Boolean = true,
    val viewMode: ViewMode = ViewMode.PERSPECTIVE_3D,
    val isGuestMode: Boolean = false,
    val hasSignOut: Boolean = false,
    val hasUpgrade: Boolean = false
)

/**
 * One top-bar action. Exactly one of [labelRes] / [labelText] must be set:
 * most actions reuse an existing `main_*_desc` string, the three view-mode
 * actions reuse the [ViewMode.title] labels (no new strings needed).
 */
data class TopBarActionDescriptor(
    val id: String,
    val labelRes: Int? = null,
    val labelText: String? = null,
    val icon: ImageVector,
    val tint: Color = AppColors.Accent,
    val enabled: Boolean = true,
    val selected: Boolean = false,
    val visible: Boolean = true,
    val isCore: Boolean = false,
    val testTag: String = "",
    val onClick: () -> Unit = {}
) {
    init {
        require((labelRes == null) != (labelText == null)) {
            "TopBarActionDescriptor '$id' needs exactly one of labelRes / labelText"
        }
    }
}

/**
 * Builds the full top-bar action list in display order. Pure function of
 * [input] plus the [onAction] dispatcher — safe to call from a JVM unit test.
 */
fun buildTopBarActions(
    input: TopBarActionInput,
    onAction: (String) -> Unit = {}
): List<TopBarActionDescriptor> {
    fun click(id: String): () -> Unit = { onAction(id) }
    return listOf(
        TopBarActionDescriptor(
            id = TopBarActionIds.UNDO,
            labelRes = R.string.main_undo_desc,
            icon = Icons.Default.Undo,
            tint = if (input.canUndo) AppColors.Accent else AppColors.Disabled,
            enabled = input.canUndo,
            isCore = true,
            testTag = "undo_button",
            onClick = click(TopBarActionIds.UNDO)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.REDO,
            labelRes = R.string.main_redo_desc,
            icon = Icons.Default.Redo,
            tint = if (input.canRedo) AppColors.Accent else AppColors.Disabled,
            enabled = input.canRedo,
            isCore = true,
            testTag = "redo_button",
            onClick = click(TopBarActionIds.REDO)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.CLEAN_CANVAS,
            labelRes = R.string.main_toggle_panels_desc,
            icon = if (input.isCleanCanvasMode) Icons.Default.VisibilityOff else Icons.Default.Visibility,
            tint = if (input.isCleanCanvasMode) AppColors.Warning else AppColors.SuccessLight,
            isCore = true,
            testTag = "toggle_clean_canvas_btn",
            onClick = click(TopBarActionIds.CLEAN_CANVAS)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.LIVE_COST_BADGE,
            labelRes = R.string.main_cost_distribution_desc,
            icon = Icons.Default.PieChart,
            tint = AppColors.SuccessLight,
            isCore = true,
            testTag = "top_bar_live_total_cost_badge",
            onClick = click(TopBarActionIds.LIVE_COST_BADGE)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.PROJECTS_MANAGER,
            labelRes = R.string.main_projects_sync_desc,
            icon = Icons.Default.FolderSpecial,
            tint = AppColors.Accent,
            testTag = "top_bar_open_projects_btn",
            onClick = click(TopBarActionIds.PROJECTS_MANAGER)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.UPGRADE_TO_ACCOUNT,
            labelRes = R.string.main_sign_in_google_desc,
            icon = Icons.Default.Login,
            tint = AppColors.SuccessLight,
            visible = input.isGuestMode && input.hasUpgrade,
            testTag = "upgrade_to_account_btn",
            onClick = click(TopBarActionIds.UPGRADE_TO_ACCOUNT)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.SIGN_OUT,
            labelRes = if (input.isGuestMode) R.string.main_sign_out_guest else R.string.main_sign_out_google,
            icon = Icons.Default.Logout,
            tint = AppColors.ErrorLight,
            visible = input.hasSignOut,
            testTag = "top_bar_sign_out_btn",
            onClick = click(TopBarActionIds.SIGN_OUT)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.TOGGLE_SIDEBAR,
            labelRes = R.string.main_toggle_sidebar_desc,
            icon = if (input.isSidebarOpen) Icons.Default.ViewSidebar else Icons.Default.MenuOpen,
            tint = if (input.isSidebarOpen) AppColors.SuccessLight else AppColors.TextSecondary,
            testTag = "toggle_collapsible_sidebar_btn",
            onClick = click(TopBarActionIds.TOGGLE_SIDEBAR)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.GEMINI_AI_DESIGNER,
            labelRes = R.string.main_gemini_desc,
            icon = Icons.Default.AutoAwesome,
            tint = AppColors.PurpleSoft,
            testTag = "open_gemini_ai_designer_button",
            onClick = click(TopBarActionIds.GEMINI_AI_DESIGNER)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.SMART_ACCESSORIES,
            labelRes = R.string.main_accessories_desc,
            icon = Icons.Default.Build,
            tint = AppColors.WarningLight,
            testTag = "open_smart_accessories_button",
            onClick = click(TopBarActionIds.SMART_ACCESSORIES)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.UNIT_SYSTEM_TOGGLE,
            labelRes = if (input.isMetric) R.string.main_unit_metric else R.string.main_unit_imperial,
            icon = Icons.Default.SwapHoriz,
            tint = AppColors.AccentSoft,
            testTag = "top_bar_unit_system_toggle_btn",
            onClick = click(TopBarActionIds.UNIT_SYSTEM_TOGGLE)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.CABINET_FILLER,
            labelRes = R.string.main_filler_desc,
            icon = Icons.Default.ViewColumn,
            tint = AppColors.TealLight,
            testTag = "open_cabinet_filler_button",
            onClick = click(TopBarActionIds.CABINET_FILLER)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.ALU_MELAMINE_CALCULATOR,
            labelRes = R.string.main_aluminum_calc_desc,
            icon = Icons.Default.Calculate,
            tint = AppColors.Accent,
            testTag = "open_alu_melamine_calc_button",
            onClick = click(TopBarActionIds.ALU_MELAMINE_CALCULATOR)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.ALUMINUM_BAR_NESTING,
            labelRes = R.string.main_bar_nesting_desc,
            icon = Icons.Default.Straighten,
            tint = AppColors.Success,
            testTag = "open_aluminum_bar_nesting_button",
            onClick = click(TopBarActionIds.ALUMINUM_BAR_NESTING)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.VIEW_MODE_3D,
            labelText = ViewMode.PERSPECTIVE_3D.title,
            icon = Icons.Default.ViewInAr,
            tint = AppColors.Accent,
            selected = input.viewMode == ViewMode.PERSPECTIVE_3D,
            testTag = "top_bar_view_mode_3d",
            onClick = click(TopBarActionIds.VIEW_MODE_3D)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.VIEW_MODE_2D,
            labelText = ViewMode.FLOORPLAN_2D.title,
            icon = Icons.Default.BorderOuter,
            tint = AppColors.Accent,
            selected = input.viewMode == ViewMode.FLOORPLAN_2D,
            testTag = "top_bar_view_mode_2d",
            onClick = click(TopBarActionIds.VIEW_MODE_2D)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.VIEW_MODE_SPLIT,
            labelRes = R.string.main_split_view,
            icon = Icons.Default.ViewColumn,
            tint = AppColors.Accent,
            selected = input.viewMode == ViewMode.SPLIT_VIEW,
            testTag = "top_bar_view_mode_split",
            onClick = click(TopBarActionIds.VIEW_MODE_SPLIT)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.RESET_CAMERA_VIEW,
            labelRes = R.string.cam_reset,
            icon = Icons.Default.RestartAlt,
            tint = AppColors.WarningLight,
            testTag = "top_bar_reset_camera_view_btn",
            onClick = click(TopBarActionIds.RESET_CAMERA_VIEW)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.SKETCH_CANVAS,
            labelRes = R.string.main_sketch_desc,
            icon = Icons.Default.Gesture,
            tint = AppColors.Accent,
            testTag = "open_sketch_button",
            onClick = click(TopBarActionIds.SKETCH_CANVAS)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.PERSPECTIVE_OVERLAY,
            labelRes = R.string.main_perspective_desc,
            icon = Icons.Default.ViewInAr,
            tint = AppColors.Warning,
            testTag = "open_ar_overlay_button",
            onClick = click(TopBarActionIds.PERSPECTIVE_OVERLAY)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.MODEL_IMPORTER,
            labelRes = R.string.main_import_desc,
            icon = Icons.Default.FolderOpen,
            tint = AppColors.SuccessLight,
            testTag = "open_importer_button",
            onClick = click(TopBarActionIds.MODEL_IMPORTER)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.PARAMETRIC_CABINET,
            labelRes = R.string.main_parametric_desc,
            icon = Icons.Default.Tune,
            tint = AppColors.Warning,
            testTag = "open_parametric_cabinet_button",
            onClick = click(TopBarActionIds.PARAMETRIC_CABINET)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.SMART_LAYOUT,
            labelRes = R.string.main_smart_layout_desc,
            icon = Icons.Default.AutoAwesome,
            tint = AppColors.PurpleLight,
            testTag = "open_smart_layout_button",
            onClick = click(TopBarActionIds.SMART_LAYOUT)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.SMART_TILING,
            labelRes = R.string.main_smart_tiling_desc,
            icon = Icons.Default.GridOn,
            tint = AppColors.AccentLight,
            testTag = "open_smart_tiling_button",
            onClick = click(TopBarActionIds.SMART_TILING)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.GROWTH_TOUR,
            labelRes = R.string.main_growth_tour_desc,
            icon = Icons.Default.PlayCircle,
            tint = AppColors.PurpleLight,
            testTag = "open_growth_tour_button",
            onClick = click(TopBarActionIds.GROWTH_TOUR)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.WATER_ELECTRIC,
            labelRes = R.string.main_water_electric_desc,
            icon = Icons.Default.WaterDrop,
            tint = AppColors.Accent,
            testTag = "open_water_electric_button",
            onClick = click(TopBarActionIds.WATER_ELECTRIC)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.CUT_LIST,
            labelRes = R.string.main_cut_list_desc,
            icon = Icons.Default.ListAlt,
            tint = AppColors.Warning,
            testTag = "open_cut_list_button",
            onClick = click(TopBarActionIds.CUT_LIST)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.NESTING_OPTIMIZER,
            labelRes = R.string.main_nesting_desc,
            icon = Icons.Default.ContentCut,
            tint = AppColors.Accent,
            testTag = "open_nesting_button",
            onClick = click(TopBarActionIds.NESTING_OPTIMIZER)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.RENDER_STUDIO,
            labelRes = R.string.main_render_desc,
            icon = Icons.Default.CameraAlt,
            tint = AppColors.PurpleBright,
            testTag = "open_render_studio_button",
            onClick = click(TopBarActionIds.RENDER_STUDIO)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.CINEMATIC_PRO,
            labelRes = R.string.main_cinematic_desc,
            icon = Icons.Default.MovieCreation,
            tint = AppColors.PinkLight,
            testTag = "open_cinematic_pro_button",
            onClick = click(TopBarActionIds.CINEMATIC_PRO)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.GLOBAL_STUDIO,
            labelRes = R.string.main_global_studio_desc,
            icon = Icons.Default.Public,
            tint = AppColors.CyanBright,
            testTag = "open_global_studio_button",
            onClick = click(TopBarActionIds.GLOBAL_STUDIO)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.GLOBAL_OPTIONS,
            labelRes = R.string.main_global_options_desc,
            icon = Icons.Default.Settings,
            tint = AppColors.SuccessLight,
            testTag = "open_global_options_button",
            onClick = click(TopBarActionIds.GLOBAL_OPTIONS)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.BILL_OF_MATERIALS,
            labelRes = R.string.main_bom_desc,
            icon = Icons.Default.ReceiptLong,
            tint = AppColors.Success,
            testTag = "open_bom_button",
            onClick = click(TopBarActionIds.BILL_OF_MATERIALS)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.EXPORT_JSON,
            labelRes = R.string.main_export_json_desc,
            icon = Icons.Default.DataObject,
            tint = AppColors.SuccessLight,
            testTag = "open_json_export_button",
            onClick = click(TopBarActionIds.EXPORT_JSON)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.EXPORT_STUDIO,
            labelRes = R.string.main_export_desc,
            icon = Icons.Default.Share,
            tint = AppColors.Accent,
            testTag = "open_export_studio_button",
            onClick = click(TopBarActionIds.EXPORT_STUDIO)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.CLOUD_GLTF_EXPORT,
            // No new string: adding one key needs all 11 locales for the
            // parity test. The label is Arabic-first like the view-mode
            // titles, which also use labelText.
            labelText = "تصدير glTF للرندر السحابي",
            icon = Icons.Default.CloudUpload,
            tint = AppColors.CyanBright,
            testTag = "top_bar_export_cloud_gltf_btn",
            onClick = click(TopBarActionIds.CLOUD_GLTF_EXPORT)
        ),
        TopBarActionDescriptor(
            id = TopBarActionIds.GEMINI_QUICK_PREVIEW,
            // Same no-new-string rule as CLOUD_GLTF_EXPORT above.
            labelText = "معاينة سريعة بجيميناي",
            icon = Icons.Default.AutoAwesome,
            tint = AppColors.WarningLight,
            testTag = "top_bar_gemini_quick_preview_btn",
            onClick = click(TopBarActionIds.GEMINI_QUICK_PREVIEW)
        )
    )
}
