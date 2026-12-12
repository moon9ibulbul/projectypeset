package com.astral.typer.models

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF

interface StylableLayer {
    var color: Int

    // Shadow
    var shadowColor: Int
    var shadowRadius: Float
    var shadowDx: Float
    var shadowDy: Float
    var isDropShadowIncludeStroke: Boolean
    var isMotionShadow: Boolean
    var isMotionShadowIncludeStroke: Boolean
    var isMotionShadowTwoWay: Boolean
    var motionShadowAngle: Int
    var motionShadowDistance: Float
    var motionShadowDx: Float
    var motionShadowDy: Float
    var motionShadowThickness: Float
    var motionShadowSmoothness: Int
    var motionShadowKernelSize: Int
    var shadowThickness: Float
    var isTextBlending: Boolean
    var blendingStrength: Float

    // Highlight
    var highlightCornerRadius: Float
    var highlightPaddingTop: Float
    var highlightPaddingRight: Float
    var highlightPaddingBottom: Float
    var highlightPaddingLeft: Float

    // Gradient
    var isGradient: Boolean
    var gradientStartColor: Int
    var gradientEndColor: Int
    var gradientAngle: Int
    var hasMiddleColor: Boolean
    var gradientMiddleColor: Int
    var gradientStartPos: Float
    var gradientMiddlePos: Float
    var gradientEndPos: Float
    var gradientStrength: Float
    var isGradientText: Boolean // Fill
    var isGradientStroke: Boolean
        get() = isGradientStroke1
        set(value) { isGradientStroke1 = value }
    var isGradientStroke1: Boolean
    var isGradientStroke2: Boolean
    var isGradientStroke3: Boolean
    var isGradientShadow: Boolean
    var isGlobalGradient: Boolean
    var globalP1: PointF
    var globalP2: PointF

    // Stroke
    var strokeColor: Int
    var strokeWidth: Float
    var doubleStrokeColor: Int
    var doubleStrokeWidth: Float
    var tripleStrokeColor: Int
    var tripleStrokeWidth: Float
    var isRoughStroke: Boolean
    var roughStrokeRoughness: Float

    // Perspective & Warp
    var isPerspective: Boolean
    var perspectivePoints: FloatArray?
    var isWarp: Boolean
    var warpRows: Int
    var warpCols: Int
    var warpMesh: FloatArray?
    var selectedWarpIndex: Int
    fun updateDenseWarpMesh()

    // Texture & Pattern
    var textureBitmap: Bitmap?
    var textureOffsetX: Float
    var textureOffsetY: Float
    var patternName: String?
    var patternColor: Int
    var patternAlpha: Int
    var patternScale: Float
    var patternRotation: Float
    var patternParams: String?

    // Effects
    var currentEffect: TextEffectType
    var secondaryEffect: TextEffectType
    var tertiaryEffect: TextEffectType
    var effectSeed: Long
    var glitchSeed: Long
    var decaySeed: Long
    var blurRadius: Float
    var isGradientBlur: Boolean
    var blurLeft: Float
    var blurRight: Float
    var blurAngle: Float
    var longShadowLength: Float
    var longShadowColor: Int
    var longShadowAngle: Float
    var motionBlurLength: Float
    var motionBlurAngle: Int
    var motionBlurKernelSize: Int
    var motionBlurOffset: Float
    var motionBlurVelocityX: Float
    var motionBlurVelocityY: Float
    var motionBlurWeightMode: Int
    var motionBlurShaderVersion: Int
    var halftoneDotSize: Float
    var halftoneDotColor: Int
    var halftoneThreshold: Float
    var halftoneType: String
    var halftoneAlpha: Float
    var halftoneRange: Float
    var halftoneDensity: Float
    var halftoneFadingIntensity: Float
    var halftoneShape: String
    var isHalftoneSecondColor: Boolean
    var halftoneSecondColor: Int
    var halftoneGradientAngle: Int
    var isHalftoneInnerContinuous: Boolean
    var halftoneOffsetX: Float
    var halftoneOffsetY: Float
    var neonRadius: Float
    var neonColor: Int
    var neonAlpha: Float
    var neonInnerStrength: Float
    var neonOuterStrength: Float
    var neonKnockout: Boolean
    var neonQuality: Float
    var glitchIntensity: Float
    var glitchAmount: Float
    var glitchDistance: Float
    var glitchDirection: Float

    // Drop Shadow Shader Effect
    var dropShadowAlpha: Float
    var dropShadowBlur: Float
    var dropShadowColor: Int
    var dropShadowOffsetX: Float
    var dropShadowOffsetY: Float
    var dropShadowPixelSizeX: Float
    var dropShadowPixelSizeY: Float
    var dropShadowQuality: Int
    var dropShadowOnly: Boolean
    var dropShadowKernels: FloatArray

    var pixelBlockSize: Float
    var chromaticShift: Float
    var chromaticColors: IntArray
    var chromaticAngle: Float
    var chromaticBlur: Float
    var chromaticShaderVersion: Int
    var fieryColor: Int
    var fieryIntensity: Float
    var wavyIntensity: Float
    var wavyFrequency: Float
    var particleSize: Float
    var particleSpread: Float
    var particleDissolveAngle: Float
    var multiGradientColors: IntArray
    var multiGradientAngle: Float
    var multiGradientPositions: FloatArray?
    var radialBlurInnerRadius: Float
    var radialBlurMotionStrength: Float
    var radialBlurCenterX: Float
    var radialBlurCenterY: Float
    var decayIntensity: Float
    var decayFadingLevel: Float
    var woodScratchIntensity: Float
    var woodScratchSeed: Long
    var woodScratchColor: Int

    // Twist
    var twistAngle: Float
    var twistOffsetX: Float
    var twistOffsetY: Float
    var twistRadius: Float

    // Bulge & Pinch
    var bulgeCenterX: Float
    var bulgeCenterY: Float
    var bulgeRadius: Float
    var bulgeStrength: Float

    // Reflection
    var reflectionAlphaStart: Float
    var reflectionAlphaEnd: Float
    var reflectionAmplitudeStart: Float
    var reflectionAmplitudeEnd: Float
    var reflectionBoundary: Float
    var reflectionMirror: Boolean
    var reflectionTime: Float
    var reflectionWavelengthStart: Float
    var reflectionWavelengthEnd: Float
    var reflectionBlur: Float

    // Zoom Blur
    var zoomBlurCenterX: Float
    var zoomBlurCenterY: Float
    var zoomBlurInnerRadius: Float
    var zoomBlurRadius: Float
    var zoomBlurStrength: Float

    // Speed Line
    var speedLineType: String
    var speedLineWidth: Float
    var speedLineHeight: Float
    var speedLineCount: Int
    var speedLineThickness: Float
    var speedLineLength: Float
    var speedLineAdditional: Int
    var speedLineColor: Int
    var speedLineAngle: Float

    // Noise
    var noiseType: Int
    var noiseSeed: Int
    var noiseFrequency: Float
    var noiseColor: Int
    var noiseOpacity: Float
    var noiseThreshold: Float
    var noiseDensity: Float
    var noiseFractalType: Int
    var noiseFractalOctaves: Int
    var noiseFractalLacunarity: Float
    var noiseFractalGain: Float
    var noiseFractalWeightedStrength: Float
    var noiseFractalPingPongStrength: Float
    var noiseCellularDistanceFunction: Int
    var noiseCellularReturnType: Int
    var noiseCellularJitter: Float
    var noiseDomainWarpType: Int
    var noiseDomainWarpAmp: Float

    // Text Tail
    var tailLength: Float
    var tailWavyIntensity: Float
    var tailAngle: Float
    var tailArrowPoint: Boolean
    var tailOffsetX: Float
    var tailOffsetY: Float
    var tailSeed: Long
    var tailThickness: Float

    // Bevel & Emboss
    var bevelDepth: Float
    var bevelAngle: Int
    var bevelHighlightAlpha: Float
    var bevelShadowAlpha: Float
    var bevelSoftness: Float

    // 3D Block Extrude
    var extrudeDepth: Float
    var extrudeAngle: Int
    var extrudeColor: Int
    var extrudeOutlineColor: Int
    var extrudeOutlineWidth: Float

    // Ink Bleed
    var inkBleedIntensity: Float
    var inkBleedRoughness: Float
    var inkBleedSeed: Int

    // Erase
    var eraseMask: Bitmap?
    val erasePaths: MutableList<ErasePathData>
    var activeErasePath: Path?
    var activeEraseSize: Float
    var activeEraseOpacity: Int
    var activeEraseHardness: Float
    var eraseDragRevision: Int
    fun addErasePath(path: Path, size: Float, opacity: Int, hardness: Float, points: List<ErasePoint> = emptyList())
    fun undoLastErasePath(baseMask: Bitmap?)
    fun rebuildEraseMask(baseMask: Bitmap?)
    fun calculatePadding(): Float
}

data class ErasePoint(val x: Float, val y: Float)

data class ErasePathData(
    val path: Path,
    val size: Float,
    val opacity: Int,
    val hardness: Float,
    val points: List<ErasePoint> = emptyList()
)

abstract class Layer {
    companion object {
        /** Folder that collects the per-region inpaint mask layers. */
        const val INPAINT_GROUP_ID = "inpaint_mask_group"
        const val INPAINT_GROUP_NAME = "Inpaint Masks"
    }

    var x: Float = 0f
    var y: Float = 0f
    var rotation: Float = 0f
    var scaleX: Float = 1f
    var scaleY: Float = 1f
    var isSelected: Boolean = false

    // New Properties for Layer Management
    var isVisible: Boolean = true
    var isLocked: Boolean = false
    var isClipped: Boolean = false
    // Folder membership. Layers sharing a groupId form one folder in the layer panel; the
    // children stay separate layers, so their bitmaps are never merged into one buffer.
    var groupId: String? = null
    var groupName: String? = null
    var isDrawingClippingMask: Boolean = false
    @Transient var isDrawingStrokePass: Boolean = false
    var name: String = "Layer"

    // Opacity & Blend
    var opacity: Int = 255
    var blendMode: String = "NORMAL" // NORMAL, OVERLAY, ADD, MULTIPLY, SCREEN, DARKEN, LIGHTEN

    // Opacity Gradient
    var isOpacityGradient: Boolean = false
    var opacityStart: Int = 255
    var opacityEnd: Int = 0
    var opacityAngle: Int = 0

    // Backwards compatibility for uniform scale getter/setter (optional)
    var scale: Float
        get() = (abs(scaleX) + abs(scaleY)) / 2f
        set(value) {
            scaleX = if (scaleX < 0) -value else value
            scaleY = if (scaleY < 0) -value else value
        }

    private fun abs(f: Float) = if (f < 0) -f else f

    // Bounds in local coordinates (before rotation/scale)
    abstract fun getWidth(): Float
    abstract fun getHeight(): Float

    open fun getCanvasBounds(): RectF {
        val w = getWidth()
        val h = getHeight()
        val pad = (this as? StylableLayer)?.calculatePadding() ?: 0f
        val stylable = this as? StylableLayer

        if (stylable != null && stylable.isWarp) {
            var minX = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var maxY = -Float.MAX_VALUE

            val textLayer = this as? TextLayer
            if (textLayer != null && textLayer.letterWarpMeshes.isNotEmpty()) {
                for (mesh in textLayer.letterWarpMeshes.values) {
                    for (i in 0 until mesh.size / 2) {
                        val mx = mesh[i * 2]
                        val my = mesh[i * 2 + 1]
                        if (mx < minX) minX = mx
                        if (mx > maxX) maxX = mx
                        if (my < minY) minY = my
                        if (my > maxY) maxY = my
                    }
                }
            } else {
                val mesh = stylable.warpMesh
                if (mesh != null && mesh.size >= 2) {
                    for (i in 0 until mesh.size / 2) {
                        val mx = mesh[i * 2]
                        val my = mesh[i * 2 + 1]
                        if (mx < minX) minX = mx
                        if (mx > maxX) maxX = mx
                        if (my < minY) minY = my
                        if (my > maxY) maxY = my
                    }
                }
            }

            if (minX != Float.MAX_VALUE) {
                val localRect = RectF(minX - pad, minY - pad, maxX + pad, maxY + pad)
                val matrix = Matrix()
                matrix.setTranslate(x, y)
                matrix.preRotate(rotation)
                matrix.preScale(scaleX, scaleY)
                val bounds = RectF()
                matrix.mapRect(bounds, localRect)
                return bounds
            }
        }

        val halfW = w / 2f + pad
        val halfH = h / 2f + pad
        val localRect = RectF(-halfW, -halfH, halfW, halfH)
        val matrix = Matrix()
        matrix.setTranslate(x, y)
        matrix.preRotate(rotation)
        matrix.preScale(scaleX, scaleY)
        val bounds = RectF()
        matrix.mapRect(bounds, localRect)
        return bounds
    }

    /**
     * True when this layer has been affected by Erase (committed erase mask/paths or an active
     * erase stroke). Used to disable Level of Detail & Quality Scaling for erased layers so
     * zooming does not continuously invalidate/re-scale the erase cache and cause text flickering.
     */
    fun hasEraseEffect(): Boolean {
        val stylable = this as? StylableLayer ?: return false
        return stylable.eraseMask != null || stylable.erasePaths.isNotEmpty() || stylable.activeErasePath != null
    }

    // Draw the content of the layer
    open fun draw(canvas: Canvas, skipEffects: Boolean = false, viewScale: Float = 1.0f) {
        draw(canvas)
    }

    abstract fun draw(canvas: Canvas)

    open fun evaluateBezierSurface(u: Float, v: Float, outPoint: FloatArray) {}

    open fun updateDenseWarpMesh() {}

    // Deep copy
    abstract fun clone(): Layer

    // Check if a point (canvas coordinates) hits this layer
    open fun contains(px: Float, py: Float): Boolean {
        if (!isVisible || isLocked) return false

        // Transform point to local layer coordinates
        val tempMatrix = Matrix()
        tempMatrix.setTranslate(x, y)
        tempMatrix.preRotate(rotation)
        tempMatrix.preScale(scaleX, scaleY)

        val inverted = Matrix()
        if (tempMatrix.invert(inverted)) {
            val points = floatArrayOf(px, py)
            inverted.mapPoints(points)
            val localX = points[0]
            val localY = points[1]

            // Assume center origin for simplicity in rotation?
            // Let's standardise: x,y is the Center of the layer.
            val halfW = getWidth() / 2f
            val halfH = getHeight() / 2f

            return localX >= -halfW && localX <= halfW && localY >= -halfH && localY <= halfH
        }
        return false
    }

    open fun doubleResolution() {}
}

/**
 * Zoom-aware render resolution for offscreen (effect / warp) bitmaps.
 *
 * Layer effects are rendered into layer-local bitmaps and afterwards down-scaled by the canvas
 * zoom. The previous rule only looked at the layer transform (`max(1f, |scaleX|, |scaleY|)`), so a
 * layer covering thousands of pixels kept a full-resolution (or super-sampled) effect bitmap even
 * while the whole project was fitted to the screen at 10%. In a tall project every visible layer
 * then holds and uploads a huge texture for a few hundred screen pixels, the GPU texture cache
 * thrashes and the editor stutters although nothing on screen is actually large.
 *
 * This multiplier follows the size the layer really occupies on screen and is snapped to coarse
 * steps so the bitmap caches stay valid across small zoom changes (a new key re-renders the whole
 * effect stack on the UI thread).
 */
object RenderQuality {
    /** Never render an effect bitmap below this fraction of layer resolution. */
    private const val MIN_QUALITY = 0.25f

    /** Hard budget per cached effect bitmap (8M px ~= 32 MB ARGB). */
    private const val MAX_BITMAP_PIXELS = 8_000_000f

    private val STEPS = floatArrayOf(0.25f, 0.375f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 2.5f, 3f, 4f)

    /**
     * @param layerScale combined layer scale in project space (max of |scaleX|, |scaleY|)
     * @param viewScale current canvas zoom (1f = 100%)
     * @param maxScale upper bound for the multiplier for this layer type
     * @param contentWidth width of the rendered content (padding included), 0 to skip the budget
     * @param contentHeight height of the rendered content (padding included), 0 to skip the budget
     */
    fun effectQualityScale(
        layerScale: Float,
        viewScale: Float,
        maxScale: Float = 3f,
        contentWidth: Float = 0f,
        contentHeight: Float = 0f
    ): Float {
        val upper = Math.max(1f, maxScale)
        val scale = Math.max(1f, Math.abs(layerScale)).coerceAtMost(upper)

        // Pixels the layer content really occupies on screen after layer transform and canvas zoom.
        // At 100% this is exactly the old multiplier, so normal editing costs what it used to.
        val screenScale = scale * viewScale.coerceAtLeast(0.001f)
        val wanted = screenScale.coerceIn(MIN_QUALITY, upper)

        var quality = snapUp(wanted)

        // Very large content at moderate zoom can still ask for an unallocatable bitmap.
        if (contentWidth > 0f && contentHeight > 0f) {
            val area = contentWidth.coerceAtLeast(1f) * contentHeight.coerceAtLeast(1f)
            if (area * quality * quality > MAX_BITMAP_PIXELS) {
                val budget = kotlin.math.sqrt((MAX_BITMAP_PIXELS / area).toDouble()).toFloat()
                quality = snapDown(budget.coerceIn(MIN_QUALITY, upper))
            }
        }

        return quality.coerceIn(MIN_QUALITY, upper)
    }

    /** Snaps up to the first step, so the cached render is never below the requested resolution. */
    private fun snapUp(value: Float): Float {
        for (step in STEPS) if (step >= value) return step
        return STEPS[STEPS.size - 1]
    }

    private fun snapDown(value: Float): Float {
        var result = MIN_QUALITY
        for (step in STEPS) {
            if (step <= value) result = step
        }
        return result
    }
}

/**
 * One row of the layer panel. A folder is rendered as a header row followed by its children when
 * expanded; [layer] is null on header rows.
 */
data class LayerRow(
    val layer: Layer? = null,
    val groupId: String? = null,
    val groupName: String? = null,
    val isGroupHeader: Boolean = false,
    val isExpanded: Boolean = true,
    val depth: Int = 0,
    val isGroupVisibleAll: Boolean = true,
    val isGroupLockedAll: Boolean = false,
    val isGroupSelected: Boolean = false
)
