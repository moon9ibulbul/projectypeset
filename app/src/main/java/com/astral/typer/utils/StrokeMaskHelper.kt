package com.astral.typer.utils

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Paint
import java.nio.ByteBuffer

object StrokeMaskHelper {
    private val WARP_STROKE_LUT = ByteArray(256) { a ->
        (a * 100f - 250f).toInt().coerceIn(0, 255).toByte()
    }

    private val BRUSH_STROKE_LUT = ByteArray(256) { a ->
        (a * 18f - 45f).toInt().coerceIn(0, 255).toByte()
    }

    /**
     * Extracts a blurred ALPHA_8 stroke mask from [source] and bakes the alpha threshold
     * (`clamp(a * scale + offset, 0, 255)`) directly into the returned ALPHA_8 bitmap.
     *
     * Baking the threshold into the mask bitmap decouples stroke expansion from the stroke
     * paint's color/gradient alpha: drawing the resulting ALPHA_8 bitmap with any stroke
     * opacity (0..255) fades the stroke cleanly without eroding its edges.
     */
    fun extractThresholdedBlurAlpha(
        source: Bitmap,
        radius: Float,
        offsetXY: IntArray,
        scale: Float = 100f,
        offset: Float = -250f
    ): Bitmap? {
        if (source.isRecycled) return null
        val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            maskFilter = BlurMaskFilter(radius.coerceAtLeast(0.5f), BlurMaskFilter.Blur.NORMAL)
        }
        val raw = source.extractAlpha(blurPaint, offsetXY) ?: return null
        return applyAlphaThresholdInPlace(raw, scale, offset)
    }

    fun applyAlphaThresholdInPlace(
        alphaBmp: Bitmap,
        scale: Float = 100f,
        offset: Float = -250f
    ): Bitmap {
        if (alphaBmp.isRecycled || alphaBmp.config != Bitmap.Config.ALPHA_8) return alphaBmp
        val target = if (alphaBmp.isMutable) {
            alphaBmp
        } else {
            alphaBmp.copy(Bitmap.Config.ALPHA_8, true) ?: return alphaBmp
        }
        val byteCount = target.byteCount
        if (byteCount <= 0) return target
        val lut = when {
            scale == 100f && offset == -250f -> WARP_STROKE_LUT
            scale == 18f && offset == -45f -> BRUSH_STROKE_LUT
            else -> ByteArray(256) { a ->
                (a * scale + offset).toInt().coerceIn(0, 255).toByte()
            }
        }
        val buf = ByteBuffer.allocate(byteCount)
        target.copyPixelsToBuffer(buf)
        val arr = buf.array()
        for (i in arr.indices) {
            arr[i] = lut[arr[i].toInt() and 0xFF]
        }
        buf.rewind()
        target.copyPixelsFromBuffer(buf)
        if (target !== alphaBmp) {
            alphaBmp.recycle()
        }
        return target
    }
}
