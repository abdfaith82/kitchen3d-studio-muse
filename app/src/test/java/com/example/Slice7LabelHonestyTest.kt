package com.example

import com.example.core.camera.ProCameraMode
import com.example.presentation.ui.ArchVizRenderMode
import com.example.core.filament.CinematicLens
import com.example.core.filament.CinematicMoodPreset
import com.example.core.filament.CinematicTimeOfDay
import com.example.core.filament.EnvironmentPreset
import com.example.core.filament.FalseColorBrightnessMap
import com.example.core.filament.FilmLook
import com.example.core.filament.OffscreenRenderer4K
import com.example.core.filament.PbrMaterial
import com.example.core.filament.ReferenceRealismEngine
import com.example.core.filament.RenderAspectRatio
import com.example.core.filament.RenderQuality
import com.example.core.filament.RenderResolutionPreset
import com.example.core.math.NearPlaneClipper
import com.example.core.math.Vector3
import com.example.presentation.ui.OverlayMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Phase B Slice 7 — label honesty pass.
 *
 * Pure-JVM guards that the UI never again promises an engine, a resolution
 * or a measurement the app does not really deliver:
 *  - no "V-Ray / Corona" anywhere in user-facing copy (no such engine exists);
 *  - "8K" only where the pixels really are 7680x4320, and never on the
 *    photo-overlay mode (it renders nothing at 8K);
 *  - night presets carry no fake sun lux (NOAA: 0 lux below the horizon);
 *  - the saved filename and the progress text use the ACTUAL rendered size;
 *  - the false-colour map is a relative-brightness view, not a lux meter;
 *  - the gamma-2.2 sRGB approximation is pinned (it is kept deliberately —
 *    the exact curve would silently shift every rendered pixel).
 */
class Slice7LabelHonestyTest {

    private val forbidden = listOf("v-ray", "vray", "corona", "في-راي", "كورونا")


    // Slice 2b — OverlayMode titles moved to resources (persp_mode_*); resolve
    // the Arabic default from res/values/strings.xml, like StringsParityTest.
    private fun overlayModeTitleAr(mode: OverlayMode): String {
        val key = when (mode) {
            OverlayMode.CALIBRATE_PERSPECTIVE -> "persp_mode_calibrate"
            OverlayMode.SMART_INPAINTING -> "persp_mode_inpaint"
            OverlayMode.PLACE_CABINETS -> "persp_mode_place"
            OverlayMode.IMAGE_TO_IMAGE_RENDER -> "persp_mode_render"
            OverlayMode.JSON_OBJECT_EDITOR -> "persp_mode_json"
            OverlayMode.AR_MATERIAL_SWAPPER -> "persp_mode_ar"
        }
        val candidates = listOf(
            java.io.File("src/main/res/values/strings.xml"),
            java.io.File("app/src/main/res/values/strings.xml")
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("strings.xml not found under test working dir")
        val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance()
            .newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        for (i in 0 until nodes.length) {
            val el = nodes.item(i)
            if (el.attributes.getNamedItem("name").nodeValue == key) return el.textContent
        }
        error("key $key not found in strings.xml")
    }

    /** Every user-facing title/subtitle/description in the render pipeline. */
    private fun userFacingCopy(): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        RenderResolutionPreset.entries.forEach {
            out += "resolution ${it.name} Ar" to it.titleAr
            out += "resolution ${it.name} En" to it.titleEn
        }
        CinematicMoodPreset.entries.forEach {
            out += "mood ${it.name} title" to it.titleAr
            out += "mood ${it.name} subtitle" to it.subtitleAr
        }
        EnvironmentPreset.entries.forEach {
            out += "env ${it.name} Ar" to it.titleAr
            out += "env ${it.name} En" to it.titleEn
        }
        CinematicTimeOfDay.entries.forEach {
            out += "time ${it.name} Ar" to it.titleAr
            out += "time ${it.name} En" to it.titleEn
            out += "time ${it.name} desc" to it.descriptionAr
        }
        CinematicLens.entries.forEach {
            out += "lens ${it.name} Ar" to it.titleAr
            out += "lens ${it.name} En" to it.titleEn
            out += "lens ${it.name} use" to it.useCaseAr
        }
        FilmLook.entries.forEach {
            out += "film ${it.name} Ar" to it.titleAr
            out += "film ${it.name} En" to it.titleEn
        }
        RenderAspectRatio.entries.forEach {
            out += "aspect ${it.name}" to it.titleAr
        }
        ProCameraMode.entries.forEach {
            out += "camera ${it.name} Ar" to it.titleAr
            out += "camera ${it.name} En" to it.titleEn
            out += "camera ${it.name} desc" to it.descriptionAr
        }
        ArchVizRenderMode.entries.forEach {
            out += "archviz ${it.name} label" to it.labelAr
            out += "archviz ${it.name} badge" to it.badgeAr
        }
        OverlayMode.entries.forEach {
            out += "overlay ${it.name}" to overlayModeTitleAr(it)
        }
        RenderQuality.entries.forEach {
            out += "quality ${it.name} Ar" to it.titleAr
            out += "quality ${it.name} En" to it.titleEn
        }
        return out
    }

    @Test
    fun `no V-Ray or Corona anywhere in user-facing copy`() {
        for ((label, text) in userFacingCopy()) {
            val lower = text.lowercase()
            for (bad in forbidden) {
                assertFalse("'$label' still promises '$bad': $text", lower.contains(bad))
            }
        }
    }

    @Test
    fun `8K is only claimed where the pixels really are 7680x4320`() {
        val preset = RenderResolutionPreset.UHD_8K
        assertEquals(7680, preset.width)
        assertEquals(4320, preset.height)
        // The photo-overlay mode renders nothing at 8K: its title must not say so.
        for (mode in OverlayMode.entries) {
            assertFalse(
                "overlay mode '${mode.name}' still claims 8K: ${overlayModeTitleAr(mode)}",
                overlayModeTitleAr(mode).contains("8K", ignoreCase = true)
            )
        }
        // The live-view style badges must not claim 8K either.
        for (mode in ArchVizRenderMode.entries) {
            assertFalse(
                "archviz mode '${mode.name}' still claims 8K: ${mode.badgeAr}",
                mode.badgeAr.contains("8K", ignoreCase = true)
            )
        }
    }

    @Test
    fun `night presets carry no fake sun lux`() {
        // NOAA / DaylightSimulation: below the horizon the sun is 0 lux.
        assertEquals(0f, CinematicTimeOfDay.NIGHT_LUXURY.sunLux, 0.001f)
        assertEquals(0f, CinematicTimeOfDay.CANDLELIT_DINNER.sunLux, 0.001f)
        assertTrue("night sun must be below the horizon",
            CinematicTimeOfDay.NIGHT_LUXURY.sunElevation < 0f)
        assertTrue("candlelit sun must be below the horizon",
            CinematicTimeOfDay.CANDLELIT_DINNER.sunElevation < 0f)
        // Blue hour is just after sunset: sun below the horizon, only a
        // faint twilight fill — never a 12000-lux "sun".
        assertTrue("blue-hour sun must be below the horizon",
            CinematicTimeOfDay.BLUE_HOUR.sunElevation < 0f)
        assertTrue("blue-hour lux must be twilight, not daylight",
            CinematicTimeOfDay.BLUE_HOUR.sunLux in 0f..1000f)
        // Day presets keep a real sun.
        assertTrue(CinematicTimeOfDay.MIDDAY_SUN.sunLux > 50_000f)
        assertTrue(CinematicTimeOfDay.GOLDEN_HOUR.sunLux > 50_000f)
        // The night mood preset in the render studio: same rule.
        val night = CinematicMoodPreset.LUXURY_NIGHT_LED_3000K
        assertEquals(0f, night.sunIntensityLux, 0.001f)
        assertTrue(night.sunElevation < 0f)
    }

    @Test
    fun `85mm lens does not claim the lens itself isolates the background`() {
        val use = CinematicLens.FOCAL_85.useCaseAr
        assertFalse("FOCAL_85 still claims lens isolation: $use", use.contains("مع عزل خلفية"))
        assertTrue("FOCAL_85 must credit the aperture: $use", use.contains("فتحة العدسة"))
    }

    @Test
    fun `cinematic orbit does not promise shallow depth of field by itself`() {
        val desc = ProCameraMode.CINEMATIC_ORBIT.descriptionAr
        assertFalse("orbit still promises shallow DoF: $desc", desc.contains("عمق ميدان ضحل"))
        assertTrue("orbit must point at the export settings: $desc",
            desc.contains("إعدادات التصدير"))
    }

    @Test
    fun `stepped-down 8K resolves to the real size and the filename says so`() {
        // Small heap (512 MB): 8K buffers (663 MB) do not fit half the heap.
        val small = OffscreenRenderer4K.resolveRenderSize(
            RenderResolutionPreset.UHD_8K, equirectangular = false,
            maxHeapBytes = 512L * 1024L * 1024L
        )
        assertEquals(3840 to 2160, small)
        val name = OffscreenRenderer4K.renderFileName(small.first, small.second, 123L)
        assertEquals("kitchen_render_123_3840x2160.png", name)
        assertFalse("filename must not claim the requested preset", name.contains("UHD_8K"))
        assertFalse("filename must not claim 8K for a 4K file", name.contains("8K"))
        // Big heap: the real 8K survives, and the filename says 8K truthfully.
        val big = OffscreenRenderer4K.resolveRenderSize(
            RenderResolutionPreset.UHD_8K, equirectangular = false,
            maxHeapBytes = 32L * 1024L * 1024L * 1024L
        )
        assertEquals(7680 to 4320, big)
        assertEquals(
            "kitchen_render_1_7680x4320.png",
            OffscreenRenderer4K.renderFileName(big.first, big.second, 1L)
        )
        // FHD always fits, even on a tiny heap.
        assertEquals(
            1920 to 1080,
            OffscreenRenderer4K.resolveRenderSize(
                RenderResolutionPreset.FHD_1080P, equirectangular = false,
                maxHeapBytes = 1024L * 1024L
            )
        )
    }

    @Test
    fun `false-colour map is a relative brightness view, endpoints unchanged`() {
        assertEquals(0xFF00008B.toInt(), FalseColorBrightnessMap.colorForLuminance(0f))
        assertEquals(0xFFFF0000.toInt(), FalseColorBrightnessMap.colorForLuminance(1f))
        assertEquals(0xFF00C800.toInt(), FalseColorBrightnessMap.colorForLuminance(0.5f))
        val dim = FalseColorBrightnessMap.colorForLuminance(0.1f)
        val bright = FalseColorBrightnessMap.colorForLuminance(0.9f)
        assertTrue("map must order dim before bright", dim != bright)
    }

    @Test
    fun `near-plane segment clipping keeps the visible part`() {
        val near = 25f
        // Fully in front: unchanged.
        val a = Vector3(0f, 0f, 100f)
        val b = Vector3(0f, 0f, 200f)
        assertEquals(a to b, NearPlaneClipper.clipSegment(a, b, near))
        // One end behind: cut exactly on the plane.
        val cut = NearPlaneClipper.clipSegment(
            Vector3(0f, 0f, 100f), Vector3(0f, 0f, 0f), near
        )
        assertNotNull(cut)
        assertEquals(100f, cut!!.first.z, 0.001f)
        assertEquals(25f, cut.second.z, 0.001f)
        // Fully behind: nothing survives.
        assertNull(
            NearPlaneClipper.clipSegment(
                Vector3(0f, 0f, 0f), Vector3(0f, 0f, 10f), near
            )
        )
    }

    @Test
    fun `gamma-2-2 sRGB approximation is pinned (kept deliberately, Slice 7)`() {
        // The exact piecewise sRGB curve would shift every rendered pixel
        // by up to ~2 LSBs; pow(2.2) stays until a deliberate re-grade.
        // 0.5 linear -> 0.5^(1/2.2) * 255 = 186.
        assertEquals(0xFFBABABA.toLong(), PbrMaterial.linearRgbToHex(Vector3(0.5f, 0.5f, 0.5f)))
        // 0x80 sRGB -> (128/255)^2.2 = 0.2195 linear.
        val linear = PbrMaterial.hexToLinearRgb(0xFF808080L)
        assertTrue(abs(linear.x - 0.2195f) < 0.002f)
        assertTrue(abs(linear.y - 0.2195f) < 0.002f)
        assertTrue(abs(linear.z - 0.2195f) < 0.002f)
    }

    @Test
    fun `reference presets no longer carry the dead contact-shadows field`() {
        // RealismSettings.contactShadows was removed in Slice 7 (it did
        // nothing since Slice 5 deleted the fake contact shadows). The
        // presets must still build — the field must simply be gone.
        val settings = ReferenceRealismEngine.forPreset(
            com.example.domain.model.ReferenceKitchenPreset.COMPACT_L_300
        )
        assertTrue(settings.softShadows)
        assertEquals(0.55f, settings.ambientOcclusion, 0.001f)
    }
}
