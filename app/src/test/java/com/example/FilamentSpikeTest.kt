package com.example

import com.example.core.filament.spike.FilamentSpikeConfig
import com.example.core.filament.spike.FilamentSpikeMaterial
import com.example.core.filament.spike.FilamentSpikeMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase B Slice 1 — Filament feasibility spike, JVM-side checks.
 * These run without native code: they pin the flag wiring, the pinned
 * Filament version, the runtime material source, and the spike geometry.
 * The real proof (engine init + first frame) is the phone pass — this
 * test only guards the parts that can be checked without a GPU.
 */
class FilamentSpikeTest {

    @Test
    fun `spike flag is enabled and version is pinned to 1_81_0`() {
        assertTrue(FilamentSpikeConfig.ENABLED)
        assertEquals("1.81.0", FilamentSpikeConfig.FILAMENT_VERSION)
    }

    @Test
    fun `scene spec is one cabinet-sized box with shadows and IBL`() {
        val spec = FilamentSpikeConfig.SCENE_SPEC
        assertEquals(0.6f, spec.boxWidthM, 0.001f)
        assertEquals(0.9f, spec.boxHeightM, 0.001f)
        assertEquals(0.6f, spec.boxDepthM, 0.001f)
        assertEquals(4.0f, spec.groundSizeM, 0.001f)
        assertEquals(45f, spec.cameraFovDeg, 0.001f)
        assertTrue(spec.sunCastsShadows)
        assertTrue(spec.sunIntensityLux > 0f)
        assertTrue(spec.iblIntensity > 0f)
        assertEquals(3, spec.cameraEye.size)
        assertEquals(3, spec.cameraTarget.size)
    }

    @Test
    fun `material source is a lit material with a baseColor parameter`() {
        val source = FilamentSpikeMaterial.SOURCE
        assertTrue(source.contains("shadingModel : lit"))
        assertTrue(source.contains("baseColor"))
        assertTrue(source.contains("prepareMaterial(material)"))
        assertTrue(source.contains("material.roughness"))
        assertTrue(source.contains("cullingMode : none"))
        assertEquals(3, FilamentSpikeMaterial.BOX_BASE_COLOR.size)
        assertEquals(3, FilamentSpikeMaterial.GROUND_BASE_COLOR.size)
    }

    @Test
    fun `box mesh has 24 vertices and 36 indices inside its bounds`() {
        val vertices = FilamentSpikeMesh.boxVertices()
        val indices = FilamentSpikeMesh.boxIndices()
        assertEquals(
            FilamentSpikeMesh.BOX_VERTEX_COUNT * FilamentSpikeMesh.FLOATS_PER_VERTEX,
            vertices.size,
        )
        assertEquals(FilamentSpikeMesh.BOX_INDEX_COUNT, indices.size)
        assertEquals(24, FilamentSpikeMesh.BOX_VERTEX_COUNT)
        assertEquals(36, FilamentSpikeMesh.BOX_INDEX_COUNT)
        // Every index points at a real vertex.
        for (index in indices) {
            assertTrue(index >= 0)
            assertTrue(index < FilamentSpikeMesh.BOX_VERTEX_COUNT)
        }
        // Positions stay inside the 0.6 x 0.9 x 0.6 box, base at y = 0.
        val stride = FilamentSpikeMesh.FLOATS_PER_VERTEX
        for (v in 0 until FilamentSpikeMesh.BOX_VERTEX_COUNT) {
            val x = vertices[v * stride]
            val y = vertices[v * stride + 1]
            val z = vertices[v * stride + 2]
            assertTrue(x in -0.3f..0.3f)
            assertTrue(y in 0f..0.9f)
            assertTrue(z in -0.3f..0.3f)
            // Tangent handedness is always +1.
            assertEquals(1f, vertices[v * stride + 6], 0.001f)
        }
    }

    @Test
    fun `ground mesh has 4 vertices and 6 indices on the y=0 plane`() {
        val vertices = FilamentSpikeMesh.groundVertices()
        val indices = FilamentSpikeMesh.groundIndices()
        assertEquals(
            FilamentSpikeMesh.GROUND_VERTEX_COUNT * FilamentSpikeMesh.FLOATS_PER_VERTEX,
            vertices.size,
        )
        assertEquals(FilamentSpikeMesh.GROUND_INDEX_COUNT, indices.size)
        assertEquals(4, FilamentSpikeMesh.GROUND_VERTEX_COUNT)
        assertEquals(6, FilamentSpikeMesh.GROUND_INDEX_COUNT)
        val stride = FilamentSpikeMesh.FLOATS_PER_VERTEX
        for (v in 0 until FilamentSpikeMesh.GROUND_VERTEX_COUNT) {
            assertEquals(0f, vertices[v * stride + 1], 0.001f)
        }
    }
}
