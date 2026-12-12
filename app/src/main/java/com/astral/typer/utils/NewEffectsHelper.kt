package com.astral.typer.utils

import android.graphics.*
import android.os.Build
import com.astral.typer.models.StylableLayer
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

object NewEffectsHelper {

    private const val MAX_OFFSCREEN_DIM = 2048

    private const val INK_BLEED_SHADER = """
        uniform shader inputShader;
        uniform float intensity;
        uniform float roughness;
        uniform float seed;

        float hash21(float2 p) {
            p = fract(p * float2(123.34, 456.21) + seed * 0.013);
            p += dot(p, p + 45.32);
            return fract(p.x * p.y);
        }

        float noise(float2 p) {
            float2 i = floor(p);
            float2 f = fract(p);
            f = f * f * (3.0 - 2.0 * f);
            float a = hash21(i);
            float b = hash21(i + float2(1.0, 0.0));
            float c = hash21(i + float2(0.0, 1.0));
            float d = hash21(i + float2(1.0, 1.0));
            return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
        }

        half4 main(float2 coord) {
            float freq = max(0.03, roughness * 0.06);
            float n1 = noise(coord * freq);
            float n2 = noise(coord * freq * 2.3 + float2(17.1, 31.7));
            float2 offset = float2(n1 - 0.5, n2 - 0.5) * intensity * 3.2;
            half4 col = inputShader.eval(coord + offset);
            float bleed = noise(coord * freq * 4.1 + float2(5.2, 9.4));
            if (col.a > 0.05 && col.a < 0.98) {
                col.a = clamp(col.a + (bleed - 0.35) * 0.45, 0.0, 1.0);
            }
            return col;
        }
    """

    private fun computeSafeScale(bounds: RectF): Float {
        val w = bounds.width().coerceAtLeast(1f)
        val h = bounds.height().coerceAtLeast(1f)
        val maxDim = maxOf(w, h)
        return if (maxDim > MAX_OFFSCREEN_DIM) MAX_OFFSCREEN_DIM / maxDim else 1f
    }

    private fun createTintedSilhouette(src: Bitmap, color: Int): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        }
        c.drawBitmap(src, 0f, 0f, p)
        return out
    }

    private fun blurBitmapFast(src: Bitmap, radius: Float): Bitmap {
        if (radius <= 0.5f) return src.copy(Bitmap.Config.ARGB_8888, false)
        // Fast 2-step downscale/upscale box-like blur (works identically on all APIs & software/hardware)
        val downFactor = (1f + radius * 0.28f).coerceIn(1.2f, 6f)
        val dw = (src.width / downFactor).toInt().coerceAtLeast(1)
        val dh = (src.height / downFactor).toInt().coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(src, dw, dh, true)
        val blurred = Bitmap.createScaledBitmap(small, src.width, src.height, true)
        if (small != blurred) small.recycle()
        return blurred
    }

    fun renderBevelEmboss(
        canvas: Canvas,
        bounds: RectF,
        layer: StylableLayer,
        drawContentBlock: (Canvas) -> Unit
    ) {
        val scale = computeSafeScale(bounds)
        val bmpW = ceil(bounds.width() * scale).toInt().coerceAtLeast(1)
        val bmpH = ceil(bounds.height() * scale).toInt().coerceAtLeast(1)

        val srcBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val srcCanvas = Canvas(srcBmp)
        srcCanvas.scale(scale, scale)
        srcCanvas.translate(-bounds.left, -bounds.top)
        drawContentBlock(srcCanvas)

        val whiteSil = createTintedSilhouette(srcBmp, Color.WHITE)
        val blackSil = createTintedSilhouette(srcBmp, Color.BLACK)

        val rad = Math.toRadians(layer.bevelAngle.toDouble())
        val dist = layer.bevelDepth.coerceIn(1f, 40f) * scale
        val dx = (cos(rad) * dist).toFloat()
        val dy = (sin(rad) * dist).toFloat()
        val softness = layer.bevelSoftness.coerceIn(0f, 15f) * scale

        val cutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        }

        // Inner highlight rim: whiteSil minus whiteSil shifted by (dx, dy)
        val hlBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val hlCanvas = Canvas(hlBmp)
        hlCanvas.drawBitmap(whiteSil, 0f, 0f, null)
        hlCanvas.drawBitmap(whiteSil, dx, dy, cutPaint)

        // Inner shadow rim: blackSil minus blackSil shifted by (-dx, -dy)
        val shBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val shCanvas = Canvas(shBmp)
        shCanvas.drawBitmap(blackSil, 0f, 0f, null)
        shCanvas.drawBitmap(blackSil, -dx, -dy, cutPaint)

        val hlFinal = if (softness > 0.5f) blurBitmapFast(hlBmp, softness) else hlBmp
        val shFinal = if (softness > 0.5f) blurBitmapFast(shBmp, softness) else shBmp

        // Composite highlight and shadow onto srcBmp clipped to srcBmp alpha
        val bevelOverlay = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val overlayCanvas = Canvas(bevelOverlay)
        val hlPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            alpha = (layer.bevelHighlightAlpha.coerceIn(0f, 1f) * 255).toInt()
        }
        val shPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            alpha = (layer.bevelShadowAlpha.coerceIn(0f, 1f) * 255).toInt()
        }
        overlayCanvas.drawBitmap(hlFinal, 0f, 0f, hlPaint)
        overlayCanvas.drawBitmap(shFinal, 0f, 0f, shPaint)
        val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
        overlayCanvas.drawBitmap(srcBmp, 0f, 0f, maskPaint)

        val compCanvas = Canvas(srcBmp)
        compCanvas.drawBitmap(bevelOverlay, 0f, 0f, null)

        canvas.save()
        canvas.translate(bounds.left, bounds.top)
        canvas.scale(1f / scale, 1f / scale)
        canvas.drawBitmap(srcBmp, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        canvas.restore()

        if (hlFinal !== hlBmp) hlFinal.recycle()
        if (shFinal !== shBmp) shFinal.recycle()
        hlBmp.recycle()
        shBmp.recycle()
        whiteSil.recycle()
        blackSil.recycle()
        bevelOverlay.recycle()
        srcBmp.recycle()
    }

    fun renderBlockExtrude3D(
        canvas: Canvas,
        bounds: RectF,
        layer: StylableLayer,
        drawContentBlock: (Canvas) -> Unit
    ) {
        val w = bounds.width().coerceAtLeast(1f)
        val h = bounds.height().coerceAtLeast(1f)
        val maxDim = maxOf(w, h)
        val scale = if (maxDim > 1024f) 1024f / maxDim else 1f
        val bmpW = ceil(w * scale).toInt().coerceAtLeast(1)
        val bmpH = ceil(h * scale).toInt().coerceAtLeast(1)

        val srcBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val srcCanvas = Canvas(srcBmp)
        srcCanvas.scale(scale, scale)
        srcCanvas.translate(-bounds.left, -bounds.top)
        drawContentBlock(srcCanvas)

        val extrudeSil = createTintedSilhouette(srcBmp, layer.extrudeColor)
        val rad = Math.toRadians(layer.extrudeAngle.toDouble())
        val depth = layer.extrudeDepth.coerceIn(1f, 120f)
        val totalDx = (cos(rad) * depth).toFloat()
        val totalDy = (sin(rad) * depth).toFloat()
        val steps = (depth / 2.5f).toInt().coerceIn(2, 22)

        val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        // Composite solid 3D extrude steps into a single bitmap so outline only draws 8x total (not steps * 8x)
        val extrudeBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val extrudeCanvas = Canvas(extrudeBmp)
        for (i in steps downTo 1) {
            val t = i / steps.toFloat()
            extrudeCanvas.drawBitmap(extrudeSil, totalDx * t * scale, totalDy * t * scale, drawPaint)
        }
        extrudeCanvas.drawBitmap(extrudeSil, 0f, 0f, drawPaint)

        canvas.save()
        canvas.translate(bounds.left, bounds.top)
        canvas.scale(1f / scale, 1f / scale)

        val outlineW = layer.extrudeOutlineWidth.coerceIn(0f, 25f) * scale
        if (outlineW > 0.5f) {
            val outlineBmp = createTintedSilhouette(extrudeBmp, layer.extrudeOutlineColor)
            val ringCount = 8
            for (r in 0 until ringCount) {
                val rAngle = (r * 2.0 * Math.PI) / ringCount
                val rx = (cos(rAngle) * outlineW).toFloat()
                val ry = (sin(rAngle) * outlineW).toFloat()
                canvas.drawBitmap(outlineBmp, rx, ry, drawPaint)
            }
            outlineBmp.recycle()
        }

        canvas.drawBitmap(extrudeBmp, 0f, 0f, drawPaint)
        canvas.drawBitmap(srcBmp, 0f, 0f, drawPaint)
        canvas.restore()

        extrudeBmp.recycle()
        extrudeSil.recycle()
        srcBmp.recycle()
    }

    fun renderInkBleed(
        canvas: Canvas,
        bounds: RectF,
        layer: StylableLayer,
        drawContentBlock: (Canvas) -> Unit
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && canvas.isHardwareAccelerated) {
            try {
                val node = RenderNode("InkBleedNode")
                val w = ceil(bounds.width()).toInt().coerceAtLeast(1)
                val h = ceil(bounds.height()).toInt().coerceAtLeast(1)
                node.setPosition(0, 0, w, h)
                val rec = node.beginRecording()
                rec.translate(-bounds.left, -bounds.top)
                drawContentBlock(rec)
                node.endRecording()

                val shader = RuntimeShader(INK_BLEED_SHADER)
                shader.setFloatUniform("intensity", layer.inkBleedIntensity.coerceIn(0.5f, 25f))
                shader.setFloatUniform("roughness", layer.inkBleedRoughness.coerceIn(1f, 20f))
                shader.setFloatUniform("seed", layer.inkBleedSeed.toFloat())

                node.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "inputShader"))
                canvas.save()
                canvas.translate(bounds.left, bounds.top)
                canvas.drawRenderNode(node)
                canvas.restore()
                return
            } catch (_: Throwable) {
                // Fallback to pixel displacement below
            }
        }

        // Fast deterministic pixel-displacement fallback (works on all APIs & software canvases)
        val scale = computeSafeScale(bounds)
        val bmpW = ceil(bounds.width() * scale).toInt().coerceAtLeast(1)
        val bmpH = ceil(bounds.height() * scale).toInt().coerceAtLeast(1)

        val srcBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val srcCanvas = Canvas(srcBmp)
        srcCanvas.scale(scale, scale)
        srcCanvas.translate(-bounds.left, -bounds.top)
        drawContentBlock(srcCanvas)

        val totalPixels = bmpW * bmpH
        val srcPixels = IntArray(totalPixels)
        val dstPixels = IntArray(totalPixels)
        srcBmp.getPixels(srcPixels, 0, bmpW, 0, 0, bmpW, bmpH)

        val amp = (layer.inkBleedIntensity.coerceIn(1f, 25f) * scale * 0.9f)
        val freq = (layer.inkBleedRoughness.coerceIn(1f, 20f) * 0.08f)
        val seedOffset = (layer.inkBleedSeed % 1000) * 0.17f

        // Precompute per-row and per-col wave tables for O(W*H) speed without per-pixel trig
        val rowDx = IntArray(bmpH) { y ->
            val v = sin(y * freq + seedOffset) + 0.5 * sin(y * freq * 2.3 + seedOffset * 1.7)
            (v * amp * 0.65).toInt()
        }
        val colDy = IntArray(bmpW) { x ->
            val v = cos(x * freq * 1.1 + seedOffset * 1.3) + 0.5 * sin(x * freq * 2.7 + seedOffset)
            (v * amp * 0.65).toInt()
        }

        for (y in 0 until bmpH) {
            val rowBase = y * bmpW
            val dx = rowDx[y]
            for (x in 0 until bmpW) {
                val sx = (x + dx).coerceIn(0, bmpW - 1)
                val sy = (y + colDy[x]).coerceIn(0, bmpH - 1)
                dstPixels[rowBase + x] = srcPixels[sy * bmpW + sx]
            }
        }

        val outBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        outBmp.setPixels(dstPixels, 0, bmpW, 0, 0, bmpW, bmpH)

        canvas.save()
        canvas.translate(bounds.left, bounds.top)
        canvas.scale(1f / scale, 1f / scale)
        canvas.drawBitmap(outBmp, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        canvas.restore()

        outBmp.recycle()
        srcBmp.recycle()
    }

    private const val CHROMATIC_ABERRATION_2_SHADER = """
        uniform shader content;
        uniform float2 dir;
        uniform float shift;
        uniform float blur;
        uniform float3 colorL;
        uniform float3 colorR;
        uniform float3 colorC;

        half4 main(float2 coord) {
            float sigma = max(0.75, blur * 0.45);
            float twoSigmaSq = 2.0 * sigma * sigma;
            float sigmaC = max(0.6, blur * 0.24);
            float twoSigmaCSq = 2.0 * sigmaC * sigmaC;
            float maxSpan = shift + blur * 1.35;

            float aL = 0.0;
            float aC = 0.0;
            float aR = 0.0;
            float sumWL = 0.0;
            float sumWC = 0.0;
            float sumWR = 0.0;

            for (int i = -16; i <= 16; i++) {
                float t = float(i) / 16.0;
                float pos = t * maxSpan;
                float sA = content.eval(coord + dir * pos).a;

                float dL = pos - shift;
                float wL = exp(-(dL * dL) / twoSigmaSq);
                aL += sA * wL;
                sumWL += wL;

                float wC = exp(-(pos * pos) / twoSigmaCSq);
                aC += sA * wC;
                sumWC += wC;

                float dR = pos + shift;
                float wR = exp(-(dR * dR) / twoSigmaSq);
                aR += sA * wR;
                sumWR += wR;
            }

            aL = (sumWL > 0.0) ? (aL / sumWL) : 0.0;
            aC = (sumWC > 0.0) ? (aC / sumWC) : 0.0;
            aR = (sumWR > 0.0) ? (aR / sumWR) : 0.0;

            float minA = min(aL, min(aC, aR));
            float fL = max(0.0, aL - minA);
            float fC = max(0.0, aC - minA) * 1.25;
            float fR = max(0.0, aR - minA);

            float3 fringeRgb = clamp(colorL * fL + colorR * fR + colorC * fC, 0.0, 1.0);
            float fringeA = clamp(max(fL, max(fC, fR)), 0.0, 1.0);

            half4 base = content.eval(coord);
            float bleed = fringeA * 0.8;
            float3 rgb = clamp(fringeRgb + base.rgb * (1.0 - bleed), 0.0, 1.0);
            float finalAlpha = clamp(fringeA + base.a * (1.0 - fringeA), 0.0, 1.0);
            rgb = min(rgb, float3(finalAlpha));

            return half4(rgb, finalAlpha);
        }
    """

    fun applyChromatic2(
        layer: StylableLayer,
        targetCanvas: Canvas,
        nodeW: Int,
        nodeH: Int,
        recordTranslateX: Float,
        recordTranslateY: Float,
        drawTranslateX: Float,
        drawTranslateY: Float,
        drawInner: (Canvas) -> Unit
    ) {
        val angleRad = Math.toRadians(layer.chromaticAngle.toDouble())
        val dirX = cos(angleRad).toFloat()
        val dirY = sin(angleRad).toFloat()
        val shift = layer.chromaticShift.coerceAtLeast(0f)
        val blur = layer.chromaticBlur.coerceAtLeast(0f)

        val cL = if (layer.chromaticColors.isNotEmpty()) layer.chromaticColors[0] else 0xFF0040FF.toInt()
        val cR = if (layer.chromaticColors.size > 1) layer.chromaticColors[1] else 0xFFFF1A00.toInt()
        val cC = if (layer.chromaticColors.size > 2) layer.chromaticColors[2] else 0xFF00FF40.toInt()

        val rL = Color.red(cL) / 255f
        val gL = Color.green(cL) / 255f
        val bL = Color.blue(cL) / 255f

        val rR = Color.red(cR) / 255f
        val gR = Color.green(cR) / 255f
        val bR = Color.blue(cR) / 255f

        val rC = Color.red(cC) / 255f
        val gC = Color.green(cC) / 255f
        val bC = Color.blue(cC) / 255f

        var useRenderEffect = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
            try {
                val node = RenderNode("Chromatic2Node")
                node.setPosition(0, 0, nodeW, nodeH)
                val recordingCanvas = node.beginRecording()
                recordingCanvas.translate(recordTranslateX, recordTranslateY)
                drawInner(recordingCanvas)
                node.endRecording()

                val shader = RuntimeShader(CHROMATIC_ABERRATION_2_SHADER)
                shader.setFloatUniform("dir", dirX, dirY)
                shader.setFloatUniform("shift", shift)
                shader.setFloatUniform("blur", blur)
                shader.setFloatUniform("colorL", rL, gL, bL)
                shader.setFloatUniform("colorR", rR, gR, bR)
                shader.setFloatUniform("colorC", rC, gC, bC)

                node.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"))

                targetCanvas.save()
                targetCanvas.translate(drawTranslateX, drawTranslateY)
                targetCanvas.drawRenderNode(node)
                targetCanvas.restore()
                useRenderEffect = true
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        if (!useRenderEffect && nodeW > 0 && nodeH > 0) {
            val srcBmp = Bitmap.createBitmap(nodeW, nodeH, Bitmap.Config.ARGB_8888)
            val srcCanvas = Canvas(srcBmp)
            srcCanvas.translate(recordTranslateX, recordTranslateY)
            drawInner(srcCanvas)

            val total = nodeW * nodeH
            val srcPixels = IntArray(total)
            srcBmp.getPixels(srcPixels, 0, nodeW, 0, 0, nodeW, nodeH)
            val outPixels = IntArray(total)

            val sigma = maxOf(0.75f, blur * 0.45f)
            val twoSigmaSq = 2.0 * sigma * sigma
            val sigmaC = maxOf(0.6f, blur * 0.24f)
            val twoSigmaCSq = 2.0 * sigmaC * sigmaC
            val maxSpan = shift + blur * 1.35f

            val tapCount = 33
            val tapDx = IntArray(tapCount)
            val tapDy = IntArray(tapCount)
            val wLArr = FloatArray(tapCount)
            val wCArr = FloatArray(tapCount)
            val wRArr = FloatArray(tapCount)
            var sumWL = 0f
            var sumWC = 0f
            var sumWR = 0f

            for (i in 0 until tapCount) {
                val t = (i - 16) / 16f
                val pos = t * maxSpan
                tapDx[i] = Math.round(dirX * pos)
                tapDy[i] = Math.round(dirY * pos)

                val dL = (pos - shift).toDouble()
                val wL = Math.exp(-(dL * dL) / twoSigmaSq).toFloat()
                wLArr[i] = wL
                sumWL += wL

                val dC = pos.toDouble()
                val wC = Math.exp(-(dC * dC) / twoSigmaCSq).toFloat()
                wCArr[i] = wC
                sumWC += wC

                val dR = (pos + shift).toDouble()
                val wR = Math.exp(-(dR * dR) / twoSigmaSq).toFloat()
                wRArr[i] = wR
                sumWR += wR
            }

            if (sumWL > 0f) for (i in 0 until tapCount) wLArr[i] /= sumWL
            if (sumWC > 0f) for (i in 0 until tapCount) wCArr[i] /= sumWC
            if (sumWR > 0f) for (i in 0 until tapCount) wRArr[i] /= sumWR

            for (y in 0 until nodeH) {
                val rowOffset = y * nodeW
                for (x in 0 until nodeW) {
                    var aL = 0f
                    var aC = 0f
                    var aR = 0f

                    for (i in 0 until tapCount) {
                        val sx = x + tapDx[i]
                        val sy = y + tapDy[i]
                        if (sx in 0 until nodeW && sy in 0 until nodeH) {
                            val sA = (srcPixels[sy * nodeW + sx] ushr 24) / 255f
                            aL += sA * wLArr[i]
                            aC += sA * wCArr[i]
                            aR += sA * wRArr[i]
                        }
                    }

                    val minA = minOf(aL, minOf(aC, aR))
                    val fL = maxOf(0f, aL - minA)
                    val fC = maxOf(0f, aC - minA) * 1.25f
                    val fR = maxOf(0f, aR - minA)

                    val fringeR = (rL * fL + rR * fR + rC * fC).coerceIn(0f, 1f)
                    val fringeG = (gL * fL + gR * fR + gC * fC).coerceIn(0f, 1f)
                    val fringeB = (bL * fL + bR * fR + bC * fC).coerceIn(0f, 1f)
                    val fringeA = maxOf(fL, maxOf(fC, fR)).coerceIn(0f, 1f)

                    val basePx = srcPixels[rowOffset + x]
                    val baseA = (basePx ushr 24) / 255f
                    val baseR = (((basePx ushr 16) and 0xFF) / 255f) * baseA
                    val baseG = (((basePx ushr 8) and 0xFF) / 255f) * baseA
                    val baseB = ((basePx and 0xFF) / 255f) * baseA

                    val invBleed = 1f - fringeA * 0.8f
                    val finalA = (fringeA + baseA * (1f - fringeA)).coerceIn(0f, 1f)
                    val outR = (fringeR + baseR * invBleed).coerceIn(0f, finalA)
                    val outG = (fringeG + baseG * invBleed).coerceIn(0f, finalA)
                    val outB = (fringeB + baseB * invBleed).coerceIn(0f, finalA)

                    val finalAInt = (finalA * 255f + 0.5f).toInt().coerceIn(0, 255)
                    val finalRInt = if (finalA > 0.001f) ((outR / finalA).coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255) else 0
                    val finalGInt = if (finalA > 0.001f) ((outG / finalA).coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255) else 0
                    val finalBInt = if (finalA > 0.001f) ((outB / finalA).coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255) else 0

                    outPixels[rowOffset + x] = (finalAInt shl 24) or (finalRInt shl 16) or (finalGInt shl 8) or finalBInt
                }
            }

            val outBmp = Bitmap.createBitmap(nodeW, nodeH, Bitmap.Config.ARGB_8888)
            outBmp.setPixels(outPixels, 0, nodeW, 0, 0, nodeW, nodeH)

            targetCanvas.save()
            targetCanvas.translate(drawTranslateX, drawTranslateY)
            targetCanvas.drawBitmap(outBmp, 0f, 0f, null)
            targetCanvas.restore()

            outBmp.recycle()
            srcBmp.recycle()
        }
    }

    const val HALFTONE_SHADER = """
        uniform shader content;
        uniform float threshold;
        uniform float3 dotColor;
        uniform float useSecondColor;
        uniform float3 secondDotColor;
        uniform float2 gradCenter;
        uniform float2 gradDir;
        uniform float gradHalfSpan;
        uniform float halftoneType; // 0.0 for INNER, 1.0 for OUTER
        uniform float alpha;
        uniform float range;
        uniform float density;
        uniform float fadingIntensity;
        uniform float shapeType; // 0.0 for DOT, 1.0 for SQUARE, 2.0 for LINE
        uniform float dotsOnly; // 1.0 to emit only outer halftone dots (for independent shadow compositing)
        uniform float innerContinuous; // 1.0 for continuous inner fill, 0.0 for range-limited inner halftone
        uniform float2 innerOffset; // DX, DY shift for inner halftone

        half4 main(float2 coord) {
            half4 original = content.eval(coord);

            // Smooth perceptual spacing curve: density 2..100 -> spacing ~38px..3px
            float dNorm = clamp((density - 2.0) / 98.0, 0.0, 1.0);
            float spacing = max(2.5, 38.0 * pow(3.0 / 38.0, dNorm));

            // 45-degree rotated classic manga halftone screen grid
            const float INV_SQRT2 = 0.70710678;
            float2 gridCoord = (halftoneType < 0.5) ? (coord - innerOffset) : coord;
            float2 rotCoord = float2(
                (gridCoord.x + gridCoord.y) * INV_SQRT2,
                (-gridCoord.x + gridCoord.y) * INV_SQRT2
            );
            float2 gridPos = floor(rotCoord / spacing);
            float2 rotCenter = (gridPos + 0.5) * spacing;
            float2 rel = rotCoord - rotCenter;
            float dist = length(rel);
            float2 center = float2(
                (rotCenter.x - rotCenter.y) * INV_SQRT2,
                (rotCenter.x + rotCenter.y) * INV_SQRT2
            );

            // Directional gradient between primary and second dot color anchored tightly to content bounds
            float gradProj = dot(coord - gradCenter, gradDir);
            float gradDenom = max(1.0, 2.0 * gradHalfSpan);
            float gradT = clamp((gradProj + gradHalfSpan) / gradDenom, 0.0, 1.0);
            float3 activeDotColor = (useSecondColor > 0.5) ? mix(dotColor, secondDotColor, gradT) : dotColor;

            float maxScale = clamp(threshold * 2.0, 0.25, 1.4);

            if (halftoneType < 0.5) {
                // INNER Halftone
                if (original.a <= 0.001) {
                    return half4(0.0);
                }

                float shapeDist = dist;
                if (shapeType >= 0.5 && shapeType < 1.5) {
                    shapeDist = max(abs(rel.x), abs(rel.y));
                } else if (shapeType >= 1.5) {
                    shapeDist = abs(rel.x);
                }

                if (innerContinuous > 0.5) {
                    float radius = spacing * 0.42 * maxScale * original.a;
                    float shapeCoverage = clamp((radius - shapeDist) / 0.65 + 0.5, 0.0, 1.0);

                    if (shapeCoverage > 0.0) {
                        float dotA = clamp(alpha * shapeCoverage, 0.0, 1.0);
                        half3 unpremulOrig = original.rgb / max(original.a, 0.0001);
                        half3 blendedRgb = mix(unpremulOrig, half3(activeDotColor), half(dotA));
                        return half4(blendedRgb * original.a, original.a);
                    }
                    return original;
                } else {
                    if (range <= 0.0) {
                        return original;
                    }

                    // Evaluate smooth distance from shifted cell center to nearest transparent edge
                    float min_dist = range;
                    float centerAlpha = content.eval(center).a;
                    if (centerAlpha < 0.5) {
                        min_dist = 0.0;
                    } else {
                        const int DIR_STEPS = 16;
                        const int STEP_COUNT = 10;
                        float stepSize = range / float(STEP_COUNT);
                        for (int d = 0; d < DIR_STEPS; d++) {
                            float baseAngle = float(d) * (6.2831853 / float(DIR_STEPS));
                            for (int s = 1; s <= STEP_COUNT; s++) {
                                float stepDist = float(s) * stepSize;
                                if (stepDist >= min_dist) {
                                    break;
                                }
                                float angle = baseAngle + mod(float(s), 2.0) * (3.14159265 / float(DIR_STEPS));
                                float2 sampleCoord = center - float2(cos(angle), sin(angle)) * stepDist;
                                float sampleAlpha = content.eval(sampleCoord).a;
                                if (sampleAlpha < 0.5) {
                                    float refined = max(0.0, stepDist - ((0.5 - sampleAlpha) * 2.0) * stepSize * 0.5);
                                    min_dist = min(min_dist, refined);
                                    break;
                                }
                            }
                        }
                    }

                    if (min_dist < range) {
                        float closeness = clamp(1.0 - (min_dist / range), 0.0, 1.0);
                        float sizeFade = 1.0;
                        if (fadingIntensity > 0.0) {
                            sizeFade = pow(closeness, fadingIntensity);
                        }

                        float radius = spacing * 0.62 * maxScale * sizeFade * original.a;
                        float shapeCoverage = clamp((radius - shapeDist) / 0.65 + 0.5, 0.0, 1.0);

                        if (shapeCoverage > 0.0) {
                            float alphaFade = (fadingIntensity > 0.0) ? smoothstep(0.0, 0.22, sizeFade) : 1.0;
                            float dotA = clamp(alpha * alphaFade * shapeCoverage, 0.0, 1.0);
                            half3 unpremulOrig = original.rgb / max(original.a, 0.0001);
                            half3 blendedRgb = mix(unpremulOrig, half3(activeDotColor), half(dotA));
                            return half4(blendedRgb * original.a, original.a);
                        }
                    }
                    return original;
                }
            } else {
                // OUTER Halftone
                if (range <= 0.0) {
                    return (dotsOnly > 0.5) ? half4(0.0) : original;
                }

                // Evaluate smooth distance from dot cell center to nearest content silhouette
                float min_dist = range;
                float centerAlpha = content.eval(center).a;
                if (centerAlpha >= 0.5) {
                    min_dist = 0.0;
                } else {
                    const int DIR_STEPS = 16;
                    const int STEP_COUNT = 10;
                    float stepSize = range / float(STEP_COUNT);
                    for (int d = 0; d < DIR_STEPS; d++) {
                        float baseAngle = float(d) * (6.2831853 / float(DIR_STEPS));
                        for (int s = 1; s <= STEP_COUNT; s++) {
                            float stepDist = float(s) * stepSize;
                            if (stepDist >= min_dist) {
                                break;
                            }
                            float angle = baseAngle + mod(float(s), 2.0) * (3.14159265 / float(DIR_STEPS));
                            float2 sampleCoord = center - float2(cos(angle), sin(angle)) * stepDist;
                            float sampleAlpha = content.eval(sampleCoord).a;
                            if (sampleAlpha >= 0.5) {
                                float refined = max(0.0, stepDist - ((sampleAlpha - 0.5) * 2.0) * stepSize * 0.5);
                                min_dist = min(min_dist, refined);
                                break;
                            }
                        }
                    }
                }

                if (min_dist < range) {
                    float closeness = clamp(1.0 - (min_dist / range), 0.0, 1.0);
                    float sizeFade = 1.0;
                    if (fadingIntensity > 0.0) {
                        sizeFade = pow(closeness, fadingIntensity);
                    }

                    // Lush overlapping/kissing dots near text edge that smoothly taper to crisp pinpoints
                    float radius = spacing * 0.62 * maxScale * sizeFade;
                    float shapeDist = dist;
                    if (shapeType >= 0.5 && shapeType < 1.5) {
                        shapeDist = max(abs(rel.x), abs(rel.y));
                    } else if (shapeType >= 1.5) {
                        shapeDist = abs(rel.x);
                    }
                    float shapeCoverage = clamp((radius - shapeDist) / 0.65 + 0.5, 0.0, 1.0);

                    if (shapeCoverage > 0.0) {
                        float alphaFade = (fadingIntensity > 0.0) ? smoothstep(0.0, 0.22, sizeFade) : 1.0;
                        float finalDotA = clamp(alpha * alphaFade * shapeCoverage, 0.0, 1.0);
                        half4 shadowDot = half4(half3(activeDotColor) * half(finalDotA), half(finalDotA));
                        if (dotsOnly > 0.5) {
                            return shadowDot;
                        }
                        return original + shadowDot * (half(1.0) - original.a);
                    }
                }

                return (dotsOnly > 0.5) ? half4(0.0) : original;
            }
        }
    """

    fun computeHalftoneSpacing(density: Float): Float {
        val dNorm = ((density.coerceIn(1f, 100f) - 2f) / 98f).coerceIn(0f, 1f)
        return (38.0 * Math.pow(3.0 / 38.0, dNorm.toDouble())).toFloat().coerceAtLeast(2.5f)
    }

    fun applyHalftone(
        layer: StylableLayer,
        targetCanvas: Canvas,
        nodeW: Int,
        nodeH: Int,
        recordTranslateX: Float,
        recordTranslateY: Float,
        drawTranslateX: Float,
        drawTranslateY: Float,
        isOuter: Boolean,
        gradCenterX: Float,
        gradCenterY: Float,
        gradHalfW: Float,
        gradHalfH: Float,
        dotsOnly: Boolean = false,
        drawInner: (Canvas) -> Unit
    ) {
        if (nodeW <= 0 || nodeH <= 0) {
            if (!dotsOnly) drawInner(targetCanvas)
            return
        }

        val r1 = Color.red(layer.halftoneDotColor) / 255f
        val g1 = Color.green(layer.halftoneDotColor) / 255f
        val b1 = Color.blue(layer.halftoneDotColor) / 255f
        val r2 = Color.red(layer.halftoneSecondColor) / 255f
        val g2 = Color.green(layer.halftoneSecondColor) / 255f
        val b2 = Color.blue(layer.halftoneSecondColor) / 255f
        val useSecond = layer.isHalftoneSecondColor

        val angleRad = Math.toRadians(layer.halftoneGradientAngle.toDouble())
        val gradDirX = cos(angleRad).toFloat()
        val gradDirY = sin(angleRad).toFloat()
        val gradHalfSpan = (kotlin.math.abs(gradDirX) * gradHalfW + kotlin.math.abs(gradDirY) * gradHalfH).coerceAtLeast(1f)

        val shapeVal = when (layer.halftoneShape) {
            "SQUARE" -> 1f
            "LINE" -> 2f
            else -> 0f
        }

        var useRenderEffect = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
            try {
                val node = RenderNode(if (isOuter) "HalftoneOuterNode" else "HalftoneInnerNode")
                node.setPosition(0, 0, nodeW, nodeH)

                val recordingCanvas = node.beginRecording()
                recordingCanvas.translate(recordTranslateX, recordTranslateY)
                drawInner(recordingCanvas)
                node.endRecording()

                val shader = RuntimeShader(HALFTONE_SHADER)
                shader.setFloatUniform("threshold", layer.halftoneThreshold)
                shader.setFloatUniform("dotColor", r1, g1, b1)
                shader.setFloatUniform("useSecondColor", if (useSecond) 1f else 0f)
                shader.setFloatUniform("secondDotColor", r2, g2, b2)
                shader.setFloatUniform("gradCenter", gradCenterX, gradCenterY)
                shader.setFloatUniform("gradDir", gradDirX, gradDirY)
                shader.setFloatUniform("gradHalfSpan", gradHalfSpan)
                shader.setFloatUniform("halftoneType", if (isOuter) 1f else 0f)
                shader.setFloatUniform("alpha", layer.halftoneAlpha)
                shader.setFloatUniform("range", layer.halftoneRange)
                shader.setFloatUniform("density", layer.halftoneDensity.coerceAtLeast(1f))
                shader.setFloatUniform("fadingIntensity", layer.halftoneFadingIntensity)
                shader.setFloatUniform("shapeType", shapeVal)
                shader.setFloatUniform("dotsOnly", if (dotsOnly) 1f else 0f)
                shader.setFloatUniform("innerContinuous", if (layer.isHalftoneInnerContinuous) 1f else 0f)
                shader.setFloatUniform("innerOffset", layer.halftoneOffsetX, layer.halftoneOffsetY)

                node.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"))
                targetCanvas.save()
                targetCanvas.translate(drawTranslateX, drawTranslateY)
                targetCanvas.drawRenderNode(node)
                targetCanvas.restore()
                useRenderEffect = true
            } catch (_: Throwable) {
                useRenderEffect = false
            }
        }

        if (!useRenderEffect) {
            val maxDim = maxOf(nodeW, nodeH)
            val cpuScale = if (maxDim > MAX_OFFSCREEN_DIM) MAX_OFFSCREEN_DIM.toFloat() / maxDim.toFloat() else 1f
            val bmpW = ceil(nodeW * cpuScale).toInt().coerceAtLeast(1)
            val bmpH = ceil(nodeH * cpuScale).toInt().coerceAtLeast(1)

            val srcBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            val srcCanvas = Canvas(srcBmp)
            srcCanvas.scale(cpuScale, cpuScale)
            srcCanvas.translate(recordTranslateX, recordTranslateY)
            drawInner(srcCanvas)

            val total = bmpW * bmpH
            val pixels = IntArray(total)
            srcBmp.getPixels(pixels, 0, bmpW, 0, 0, bmpW, bmpH)
            val outPixels = IntArray(total)

            val spacing = computeHalftoneSpacing(layer.halftoneDensity) * cpuScale
            val maxScale = (layer.halftoneThreshold * 2f).coerceIn(0.25f, 1.4f)
            val scaledRange = layer.halftoneRange * cpuScale
            val fadingIntensity = layer.halftoneFadingIntensity
            val halftoneAlpha = layer.halftoneAlpha
            val isInnerContinuous = layer.isHalftoneInnerContinuous
            val scaledOffsetX = if (!isOuter) layer.halftoneOffsetX * cpuScale else 0f
            val scaledOffsetY = if (!isOuter) layer.halftoneOffsetY * cpuScale else 0f
            val scaledCenterX = gradCenterX * cpuScale
            val scaledCenterY = gradCenterY * cpuScale
            val scaledHalfSpan = gradHalfSpan * cpuScale
            val scaledGradDenom = maxOf(1f, 2f * scaledHalfSpan)
            val invSqrt2 = 0.70710678f

            val r1i = Color.red(layer.halftoneDotColor).toFloat()
            val g1i = Color.green(layer.halftoneDotColor).toFloat()
            val b1i = Color.blue(layer.halftoneDotColor).toFloat()
            val r2i = Color.red(layer.halftoneSecondColor).toFloat()
            val g2i = Color.green(layer.halftoneSecondColor).toFloat()
            val b2i = Color.blue(layer.halftoneSecondColor).toFloat()

            // Precompute O(W*H) 2-pass Chamfer Euclidean distance transform for OUTER mode
            // or range-limited INNER mode (distance to nearest transparent edge).
            var distMap: FloatArray? = null
            val needsDistMap = (isOuter && scaledRange > 0f) || (!isOuter && !isInnerContinuous && scaledRange > 0f)
            if (needsDistMap) {
                val inf = scaledRange + 2f
                val dm = FloatArray(total) { i ->
                    val isOpaque = (pixels[i] ushr 24) >= 128
                    if (isOuter) {
                        if (isOpaque) 0f else inf
                    } else {
                        if (!isOpaque) 0f else {
                            val px = i % bmpW
                            val py = i / bmpW
                            if (px == 0 || py == 0 || px == bmpW - 1 || py == bmpH - 1) 1f else inf
                        }
                    }
                }
                val diag = 1.41421356f
                // Forward pass
                for (y in 0 until bmpH) {
                    val row = y * bmpW
                    val prevRow = row - bmpW
                    for (x in 0 until bmpW) {
                        var d = dm[row + x]
                        if (d == 0f) continue
                        if (x > 0) {
                            val cand = dm[row + x - 1] + 1f
                            if (cand < d) d = cand
                        }
                        if (y > 0) {
                            val candUp = dm[prevRow + x] + 1f
                            if (candUp < d) d = candUp
                            if (x > 0) {
                                val candUL = dm[prevRow + x - 1] + diag
                                if (candUL < d) d = candUL
                            }
                            if (x + 1 < bmpW) {
                                val candUR = dm[prevRow + x + 1] + diag
                                if (candUR < d) d = candUR
                            }
                        }
                        dm[row + x] = d
                    }
                }
                // Backward pass
                for (y in bmpH - 1 downTo 0) {
                    val row = y * bmpW
                    val nextRow = row + bmpW
                    for (x in bmpW - 1 downTo 0) {
                        var d = dm[row + x]
                        if (d == 0f) continue
                        if (x + 1 < bmpW) {
                            val cand = dm[row + x + 1] + 1f
                            if (cand < d) d = cand
                        }
                        if (y + 1 < bmpH) {
                            val candDn = dm[nextRow + x] + 1f
                            if (candDn < d) d = candDn
                            if (x + 1 < bmpW) {
                                val candDR = dm[nextRow + x + 1] + diag
                                if (candDR < d) d = candDR
                            }
                            if (x > 0) {
                                val candDL = dm[nextRow + x - 1] + diag
                                if (candDL < d) d = candDL
                            }
                        }
                        dm[row + x] = d
                    }
                }
                distMap = dm
            }

            for (y in 0 until bmpH) {
                val rowBase = y * bmpW
                val dyGrad = (y - scaledCenterY) * gradDirY

                for (x in 0 until bmpW) {
                    val gradT = if (useSecond) {
                        val proj = (x - scaledCenterX) * gradDirX + dyGrad
                        ((proj + scaledHalfSpan) / scaledGradDenom).coerceIn(0f, 1f)
                    } else 0f
                    val dotR = if (useSecond) r1i + (r2i - r1i) * gradT else r1i
                    val dotG = if (useSecond) g1i + (g2i - g1i) * gradT else g1i
                    val dotB = if (useSecond) b1i + (b2i - b1i) * gradT else b1i

                    val originalPixel = pixels[rowBase + x]
                    val originalAlpha = (originalPixel ushr 24) / 255f

                    val gx = x - scaledOffsetX
                    val gy = y - scaledOffsetY
                    val rotX = (gx + gy) * invSqrt2
                    val rotY = (-gx + gy) * invSqrt2
                    val cellX = kotlin.math.floor(rotX / spacing)
                    val cellY = kotlin.math.floor(rotY / spacing)
                    val rotCenterX = (cellX + 0.5f) * spacing
                    val rotCenterY = (cellY + 0.5f) * spacing
                    val relX = rotX - rotCenterX
                    val relY = rotY - rotCenterY

                    val shapeDist = when (layer.halftoneShape) {
                        "SQUARE" -> maxOf(kotlin.math.abs(relX), kotlin.math.abs(relY))
                        "LINE" -> kotlin.math.abs(relX)
                        else -> kotlin.math.hypot(relX.toDouble(), relY.toDouble()).toFloat()
                    }

                    if (!isOuter) {
                        if (originalAlpha <= 0.001f) continue
                        if (isInnerContinuous) {
                            val radius = spacing * 0.42f * maxScale * originalAlpha
                            val shapeCoverage = ((radius - shapeDist) / 0.65f + 0.5f).coerceIn(0f, 1f)
                            if (shapeCoverage > 0f) {
                                val dotA = (halftoneAlpha * shapeCoverage).coerceIn(0f, 1f)
                                val origR = (originalPixel ushr 16) and 0xFF
                                val origG = (originalPixel ushr 8) and 0xFF
                                val origB = originalPixel and 0xFF

                                val blendedR = (origR * (1f - dotA) + dotR * dotA).toInt().coerceIn(0, 255)
                                val blendedG = (origG * (1f - dotA) + dotG * dotA).toInt().coerceIn(0, 255)
                                val blendedB = (origB * (1f - dotA) + dotB * dotA).toInt().coerceIn(0, 255)
                                val outA = (originalPixel ushr 24) and 0xFF
                                outPixels[rowBase + x] = (outA shl 24) or (blendedR shl 16) or (blendedG shl 8) or blendedB
                            } else {
                                outPixels[rowBase + x] = originalPixel
                            }
                        } else {
                            if (scaledRange <= 0f || distMap == null) {
                                outPixels[rowBase + x] = originalPixel
                                continue
                            }
                            val probeX = ((rotCenterX - rotCenterY) * invSqrt2).toInt()
                            val probeY = ((rotCenterX + rotCenterY) * invSqrt2).toInt()
                            val minDist = if (probeX < 0 || probeX >= bmpW || probeY < 0 || probeY >= bmpH) {
                                0f
                            } else {
                                distMap[probeY * bmpW + probeX]
                            }

                            if (minDist < scaledRange) {
                                val closeness = (1f - (minDist / scaledRange)).coerceIn(0f, 1f)
                                val sizeFade = if (fadingIntensity > 0f) {
                                    Math.pow(closeness.toDouble(), fadingIntensity.toDouble()).toFloat()
                                } else {
                                    1f
                                }
                                val radius = spacing * 0.62f * maxScale * sizeFade * originalAlpha
                                val shapeCoverage = ((radius - shapeDist) / 0.65f + 0.5f).coerceIn(0f, 1f)
                                if (shapeCoverage > 0f) {
                                    val alphaFade = if (fadingIntensity > 0f) {
                                        val t = (sizeFade / 0.22f).coerceIn(0f, 1f)
                                        t * t * (3f - 2f * t)
                                    } else {
                                        1f
                                    }
                                    val dotA = (halftoneAlpha * alphaFade * shapeCoverage).coerceIn(0f, 1f)
                                    val origR = (originalPixel ushr 16) and 0xFF
                                    val origG = (originalPixel ushr 8) and 0xFF
                                    val origB = originalPixel and 0xFF

                                    val blendedR = (origR * (1f - dotA) + dotR * dotA).toInt().coerceIn(0, 255)
                                    val blendedG = (origG * (1f - dotA) + dotG * dotA).toInt().coerceIn(0, 255)
                                    val blendedB = (origB * (1f - dotA) + dotB * dotA).toInt().coerceIn(0, 255)
                                    val outA = (originalPixel ushr 24) and 0xFF
                                    outPixels[rowBase + x] = (outA shl 24) or (blendedR shl 16) or (blendedG shl 8) or blendedB
                                } else {
                                    outPixels[rowBase + x] = originalPixel
                                }
                            } else {
                                outPixels[rowBase + x] = originalPixel
                            }
                        }
                    } else {
                        if (scaledRange <= 0f || distMap == null) {
                            outPixels[rowBase + x] = if (dotsOnly) 0 else originalPixel
                            continue
                        }
                        val centerX = ((rotCenterX - rotCenterY) * invSqrt2).toInt().coerceIn(0, bmpW - 1)
                        val centerY = ((rotCenterX + rotCenterY) * invSqrt2).toInt().coerceIn(0, bmpH - 1)
                        val minDist = distMap[centerY * bmpW + centerX]

                        if (minDist < scaledRange) {
                            val closeness = (1f - (minDist / scaledRange)).coerceIn(0f, 1f)
                            val sizeFade = if (fadingIntensity > 0f) {
                                Math.pow(closeness.toDouble(), fadingIntensity.toDouble()).toFloat()
                            } else {
                                1f
                            }
                            val radius = spacing * 0.62f * maxScale * sizeFade
                            val shapeCoverage = ((radius - shapeDist) / 0.65f + 0.5f).coerceIn(0f, 1f)

                            if (shapeCoverage > 0f) {
                                val alphaFade = if (fadingIntensity > 0f) {
                                    val t = (sizeFade / 0.22f).coerceIn(0f, 1f)
                                    t * t * (3f - 2f * t)
                                } else {
                                    1f
                                }
                                val finalDotA = (halftoneAlpha * alphaFade * shapeCoverage).coerceIn(0f, 1f)
                                if (dotsOnly) {
                                    val outAInt = (finalDotA * 255f + 0.5f).toInt().coerceIn(0, 255)
                                    outPixels[rowBase + x] = (outAInt shl 24) or
                                            (dotR.toInt().coerceIn(0, 255) shl 16) or
                                            (dotG.toInt().coerceIn(0, 255) shl 8) or
                                            dotB.toInt().coerceIn(0, 255)
                                } else {
                                    val outA = (originalAlpha + finalDotA * (1f - originalAlpha)).coerceIn(0f, 1f)
                                    if (outA > 0.001f) {
                                        val origR = (originalPixel ushr 16) and 0xFF
                                        val origG = (originalPixel ushr 8) and 0xFF
                                        val origB = originalPixel and 0xFF
                                        val invOrigA = 1f - originalAlpha
                                        val blendedR = ((origR * originalAlpha + dotR * finalDotA * invOrigA) / outA).toInt().coerceIn(0, 255)
                                        val blendedG = ((origG * originalAlpha + dotG * finalDotA * invOrigA) / outA).toInt().coerceIn(0, 255)
                                        val blendedB = ((origB * originalAlpha + dotB * finalDotA * invOrigA) / outA).toInt().coerceIn(0, 255)
                                        outPixels[rowBase + x] = ((outA * 255f + 0.5f).toInt().coerceIn(0, 255) shl 24) or
                                                (blendedR shl 16) or (blendedG shl 8) or blendedB
                                    }
                                }
                            } else {
                                outPixels[rowBase + x] = if (dotsOnly) 0 else originalPixel
                            }
                        } else {
                            outPixels[rowBase + x] = if (dotsOnly) 0 else originalPixel
                        }
                    }
                }
            }

            val outBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            outBmp.setPixels(outPixels, 0, bmpW, 0, 0, bmpW, bmpH)
            targetCanvas.save()
            targetCanvas.translate(drawTranslateX, drawTranslateY)
            if (cpuScale != 1f) {
                targetCanvas.scale(1f / cpuScale, 1f / cpuScale)
            }
            targetCanvas.drawBitmap(outBmp, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            targetCanvas.restore()

            srcBmp.recycle()
            outBmp.recycle()
        }
    }
}
