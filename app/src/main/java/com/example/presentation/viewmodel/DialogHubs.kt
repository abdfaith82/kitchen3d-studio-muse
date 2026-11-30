package com.example.presentation.viewmodel

/**
 * Phase C Slice 4 — dialog consolidation (audit F18: 31 dialogs -> 17).
 *
 * Related dialogs are merged into ONE tabbed hub dialog each; every feature
 * survives as a tab — nothing is removed. The hub entry carries the tab to
 * open, so every old entry point still opens its dialog, now on the right
 * tab (e.g. opening "cut list" opens [ActiveDialog.MaterialsHub] with
 * [MaterialsHubTab.CUT_LIST]).
 *
 * The [DialogMergeMap] is the single source of truth for the merge: it maps
 * every pre-Slice-4 dialog id to exactly one merged dialog + tab, and lists
 * every live dialog. [DialogConsolidationTest] asserts the map is complete
 * (22 legacy ids, no duplicates) and the live count is 17.
 *
 * Removed without a merge target: [ActiveDialog.Templates] was a dead entry
 * — nothing ever opened it (the templates AlertDialog opens directly from
 * the bottom bar via `showTemplatesDialog` in KitchenStudioScreen).
 *
 * Tab selection inside a hub is `rememberSaveable(initialTab)` in the hub
 * composable, so rotation keeps the selected tab, while opening the hub
 * from another entry point re-selects the requested tab.
 */
enum class MaterialsHubTab {
    CALCULATOR, BAR_NESTING, NESTING_OPTIMIZER, CUT_LIST, BILL_OF_MATERIALS
}

enum class RenderHubTab {
    RENDER_STUDIO, CINEMATIC_PRO
}

enum class GlobalHubTab {
    STUDIO, OPTIONS
}

enum class ProjectsHubTab {
    PROJECTS, AUTO_SAVE
}

enum class CabinetHubTab {
    PARAMETRIC, PHOTO
}

enum class SmartHubTab {
    LAYOUT, TILING, WATER_ELECTRIC
}

enum class ImportHubTab {
    IMPORTER, PERSPECTIVE
}

enum class AccessoriesHubTab {
    ACCESSORIES, FILLER
}

enum class AiMediaHubTab {
    GEMINI, MEDIA
}

object DialogMergeMap {
    /**
     * Every pre-Slice-4 dialog id -> exactly one merged dialog + tab.
     * 22 entries: 5 materials/cuts + 2 render + 2 global + 2 projects +
     * 2 cabinet + 3 smart + 2 import + 2 accessories + 2 AI/media.
     */
    val legacyMappings: List<Pair<String, ActiveDialog>> = listOf(
        // Materials & cutting hub (5 -> 1)
        "AluminumMelamineCalculator" to ActiveDialog.MaterialsHub(MaterialsHubTab.CALCULATOR),
        "AluminumBarNesting" to ActiveDialog.MaterialsHub(MaterialsHubTab.BAR_NESTING),
        "NestingOptimizer" to ActiveDialog.MaterialsHub(MaterialsHubTab.NESTING_OPTIMIZER),
        "CutList" to ActiveDialog.MaterialsHub(MaterialsHubTab.CUT_LIST),
        "BillOfMaterialsDialog" to ActiveDialog.MaterialsHub(MaterialsHubTab.BILL_OF_MATERIALS),
        // Render hub (2 -> 1)
        "RenderStudio" to ActiveDialog.RenderHub(RenderHubTab.RENDER_STUDIO),
        "CinematicPro" to ActiveDialog.RenderHub(RenderHubTab.CINEMATIC_PRO),
        // Global hub (2 -> 1)
        "GlobalStudio" to ActiveDialog.GlobalHub(GlobalHubTab.STUDIO),
        "GlobalOptions" to ActiveDialog.GlobalHub(GlobalHubTab.OPTIONS),
        // Projects hub (2 -> 1)
        "ProjectsManager" to ActiveDialog.ProjectsHub(ProjectsHubTab.PROJECTS),
        "AutoSaveSettings" to ActiveDialog.ProjectsHub(ProjectsHubTab.AUTO_SAVE),
        // Cabinet hub (2 -> 1)
        "ParametricCabinet" to ActiveDialog.CabinetHub(CabinetHubTab.PARAMETRIC),
        "PhotoCabinetDesigner" to ActiveDialog.CabinetHub(CabinetHubTab.PHOTO),
        // Smart tools hub (3 -> 1)
        "SmartLayout" to ActiveDialog.SmartHub(SmartHubTab.LAYOUT),
        "SmartTiling" to ActiveDialog.SmartHub(SmartHubTab.TILING),
        "WaterElectric" to ActiveDialog.SmartHub(SmartHubTab.WATER_ELECTRIC),
        // Import & AR camera hub (2 -> 1)
        "ModelImporterDialog" to ActiveDialog.ImportHub(ImportHubTab.IMPORTER),
        "PerspectiveOverlay" to ActiveDialog.ImportHub(ImportHubTab.PERSPECTIVE),
        // Accessories hub (2 -> 1)
        "SmartAccessories" to ActiveDialog.AccessoriesHub(AccessoriesHubTab.ACCESSORIES),
        "CabinetFillerTool" to ActiveDialog.AccessoriesHub(AccessoriesHubTab.FILLER),
        // AI & media hub (2 -> 1)
        "GeminiAiDesigner" to ActiveDialog.AiMediaHub(AiMediaHubTab.GEMINI),
        "KitchenMedia" to ActiveDialog.AiMediaHub(AiMediaHubTab.MEDIA)
    )

    fun resolveLegacy(name: String): ActiveDialog? =
        legacyMappings.firstOrNull { it.first == name }?.second

    /**
     * Every live dialog (hubs at their default tab). 17 total:
     * 8 standalone (Catalog, RoomSettings, Materials, Layers, SketchCanvas,
     * ExportStudio, ErgonomicInspector, GrowthTour) + 9 hubs.
     */
    val allDialogs: List<ActiveDialog> = listOf(
        ActiveDialog.Catalog,
        ActiveDialog.RoomSettings,
        ActiveDialog.Materials,
        ActiveDialog.Layers,
        ActiveDialog.SketchCanvas,
        ActiveDialog.ExportStudio,
        ActiveDialog.ErgonomicInspector,
        ActiveDialog.GrowthTour,
        ActiveDialog.MaterialsHub(),
        ActiveDialog.RenderHub(),
        ActiveDialog.GlobalHub(),
        ActiveDialog.ProjectsHub(),
        ActiveDialog.CabinetHub(),
        ActiveDialog.SmartHub(),
        ActiveDialog.ImportHub(),
        ActiveDialog.AccessoriesHub(),
        ActiveDialog.AiMediaHub()
    )
}
