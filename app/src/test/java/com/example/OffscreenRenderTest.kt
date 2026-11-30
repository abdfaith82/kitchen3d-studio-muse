package com.example

import com.example.core.filament.OffscreenRenderer4K
import com.example.core.filament.RenderResolutionPreset
import com.example.core.math.Vector3
import com.example.domain.model.RoomLayoutShape
import com.example.domain.model.RoomStructure
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * v1.11 — the ray tracer went parallel (tile rows) with 2x2 jittered AA and
 * 2-tap soft sun shadows. Pins the new path end to end at FHD: a render
 * completes, returns a bitmap at the requested size, and reports progress.
 * Kept at FHD (the smallest preset) so the test stays fast on CI.
 *
 * Phase E step 5 — the two FHD tests moved to OffscreenRenderSlowTest
 * (opt-in via -PslowTests=true); this file keeps only the fast 320x180
 * render test, so the default suite no longer pays for two full-HD
 * CPU ray traces on every build.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OffscreenRenderTest {

    @Test
    fun `phase B slice 7 - result filename and progress report the actual size, not the preset`() = runBlocking {
        val room = RoomStructure(
            widthMm = 4200f,
            depthMm = 3600f,
            heightMm = 2700f,
            layoutShape = RoomLayoutShape.RECTANGULAR
        )
        val stages = mutableListOf<String>()
        val result = OffscreenRenderer4K.renderSceneSized(
            context = RuntimeEnvironment.getApplication(),
            room = room,
            elements = emptyList(),
            cameraEye = Vector3(2100f, 1600f, 5200f),
            cameraTarget = Vector3(2100f, 900f, 1800f),
            fovDegrees = 45f,
            resolutionPreset = RenderResolutionPreset.UHD_8K,
            enableAntiAliasing = false,
            width = 320,
            height = 180,
            onProgress = { prog -> stages += prog.stageDescription }
        )
        // The requested preset is 8K but the actual render is 320x180:
        // metadata, filename and progress must all say 320x180.
        assertEquals(320, result.width)
        assertEquals(180, result.height)
        assertEquals(320, result.bitmap.width)
        assertEquals(180, result.bitmap.height)
        assertNotNull("render should save a file when a context is given", result.savedFile)
        val name = result.savedFile!!.name
        assertTrue("filename must carry the actual size: $name", name.contains("320x180"))
        assertFalse("filename must not claim the requested preset: $name", name.contains("UHD_8K"))
        assertFalse("filename must not claim 8K: $name", name.contains("8K"))
        assertTrue("expected progress callbacks", stages.isNotEmpty())
        assertTrue(
            "progress text must name the actual size, saw: $stages",
            stages.any { it.contains("320×180") }
        )
        assertFalse(
            "progress text must not name the preset size, saw: $stages",
            stages.any { it.contains("7680×4320") }
        )
    }
}
