package com.example

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Slice 7 — strings migration pass 1 (Phase A).
 * Slice 2 — strings migration pass 2 (Phase D): ExportStudioDialog
 * (156 export_* keys) + AluminumMelamineCalculatorDialog (81 calc_* keys).
 * Slice 2b — strings migration pass 3 (Phase D): PerspectiveOverlayScreen
 * (93 persp_* keys) + AluminumBarNestingDialog (73 nest_* keys) +
 * KitchenMediaDialog (79 media_* keys) + CabinetAssetLibrary archetypes
 * (3 asset_* keys).
 *
 * Pure-JVM guard: every string key in the default (Arabic) strings.xml must
 * exist in values-en/strings.xml and vice versa (except app_name, which the
 * English locale inherits), and every formatted string must use the same
 * positional placeholders (%1$s, %2$d, …) in both locales — otherwise a
 * stringResource(R.string.x, …) call crashes at runtime with
 * MissingFormatArgumentException / FormatFlagsConversionMismatchException.
 *
 * Pass 2 adds: every MIGRATED key (export_* / calc_*) must exist in all 11
 * locale files (values + values-en/fr/es/pt/tr/de/it/zh/ja/ko), with identical
 * placeholders and no empty value. Pass 3 (Slice 2b) adds persp_* / nest_* /
 * media_* / asset_* to the same 11-locale requirement (Slice 7 added
 * values-zh/ja/ko). Phase A keys (main_*, materials_*,
 * room_*, projects_*, options_*) are only required in ar + en — the other
 * nine locales fall back to the Arabic default for them until a later pass
 * migrates them. The 36-key AppLocale.kt dictionary is NOT duplicated here:
 * it stays the single source for the Global Studio dialog and is covered by
 * GlobalRealismTest.
 */
class StringsParityTest {

    private fun resFile(relative: String): File {
        val candidates = listOf(File(relative), File("app/$relative"))
        val found = candidates.firstOrNull { it.exists() }
        assertTrue("strings file not found under test working dir: $relative", found != null)
        return found!!
    }

    private fun loadStrings(file: File): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val out = mutableMapOf<String, String>()
        val nodes = doc.getElementsByTagName("string")
        for (i in 0 until nodes.length) {
            val el = nodes.item(i)
            val name = el.attributes.getNamedItem("name").nodeValue
            val value = el.textContent ?: ""
            require(!out.containsKey(name)) { "duplicate string key '$name' in ${file.path}" }
            out[name] = value
        }
        return out
    }

    private val formatArg = Regex("%(\\d+)\\$[0-9.]*[sdif]")

    private val locales = listOf(
        "values", "values-en", "values-fr", "values-es",
        "values-pt", "values-tr", "values-de", "values-it",
        "values-zh", "values-ja", "values-ko"
    )

    private val migratedPrefixes = listOf("export_", "calc_", "persp_", "nest_", "media_", "asset_", "render_", "nestopt_", "modelimp_", "photocab_", "cinepro_", "vp2_", "tcb_", "fet_", "fill_", "pcab_", "sketch_", "cut_", "bom_", "ergo_", "vp3_", "gem_", "we_", "cat_", "sl_", "cam_", "til_", "asv_", "matctl_", "lay_", "elcat_", "eltype_", "fincat_", "fin_", "harm_", "sev_", "rule_", "ergox_", "gstyle_", "cine_", "acc_", "pbrcat_", "pbr_", "ref_", "vm_", "pdf_", "repo_")

    private fun loadAllLocales(): Map<String, Map<String, String>> =
        locales.associateWith { loadStrings(resFile("src/main/res/$it/strings.xml")) }

    private fun migratedKeys(ar: Map<String, String>): Set<String> =
        ar.keys.filter { key -> migratedPrefixes.any { key.startsWith(it) } }.toSet()

    @Test
    fun defaultAndEnglishKeysMatch() {
        val ar = loadStrings(resFile("src/main/res/values/strings.xml"))
        val en = loadStrings(resFile("src/main/res/values-en/strings.xml"))
        assertTrue("expected the migrated string set to be substantial", ar.size >= 450)
        // app_name lives only in the default file; English inherits it.
        assertEquals(ar.keys - "app_name", en.keys)
    }

    @Test
    fun formatPlaceholdersMatchAcrossLocales() {
        val ar = loadStrings(resFile("src/main/res/values/strings.xml"))
        val en = loadStrings(resFile("src/main/res/values-en/strings.xml"))
        for ((key, arValue) in ar) {
            val enValue = en[key] ?: continue
            val arArgs = formatArg.findAll(arValue).map { it.groupValues[1] }.toSortedSet()
            val enArgs = formatArg.findAll(enValue).map { it.groupValues[1] }.toSortedSet()
            assertEquals("placeholder mismatch for key '$key': ar=$arValue en=$enValue", arArgs, enArgs)
        }
    }

    @Test
    fun noEmptyStrings() {
        val ar = loadStrings(resFile("src/main/res/values/strings.xml"))
        val en = loadStrings(resFile("src/main/res/values-en/strings.xml"))
        (ar + en).forEach { (key, value) ->
            assertTrue("empty string for key '$key'", value.isNotBlank())
        }
    }

    @Test
    fun migratedKeysExistInAllLocales() {
        val all = loadAllLocales()
        val ar = all.getValue("values")
        val migrated = migratedKeys(ar)
        // 156 export_* + 81 calc_* keys + 248 Slice 2b keys
        // (93 persp_* + 73 nest_* + 79 media_* + 3 asset_*) + 73 render_*
        // keys (Phase E Batch 1: RenderStudioDialog) + 64 nestopt_*
        // keys (Phase E Batch 2: NestingOptimizerDialog) + 59 modelimp_*
        // keys (Phase E Batch 3: ModelImporterDialog) + 48 photocab_*
        // keys (Phase E Batch 4: PhotoCabinetDesignerDialog) + 47 cinepro_*
        // keys (Phase E Batch 5: CinematicProDialog) + 59 vp2_*
        // keys (Phase E Batch 6: Viewport2D) + 36 tcb_* + 37 fet_* + 32 fill_*
        // keys (Phase E Batch 7: TransformControlsBar, FloatingEditorToolbar, CabinetFillerToolDialog) + 34 pcab_* + 31 sketch_* + 22 cut_*
        // keys (Phase E Batch 8: ParametricCabinetDialog, SketchCanvasDialog, CutListDialog) + 31 bom_* + 28 ergo_* + 29 vp3_*
        // keys (Phase E Batch 9: BillOfMaterialsDialog, ErgonomicValidationDialog, Viewport3D) + 27 gem_* + 23 we_* + 23 cat_* + 16 sl_* + 18 cam_* + 16 til_* + 15 asv_* + 11 matctl_* + 13 lay_*
        // keys (Phase E Batch 10: GeminiKitchenDesignDialog, WaterElectricDialog, CatalogBottomSheet, SmartLayoutDialog, CameraControlPanel, SmartTilingDialog, AutoSaveStatusDialog, MaterialsController, LayersPanelDialog)
        // keys (Phase E Batch 11: KitchenElementType 78 + MaterialFinish 48 + ErgonomicValidationEngine 51 + GlobalKitchenStyle 41 + CinematicRealismEngine 41 + InternalAccessory 33 + RealisticMaterialLibrary 30 + ReferenceKitchenPreset 25).
        // keys (Phase E Batch 12: ParametricCabinetEngine 70 + AutomaticFillerEngine 38 + AluminumBarNestingOptimizer 33 + CabinetAssetLibrary 19).
        // keys (Phase E Batch 13: KitchenEditorViewModel 59 + PdfBlueprintExporter 64 + GeminiKitchenDesignService 21 + KitchenProjectRepositoryImpl 3).
        assertEquals(1931, migrated.size)
        for ((locale, map) in all) {
            val missing = migrated - map.keys
            assertTrue("locale $locale is missing migrated keys: $missing", missing.isEmpty())
        }
    }

    @Test
    fun formatPlaceholdersMatchAcrossAllLocales() {
        val all = loadAllLocales()
        val ar = all.getValue("values")
        for ((key, arValue) in ar) {
            val arArgs = formatArg.findAll(arValue).map { it.groupValues[1] }.toSortedSet()
            for ((locale, map) in all) {
                val value = map[key] ?: continue
                val args = formatArg.findAll(value).map { it.groupValues[1] }.toSortedSet()
                assertEquals(
                    "placeholder mismatch for key '$key' in $locale: ar=$arValue $locale=$value",
                    arArgs, args
                )
            }
        }
    }

    @Test
    fun noEmptyStringsInAnyLocale() {
        for (locale in locales) {
            val map = loadStrings(resFile("src/main/res/$locale/strings.xml"))
            map.forEach { (key, value) ->
                assertTrue("empty string for key '$key' in $locale", value.isNotBlank())
            }
        }
    }
}
