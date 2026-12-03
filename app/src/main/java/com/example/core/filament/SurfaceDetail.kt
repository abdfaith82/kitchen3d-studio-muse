package com.example.core.filament

import android.content.Context
import android.graphics.BitmapFactory
import com.example.R
import kotlin.math.abs
import kotlin.math.floor

/** Linear-light detail relative to the average tone, preserving the selected finish colour. */
internal class DetailMap(context: Context, resource: Int) {
    private val width: Int
    private val height: Int
    private val gains: FloatArray

    init {
        val image = BitmapFactory.decodeResource(context.resources, resource, BitmapFactory.Options().apply {
            inScaled = false
            inSampleSize = 2
        })
        // Crop the sample board edges and the lighting reflected along its top.
        width = image.width * 8 / 10
        height = image.height * 7 / 10
        val pixels = IntArray(width * height)
        image.getPixels(pixels, 0, width, image.width / 10, image.height / 5, width, height)
        image.recycle()
        gains = FloatArray(pixels.size) { i ->
            val p = pixels[i]
            val luma = (0.2126f * (p shr 16 and 255) + 0.7152f * (p shr 8 and 255) + 0.0722f * (p and 255)) / 255f
            luma * luma
        }
        val mean = gains.average().toFloat().coerceAtLeast(0.001f)
        for (i in gains.indices) gains[i] = (gains[i] / mean).coerceIn(0.20f, 5f)
    }

    private fun mirrored(uv: Float): Float {
        val period = uv - 2f * floor(uv * 0.5f)
        return 1f - abs(period - 1f)
    }

    fun sample(u: Float, v: Float): Float {
        val x = mirrored(u) * (width - 1)
        val y = mirrored(v) * (height - 1)
        val col = x.toInt()
        val row = y.toInt() * width
        val right = (col + 1).coerceAtMost(width - 1)
        val below = (row + width).coerceAtMost(gains.size - width)
        val dx = x - col
        val dy = y - y.toInt()
        val top = gains[row + col] * (1f - dx) + gains[row + right] * dx
        val bottom = gains[below + col] * (1f - dx) + gains[below + right] * dx
        return top * (1f - dy) + bottom * dy
    }
}

internal class SurfaceDetail(context: Context) {
    val wood = DetailMap(context, R.drawable.img_texture_natural_oak_wood_1794207893591)
    val marble = DetailMap(context, R.drawable.img_texture_carrara_marble_1794207893112)
    val granite = DetailMap(context, R.drawable.img_texture_black_galaxy_granite_1794207894395)
}
