package com.example

import android.graphics.Bitmap
import com.example.core.media.BitmapSampling
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Phase E step 6, sub-slice 1 (bitmaps) — [BitmapSampling].
 *
 * The sampling math is pure and asserted exactly; the recycle-on-replace
 * helper and the sampled decode are asserted under Robolectric, where real
 * [Bitmap] objects exist. What this does NOT measure: on-phone heap or
 * frame time — those stay phone-pass items.
 */
@RunWith(RobolectricTestRunner::class)
class BitmapSamplingTest {

    @Test
    fun inSampleSize_downsamplesToLargestPowerOfTwoAboveRequest() {
        // 4000x3000 -> req 1000x1000: half 2000x1500 still above, so 2.
        assertEquals(2, BitmapSampling.calculateInSampleSize(4000, 3000, 1000, 1000))
        // 4000x3000 -> req 500x500: 4 keeps 1000x750 above the request.
        assertEquals(4, BitmapSampling.calculateInSampleSize(4000, 3000, 500, 500))
        // 4000x3000 -> req 2000x1500: the standard >= rule still steps to 2
        // (half dims 2000x1500 are >= the request), so the decoded bitmap
        // is 2000x1500 — exactly the request, never above it.
        assertEquals(2, BitmapSampling.calculateInSampleSize(4000, 3000, 2000, 1500))
        // One pixel above the half dims stops the loop at 1.
        assertEquals(1, BitmapSampling.calculateInSampleSize(4000, 3000, 2001, 1501))
    }

    @Test
    fun inSampleSize_sourceAlreadyFitsReturnsOne() {
        assertEquals(1, BitmapSampling.calculateInSampleSize(800, 600, 1024, 1024))
        assertEquals(1, BitmapSampling.calculateInSampleSize(512, 512, 512, 512))
    }

    @Test
    fun inSampleSize_nonPositiveRequestReturnsOne() {
        assertEquals(1, BitmapSampling.calculateInSampleSize(4000, 3000, 0, 1000))
        assertEquals(1, BitmapSampling.calculateInSampleSize(4000, 3000, 1000, -1))
    }

    @Test
    fun recycleReplaced_recyclesOldBitmapAndReturnsNew() {
        val old = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)
        val new = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)
        val result = BitmapSampling.recycleReplaced(old, new)
        assertTrue(result === new)
        assertTrue(old.isRecycled)
        assertFalse(new.isRecycled)
    }

    @Test
    fun recycleReplaced_sameInstanceIsNotRecycled() {
        val bmp = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)
        assertTrue(BitmapSampling.recycleReplaced(bmp, bmp) === bmp)
        assertFalse(bmp.isRecycled)
    }

    @Test
    fun recycleReplaced_nullOldIsSafe() {
        val new = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)
        assertTrue(BitmapSampling.recycleReplaced(null, new) === new)
        assertNull(BitmapSampling.recycleReplaced(null, null))
    }

    @Test
    fun decodeSampledBytes_downsamplesGeneratedBitmap() {
        val src = Bitmap.createBitmap(2000, 1500, Bitmap.Config.ARGB_8888)
        val bytes = ByteArrayOutputStream().also {
            src.compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val decoded = BitmapSampling.decodeSampledBytes(bytes, 500, 500)
        assertNotNull(decoded)
        // inSampleSize 2 for 2000x1500 -> req 500x500, so 1000x750.
        assertEquals(1000, decoded!!.width)
        assertEquals(750, decoded.height)
    }

    @Test
    fun decodeSampledBytes_smallBitmapIsNeverUpsampled() {
        val src = Bitmap.createBitmap(100, 80, Bitmap.Config.ARGB_8888)
        val bytes = ByteArrayOutputStream().also {
            src.compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val decoded = BitmapSampling.decodeSampledBytes(bytes, 500, 500)
        assertNotNull(decoded)
        assertEquals(100, decoded!!.width)
        assertEquals(80, decoded.height)
    }
}
