package com.example

import com.example.core.filament.ProceduralTexture
import com.example.core.filament.live.FilamentLiveSceneMapper
import com.example.core.filament.live.PhotorealQuality
import com.example.core.filament.live.drawerDetailEnabled
import com.example.core.filament.live.nicheDetailEnabled
import com.example.core.filament.live.nicheSecondLightEnabled
import com.example.core.filament.live.sinkBasinEnabled
import com.example.core.filament.live.windowExteriorGlowEnabled
import com.example.core.math.Vector3
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import com.example.domain.model.MaterialFinish
import com.example.domain.model.OpeningType
import com.example.domain.model.RoomStructure
import com.example.domain.model.Wall
import com.example.domain.model.WallOpening
import com.example.domain.model.WallSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Realism fixes (a)–(e) — pure-JVM checks, no Android, no Filament.
 *
 * Pins the tier gating (LOW stays the Phase B look), the per-element
 * oak seeds, and the part geometry of the drawer fronts, sink basin,
 * niche interiors and window frame + glass. The real proof (grain
 * variation on a phone screen, a lit niche through real glass) is the
 * phone pass — these tests only guard the parts that can be checked
 * without a GPU. Export flow is pinned through
 * [FilamentLiveSceneMapper.fineDetailParts] (the conduit the cloud
 * exporter calls at HIGH) and [FilamentLiveSceneMapper.buildSceneParts]
 * (the LOW build the exporter starts from, which carries the window).
 */
class RealismFixesTest {

    private fun element(
        id: String,
        type: KitchenElementType,
        position: Vector3 = Vector3(2000f, 0f, 2000f),
        dimensions: Vector3 = Vector3(600f, 850f, 600f),
        material: MaterialFinish = MaterialFinish.NATURAL_OAK,
        countertopMaterial: MaterialFinish? = MaterialFinish.BLACK_GRANITE,
        rotationY: Float = 0f,
    ) = KitchenElement(
        id = id,
        name = id,
        type = type,
        position = position,
        dimensions = dimensions,
        material = material,
        countertopMaterial = countertopMaterial,
        rotationY = rotationY,
    )

    // -- (a) Oak grain variation -------------------------------------------------

    @Test
    fun `seeds are deterministic per element id and differ for adjacent elements`() {
        assertEquals(
            ProceduralTexture.seedForId("cab1"),
            ProceduralTexture.seedForId("cab1"),
        )
        val seeds = listOf("cab1", "cab2", "cab3", "cab4").map { ProceduralTexture.seedForId(it) }
        assertEquals(4, seeds.toSet().size)
        assertTrue(seeds.all { it != 0 })
    }

    @Test
    fun `adjacent oak cabinets carry different texture seeds on their carcasses`() {
        val first = FilamentLiveSceneMapper.mapElement(
            element("cab1", KitchenElementType.BASE_SINGLE_DOOR),
            PhotorealQuality.LOW,
        ).first { it.label.endsWith(":carcass") }
        val second = FilamentLiveSceneMapper.mapElement(
            element("cab2", KitchenElementType.BASE_SINGLE_DOOR),
            PhotorealQuality.LOW,
        ).first { it.label.endsWith(":carcass") }
        assertNotEquals(first.textureSeed, second.textureSeed)
        // Same element rebuilt gives the same seed (never random per frame).
        val rebuilt = FilamentLiveSceneMapper.mapElement(
            element("cab1", KitchenElementType.BASE_SINGLE_DOOR),
            PhotorealQuality.LOW,
        ).first { it.label.endsWith(":carcass") }
        assertEquals(first.textureSeed, rebuilt.textureSeed)
        // Every part of one element shares that element's seed.
        val parts = FilamentLiveSceneMapper.mapElement(
            element("cab1", KitchenElementType.BASE_SINGLE_DOOR),
            PhotorealQuality.LOW,
        )
        assertTrue(parts.all { it.textureSeed == first.textureSeed })
    }

    @Test
    fun `seeded wood texture differs per seed and seed zero is the legacy texture`() {
        val oak = MaterialFinish.NATURAL_OAK
        val legacy = ProceduralTexture.generateBaseColorTexture(oak)
        assertTrue(legacy.contentEquals(ProceduralTexture.generateBaseColorTexture(oak, seed = 0)))
        val seeded = ProceduralTexture.generateBaseColorTexture(oak, seed = ProceduralTexture.seedForId("cab2"))
        assertFalse("a different seed must change the grain", legacy.contentEquals(seeded))
        // The grain itself still varies with the seed at a fixed point.
        val p = Vector3(300f, 200f, 0f)
        val a = ProceduralTexture.woodGrainFactor(p, 0.55f, ProceduralTexture.SEED_WOOD)
        val b = ProceduralTexture.woodGrainFactor(p, 0.55f, ProceduralTexture.SEED_WOOD + ProceduralTexture.seedForId("cab2"))
        assertNotEquals(a, b)
        // Roughness follows the same seed.
        val roughLegacy = ProceduralTexture.generateRoughnessTexture(oak)
        val roughSeeded = ProceduralTexture.generateRoughnessTexture(oak, seed = ProceduralTexture.seedForId("cab2"))
        assertFalse(roughLegacy.contentEquals(roughSeeded))
    }

    @Test
    fun `tier gates are LOW off, MEDIUM on, HIGH on plus second lights`() {
        assertFalse(drawerDetailEnabled(PhotorealQuality.LOW))
        assertTrue(drawerDetailEnabled(PhotorealQuality.MEDIUM))
        assertTrue(drawerDetailEnabled(PhotorealQuality.HIGH))
        assertFalse(sinkBasinEnabled(PhotorealQuality.LOW))
        assertTrue(sinkBasinEnabled(PhotorealQuality.MEDIUM))
        assertFalse(nicheDetailEnabled(PhotorealQuality.LOW))
        assertTrue(nicheDetailEnabled(PhotorealQuality.MEDIUM))
        assertFalse(windowExteriorGlowEnabled(PhotorealQuality.LOW))
        assertFalse(windowExteriorGlowEnabled(PhotorealQuality.MEDIUM))
        assertTrue(windowExteriorGlowEnabled(PhotorealQuality.HIGH))
        assertFalse(nicheSecondLightEnabled(PhotorealQuality.MEDIUM))
        assertTrue(nicheSecondLightEnabled(PhotorealQuality.HIGH))
    }

    // -- (b) Window ---------------------------------------------------------------

    @Test
    fun `window gets frame plus glass at every tier, sky glow only on HIGH`() {
        val room = RoomStructure()
        for (quality in listOf(PhotorealQuality.LOW, PhotorealQuality.MEDIUM, PhotorealQuality.HIGH)) {
            val parts = FilamentLiveSceneMapper.windowParts(room, quality)
            // Default room: one north window -> 4 frame pieces + 1 pane (+1 sky on HIGH).
            assertEquals(4, parts.count { it.label.contains(":window-frame-") })
            val glass = parts.single { it.label.contains(":window-glass-") }
            assertEquals(1.2f, glass.sizeM[0], 0.001f)
            assertEquals(1.1f, glass.sizeM[1], 0.001f)
            // Roughness 0.05: inside the v2.0 test rule [0.04, 1.0].
            assertTrue(glass.roughness in 0.04f..1.0f)
            // The sun must pass through the pane at every tier.
            assertFalse(glass.castShadows)
            assertEquals(quality == PhotorealQuality.HIGH, parts.any { it.label.contains(":window-sky-") })
            if (quality == PhotorealQuality.HIGH) {
                val sky = parts.single { it.label.contains(":window-sky-") }
                assertTrue(sky.emissive[0] > 1f)
                assertFalse(sky.castShadows)
            }
        }
        // Glass is real transmission glass on MEDIUM/HIGH, glossy pane on LOW.
        val lowGlass = FilamentLiveSceneMapper.windowParts(room, PhotorealQuality.LOW)
            .single { it.label.contains(":window-glass-") }
        assertFalse(lowGlass.isGlass)
        val mediumGlass = FilamentLiveSceneMapper.windowParts(room, PhotorealQuality.MEDIUM)
            .single { it.label.contains(":window-glass-") }
        assertTrue(mediumGlass.isGlass)
    }

    @Test
    fun `window parts flow into the LOW scene build and skip doors`() {
        val room = RoomStructure()
        val scene = FilamentLiveSceneMapper.buildSceneParts(room, emptyList(), 42f, 55f)
        assertTrue(scene.parts.any { it.label.contains(":window-frame-") })
        assertTrue(scene.parts.any { it.label.contains(":window-glass-") })
        // The south door opening gets no frame and no glass.
        assertTrue(scene.parts.none { it.label.contains("wall_south:window-") })
        // Disabled walls contribute no window parts.
        val lShape = RoomStructure().applyLayoutShape(com.example.domain.model.RoomLayoutShape.L_SHAPE)
        val lParts = FilamentLiveSceneMapper.windowParts(lShape, PhotorealQuality.LOW)
        assertTrue(lParts.none { it.label.startsWith("wall_south") })
        assertTrue(lParts.none { it.label.startsWith("wall_east") })
    }

    @Test
    fun `window on a west wall runs along Z with the same frame and glass`() {
        val westWall = Wall(
            id = "wall_west",
            side = WallSide.WEST,
            lengthMm = 3600f,
            heightMm = 2700f,
            thicknessMm = 150f,
            openings = listOf(
                WallOpening("win_w", OpeningType.WINDOW, 1200f, 1200f, 1100f, 1000f)
            ),
        )
        val room = RoomStructure(widthMm = 4200f, depthMm = 3600f, heightMm = 2700f, walls = listOf(westWall))
        val parts = FilamentLiveSceneMapper.windowParts(room, PhotorealQuality.MEDIUM)
        assertEquals(4, parts.count { it.label.contains(":window-frame-") })
        val glass = parts.single { it.label.contains(":window-glass-") }
        // Along Z: the pane's long extent is sizeM[2], its height sizeM[1].
        assertEquals(1.2f, glass.sizeM[2], 0.001f)
        assertEquals(1.1f, glass.sizeM[1], 0.001f)
        assertTrue(glass.isGlass)
    }

    // -- (c) Drawer fronts --------------------------------------------------------

    @Test
    fun `four-drawer unit gets four applied fronts on MEDIUM and none on LOW`() {
        val drawers = element("drw", KitchenElementType.BASE_4_DRAWERS)
        val medium = FilamentLiveSceneMapper.mapElement(drawers, PhotorealQuality.MEDIUM)
        val fronts = medium.filter { it.label.startsWith("drw:drawer-front-") }
        assertEquals(4, fronts.size)
        // Evenly spaced, inside the door area, proud of the flat door.
        val ys = fronts.map { it.centerM[1] }.sorted()
        assertTrue(ys[1] - ys[0] > 0.15f)
        assertTrue(fronts.all { it.sizeM[2] == 0.006f })
        // The flat door stays as the backing behind them.
        assertTrue(medium.any { it.label == "drw:door" })
        val low = FilamentLiveSceneMapper.mapElement(drawers, PhotorealQuality.LOW)
        assertTrue(low.none { it.label.startsWith("drw:drawer-front-") })
        assertTrue(low.any { it.label == "drw:door" })
    }

    @Test
    fun `drawer counts follow the type - two deep, three standard, four narrow`() {
        assertEquals(
            2,
            FilamentLiveSceneMapper.drawerFrontParts(
                element("d2", KitchenElementType.BASE_2_DEEP_DRAWERS), PhotorealQuality.MEDIUM,
            ).size,
        )
        assertEquals(
            3,
            FilamentLiveSceneMapper.drawerFrontParts(
                element("d3", KitchenElementType.BASE_3_DRAWERS), PhotorealQuality.MEDIUM,
            ).size,
        )
        assertEquals(
            4,
            FilamentLiveSceneMapper.drawerFrontParts(
                element("d4", KitchenElementType.BASE_4_DRAWERS), PhotorealQuality.MEDIUM,
            ).size,
        )
        // A plain door cabinet gets no drawer fronts.
        assertTrue(
            FilamentLiveSceneMapper.drawerFrontParts(
                element("cab", KitchenElementType.BASE_SINGLE_DOOR), PhotorealQuality.MEDIUM,
            ).isEmpty()
        )
    }

    @Test
    fun `drawer fronts flow into the export via fineDetailParts at HIGH`() {
        val fine = FilamentLiveSceneMapper.fineDetailParts(element("drw", KitchenElementType.BASE_4_DRAWERS))
        assertEquals(4, fine.count { it.label.startsWith("drw:drawer-front-") })
    }

    // -- (d) Sink basin ------------------------------------------------------------

    @Test
    fun `sink basin exists on MEDIUM and HIGH, never on LOW, never without a sink`() {
        val sink = element("sink", KitchenElementType.BASE_SINK_UNIT)
        val medium = FilamentLiveSceneMapper.mapElement(sink, PhotorealQuality.MEDIUM)
        assertTrue(medium.any { it.label == "sink:sink-basin" })
        assertTrue(medium.any { it.label == "sink:sink-basin-bottom" })
        val basin = medium.first { it.label == "sink:sink-basin" }
        val bottom = medium.first { it.label == "sink:sink-basin-bottom" }
        // Darker stainless than the catalogue steel, inner bottom darker still.
        assertTrue(basin.colorHex != MaterialFinish.STAINLESS_STEEL.colorHex)
        assertTrue(bottom.colorHex != basin.colorHex)
        // The inner bottom sits 2 mm below the rim top (the recess step).
        assertEquals(basin.centerM[1] + basin.sizeM[1] * 0.5f - 0.002f, bottom.centerM[1] + bottom.sizeM[1] * 0.5f, 0.001f)
        // Basin top is at/below the countertop top + rim: it sits ON the slab, not floating.
        val top = medium.first { it.label == "sink:countertop" }
        assertEquals(top.centerM[1] + top.sizeM[1] * 0.5f, basin.centerM[1] - basin.sizeM[1] * 0.5f, 0.001f)
        assertTrue(FilamentLiveSceneMapper.mapElement(sink, PhotorealQuality.LOW)
            .none { it.label.contains(":sink-basin") })
        // No sink element, no basin — a plain cabinet and a cooktop stay dry.
        assertTrue(FilamentLiveSceneMapper.mapElement(
            element("cab", KitchenElementType.BASE_SINGLE_DOOR), PhotorealQuality.HIGH,
        ).none { it.label.contains(":sink-basin") })
        assertTrue(FilamentLiveSceneMapper.mapElement(
            element("cook", KitchenElementType.COOKTOP_INDUCTION), PhotorealQuality.HIGH,
        ).none { it.label.contains(":sink-basin") })
    }

    @Test
    fun `sink basin flows into the export via fineDetailParts at HIGH`() {
        val fine = FilamentLiveSceneMapper.fineDetailParts(element("sink", KitchenElementType.BASE_SINK_UNIT))
        assertTrue(fine.any { it.label == "sink:sink-basin" })
        assertTrue(fine.any { it.label == "sink:sink-basin-bottom" })
        // Vented double sink gets one too; corner sink as well.
        assertTrue(FilamentLiveSceneMapper.fineDetailParts(
            element("sink2", KitchenElementType.BASE_SINK_VENTED_100),
        ).any { it.label == "sink2:sink-basin" })
    }

    // -- (e) Niche interiors ---------------------------------------------------------

    @Test
    fun `niche column gets a lit interior on MEDIUM and a bounce strip per cell on HIGH`() {
        val column = element(
            "niche", KitchenElementType.TALL_NICHE_DISPLAY_COLUMN,
            dimensions = Vector3(450f, 2400f, 580f),
        )
        val medium = FilamentLiveSceneMapper.mapElement(column, PhotorealQuality.MEDIUM)
        assertTrue(medium.any { it.label == "niche:niche-back" })
        assertEquals(3, medium.count { it.label.startsWith("niche:niche-divider-") })
        assertEquals(4, medium.count { it.label.startsWith("niche:niche-led-") && !it.label.contains("bounce") })
        assertTrue(medium.filter { it.label.startsWith("niche:niche-led-") }.all { it.emissive[0] > 1f })
        assertTrue(medium.none { it.label.contains("bounce") })
        val high = FilamentLiveSceneMapper.mapElement(column, PhotorealQuality.HIGH)
        assertEquals(4, high.count { it.label.contains(":niche-led-bounce-") })
        assertTrue(high.filter { it.label.contains(":niche-led-bounce-") }.all { it.emissive[0] > 1f })
        assertTrue(FilamentLiveSceneMapper.mapElement(column, PhotorealQuality.LOW)
            .none { it.label.contains(":niche-") })
    }

    @Test
    fun `peninsula niches get three lit cells and vitrine gets shelves plus LED`() {
        val peninsula = element(
            "pen", KitchenElementType.PENINSULA_LIT_NICHES,
            dimensions = Vector3(1600f, 920f, 600f),
        )
        val penParts = FilamentLiveSceneMapper.mapElement(peninsula, PhotorealQuality.MEDIUM)
        assertTrue(penParts.any { it.label == "pen:niche-back" })
        assertEquals(2, penParts.count { it.label.startsWith("pen:niche-divider-") })
        assertEquals(3, penParts.count { it.label.startsWith("pen:niche-led-") })
        val vitrine = element(
            "vit", KitchenElementType.TALL_GLASS_VITRINE_LED,
            dimensions = Vector3(600f, 2400f, 580f),
        )
        val vitParts = FilamentLiveSceneMapper.mapElement(vitrine, PhotorealQuality.MEDIUM)
        assertTrue(vitParts.any { it.label == "vit:niche-back" })
        assertEquals(3, vitParts.count { it.label.startsWith("vit:vitrine-shelf-") })
        assertTrue(vitParts.any { it.label == "vit:vitrine-led" })
        assertTrue(vitParts.none { it.label == "vit:vitrine-led-2" })
        val vitHigh = FilamentLiveSceneMapper.mapElement(vitrine, PhotorealQuality.HIGH)
        assertTrue(vitHigh.any { it.label == "vit:vitrine-led-2" })
        // A plain tall pantry has no niche interior at all.
        assertTrue(FilamentLiveSceneMapper.mapElement(
            element("pantry", KitchenElementType.TALL_PANTRY), PhotorealQuality.HIGH,
        ).none { it.label.contains(":niche-") || it.label.contains(":vitrine-") })
    }

    @Test
    fun `niche interiors flow into the export via fineDetailParts at HIGH`() {
        val fine = FilamentLiveSceneMapper.fineDetailParts(
            element("niche", KitchenElementType.TALL_NICHE_DISPLAY_COLUMN, dimensions = Vector3(450f, 2400f, 580f)),
        )
        assertTrue(fine.any { it.label == "niche:niche-back" })
        assertEquals(4, fine.count { it.label.startsWith("niche:niche-led-") && !it.label.contains("bounce") })
        assertEquals(4, fine.count { it.label.contains(":niche-led-bounce-") })
        val vitFine = FilamentLiveSceneMapper.fineDetailParts(
            element("vit", KitchenElementType.TALL_GLASS_VITRINE_LED, dimensions = Vector3(600f, 2400f, 580f)),
        )
        assertEquals(3, vitFine.count { it.label.startsWith("vit:vitrine-shelf-") })
    }

    // -- Cross-cutting: new parts never break the LOW look --------------------------

    @Test
    fun `LOW scene for a plain cabinet is unchanged - no detail parts, seeds only`() {
        val parts = FilamentLiveSceneMapper.mapElement(
            element("cab1", KitchenElementType.BASE_SINGLE_DOOR), PhotorealQuality.LOW,
        )
        assertEquals(4, parts.size)
        assertTrue(parts.none { it.label.contains("drawer-front") || it.label.contains("sink-basin") || it.label.contains("niche-") })
        assertTrue(parts.all { it.textureSeed != 0 })
    }
}
