package com.astral.typer.utils

import android.graphics.BlendMode
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.os.Build

/**
 * Applies a layer blend mode to a Paint used for saveLayer()/draw calls.
 *
 * PorterDuff.Mode.MULTIPLY ignores the source alpha: compositing a layer whose bounds
 * contain transparent pixels (most notably an image layer drawn over a transparent
 * canvas) multiplies them with the backdrop and paints the result black.
 * BlendMode.MULTIPLY (API 29+) is the W3C multiply, so transparent source pixels leave
 * the backdrop untouched instead of blackening it.
 */
object BlendUtils {

    fun applyBlendMode(paint: Paint, blendMode: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            paint.blendMode = when (blendMode) {
                "OVERLAY" -> BlendMode.OVERLAY
                "ADD" -> BlendMode.PLUS
                "MULTIPLY" -> BlendMode.MULTIPLY
                "SCREEN" -> BlendMode.SCREEN
                "DARKEN" -> BlendMode.DARKEN
                "LIGHTEN" -> BlendMode.LIGHTEN
                else -> BlendMode.SRC_OVER
            }
        } else {
            val porterDuffMode = when (blendMode) {
                "OVERLAY" -> PorterDuff.Mode.OVERLAY
                "ADD" -> PorterDuff.Mode.ADD
                "MULTIPLY" -> PorterDuff.Mode.MULTIPLY
                "SCREEN" -> PorterDuff.Mode.SCREEN
                "DARKEN" -> PorterDuff.Mode.DARKEN
                "LIGHTEN" -> PorterDuff.Mode.LIGHTEN
                else -> null
            }
            paint.xfermode = porterDuffMode?.let { PorterDuffXfermode(it) }
        }
    }
}
