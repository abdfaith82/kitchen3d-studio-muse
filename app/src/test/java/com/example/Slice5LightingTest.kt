package com.example

import com.example.core.filament.OffscreenRenderer4K
import com.example.core.filament.PbrMaterial
import com.example.core.filament.live.FilamentLiveSceneMapper
import com.example.core.filament.live.LiveLightKind
import com.example.core.filament.LedSpotLight
import com.example.core.math.AABB
import com.example.core.math.Vector3
import com.example.domain.model.MaterialFinish
import com.example.domain.model.RoomStructure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Phase B Slice 5 — lighting honesty.
 *
 * 1. LED occlusion in the CPU ray tracer: one shadow ray per LED, so
 *    LED light cannot leak through walls/cabinets.
 * 2. Floor roughness passthrough: a matte concrete floor (0.55) no
 *    longer renders glossy.
 * 3. The fixed-alpha fakes are gone from the old live view.
 * 4. Filament live view: the sun switches off at night (0 lux, no
 *    shadows) and the walk-mode ceiling is the sun-through-window model.
 */
class Slice5LightingTest {

    // -- LED occlusion ----------------------------------------------------------

    private fun opaqueBox(min: Vector3, max: Vector3) =
        OffscreenRenderer4K.BoxCollider(
            aabb = AABB(min, max),
            material = PbrMaterial(
                id = "test_opaque",
                nameAr = "اختبار",
                nameEn = "test",
                baseColor = Vector3(0.5f, 0.5f, 0.5f),
                roughness = 0.8f,
                metallic = 0f
            )
        )

    private fun glassBox(min: Vector3, max: Vector3) =
        OffscreenRenderer4K.BoxCollider(
            aabb = AABB(min, max),
            material = PbrMaterial(
                id = "test_glass",
                nameAr = "اختبار",
                nameEn = "test",
                baseColor = Vector3(0.5f, 0.5f, 0.5f),
                roughness = 0.05f,
                metallic = 0f,
                transmission = 0.9f
            )
        )

    private fun ledAt(x: Float, y: Float, z: Float) =
        LedSpotLight(id = "led_test", positionMm = Vector3(x, y, z))

    @Test
    fun `LED lights an open countertop point`() {
        val led = ledAt(2100f, 1400f, 1800f)
        val blocked = OffscreenRenderer4K.isLedOccluded(
            surfacePoint = Vector3(2100f, 900f, 1800f),
            surfaceNormal = Vector3(0f, 1f, 0f),
            led = led,
            colliders = emptyList()
        )
        assertFalse(blocked)
    }

    @Test
    fun `LED cannot shine through a cabinet between it and the surface`() {
        val led = ledAt(2100f, 1400f, 1800f)
        // Tall cabinet standing on the countertop line between LED and point.
        val cabinet = opaqueBox(
            Vector3(2000f, 1000f, 1700f),
            Vector3(2200f, 1300f, 1900f)
        )
        assertTrue(
            OffscreenRenderer4K.isLedOccluded(
                surfacePoint = Vector3(2100f, 900f, 1800f),
                surfaceNormal = Vector3(0f, 1f, 0f),
                led = led,
                colliders = listOf(cabinet)
            )
        )
        // Same cabinet moved aside: the ray is open again.
        val aside = opaqueBox(
            Vector3(3000f, 1000f, 1700f),
            Vector3(3200f, 1300f, 1900f)
        )
        assertFalse(
            OffscreenRenderer4K.isLedOccluded(
                surfacePoint = Vector3(2100f, 900f, 1800f),
                surfaceNormal = Vector3(0f, 1f, 0f),
                led = led,
                colliders = listOf(aside)
            )
        )
    }

    @Test
    fun `LED cannot shine through a wall but passes glass`() {
        val led = ledAt(2100f, 1400f, 500f)
        val point = Vector3(2100f, 900f, 2500f)
        val normal = Vector3(0f, 1f, 0f)
        val wall = opaqueBox(Vector3(0f, 0f, 1400f), Vector3(4200f, 2700f, 1500f))
        assertTrue(
            OffscreenRenderer4K.isLedOccluded(point, normal, led, listOf(wall))
        )
        val glassWall = glassBox(Vector3(0f, 0f, 1400f), Vector3(4200f, 2700f, 1500f))
        assertFalse(
            OffscreenRenderer4K.isLedOccluded(point, normal, led, listOf(glassWall))
        )
    }

    // -- Floor roughness ----------------------------------------------------------

    @Test
    fun `matte concrete floor keeps its roughness and loses the clearcoat`() {
        val room = RoomStructure(floorMaterial = MaterialFinish.CONCRETE_LOFT_FLOOR)
        val mat = OffscreenRenderer4K.floorPbrMaterial(room)
        assertEquals(0.55f, mat.roughness, 0.001f)
        assertEquals(0.0f, mat.clearcoat, 0.001f)
    }

    @Test
    fun `polished marble floor keeps its roughness and its clearcoat`() {
        val room = RoomStructure(floorMaterial = MaterialFinish.MARBLE_WHITE_FLOOR)
        val mat = OffscreenRenderer4K.floorPbrMaterial(room)
        assertEquals(0.08f, mat.roughness, 0.001f)
        assertEquals(0.88f, mat.clearcoat, 0.001f)
    }

    @Test
    fun `mid parquet floor keeps its roughness without clearcoat`() {
        val room = RoomStructure(floorMaterial = MaterialFinish.PARQUET_OAK_FLOOR)
        val mat = OffscreenRenderer4K.floorPbrMaterial(room)
        assertEquals(0.40f, mat.roughness, 0.001f)
        assertEquals(0.0f, mat.clearcoat, 0.001f)
    }

    // -- Fake reflections / shadows are gone --------------------------------------

    private fun sourceFile(relative: String): File {
        val candidates = listOf(File(relative), File("app/$relative"))
        return candidates.firstOrNull { it.exists() }
            ?: error("source file not found under test working dir: $relative")
    }

    private fun readSource(relative: String): String =
        sourceFile(relative).readText()

    @Test
    fun `old live view no longer draws the fake floor reflections and sun patch`() {
        val src = readSource(
            "src/main/java/com/example/presentation/ui/RealisticKitchenRenderer3D.kt"
        )
        assertFalse(src.contains("Glossy Floor Specular Reflections"))
        assertFalse(src.contains("Window Daylight Sun Floor Patches"))
        assertFalse(src.contains("spotCols"))
        assertFalse(src.contains("haloAlpha"))
        assertFalse(src.contains("Countertop Clearcoat Specular Reflection"))
        // The geometry-based directional cast shadow stays: it is a real
        // projection along the sun vector, not a fixed-alpha fake.
        assertTrue(src.contains("Directional Sun Cast Shadow"))
    }

    @Test
    fun `old live view no longer draws fixed-alpha contact shadows`() {
        val renderer = readSource(
            "src/main/java/com/example/presentation/ui/RealisticKitchenRenderer3D.kt"
        )
        assertFalse(renderer.contains("Outer soft penumbra shadow"))
        assertFalse(renderer.contains("Core contact AO shadow"))
        val viewport = readSource(
            "src/main/java/com/example/presentation/ui/Viewport3D.kt"
        )
        assertFalse(viewport.contains("Soft contact shadow: grounds floor-standing"))
        assertFalse(viewport.contains("shadowPath(1.12f"))
    }

    @Test
    fun `exporter no longer forces the floor glossy`() {
        val src = readSource(
            "src/main/java/com/example/core/filament/OffscreenRenderer4K.kt"
        )
        assertFalse(src.contains("coerceAtMost(0.14f)"))
    }

    // -- Filament live view: night sun + ceiling ----------------------------------

    @Test
    fun `night sun is zero lux and casts no shadows`() {
        val night = FilamentLiveSceneMapper.mapSun(42f, 55f, 0f)
        assertEquals(LiveLightKind.SUN, night.kind)
        assertEquals(0f, night.intensity, 0.001f)
        assertFalse(night.castShadows)
    }

    @Test
    fun `day sun is unchanged`() {
        val day = FilamentLiveSceneMapper.mapSun(42f, 55f)
        assertEquals(100_000f, day.intensity, 0.001f)
        assertTrue(day.castShadows)
        val scene = FilamentLiveSceneMapper.buildSceneParts(
            RoomStructure(), emptyList(), 42f, 55f, sunIntensityLux = 0f
        )
        assertEquals(0f, scene.sun.intensity, 0.001f)
        assertFalse(scene.sun.castShadows)
    }

    @Test
    fun `orbit scene has no ceiling and walk scene has a shadow-casting one`() {
        val room = RoomStructure()
        val orbit = FilamentLiveSceneMapper.buildSceneParts(room, emptyList(), 42f, 55f)
        assertTrue(orbit.parts.none { it.label == "ceiling" })
        val walk = FilamentLiveSceneMapper.buildSceneParts(
            room, emptyList(), 42f, 55f, includeCeiling = true
        )
        val ceiling = walk.parts.single { it.label == "ceiling" }
        assertTrue(ceiling.castShadows)
        assertTrue(ceiling.receiveShadows)
        // 20 mm slab whose bottom sits at the room height.
        assertEquals((room.heightMm + 10f) * 0.001f, ceiling.centerM[1], 0.001f)
        assertEquals(0.02f, ceiling.sizeM[1], 0.001f)
        assertEquals(room.widthMm * 0.001f, ceiling.sizeM[0], 0.001f)
        assertEquals(0.78f, ceiling.roughness, 0.001f)
    }
}
