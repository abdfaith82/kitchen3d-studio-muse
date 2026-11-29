package com.example

import com.example.core.filament.OffscreenRenderer4K
import com.example.core.filament.RayTraceStats
import com.example.core.filament.RenderResolutionPreset
import com.example.core.math.Vector3
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import com.example.domain.model.RoomLayoutShape
import com.example.domain.model.RoomStructure
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/**
 * Phase B Slice 2 — BVH for the CPU ray tracer.
 *
 * Correctness gate: the LINEAR scan is the reference. Every comparison
 * below renders the same furnished scene twice — once with the old linear
 * scan (useBvh = false) and once with the BVH (useBvh = true) — and
 * requires the pixels to match within a small tolerance. The BVH math is
 * designed to be exactly equivalent (same slab test, same near cut, same
 * tie rule), so in practice the frames are pixel-identical; the tolerance
 * only covers a hypothetical exact-distance tie landing on a different
 * coplanar face.
 *
 * Reference scene: default 4200x3600x2700 room (walls with a window
 * opening) + 10 elements (6 base cabinets, 3 wall cabinets, 1 tall unit,
 * 1 island) — roughly 120 colliders once toe-kicks, door panels, handles,
 * countertops and staging props are expanded.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BvhRayTracerTest {

    private fun referenceElements(): List<KitchenElement> {
        val elements = mutableListOf<KitchenElement>()
        // Base run along the north wall (z centre 300, depth 600).
        val baseTypes = listOf(
            KitchenElementType.BASE_SINGLE_DOOR,
            KitchenElementType.BASE_DOUBLE_DOOR,
            KitchenElementType.BASE_SINK_UNIT,
            KitchenElementType.BASE_3_DRAWERS,
            KitchenElementType.BASE_UNDER_OVEN,
            KitchenElementType.BASE_DOUBLE_80
        )
        var x = 350f
        baseTypes.forEachIndexed { i, type ->
            val w = type.defaultDimensions.x
            elements.add(
                KitchenElement(
                    id = "base_$i",
                    name = "خزانة سفلية $i",
                    type = type,
                    position = Vector3(x + w / 2f, 0f, 300f),
                    rotationY = 0f
                )
            )
            x += w + 10f
        }
        // Wall run above the base cabinets (mounted at y = 1450).
        val wallTypes = listOf(
            KitchenElementType.WALL_SINGLE_DOOR,
            KitchenElementType.WALL_DOUBLE_DOOR,
            KitchenElementType.WALL_TRIPLE_120
        )
        var wx = 400f
        wallTypes.forEachIndexed { i, type ->
            val w = type.defaultDimensions.x
            elements.add(
                KitchenElement(
                    id = "wall_$i",
                    name = "خزانة علوية $i",
                    type = type,
                    position = Vector3(wx + w / 2f, 1450f, 175f),
                    rotationY = 0f
                )
            )
            wx += w + 10f
        }
        // Tall pantry on the west wall + island in the middle of the room.
        elements.add(
            KitchenElement(
                id = "tall_0",
                name = "دولاب مؤونة",
                type = KitchenElementType.TALL_PANTRY,
                position = Vector3(350f, 0f, 2400f),
                rotationY = 0f
            )
        )
        elements.add(
            KitchenElement(
                id = "island_0",
                name = "جزيرة",
                type = KitchenElementType.ISLAND_COUNTER,
                position = Vector3(2100f, 0f, 2000f),
                rotationY = 0f
            )
        )
        return elements
    }

    private fun referenceRoom() = RoomStructure(
        widthMm = 4200f,
        depthMm = 3600f,
        heightMm = 2700f,
        layoutShape = RoomLayoutShape.RECTANGULAR
    )

    private data class PixelStats(
        val meanR: Double,
        val meanG: Double,
        val meanB: Double,
        val distinctColors: Int
    )

    private fun pixelStats(pixels: IntArray): PixelStats {
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        val distinct = HashSet<Int>(pixels.size / 4)
        for (px in pixels) {
            sumR += (px shr 16) and 0xFF
            sumG += (px shr 8) and 0xFF
            sumB += px and 0xFF
            distinct.add(px)
        }
        val n = pixels.size.toDouble()
        return PixelStats(sumR / n, sumG / n, sumB / n, distinct.size)
    }

    @Test
    fun `bvh render matches linear render pixel stats on furnished scene`() = runBlocking {
        val room = referenceRoom()
        val elements = referenceElements()
        val width = 320
        val height = 180

        // BEFORE (reference): the old linear scan.
        val linearStats = RayTraceStats()
        val linearStart = System.currentTimeMillis()
        val linear = OffscreenRenderer4K.renderSceneSized(
            context = null,
            room = room,
            elements = elements,
            cameraEye = Vector3(2100f, 1600f, 5200f),
            cameraTarget = Vector3(2100f, 900f, 1800f),
            fovDegrees = 45f,
            resolutionPreset = RenderResolutionPreset.FHD_1080P,
            enableAntiAliasing = true,
            width = width,
            height = height,
            useBvh = false,
            statsOut = linearStats
        )
        val linearMs = System.currentTimeMillis() - linearStart

        // AFTER: the BVH path on the identical scene.
        val bvhStats = RayTraceStats()
        val bvhStart = System.currentTimeMillis()
        val bvh = OffscreenRenderer4K.renderSceneSized(
            context = null,
            room = room,
            elements = elements,
            cameraEye = Vector3(2100f, 1600f, 5200f),
            cameraTarget = Vector3(2100f, 900f, 1800f),
            fovDegrees = 45f,
            resolutionPreset = RenderResolutionPreset.FHD_1080P,
            enableAntiAliasing = true,
            width = width,
            height = height,
            useBvh = true,
            statsOut = bvhStats
        )
        val bvhMs = System.currentTimeMillis() - bvhStart

        assertEquals(width, linear.bitmap.width)
        assertEquals(width, bvh.bitmap.width)
        assertEquals(height, linear.bitmap.height)
        assertEquals(height, bvh.bitmap.height)

        val linearPixels = IntArray(width * height)
        val bvhPixels = IntArray(width * height)
        linear.bitmap.getPixels(linearPixels, 0, width, 0, 0, width, height)
        bvh.bitmap.getPixels(bvhPixels, 0, width, 0, 0, width, height)

        val linearPixelStats = pixelStats(linearPixels)
        val bvhPixelStats = pixelStats(bvhPixels)
        var absDiffSum = 0L
        var differingPixels = 0
        var maxChannelDiff = 0
        for (i in linearPixels.indices) {
            val a = linearPixels[i]
            val b = bvhPixels[i]
            val dr = abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF))
            val dg = abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF))
            val db = abs((a and 0xFF) - (b and 0xFF))
            val m = maxOf(dr, dg, db)
            if (m > maxChannelDiff) maxChannelDiff = m
            if (m > 2) differingPixels++
            absDiffSum += dr + dg + db
        }
        val meanAbsDiff = absDiffSum.toDouble() / (linearPixels.size * 3)
        val differingFraction = differingPixels.toDouble() / linearPixels.size

        println(
            "BVH-PIXEL-COMPARE scene=320x180 AA=on " +
                "linearMeanRGB=(${String.format("%.2f", linearPixelStats.meanR)}," +
                "${String.format("%.2f", linearPixelStats.meanG)}," +
                "${String.format("%.2f", linearPixelStats.meanB)}) " +
                "bvhMeanRGB=(${String.format("%.2f", bvhPixelStats.meanR)}," +
                "${String.format("%.2f", bvhPixelStats.meanG)}," +
                "${String.format("%.2f", bvhPixelStats.meanB)}) " +
                "meanAbsDiff=${String.format("%.4f", meanAbsDiff)} " +
                "maxChannelDiff=$maxChannelDiff " +
                "differingPixels=$differingPixels/${linearPixels.size} " +
                "(${String.format("%.4f", differingFraction * 100)}%) " +
                "distinctColors linear=${linearPixelStats.distinctColors} " +
                "bvh=${bvhPixelStats.distinctColors} " +
                "linearMs=$linearMs bvhMs=$bvhMs " +
                "linearAabbTests=${linearStats.aabbTests.get()} " +
                "bvhAabbTests=${bvhStats.aabbTests.get()} " +
                "bvhNodeTests=${bvhStats.bvhNodeTests.get()}"
        )

        // The rendered image must stay identical within tolerance.
        assertTrue("mean abs channel diff $meanAbsDiff exceeds 0.5", meanAbsDiff <= 0.5)
        assertTrue(
            "differing-pixel fraction $differingFraction exceeds 0.1%",
            differingFraction <= 0.001
        )
        assertTrue(
            "mean R drifted: linear ${linearPixelStats.meanR} vs BVH ${bvhPixelStats.meanR}",
            abs(linearPixelStats.meanR - bvhPixelStats.meanR) <= 0.5
        )
        assertTrue(
            "mean G drifted: linear ${linearPixelStats.meanG} vs BVH ${bvhPixelStats.meanG}",
            abs(linearPixelStats.meanG - bvhPixelStats.meanG) <= 0.5
        )
        assertTrue(
            "mean B drifted: linear ${linearPixelStats.meanB} vs BVH ${bvhPixelStats.meanB}",
            abs(linearPixelStats.meanB - bvhPixelStats.meanB) <= 0.5
        )
    }

    @Test
    fun `bvh cuts aabb intersection tests versus linear scan`() = runBlocking {
        val room = referenceRoom()
        val elements = referenceElements()
        val width = 256
        val height = 144

        val linearStats = RayTraceStats()
        OffscreenRenderer4K.renderSceneSized(
            context = null,
            room = room,
            elements = elements,
            cameraEye = Vector3(2100f, 1600f, 5200f),
            cameraTarget = Vector3(2100f, 900f, 1800f),
            fovDegrees = 45f,
            resolutionPreset = RenderResolutionPreset.FHD_1080P,
            enableAntiAliasing = false,
            width = width,
            height = height,
            useBvh = false,
            statsOut = linearStats
        )

        val bvhStats = RayTraceStats()
        val bvhStart = System.currentTimeMillis()
        OffscreenRenderer4K.renderSceneSized(
            context = null,
            room = room,
            elements = elements,
            cameraEye = Vector3(2100f, 1600f, 5200f),
            cameraTarget = Vector3(2100f, 900f, 1800f),
            fovDegrees = 45f,
            resolutionPreset = RenderResolutionPreset.FHD_1080P,
            enableAntiAliasing = false,
            width = width,
            height = height,
            useBvh = true,
            statsOut = bvhStats
        )
        val bvhMs = System.currentTimeMillis() - bvhStart

        val linearTests = linearStats.aabbTests.get()
        val bvhBoxTests = bvhStats.aabbTests.get()
        val bvhNodeTests = bvhStats.bvhNodeTests.get()
        val ratio = if (linearTests > 0) bvhBoxTests.toDouble() / linearTests else 0.0
        println(
            "BVH-SPEEDUP scene=256x144 AA=off " +
                "linearAabbTests=$linearTests bvhAabbTests=$bvhBoxTests " +
                "bvhNodeTests=$bvhNodeTests " +
                "boxTestRatio=${String.format("%.3f", ratio)} " +
                "bvhWallMs=$bvhMs"
        )
        assertTrue("linear path ran no AABB tests", linearTests > 0)
        assertTrue("BVH path ran no AABB tests", bvhBoxTests > 0)
        assertTrue("BVH path ran no node tests", bvhNodeTests > 0)
        // The BVH must test far fewer boxes than the linear scan.
        assertTrue("BVH box tests $bvhBoxTests not < 50% of linear $linearTests", ratio < 0.5)
    }

    @Test
    fun `sequential renders reuse buffers and stay pixel identical`() = runBlocking {
        val room = referenceRoom()
        val elements = referenceElements()
        val width = 256
        val height = 144
        val first = OffscreenRenderer4K.renderSceneSized(
            context = null,
            room = room,
            elements = elements,
            cameraEye = Vector3(2100f, 1600f, 5200f),
            cameraTarget = Vector3(2100f, 900f, 1800f),
            fovDegrees = 45f,
            resolutionPreset = RenderResolutionPreset.FHD_1080P,
            enableAntiAliasing = false,
            width = width,
            height = height,
            useBvh = true
        )
        val second = OffscreenRenderer4K.renderSceneSized(
            context = null,
            room = room,
            elements = elements,
            cameraEye = Vector3(2100f, 1600f, 5200f),
            cameraTarget = Vector3(2100f, 900f, 1800f),
            fovDegrees = 45f,
            resolutionPreset = RenderResolutionPreset.FHD_1080P,
            enableAntiAliasing = false,
            width = width,
            height = height,
            useBvh = true
        )
        val firstPixels = IntArray(width * height)
        val secondPixels = IntArray(width * height)
        first.bitmap.getPixels(firstPixels, 0, width, 0, 0, width, height)
        second.bitmap.getPixels(secondPixels, 0, width, 0, 0, width, height)
        assertTrue(
            "second render differs from the first — pooled buffers leaked stale pixels",
            firstPixels.contentEquals(secondPixels)
        )
    }

    @Test
    fun `heap guard steps down oversized presets`() {
        // 8K buffers (~664 MB at 20 bytes/px) do not fit in half of a 1 GB heap.
        assertEquals(
            3840 to 2160,
            OffscreenRenderer4K.resolveRenderSize(
                RenderResolutionPreset.UHD_8K_VRAY,
                equirectangular = false,
                maxHeapBytes = 1024L * 1024L * 1024L
            )
        )
        // On a 256 MB heap even 4K (~166 MB) is too big — falls to 2K.
        assertEquals(
            2560 to 1440,
            OffscreenRenderer4K.resolveRenderSize(
                RenderResolutionPreset.UHD_4K,
                equirectangular = false,
                maxHeapBytes = 256L * 1024L * 1024L
            )
        )
        // On a roomy heap the requested preset is kept as-is.
        assertEquals(
            7680 to 4320,
            OffscreenRenderer4K.resolveRenderSize(
                RenderResolutionPreset.UHD_8K_VRAY,
                equirectangular = false,
                maxHeapBytes = 8L * 1024L * 1024L * 1024L
            )
        )
        assertEquals(
            1920 to 1080,
            OffscreenRenderer4K.resolveRenderSize(
                RenderResolutionPreset.FHD_1080P,
                equirectangular = false,
                maxHeapBytes = 256L * 1024L * 1024L
            )
        )
        // Panorama size is fixed regardless of heap.
        assertEquals(
            2048 to 1024,
            OffscreenRenderer4K.resolveRenderSize(
                RenderResolutionPreset.UHD_8K_VRAY,
                equirectangular = true,
                maxHeapBytes = 256L * 1024L * 1024L
            )
        )
    }
}
