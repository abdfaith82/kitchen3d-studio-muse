package com.example.core.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.InputStream

/**
 * Phase E step 6, sub-slice 1 (bitmaps) — sampled decoding + recycle-on-replace.
 *
 * Audit F-17 / §4: every full-size photo picked from the gallery was decoded
 * at native resolution (a 12 MP phone photo is ~48 MB as ARGB_8888) and
 * replaced bitmaps were never recycled, so a few picks could hold hundreds
 * of MB. Every decode site now goes through here with the size the bitmap
 * is actually used at, and every replace site recycles the bitmap it drops.
 *
 * [calculateInSampleSize] is pure arithmetic (no Android framework) so the
 * sampling math is covered by a plain unit test; the decode helpers are
 * thin wrappers over [BitmapFactory] and are covered by a Robolectric test
 * that round-trips a generated bitmap through PNG bytes.
 */
object BitmapSampling {

    /**
     * Largest power-of-two downsample factor that keeps both dimensions at
     * or above the requested size (the standard Android developer-guide
     * algorithm). Returns 1 when the source already fits or a request
     * dimension is not positive.
     */
    fun calculateInSampleSize(
        srcWidth: Int,
        srcHeight: Int,
        reqWidth: Int,
        reqHeight: Int
    ): Int {
        if (reqWidth <= 0 || reqHeight <= 0) return 1
        var inSampleSize = 1
        if (srcHeight > reqHeight || srcWidth > reqWidth) {
            val halfHeight = srcHeight / 2
            val halfWidth = srcWidth / 2
            while (halfHeight / inSampleSize >= reqHeight &&
                halfWidth / inSampleSize >= reqWidth
            ) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }

    /** Decode [bytes] downsampled so neither dimension exceeds the request. */
    fun decodeSampledBytes(bytes: ByteArray, reqWidth: Int, reqHeight: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, reqWidth, reqHeight)
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    /**
     * Decode a stream downsampled to the requested size. The stream is read
     * fully into memory first: a content-resolver stream cannot be rewound
     * for the bounds pass, and the byte buffer is far smaller than the
     * full-resolution bitmap it replaces.
     */
    fun decodeSampledStream(stream: InputStream, reqWidth: Int, reqHeight: Int): Bitmap? {
        return decodeSampledBytes(stream.readBytes(), reqWidth, reqHeight)
    }

    /** Decode a file downsampled so neither dimension exceeds the request. */
    fun decodeSampledFile(path: String, reqWidth: Int, reqHeight: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, reqWidth, reqHeight)
        }
        return BitmapFactory.decodeFile(path, opts)
    }

    /**
     * Recycle-on-replace: recycles [old] when it is a different, live bitmap
     * from [new], then returns [new]. Safe to call with nulls and with
     * `old === new` (a no-op). Call sites assign the return value, e.g.
     * `frontPhotoBitmap = BitmapSampling.recycleReplaced(frontPhotoBitmap, bmp)`.
     */
    fun recycleReplaced(old: Bitmap?, new: Bitmap?): Bitmap? {
        if (old != null && old !== new && !old.isRecycled) {
            old.recycle()
        }
        return new
    }

    /** Recycle [bitmap] if it is live; a no-op for null / already-recycled. */
    fun recycleIfLive(bitmap: Bitmap?) {
        if (bitmap != null && !bitmap.isRecycled) {
            bitmap.recycle()
        }
    }
}
