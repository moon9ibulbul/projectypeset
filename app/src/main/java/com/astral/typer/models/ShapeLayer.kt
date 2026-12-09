package com.astral.typer.models

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import com.astral.typer.utils.BlendUtils
import com.caverock.androidsvg.SVG
import java.util.Random
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

class ShapeLayer(
    var shapeName: String, // e.g. "shapes/circle.svg"
    override var color: Int = Color.BLACK
) : Layer(), StylableLayer {

    var isSmartShape: Boolean = false
    @Transient
    var isDrawingShadowPass: Boolean = false

    // Shadow
    override var shadowColor: Int = Color.GRAY
    override var shadowRadius: Float = 0f
    override var shadowDx: Float = 0f
    override var shadowDy: Float = 0f
    override var isDropShadowIncludeStroke: Boolean = false

    // Motion Shadow
    override var isMotionShadow: Boolean = false
    override var isMotionShadowIncludeStroke: Boolean = false
    override var isMotionShadowTwoWay: Boolean = true
    override var motionShadowAngle: Int = 0
    override var motionShadowDistance: Float = 0f
    override var motionShadowDx: Float = 0f
    override var motionShadowDy: Float = 0f
    override var motionShadowThickness: Float = 4f
    override var motionShadowSmoothness: Int = 100
    override var motionShadowKernelSize: Int = 5
    override var shadowThickness: Float = 0f
    override var isTextBlending: Boolean = false
    override var highlightCornerRadius: Float = 0f
    override var highlightPaddingTop: Float = 0f
    override var highlightPaddingRight: Float = 0f
    override var highlightPaddingBottom: Float = 0f
    override var highlightPaddingLeft: Float = 0f
    override var blendingStrength: Float = 50f

    // Gradient
    override var isGradient: Boolean = false
    override var gradientStartColor: Int = Color.RED
    override var gradientEndColor: Int = Color.BLUE
    override var gradientAngle: Int = 0
    override var hasMiddleColor: Boolean = false
    override var gradientMiddleColor: Int = Color.GREEN
    override var gradientStartPos: Float = 0.0f
    override var gradientMiddlePos: Float = 0.5f
    override var gradientEndPos: Float = 1.0f
    override var gradientStrength: Float = 1.0f
    override var isGradientText: Boolean = true // Repurposed for Shape Fill
    override var isGradientStroke1: Boolean = false
    override var isGradientStroke2: Boolean = false
    override var isGradientStroke3: Boolean = false
    override var isGradientShadow: Boolean = false

    override var isGlobalGradient: Boolean = false
    override var globalP1: PointF = PointF()
    override var globalP2: PointF = PointF()

    // Stroke
    override var strokeColor: Int = Color.BLACK
    override var strokeWidth: Float = 0f
    override var doubleStrokeColor: Int = Color.WHITE
    override var doubleStrokeWidth: Float = 0f
    override var tripleStrokeColor: Int = Color.WHITE
    override var tripleStrokeWidth: Float = 0f
    override var isRoughStroke: Boolean = false
    override var roughStrokeRoughness: Float = 3f

    // Perspective (backed by 1x1 Warp mesh)
    override var isPerspective: Boolean
        get() = isWarp && warpRows == 1 && warpCols == 1
        set(value) {
            if (value) {
                isWarp = true
                if (warpMesh == null) {
                    warpRows = 1
                    warpCols = 1
                    val w = getWidth()
                    val h = getHeight()
                    warpMesh = floatArrayOf(
                        -w/2f, -h/2f,
                        w/2f, -h/2f,
                        -w/2f, h/2f,
                        w/2f, h/2f
                    )
                }
            } else {
                if (isWarp && warpRows == 1 && warpCols == 1) {
                    isWarp = false
                    warpMesh = null
                }
            }
        }

    override var perspectivePoints: FloatArray?
        get() {
            val mesh = warpMesh ?: return null
            if (mesh.size < 8) return null
            return floatArrayOf(
                mesh[0], mesh[1], // TL
                mesh[2], mesh[3], // TR
                mesh[6], mesh[7], // BR
                mesh[4], mesh[5]  // BL
            )
        }
        set(value) {
            if (value != null && value.size >= 8) {
                isWarp = true
                warpRows = 1
                warpCols = 1
                warpMesh = floatArrayOf(
                    value[0], value[1], // TL
                    value[2], value[3], // TR
                    value[6], value[7], // BL
                    value[4], value[5]  // BR
                )
            } else if (value == null) {
                if (isWarp && warpRows == 1 && warpCols == 1) {
                    isWarp = false
                    warpMesh = null
                }
            }
        }

    // Warp
    override var isWarp: Boolean = false

    val isWarpActive: Boolean
        get() = isWarp && warpMesh != null

    val strokeWidthToUse: Float
        get() = if (isWarpActive) strokeWidth * 0.5f else strokeWidth

    val doubleStrokeWidthToUse: Float
        get() = if (isWarpActive) doubleStrokeWidth * 0.5f else doubleStrokeWidth

    val tripleStrokeWidthToUse: Float
        get() = if (isWarpActive) tripleStrokeWidth * 0.5f else tripleStrokeWidth
    override var warpRows: Int = 2
    override var warpCols: Int = 2
    override var warpMesh: FloatArray? = null
    override var selectedWarpIndex: Int
        get() = -1
        set(value) {}

    @Transient
    var denseRenderMesh: FloatArray? = null

    // Texture
    override var textureBitmap: Bitmap? = null
    override var textureOffsetX: Float = 0f
    override var textureOffsetY: Float = 0f

    // Built-in Pattern
    override var patternName: String? = null // Asset path
    override var patternColor: Int = Color.BLACK
    override var patternAlpha: Int = 255
    override var patternScale: Float = 1.0f
    override var patternRotation: Float = 0f
    override var patternParams: String? = null

    // Erase
    override var eraseMask: Bitmap? = null
    override val erasePaths = mutableListOf<ErasePathData>()

    @Transient
    override var activeErasePath: Path? = null
    @Transient
    override var activeEraseSize: Float = 0f
    @Transient
    override var activeEraseOpacity: Int = 0
    @Transient
    override var activeEraseHardness: Float = 0f
    override var eraseDragRevision: Int = 0

    private var silhouetteColor: Int? = null

    var customWidth: Float? = null
    var customHeight: Float? = null

    // Effect
    override var currentEffect: TextEffectType = TextEffectType.NONE
    override var secondaryEffect: TextEffectType = TextEffectType.NONE
    override var tertiaryEffect: TextEffectType = TextEffectType.NONE

    // Gaussian Blur
    override var blurRadius: Float = 0f
    override var isGradientBlur: Boolean = false
    override var blurLeft: Float = 0f
    override var blurRight: Float = 20f
    override var blurAngle: Float = 0f

    // Long Shadow
    override var longShadowLength: Float = 30f
    override var longShadowColor: Int = Color.DKGRAY
    override var longShadowAngle: Float = 45f

    // Motion Blur
    override var motionBlurLength: Float = 0f
    override var motionBlurAngle: Int = 0
    override var motionBlurKernelSize: Int = 5
    override var motionBlurOffset: Float = 0f
    override var motionBlurVelocityX: Float = 0f
    override var motionBlurWeightMode: Int = 0
    override var motionBlurShaderVersion: Int = 2
    override var motionBlurVelocityY: Float = 0f

    // Halftone
    override var halftoneDotSize: Float = 10f
    override var halftoneDotColor: Int = Color.BLACK
    override var halftoneThreshold: Float = 0.5f
    override var halftoneType: String = "INNER"
    override var halftoneAlpha: Float = 1.0f
    override var halftoneRange: Float = 20f
    override var halftoneDensity: Float = 10f
    override var halftoneFadingIntensity: Float = 1.0f
    override var halftoneShape: String = "DOT"

    // Neon
    override var neonRadius: Float = 30f
    override var neonColor: Int = Color.CYAN
    override var neonAlpha: Float = 1.0f
    override var neonInnerStrength: Float = 0.0f
    override var neonOuterStrength: Float = 4.0f
    override var neonKnockout: Boolean = false
    override var neonQuality: Float = 1.0f

    // Glitch
    override var glitchIntensity: Float = 1.0f
    override var glitchAmount: Float = 20f
    override var glitchDistance: Float = 15f
    override var glitchDirection: Float = 0f

    // Pixelation
    override var pixelBlockSize: Float = 10f

    // Chromatic Aberration
    override var chromaticShift: Float = 5f
    override var chromaticColors: IntArray = intArrayOf(0xFF00FFFF.toInt(), 0xFFFFFF00.toInt(), 0xFFFF00FF.toInt())
    override var chromaticAngle: Float = 0f
    override var chromaticBlur: Float = 8f

    // Fiery
    override var fieryColor: Int = Color.rgb(255, 100, 0)
    override var fieryIntensity: Float = 0.5f

    // Wavy
    override var wavyIntensity: Float = 0.5f
    override var wavyFrequency: Float = 5f

    // Particle Dissolve
    override var particleSize: Float = 5f
    override var particleSpread: Float = 0.5f
    override var particleDissolveAngle: Float = 0f

    // Multi Gradient
    override var multiGradientColors: IntArray = intArrayOf(0xFFFF0000.toInt(), 0xFFFF7F00.toInt(), 0xFFFFFF00.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt(), 0xFF4B0082.toInt(), 0xFF9400D3.toInt())
    override var multiGradientAngle: Float = 0f
    override var multiGradientPositions: FloatArray? = null

    // Radial Blur
    override var radialBlurInnerRadius: Float = 0f
    override var radialBlurMotionStrength: Float = 0f
    override var radialBlurCenterX: Float = 0.5f
    override var radialBlurCenterY: Float = 0.5f

    // Text Decay
    override var decayIntensity: Float = 0.5f
    override var decayFadingLevel: Float = 0.5f
    override var woodScratchIntensity: Float = 0.5f
    override var woodScratchColor: Int = android.graphics.Color.TRANSPARENT

    // Twist
    override var twistAngle: Float = 4.0f
    override var twistOffsetX: Float = 0.0f
    override var twistOffsetY: Float = 0.0f
    override var twistRadius: Float = 200.0f

    // Bulge & Pinch
    override var bulgeCenterX: Float = 0.5f
    override var bulgeCenterY: Float = 0.5f
    override var bulgeRadius: Float = 100.0f
    override var bulgeStrength: Float = 1.0f

    // Reflection
    override var reflectionAlphaStart: Float = 1.0f
    override var reflectionAlphaEnd: Float = 1.0f
    override var reflectionAmplitudeStart: Float = 0.0f
    override var reflectionAmplitudeEnd: Float = 20.0f
    override var reflectionBoundary: Float = 0.5f
    override var reflectionMirror: Boolean = true
    override var reflectionTime: Float = 0.0f
    override var reflectionWavelengthStart: Float = 30.0f
    override var reflectionWavelengthEnd: Float = 100.0f
    override var reflectionBlur: Float = 0.0f

    // Zoom Blur
    override var zoomBlurCenterX: Float = 0.5f
    override var zoomBlurCenterY: Float = 0.5f
    override var zoomBlurInnerRadius: Float = 0f
    override var zoomBlurRadius: Float = -1f
    override var zoomBlurStrength: Float = 0.1f

    // Speed Line
    override var speedLineType: String = "RADIAL"
    override var speedLineWidth: Float = 300f
    override var speedLineHeight: Float = 300f
    override var speedLineCount: Int = 50
    override var speedLineThickness: Float = 2f
    override var speedLineLength: Float = 40f
    override var speedLineAdditional: Int = 9
    override var speedLineColor: Int = android.graphics.Color.BLACK
    override var speedLineAngle: Float = 0f

    // Noise
    override var noiseType: Int = 0
    override var noiseSeed: Int = 1337
    override var noiseFrequency: Float = 0.05f
    override var noiseColor: Int = android.graphics.Color.BLACK
    override var noiseOpacity: Float = 1.0f
    override var noiseThreshold: Float = 0.35f
    override var noiseDensity: Float = 0.6f
    override var noiseFractalType: Int = 0
    override var noiseFractalOctaves: Int = 3
    override var noiseFractalLacunarity: Float = 2.0f
    override var noiseFractalGain: Float = 0.5f
    override var noiseFractalWeightedStrength: Float = 0.0f
    override var noiseFractalPingPongStrength: Float = 2.0f
    override var noiseCellularDistanceFunction: Int = 1
    override var noiseCellularReturnType: Int = 1
    override var noiseCellularJitter: Float = 1.0f
    override var noiseDomainWarpType: Int = 0
    override var noiseDomainWarpAmp: Float = 0.0f

    // Text Tail
    override var tailLength: Float = 0f
    override var tailWavyIntensity: Float = 0f
    override var tailAngle: Float = 0f
    override var tailArrowPoint: Boolean = false
    override var tailOffsetX: Float = 0f
    override var tailOffsetY: Float = 0f
    override var tailSeed: Long = System.currentTimeMillis()
    override var tailThickness: Float = 10f

    // Bevel & Emboss
    override var bevelDepth: Float = 6f
    override var bevelAngle: Int = 135
    override var bevelHighlightAlpha: Float = 0.75f
    override var bevelShadowAlpha: Float = 0.65f
    override var bevelSoftness: Float = 3f

    // 3D Block Extrude
    override var extrudeDepth: Float = 18f
    override var extrudeAngle: Int = 45
    override var extrudeColor: Int = Color.parseColor("#222222")
    override var extrudeOutlineColor: Int = Color.BLACK
    override var extrudeOutlineWidth: Float = 0f

    // Ink Bleed
    override var inkBleedIntensity: Float = 6f
    override var inkBleedRoughness: Float = 5f
    override var inkBleedSeed: Int = 1234

    // Drop Shadow Shader Effect
    override var dropShadowAlpha: Float = 0.5f
    override var dropShadowBlur: Float = 2f
    override var dropShadowColor: Int = Color.BLACK
    override var dropShadowOffsetX: Float = 4f
    override var dropShadowOffsetY: Float = 4f
    override var dropShadowPixelSizeX: Float = 1f
    override var dropShadowPixelSizeY: Float = 1f
    override var dropShadowQuality: Int = 4
    override var dropShadowOnly: Boolean = false
    override var dropShadowKernels: FloatArray = floatArrayOf()

    override var effectSeed: Long = System.currentTimeMillis()
    override var glitchSeed: Long = System.currentTimeMillis()
    override var decaySeed: Long = System.currentTimeMillis()
    override var woodScratchSeed: Long = System.currentTimeMillis()

    @Transient
    private var cachedPixelBitmap: Bitmap? = null
    @Transient
    private var cachedPixelHash: Int = 0
    @Transient
    private var cachedWavyBitmap: Bitmap? = null
    @Transient
    private var cachedWavyHash: Int = 0
    @Transient
    private var cachedPatternShader: Shader? = null
    @Transient
    private var cachedPatternHash: Int = 0
    @Transient
    private var cachedPatternXfermode: PorterDuffXfermode? = null

    // Caching for Speed Line Path
    @Transient
    var cachedSpeedLinePath: Path? = null
    @Transient
    var cachedSpeedLineHash: Int = 0

    // Caching for Noise Bitmap
    @Transient
    var cachedNoiseBitmap: Bitmap? = null
    @Transient
    var cachedNoiseHash: Int = 0

    @Transient var morphedBmpCache: Bitmap? = null
    @Transient var morphedBmpHash: Int = 0

    // Dirty-Hash Effect Bitmap Cache (Dual-slot for skipEffects)
    @Transient private var fullEffectBitmapCache: Bitmap? = null
    @Transient private var fullEffectBitmapHash: Int = 0
    @Transient private var fastEffectBitmapCache: Bitmap? = null
    @Transient private var fastEffectBitmapHash: Int = 0

    @Transient var stroke1BmpCache: Bitmap? = null
    @Transient var stroke1BmpHash: Int = 0
    @Transient val stroke1Offset = IntArray(2)

    @Transient var stroke2BmpCache: Bitmap? = null
    @Transient var stroke2BmpHash: Int = 0
    @Transient val stroke2Offset = IntArray(2)

    @Transient var stroke3BmpCache: Bitmap? = null
    @Transient var stroke3BmpHash: Int = 0
    @Transient val stroke3Offset = IntArray(2)

    fun recycleMorphedCaches() {
        morphedBmpCache?.recycle(); morphedBmpCache = null; morphedBmpHash = 0
        fullEffectBitmapCache?.recycle(); fullEffectBitmapCache = null; fullEffectBitmapHash = 0
        fastEffectBitmapCache?.recycle(); fastEffectBitmapCache = null; fastEffectBitmapHash = 0
        stroke1BmpCache?.recycle(); stroke1BmpCache = null; stroke1BmpHash = 0
        stroke2BmpCache?.recycle(); stroke2BmpCache = null; stroke2BmpHash = 0
        stroke3BmpCache?.recycle(); stroke3BmpCache = null; stroke3BmpHash = 0
    }

    private fun calculateShapeEffectHash(w: Float, h: Float, pad: Float, qualityScale: Float, skipEffects: Boolean, viewScale: Float): Int {
        var result = shapeName.hashCode()
        result = 31 * result + w.hashCode()
        result = 31 * result + h.hashCode()
        result = 31 * result + pad.hashCode()
        result = 31 * result + qualityScale.hashCode()
        result = 31 * result + skipEffects.hashCode()
        result = 31 * result + (viewScale >= 0.2f).hashCode()
        result = 31 * result + color
        result = 31 * result + strokeColor
        result = 31 * result + strokeWidth.hashCode()
        result = 31 * result + doubleStrokeColor
        result = 31 * result + doubleStrokeWidth.hashCode()
        result = 31 * result + tripleStrokeColor
        result = 31 * result + tripleStrokeWidth.hashCode()
        result = 31 * result + isRoughStroke.hashCode()
        result = 31 * result + roughStrokeRoughness.hashCode()
        result = 31 * result + isGradient.hashCode()
        result = 31 * result + gradientStartColor
        result = 31 * result + gradientEndColor
        result = 31 * result + gradientAngle
        result = 31 * result + hasMiddleColor.hashCode()
        result = 31 * result + gradientMiddleColor
        result = 31 * result + shadowColor
        result = 31 * result + shadowRadius.hashCode()
        result = 31 * result + shadowDx.hashCode()
        result = 31 * result + shadowDy.hashCode()
        result = 31 * result + shadowThickness.hashCode()
        result = 31 * result + isMotionShadow.hashCode()
        result = 31 * result + motionShadowDistance.hashCode()
        result = 31 * result + motionShadowAngle
        result = 31 * result + motionShadowThickness.hashCode()
        result = 31 * result + currentEffect.hashCode()
        result = 31 * result + secondaryEffect.hashCode()
        result = 31 * result + tertiaryEffect.hashCode()
        result = 31 * result + blurRadius.hashCode()
        result = 31 * result + isGradientBlur.hashCode()
        result = 31 * result + neonRadius.hashCode()
        result = 31 * result + neonColor
        result = 31 * result + neonAlpha.hashCode()
        result = 31 * result + neonInnerStrength.hashCode()
        result = 31 * result + neonOuterStrength.hashCode()
        result = 31 * result + halftoneDotSize.hashCode()
        result = 31 * result + halftoneDotColor
        result = 31 * result + motionBlurLength.hashCode()
        result = 31 * result + motionBlurAngle
        result = 31 * result + longShadowLength.hashCode()
        result = 31 * result + longShadowColor
        result = 31 * result + longShadowAngle.hashCode()
        result = 31 * result + bevelDepth.hashCode()
        result = 31 * result + bevelAngle
        result = 31 * result + bevelHighlightAlpha.hashCode()
        result = 31 * result + bevelShadowAlpha.hashCode()
        result = 31 * result + bevelSoftness.hashCode()
        result = 31 * result + extrudeDepth.hashCode()
        result = 31 * result + extrudeAngle
        result = 31 * result + extrudeColor
        result = 31 * result + extrudeOutlineColor
        result = 31 * result + extrudeOutlineWidth.hashCode()
        result = 31 * result + inkBleedIntensity.hashCode()
        result = 31 * result + inkBleedRoughness.hashCode()
        result = 31 * result + inkBleedSeed
        result = 31 * result + (patternName?.hashCode() ?: 0)
        result = 31 * result + (patternParams?.hashCode() ?: 0)
        result = 31 * result + (textureBitmap?.hashCode() ?: 0)
        return result
    }

    @Transient
    private var svg: SVG? = null
    @Transient
    private var svgString: String? = null

    private val commonPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        name = "Shape Layer"
    }

    override fun getWidth(): Float {
        if (customWidth != null) return customWidth!!
        ensureShapeLoaded()
        val w = svg?.documentWidth ?: -1f
        if (w > 0) return w
        return svg?.documentViewBox?.width() ?: 100f
    }

    override fun getHeight(): Float {
        if (customHeight != null) return customHeight!!
        ensureShapeLoaded()
        val h = svg?.documentHeight ?: -1f
        if (h > 0) return h
        return svg?.documentViewBox?.height() ?: 100f
    }

    private fun ensureShapeLoaded() {
        if (svg == null) {
            if (shapeName.startsWith("<svg") || shapeName.startsWith("<?xml")) {
                try {
                    svgString = shapeName
                    svg = SVG.getFromString(svgString)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
                return
            }
            val context = com.astral.typer.TyperApplication.instance
            if (context != null) {
                try {
                    val inputStream = context.assets.open(shapeName)
                    var raw = inputStream.bufferedReader().use { it.readText() }
                    // Strip potential BOM
                    if (raw.startsWith("\uFEFF")) raw = raw.substring(1)
                    svgString = raw
                    svg = SVG.getFromString(svgString)
                    inputStream.close()
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    override fun draw(canvas: Canvas) {
        draw(canvas, false, 1.0f)
    }

    override fun draw(canvas: Canvas, skipEffects: Boolean, viewScale: Float) {
        if (!isVisible) return
        ensureShapeLoaded()
        if (svg == null) return

        svg!!.documentWidth = getWidth()
        svg!!.documentHeight = getHeight()

        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(rotation)
        canvas.scale(scaleX, scaleY)

        val w = getWidth()
        val h = getHeight()
        val dx = -w / 2f
        val dy = -h / 2f

        val layerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        layerPaint.alpha = if (isOpacityGradient) 255 else opacity

        if (blendMode != "NORMAL") {
            BlendUtils.applyBlendMode(layerPaint, blendMode)
        }

        val pad = calculatePadding()
        val bounds = if (isWarp && warpMesh != null) {
            val b = RectF()
            val steps = 10
            val out = FloatArray(2)
            for (i in 0..steps) {
                val v = i / steps.toFloat()
                for (j in 0..steps) {
                    val u = j / steps.toFloat()
                    evaluateBezierSurface(u, v, out)
                    if (i == 0 && j == 0) b.set(out[0], out[1], out[0], out[1]) else b.union(out[0], out[1])
                }
            }
            b.inset(-pad - 50f, -pad - 50f)
            b
        } else {
            RectF(-w / 2f - pad, -h / 2f - pad, w / 2f + pad, h / 2f + pad)
        }
        val saveCount = canvas.saveLayer(bounds, layerPaint)

        val activeEffects = mutableListOf<TextEffectType>()
        if (currentEffect != TextEffectType.NONE && currentEffect != TextEffectType.MULTI_GRADIENT && currentEffect != TextEffectType.SPEED_LINE && currentEffect != TextEffectType.WOOD_SCRATCH && currentEffect != TextEffectType.TEXT_TAIL && currentEffect != TextEffectType.NOISE) activeEffects.add(currentEffect)
        if (secondaryEffect != TextEffectType.NONE && secondaryEffect != TextEffectType.MULTI_GRADIENT && secondaryEffect != TextEffectType.SPEED_LINE && secondaryEffect != TextEffectType.WOOD_SCRATCH && secondaryEffect != TextEffectType.TEXT_TAIL && secondaryEffect != TextEffectType.NOISE) activeEffects.add(secondaryEffect)
        if (tertiaryEffect != TextEffectType.NONE && tertiaryEffect != TextEffectType.MULTI_GRADIENT && tertiaryEffect != TextEffectType.SPEED_LINE && tertiaryEffect != TextEffectType.WOOD_SCRATCH && tertiaryEffect != TextEffectType.TEXT_TAIL && tertiaryEffect != TextEffectType.NOISE) activeEffects.add(tertiaryEffect)

        if (halftoneType == "INNER") {
            activeEffects.removeAll { it == TextEffectType.HALFTONE }
        }

        if (viewScale < 0.2f) {
            activeEffects.removeAll { it == TextEffectType.HALFTONE || it == TextEffectType.TEXT_DECAY || it == TextEffectType.WOOD_SCRATCH }
        }

        if (activeEffects.contains(TextEffectType.HALFTONE) && activeEffects.contains(TextEffectType.DROP_SHADOW)) {
            val hIndex = activeEffects.indexOf(TextEffectType.HALFTONE)
            val dIndex = activeEffects.indexOf(TextEffectType.DROP_SHADOW)
            if (dIndex < hIndex) {
                activeEffects[dIndex] = TextEffectType.HALFTONE
                activeEffects[hIndex] = TextEffectType.DROP_SHADOW
            }
        }

        val hasTransform = (isWarp && warpMesh != null)
        val hasHardwareShaderEffect = activeEffects.any {
            it == TextEffectType.FIERY ||
            it == TextEffectType.WAVY ||
            it == TextEffectType.PARTICLE_DISSOLVE ||
            it == TextEffectType.MOTION_BLUR ||
            it == TextEffectType.RADIAL_BLUR ||
            it == TextEffectType.HALFTONE ||
            it == TextEffectType.TEXT_DECAY ||
            it == TextEffectType.TWIST ||
            it == TextEffectType.BULGE_PINCH ||
            it == TextEffectType.REFLECTION ||
            it == TextEffectType.ZOOM_BLUR ||
            it == TextEffectType.GAUSSIAN_BLUR ||
            it == TextEffectType.NEON ||
            it == TextEffectType.DROP_SHADOW ||
            it == TextEffectType.BEVEL_EMBOSS ||
            it == TextEffectType.BLOCK_EXTRUDE_3D ||
            it == TextEffectType.INK_BLEED ||
            it == TextEffectType.CHROMATIC_ABERRATION_2
        }
        val useHardwareTransformEffects = hasTransform && hasHardwareShaderEffect && canvas.isHardwareAccelerated

        if (hasTransform) {
            isDrawingStrokePass = !isRoughStroke && shadowRadius <= 0f && shadowThickness <= 0f && !(isMotionShadow && motionShadowDistance > 0f)
        }
        val qualityScale = RenderQuality.effectQualityScale(
            Math.max(Math.abs(scaleX), Math.abs(scaleY)),
            viewScale,
            maxScale = 3f,
            contentWidth = w + pad * 2,
            contentHeight = h + pad * 2
        )

        try {
            if (useHardwareTransformEffects) {
                val drawTransformed = { targetCanvas: Canvas ->
                    if (isWarp && warpMesh != null) {
                        drawWarped(targetCanvas, w, h, warpRows, warpCols, warpMesh!!, qualityScale, skipEffects = true, bounds = bounds, viewScale = viewScale)
                    }
                }

                fun renderChain(index: Int, targetCanvas: Canvas) {
                    if (index < 0) {
                        drawTransformed(targetCanvas)
                    } else {
                        applyEffect(activeEffects[index], targetCanvas, w, h, bounds) { innerCanvas ->
                            renderChain(index - 1, innerCanvas)
                        }
                    }
                }
                if (skipEffects) {
                    // Fast interaction (pan/zoom): draw the warped content alone instead of
                    // re-running the hardware shader chain for every frame.
                    drawTransformed(canvas)
                } else {
                    renderChain(activeEffects.size - 1, canvas)
                }
            } else {
                if (isWarp && warpMesh != null) {
                    drawWarped(canvas, w, h, warpRows, warpCols, warpMesh!!, qualityScale, skipEffects = skipEffects, bounds = bounds, viewScale = viewScale)
                } else {
                    val shouldCacheEffects = activeEffects.isNotEmpty() || isMotionShadow || shadowRadius > 0f
                    val hasGpuShaderEffect = canvas.isHardwareAccelerated &&
                            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
                            activeEffects.any {
                                it != TextEffectType.BEVEL_EMBOSS &&
                                it != TextEffectType.BLOCK_EXTRUDE_3D &&
                                it != TextEffectType.PIXELATION &&
                                it != TextEffectType.LONG_SHADOW
                            }
                    val bmpW = ceil((w + pad * 2) * qualityScale).toInt()
                    val bmpH = ceil((h + pad * 2) * qualityScale).toInt()
                    val canUseEffectCache = shouldCacheEffects && !hasGpuShaderEffect && bmpW in 1..2048 && bmpH in 1..2048 && erasePaths.isEmpty() && activeErasePath == null

                    val hasErase = eraseMask != null || activeErasePath != null
                    if (hasErase) {
                        val rawW = (w + pad * 2).coerceAtLeast(1f)
                        val rawH = (h + pad * 2).coerceAtLeast(1f)
                        val maxDimScale = Math.min(2048f / rawW, 2048f / rawH).coerceAtMost(1f)
                        val eraseQualityScale = (qualityScale * maxDimScale).coerceAtLeast(0.1f)
                        val eraseBmpW = ceil(rawW * eraseQualityScale).toInt().coerceIn(1, 2048)
                        val eraseBmpH = ceil(rawH * eraseQualityScale).toInt().coerceIn(1, 2048)

                        val baseHash = calculateShapeEffectHash(w, h, pad, eraseQualityScale, skipEffects = false, viewScale = viewScale)
                        val targetEraseHash = listOf(
                            baseHash,
                            eraseDragRevision,
                            erasePaths.size,
                            System.identityHashCode(eraseMask),
                            activeErasePath != null
                        ).hashCode()

                        val eraseValid = fullEffectBitmapCache != null && !fullEffectBitmapCache!!.isRecycled &&
                                fullEffectBitmapCache!!.width == eraseBmpW && fullEffectBitmapCache!!.height == eraseBmpH &&
                                fullEffectBitmapHash == targetEraseHash

                        if (!eraseValid) {
                            if (fullEffectBitmapCache == null || fullEffectBitmapCache!!.isRecycled ||
                                fullEffectBitmapCache!!.width != eraseBmpW || fullEffectBitmapCache!!.height != eraseBmpH) {
                                fullEffectBitmapCache?.recycle()
                                fullEffectBitmapCache = try {
                                    Bitmap.createBitmap(eraseBmpW, eraseBmpH, Bitmap.Config.ARGB_8888)
                                } catch (_: OutOfMemoryError) {
                                    null
                                }
                            }
                            val targetBmp = fullEffectBitmapCache
                            if (targetBmp != null && !targetBmp.isRecycled) {
                                val c = Canvas(targetBmp)
                                c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                                c.scale(eraseQualityScale, eraseQualityScale)
                                c.translate(pad, pad)
                                drawContent(c, w, h, skipEffects = false, viewScale = viewScale)
                                fullEffectBitmapHash = targetEraseHash
                            }
                        }

                        val cachedErased = fullEffectBitmapCache
                        if (cachedErased != null && !cachedErased.isRecycled) {
                            val destRect = RectF(
                                -w / 2f - pad,
                                -h / 2f - pad,
                                -w / 2f - pad + cachedErased.width / eraseQualityScale,
                                -h / 2f - pad + cachedErased.height / eraseQualityScale
                            )
                            canvas.drawBitmap(cachedErased, null, destRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                        } else {
                            canvas.translate(dx, dy)
                            drawContent(canvas, w, h, skipEffects = skipEffects, viewScale = viewScale)
                        }
                    } else if (canUseEffectCache) {
                        val fullHash = calculateShapeEffectHash(w, h, pad, qualityScale, skipEffects = false, viewScale = viewScale)
                        val fullValid = fullEffectBitmapCache != null && !fullEffectBitmapCache!!.isRecycled &&
                                fullEffectBitmapCache!!.width == bmpW && fullEffectBitmapCache!!.height == bmpH &&
                                fullEffectBitmapHash == fullHash

                        val cachedBmp: Bitmap
                        if (skipEffects) {
                            if (fullValid) {
                                cachedBmp = fullEffectBitmapCache!!
                            } else {
                                val fastHash = calculateShapeEffectHash(w, h, pad, qualityScale, skipEffects = true, viewScale = viewScale)
                                val fastValid = fastEffectBitmapCache != null && !fastEffectBitmapCache!!.isRecycled &&
                                        fastEffectBitmapCache!!.width == bmpW && fastEffectBitmapCache!!.height == bmpH &&
                                        fastEffectBitmapHash == fastHash
                                if (!fastValid) {
                                    fastEffectBitmapCache?.recycle()
                                    val newFast = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                                    val c = Canvas(newFast)
                                    c.scale(qualityScale, qualityScale)
                                    c.translate(pad, pad)
                                    drawContent(c, w, h, skipEffects = true, viewScale = viewScale)
                                    fastEffectBitmapCache = newFast
                                    fastEffectBitmapHash = fastHash
                                }
                                cachedBmp = fastEffectBitmapCache!!
                            }
                        } else {
                            if (!fullValid) {
                                fullEffectBitmapCache?.recycle()
                                val newFull = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                                val c = Canvas(newFull)
                                c.scale(qualityScale, qualityScale)
                                c.translate(pad, pad)
                                drawContent(c, w, h, skipEffects = false, viewScale = viewScale)
                                fullEffectBitmapCache = newFull
                                fullEffectBitmapHash = fullHash
                            }
                            cachedBmp = fullEffectBitmapCache!!
                        }

                        val destRect = RectF(
                            -w / 2f - pad,
                            -h / 2f - pad,
                            -w / 2f - pad + cachedBmp.width / qualityScale,
                            -h / 2f - pad + cachedBmp.height / qualityScale
                        )
                        canvas.drawBitmap(cachedBmp, null, destRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                    } else {
                        canvas.translate(dx, dy)
                        drawContent(canvas, w, h, skipEffects = skipEffects, viewScale = viewScale)
                    }
                }
            }
        } finally {
            if (hasTransform) {
                isDrawingStrokePass = false
            }
        }

        if (isOpacityGradient) {
            val maskPaint = Paint()
            maskPaint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            val maxDimension = Math.max(Math.max(w, h), Math.max(bounds.width(), bounds.height()))
            val size = maxDimension * 3f
            maskPaint.shader = getOpacityGradientShader(w, h, bounds)
            canvas.drawRect(-size, -size, size, size, maskPaint)
        }

        if (hasTransform) {
            for (data in erasePaths) {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = data.size; alpha = data.opacity; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                    if (data.hardness < 100) {
                        val r = data.size / 2f; val b = r * (1f - (data.hardness / 100f))
                        if (b > 0.5f) maskFilter = BlurMaskFilter(b, BlurMaskFilter.Blur.NORMAL)
                    }
                }
                canvas.drawPath(data.path, p)
            }
            if (activeErasePath != null) {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = activeEraseSize; alpha = activeEraseOpacity; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                    if (activeEraseHardness < 100) {
                        val r = activeEraseSize / 2f; val b = r * (1f - (activeEraseHardness / 100f))
                        if (b > 0.5f) maskFilter = BlurMaskFilter(b, BlurMaskFilter.Blur.NORMAL)
                    }
                }
                canvas.drawPath(activeErasePath!!, p)
            }
        }

        canvas.restoreToCount(saveCount)
        canvas.restore()
    }

    private fun drawPerspective(canvas: Canvas, w: Float, h: Float, skipEffects: Boolean = false, bounds: RectF, viewScale: Float = 1.0f) {
        val srcRect = RectF(-w / 2f, -h / 2f, w / 2f, h / 2f)
        val matrix = calculatePerspectiveMatrix(srcRect, perspectivePoints!!)
        val pad = calculatePadding()

        val qualityScale = RenderQuality.effectQualityScale(
            Math.max(Math.abs(scaleX), Math.abs(scaleY)),
            viewScale,
            maxScale = 3f,
            contentWidth = w + pad * 2,
            contentHeight = h + pad * 2
        )
        val bmpW = ceil((w + pad * 2) * qualityScale).toInt()
        val bmpH = ceil((h + pad * 2) * qualityScale).toInt()

        if (bmpW > 0 && bmpH > 0) {
            val targetBmpW = ceil(bounds.width() * qualityScale).toInt()
            val targetBmpH = ceil(bounds.height() * qualityScale).toInt()

            val shapeHash = listOf(shapeName, w, h, color, warpRows, warpCols, warpMesh?.contentHashCode() ?: 0, perspectivePoints?.contentHashCode() ?: 0, qualityScale, (viewScale >= 0.2f), isRoughStroke, roughStrokeRoughness, isGradient, gradientStartColor, gradientEndColor, gradientAngle, hasMiddleColor, gradientMiddleColor, gradientStartPos, gradientMiddlePos, gradientEndPos, gradientStrength, isGradientText, isGradientStroke1, isGradientStroke2, isGradientStroke3, isGradientShadow, isDropShadowIncludeStroke, isMotionShadow, isMotionShadowIncludeStroke, isMotionShadowTwoWay, motionShadowAngle, motionShadowDistance, motionShadowDx, motionShadowDy, motionShadowThickness, motionShadowSmoothness, motionShadowKernelSize, shadowColor, shadowRadius, shadowDx, shadowDy, shadowThickness).hashCode()
            if (morphedBmpCache == null || morphedBmpCache!!.isRecycled || morphedBmpCache!!.width != targetBmpW || morphedBmpCache!!.height != targetBmpH || morphedBmpHash != shapeHash) {
                recycleMorphedCaches()
                val morphedBmp = Bitmap.createBitmap(targetBmpW, targetBmpH, Bitmap.Config.ARGB_8888)
                val tempCanvas = Canvas(morphedBmp)
                tempCanvas.scale(qualityScale, qualityScale)
                tempCanvas.translate(-bounds.left, -bounds.top)

                tempCanvas.save()
                tempCanvas.concat(matrix)
                tempCanvas.translate(-w / 2f, -h / 2f)
                drawContent(tempCanvas, w, h, skipEffects = skipEffects)
                tempCanvas.restore()
                morphedBmpCache = morphedBmp
                morphedBmpHash = shapeHash
            }

            val morphedBmp = morphedBmpCache!!
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }

            val hasStrokes = !isDrawingClippingMask && strokeWidthToUse > 0f && !isRoughStroke && isDrawingStrokePass
            if (hasStrokes) {
                    val holeLayerId = canvas.saveLayer(null, null)
                // 3rd stroke
                if (tripleStrokeWidthToUse > 0f && doubleStrokeWidthToUse > 0f) {
                    val radius = (strokeWidthToUse + doubleStrokeWidthToUse * 2 + tripleStrokeWidthToUse * 2) * qualityScale
                    val stroke3Hash = listOf(shapeHash, strokeWidthToUse, doubleStrokeWidthToUse, tripleStrokeWidthToUse, tripleStrokeColor, isGradient, isGradientStroke3).hashCode()
                    if (stroke3BmpCache == null || stroke3BmpCache!!.isRecycled || stroke3BmpHash != stroke3Hash) {
                        stroke3BmpCache?.recycle()
                        val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            maskFilter = android.graphics.BlurMaskFilter(Math.max(1f, radius), android.graphics.BlurMaskFilter.Blur.NORMAL)
                        }
                        stroke3BmpCache = morphedBmp.extractAlpha(blurPaint, stroke3Offset)
                        stroke3BmpHash = stroke3Hash
                    }
                    val blurredAlphaBmp = stroke3BmpCache
                    if (blurredAlphaBmp != null && !blurredAlphaBmp.isRecycled) {
                        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            isFilterBitmap = true
                            if (isGradient && isGradientStroke3) {
                                val sh = getGradientShader(getWidth(), getHeight())
                                if (sh != null) {
                                    val mat = android.graphics.Matrix()
                                    mat.setTranslate(-w / 2f, -h / 2f)
                                    sh.setLocalMatrix(mat)
                                }
                                this.shader = sh
                                color = android.graphics.Color.WHITE
                            } else {
                                this.shader = null
                                color = tripleStrokeColor
                            }
                            val cm = android.graphics.ColorMatrix(floatArrayOf(
                                1f, 0f, 0f, 0f, 0f,
                                0f, 1f, 0f, 0f, 0f,
                                0f, 0f, 1f, 0f, 0f,
                                0f, 0f, 0f, 100f, -250f
                            ))
                            colorFilter = android.graphics.ColorMatrixColorFilter(cm)
                        }
                        canvas.save()
                        canvas.scale(1f / qualityScale, 1f / qualityScale)
                        canvas.drawBitmap(blurredAlphaBmp, (stroke3Offset[0] + bounds.left * qualityScale), (stroke3Offset[1] + bounds.top * qualityScale), strokePaint)
                        canvas.restore()
                    }
                }

                // 2nd stroke
                if (doubleStrokeWidthToUse > 0f) {
                    val radius = (strokeWidthToUse + doubleStrokeWidthToUse * 2) * qualityScale
                    val stroke2Hash = listOf(shapeHash, strokeWidthToUse, doubleStrokeWidthToUse, doubleStrokeColor, isGradient, isGradientStroke2).hashCode()
                    if (stroke2BmpCache == null || stroke2BmpCache!!.isRecycled || stroke2BmpHash != stroke2Hash) {
                        stroke2BmpCache?.recycle()
                        val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            maskFilter = android.graphics.BlurMaskFilter(Math.max(1f, radius), android.graphics.BlurMaskFilter.Blur.NORMAL)
                        }
                        stroke2BmpCache = morphedBmp.extractAlpha(blurPaint, stroke2Offset)
                        stroke2BmpHash = stroke2Hash
                    }
                    val blurredAlphaBmp = stroke2BmpCache
                    if (blurredAlphaBmp != null && !blurredAlphaBmp.isRecycled) {
                        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            isFilterBitmap = true
                            if (isGradient && isGradientStroke2) {
                                val sh = getGradientShader(getWidth(), getHeight())
                                if (sh != null) {
                                    val mat = android.graphics.Matrix()
                                    mat.setTranslate(-w / 2f, -h / 2f)
                                    sh.setLocalMatrix(mat)
                                }
                                this.shader = sh
                                color = android.graphics.Color.WHITE
                            } else {
                                this.shader = null
                                color = doubleStrokeColor
                            }
                            val cm = android.graphics.ColorMatrix(floatArrayOf(
                                1f, 0f, 0f, 0f, 0f,
                                0f, 1f, 0f, 0f, 0f,
                                0f, 0f, 1f, 0f, 0f,
                                0f, 0f, 0f, 100f, -250f
                            ))
                            colorFilter = android.graphics.ColorMatrixColorFilter(cm)
                        }
                        canvas.save()
                        canvas.scale(1f / qualityScale, 1f / qualityScale)
                        canvas.drawBitmap(blurredAlphaBmp, (stroke2Offset[0] + bounds.left * qualityScale), (stroke2Offset[1] + bounds.top * qualityScale), strokePaint)
                        canvas.restore()
                    }
                }

                // 1st stroke
                if (strokeWidthToUse > 0f) {
                    val radius = strokeWidthToUse * qualityScale
                    val stroke1Hash = listOf(shapeHash, strokeWidthToUse, strokeColor, isGradient, isGradientStroke1).hashCode()
                    if (stroke1BmpCache == null || stroke1BmpCache!!.isRecycled || stroke1BmpHash != stroke1Hash) {
                        stroke1BmpCache?.recycle()
                        val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            maskFilter = android.graphics.BlurMaskFilter(Math.max(1f, radius), android.graphics.BlurMaskFilter.Blur.NORMAL)
                        }
                        stroke1BmpCache = morphedBmp.extractAlpha(blurPaint, stroke1Offset)
                        stroke1BmpHash = stroke1Hash
                    }
                    val blurredAlphaBmp = stroke1BmpCache
                    if (blurredAlphaBmp != null && !blurredAlphaBmp.isRecycled) {
                        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            isFilterBitmap = true
                            if (isGradient && isGradientStroke1) {
                                val sh = getGradientShader(getWidth(), getHeight())
                                if (sh != null) {
                                    val mat = android.graphics.Matrix()
                                    mat.setTranslate(-w / 2f, -h / 2f)
                                    sh.setLocalMatrix(mat)
                                }
                                this.shader = sh
                                color = android.graphics.Color.WHITE
                            } else {
                                this.shader = null
                                color = strokeColor
                            }
                            val cm = android.graphics.ColorMatrix(floatArrayOf(
                                1f, 0f, 0f, 0f, 0f,
                                0f, 1f, 0f, 0f, 0f,
                                0f, 0f, 1f, 0f, 0f,
                                0f, 0f, 0f, 100f, -250f
                            ))
                            colorFilter = android.graphics.ColorMatrixColorFilter(cm)
                        }
                        canvas.save()
                        canvas.scale(1f / qualityScale, 1f / qualityScale)
                        canvas.drawBitmap(blurredAlphaBmp, (stroke1Offset[0] + bounds.left * qualityScale), (stroke1Offset[1] + bounds.top * qualityScale), strokePaint)
                        canvas.restore()
                    }
                }
                // Punch hole (only punch hole if fill color is not fully transparent, or if gradient/silhouette is present)
                val fillAlpha = if (silhouetteColor != null) {
                    android.graphics.Color.alpha(silhouetteColor!!)
                } else if (isGradient) {
                    255
                } else {
                    android.graphics.Color.alpha(color)
                }
                if (fillAlpha > 0) {
                    val erasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        isFilterBitmap = true
                        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT)
                        val maxAlpha = fillAlpha.toFloat().coerceAtLeast(1f)
                        val alphaMultiplier = 255f / maxAlpha
                        val cm = android.graphics.ColorMatrix(floatArrayOf(
                            1f, 0f, 0f, 0f, 0f,
                            0f, 1f, 0f, 0f, 0f,
                            0f, 0f, 1f, 0f, 0f,
                            0f, 0f, 0f, alphaMultiplier, 0f
                        ))
                        colorFilter = android.graphics.ColorMatrixColorFilter(cm)
                    }
                    canvas.save()
                    canvas.scale(1f / qualityScale, 1f / qualityScale)
                    canvas.drawBitmap(morphedBmp, bounds.left * qualityScale, bounds.top * qualityScale, erasePaint)
                    canvas.restore()
                }
                canvas.restoreToCount(holeLayerId)
            } else {
                stroke1BmpCache?.recycle(); stroke1BmpCache = null; stroke1BmpHash = 0
                stroke2BmpCache?.recycle(); stroke2BmpCache = null; stroke2BmpHash = 0
                stroke3BmpCache?.recycle(); stroke3BmpCache = null; stroke3BmpHash = 0
            }

            canvas.save()
            canvas.scale(1f / qualityScale, 1f / qualityScale)
            canvas.drawBitmap(morphedBmp, bounds.left * qualityScale, bounds.top * qualityScale, paint)
            canvas.restore()
        }
    }

    private fun drawWarped(canvas: Canvas, w: Float, h: Float, rows: Int, cols: Int, mesh: FloatArray, qualityScale: Float = 1.0f, skipEffects: Boolean = false, bounds: RectF, viewScale: Float = 1.0f) {
        val pad = calculatePadding()
        val bmpW = ceil((w + pad * 2) * qualityScale).toInt()
        val bmpH = ceil((h + pad * 2) * qualityScale).toInt()

        if (bmpW > 0 && bmpH > 0) {
            val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            val c = Canvas(bitmap)
            c.scale(qualityScale, qualityScale)
            c.translate(pad, pad)
            drawContent(c, w, h, skipEffects = skipEffects, viewScale = viewScale)

            val maxMesh = if (skipEffects) 64 else 80
            val meshW = ceil(20f * ((w + pad * 2f) / w.coerceAtLeast(1f))).toInt().coerceIn(20, maxMesh)
            val meshH = ceil(20f * ((h + pad * 2f) / h.coerceAtLeast(1f))).toInt().coerceIn(20, maxMesh)
            val paddedVerts = FloatArray((meshW + 1) * (meshH + 1) * 2)
            val outPoint = FloatArray(2)
            var idx = 0
            for (i in 0..meshH) {
                val v = (i.toFloat() / meshH) * ((h + pad * 2) / h) - (pad / h)
                for (j in 0..meshW) {
                    val u = (j.toFloat() / meshW) * ((w + pad * 2) / w) - (pad / w)
                    evaluateBezierSurface(u, v, outPoint)
                    paddedVerts[idx++] = outPoint[0]
                    paddedVerts[idx++] = outPoint[1]
                }
            }

            val targetBmpW = ceil(bounds.width() * qualityScale).toInt()
            val targetBmpH = ceil(bounds.height() * qualityScale).toInt()

            val shapeHash = listOf(shapeName, w, h, color, warpRows, warpCols, warpMesh?.contentHashCode() ?: 0, perspectivePoints?.contentHashCode() ?: 0, qualityScale, (viewScale >= 0.2f), isRoughStroke, roughStrokeRoughness, isDropShadowIncludeStroke, isMotionShadow, isMotionShadowIncludeStroke, isMotionShadowTwoWay, motionShadowAngle, motionShadowDistance, motionShadowDx, motionShadowDy, motionShadowThickness, motionShadowSmoothness, motionShadowKernelSize, shadowColor, shadowRadius, shadowDx, shadowDy, shadowThickness).hashCode()
            if (morphedBmpCache == null || morphedBmpCache!!.isRecycled || morphedBmpCache!!.width != targetBmpW || morphedBmpCache!!.height != targetBmpH || morphedBmpHash != shapeHash) {
                recycleMorphedCaches()
                val morphedBmp = Bitmap.createBitmap(targetBmpW, targetBmpH, Bitmap.Config.ARGB_8888)
                val tempCanvas = Canvas(morphedBmp)
                tempCanvas.scale(qualityScale, qualityScale)
                tempCanvas.translate(-bounds.left, -bounds.top)
                val tempPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
                tempCanvas.drawBitmapMesh(bitmap, meshW, meshH, paddedVerts, 0, null, 0, tempPaint)
                morphedBmpCache = morphedBmp
                morphedBmpHash = shapeHash
            }

            val morphedBmp = morphedBmpCache!!
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }

            val hasStrokes = !isDrawingClippingMask && strokeWidthToUse > 0f && !isRoughStroke && isDrawingStrokePass
            if (hasStrokes) {
                    val holeLayerId = canvas.saveLayer(null, null)
                // 3rd stroke
                if (tripleStrokeWidthToUse > 0f && doubleStrokeWidthToUse > 0f) {
                    val radius = (strokeWidthToUse + doubleStrokeWidthToUse * 2 + tripleStrokeWidthToUse * 2) * qualityScale
                    val stroke3Hash = listOf(shapeHash, strokeWidthToUse, doubleStrokeWidthToUse, tripleStrokeWidthToUse, tripleStrokeColor, isGradient, isGradientStroke3).hashCode()
                    if (stroke3BmpCache == null || stroke3BmpCache!!.isRecycled || stroke3BmpHash != stroke3Hash) {
                        stroke3BmpCache?.recycle()
                        val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            maskFilter = android.graphics.BlurMaskFilter(Math.max(1f, radius), android.graphics.BlurMaskFilter.Blur.NORMAL)
                        }
                        stroke3BmpCache = morphedBmp.extractAlpha(blurPaint, stroke3Offset)
                        stroke3BmpHash = stroke3Hash
                    }
                    val blurredAlphaBmp = stroke3BmpCache
                    if (blurredAlphaBmp != null && !blurredAlphaBmp.isRecycled) {
                        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            isFilterBitmap = true
                            if (isGradient && isGradientStroke3) {
                                val sh = getGradientShader(getWidth(), getHeight())
                                if (sh != null) {
                                    val mat = android.graphics.Matrix()
                                    mat.setTranslate(-w / 2f, -h / 2f)
                                    sh.setLocalMatrix(mat)
                                }
                                this.shader = sh
                                color = android.graphics.Color.WHITE
                            } else {
                                this.shader = null
                                color = tripleStrokeColor
                            }
                            val cm = android.graphics.ColorMatrix(floatArrayOf(
                                1f, 0f, 0f, 0f, 0f,
                                0f, 1f, 0f, 0f, 0f,
                                0f, 0f, 1f, 0f, 0f,
                                0f, 0f, 0f, 100f, -250f
                            ))
                            colorFilter = android.graphics.ColorMatrixColorFilter(cm)
                        }
                        canvas.save()
                        canvas.scale(1f / qualityScale, 1f / qualityScale)
                        canvas.drawBitmap(blurredAlphaBmp, (stroke3Offset[0] + bounds.left * qualityScale), (stroke3Offset[1] + bounds.top * qualityScale), strokePaint)
                        canvas.restore()
                    }
                }

                // 2nd stroke
                if (doubleStrokeWidthToUse > 0f) {
                    val radius = (strokeWidthToUse + doubleStrokeWidthToUse * 2) * qualityScale
                    val stroke2Hash = listOf(shapeHash, strokeWidthToUse, doubleStrokeWidthToUse, doubleStrokeColor, isGradient, isGradientStroke2).hashCode()
                    if (stroke2BmpCache == null || stroke2BmpCache!!.isRecycled || stroke2BmpHash != stroke2Hash) {
                        stroke2BmpCache?.recycle()
                        val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            maskFilter = android.graphics.BlurMaskFilter(Math.max(1f, radius), android.graphics.BlurMaskFilter.Blur.NORMAL)
                        }
                        stroke2BmpCache = morphedBmp.extractAlpha(blurPaint, stroke2Offset)
                        stroke2BmpHash = stroke2Hash
                    }
                    val blurredAlphaBmp = stroke2BmpCache
                    if (blurredAlphaBmp != null && !blurredAlphaBmp.isRecycled) {
                        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            isFilterBitmap = true
                            if (isGradient && isGradientStroke2) {
                                val sh = getGradientShader(getWidth(), getHeight())
                                if (sh != null) {
                                    val mat = android.graphics.Matrix()
                                    mat.setTranslate(-w / 2f, -h / 2f)
                                    sh.setLocalMatrix(mat)
                                }
                                this.shader = sh
                                color = android.graphics.Color.WHITE
                            } else {
                                this.shader = null
                                color = doubleStrokeColor
                            }
                            val cm = android.graphics.ColorMatrix(floatArrayOf(
                                1f, 0f, 0f, 0f, 0f,
                                0f, 1f, 0f, 0f, 0f,
                                0f, 0f, 1f, 0f, 0f,
                                0f, 0f, 0f, 100f, -250f
                            ))
                            colorFilter = android.graphics.ColorMatrixColorFilter(cm)
                        }
                        canvas.save()
                        canvas.scale(1f / qualityScale, 1f / qualityScale)
                        canvas.drawBitmap(blurredAlphaBmp, (stroke2Offset[0] + bounds.left * qualityScale), (stroke2Offset[1] + bounds.top * qualityScale), strokePaint)
                        canvas.restore()
                    }
                }

                // 1st stroke
                if (strokeWidthToUse > 0f) {
                    val radius = strokeWidthToUse * qualityScale
                    val stroke1Hash = listOf(shapeHash, strokeWidthToUse, strokeColor, isGradient, isGradientStroke1).hashCode()
                    if (stroke1BmpCache == null || stroke1BmpCache!!.isRecycled || stroke1BmpHash != stroke1Hash) {
                        stroke1BmpCache?.recycle()
                        val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            maskFilter = android.graphics.BlurMaskFilter(Math.max(1f, radius), android.graphics.BlurMaskFilter.Blur.NORMAL)
                        }
                        stroke1BmpCache = morphedBmp.extractAlpha(blurPaint, stroke1Offset)
                        stroke1BmpHash = stroke1Hash
                    }
                    val blurredAlphaBmp = stroke1BmpCache
                    if (blurredAlphaBmp != null && !blurredAlphaBmp.isRecycled) {
                        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            isFilterBitmap = true
                            if (isGradient && isGradientStroke1) {
                                val sh = getGradientShader(getWidth(), getHeight())
                                if (sh != null) {
                                    val mat = android.graphics.Matrix()
                                    mat.setTranslate(-w / 2f, -h / 2f)
                                    sh.setLocalMatrix(mat)
                                }
                                this.shader = sh
                                color = android.graphics.Color.WHITE
                            } else {
                                this.shader = null
                                color = strokeColor
                            }
                            val cm = android.graphics.ColorMatrix(floatArrayOf(
                                1f, 0f, 0f, 0f, 0f,
                                0f, 1f, 0f, 0f, 0f,
                                0f, 0f, 1f, 0f, 0f,
                                0f, 0f, 0f, 100f, -250f
                            ))
                            colorFilter = android.graphics.ColorMatrixColorFilter(cm)
                        }
                        canvas.save()
                        canvas.scale(1f / qualityScale, 1f / qualityScale)
                        canvas.drawBitmap(blurredAlphaBmp, (stroke1Offset[0] + bounds.left * qualityScale), (stroke1Offset[1] + bounds.top * qualityScale), strokePaint)
                        canvas.restore()
                    }
                }
                // Punch hole (only punch hole if fill color is not fully transparent, or if gradient/silhouette is present)
                val fillAlpha = if (silhouetteColor != null) {
                    android.graphics.Color.alpha(silhouetteColor!!)
                } else if (isGradient) {
                    255
                } else {
                    android.graphics.Color.alpha(color)
                }
                if (fillAlpha > 0) {
                    val erasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        isFilterBitmap = true
                        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT)
                        val maxAlpha = fillAlpha.toFloat().coerceAtLeast(1f)
                        val alphaMultiplier = 255f / maxAlpha
                        val cm = android.graphics.ColorMatrix(floatArrayOf(
                            1f, 0f, 0f, 0f, 0f,
                            0f, 1f, 0f, 0f, 0f,
                            0f, 0f, 1f, 0f, 0f,
                            0f, 0f, 0f, alphaMultiplier, 0f
                        ))
                        colorFilter = android.graphics.ColorMatrixColorFilter(cm)
                    }
                    canvas.save()
                    canvas.scale(1f / qualityScale, 1f / qualityScale)
                    canvas.drawBitmap(morphedBmp, bounds.left * qualityScale, bounds.top * qualityScale, erasePaint)
                    canvas.restore()
                }
                canvas.restoreToCount(holeLayerId)
            } else {
                stroke1BmpCache?.recycle(); stroke1BmpCache = null; stroke1BmpHash = 0
                stroke2BmpCache?.recycle(); stroke2BmpCache = null; stroke2BmpHash = 0
                stroke3BmpCache?.recycle(); stroke3BmpCache = null; stroke3BmpHash = 0
            }

            canvas.save()
            canvas.scale(1f / qualityScale, 1f / qualityScale)
            canvas.drawBitmap(morphedBmp, bounds.left * qualityScale, bounds.top * qualityScale, paint)
            canvas.restore()
            bitmap.recycle()
        }
    }

    private fun drawContent(canvas: Canvas, w: Float, h: Float, skipEffects: Boolean = false, viewScale: Float = 1.0f) {
        val gradientShader = getGradientShader(w, h)
        silhouetteColor = null
        isDrawingShadowPass = false

        val drawMain = { targetCanvas: Canvas ->
            commonPaint.reset()
            commonPaint.isAntiAlias = true

            val hasLayerStrokes = tripleStrokeWidthToUse > 0f || doubleStrokeWidthToUse > 0f || strokeWidthToUse > 0f
            val extraShadowThickness = if (isDrawingShadowPass && shadowThickness > 0f && (!isDropShadowIncludeStroke || !hasLayerStrokes)) shadowThickness else 0f

            // 0. Triple Stroke
            if (!isDrawingClippingMask && !isDrawingStrokePass && tripleStrokeWidthToUse > 0f && doubleStrokeWidthToUse > 0f && strokeWidthToUse > 0f) {
                val colorToUse = if (silhouetteColor != null) silhouetteColor!! else if (isGradient && isGradientStroke3) Color.WHITE else tripleStrokeColor
                val shaderToUse = if (silhouetteColor == null && isGradient && isGradientStroke3) gradientShader else null
                renderSvgManipulated(targetCanvas, fill = null, stroke = colorToUse, strokeW = strokeWidthToUse + doubleStrokeWidthToUse * 2 + tripleStrokeWidthToUse * 2 + extraShadowThickness, strokeShader = shaderToUse)
            }

            // 1. Double Stroke
            if (!isDrawingClippingMask && !isDrawingStrokePass && doubleStrokeWidthToUse > 0f && strokeWidthToUse > 0f) {
                val colorToUse = if (silhouetteColor != null) silhouetteColor!! else if (isGradient && isGradientStroke2) Color.WHITE else doubleStrokeColor
                val shaderToUse = if (silhouetteColor == null && isGradient && isGradientStroke2) gradientShader else null
                renderSvgManipulated(targetCanvas, fill = null, stroke = colorToUse, strokeW = strokeWidthToUse + doubleStrokeWidthToUse * 2 + extraShadowThickness, strokeShader = shaderToUse)
            }

            // 2. Stroke
            if (!isDrawingClippingMask && !isDrawingStrokePass && strokeWidthToUse > 0f) {
                val colorToUse = if (silhouetteColor != null) silhouetteColor!! else if (isGradient && isGradientStroke1) Color.WHITE else strokeColor
                val shaderToUse = if (silhouetteColor == null && isGradient && isGradientStroke1) gradientShader else null
                renderSvgManipulated(targetCanvas, fill = null, stroke = colorToUse, strokeW = strokeWidthToUse + extraShadowThickness, strokeShader = shaderToUse)
            }

            // 3. Fill
            if (silhouetteColor != null) {
                renderSvgManipulated(targetCanvas, fill = silhouetteColor!!, stroke = null)
            } else if (isDrawingShadowPass) {
                val colorToUse = shadowColor
                val shaderToUse = if (isGradient && isGradientShadow) gradientShader else null
                val (shadowStroke, shadowStrokeW) = if (shadowThickness > 0f && (!isDropShadowIncludeStroke || !hasLayerStrokes)) {
                    Pair(colorToUse, shadowThickness * 0.5f)
                } else {
                    Pair(null, 0f)
                }
                renderSvgManipulated(targetCanvas, fill = colorToUse, stroke = shadowStroke, strokeW = shadowStrokeW, fillShader = shaderToUse)
            } else {
                val drawFillContent = { fillCanvas: Canvas ->
                    val hasSpeedLine = !skipEffects && (currentEffect == TextEffectType.SPEED_LINE || secondaryEffect == TextEffectType.SPEED_LINE || tertiaryEffect == TextEffectType.SPEED_LINE)
                    val hasNoise = !skipEffects && (currentEffect == TextEffectType.NOISE || secondaryEffect == TextEffectType.NOISE || tertiaryEffect == TextEffectType.NOISE)
                    var fillOverlaySuccess = false
                    if (hasSpeedLine || hasNoise) {
                        try {
                            val slMargin = 20f
                            val sc = fillCanvas.saveLayer(-slMargin, -slMargin, w + slMargin, h + slMargin, null)
                        val hasMultiGradient = currentEffect == TextEffectType.MULTI_GRADIENT || secondaryEffect == TextEffectType.MULTI_GRADIENT || tertiaryEffect == TextEffectType.MULTI_GRADIENT
                        val fillShaderToUse = if (hasMultiGradient) getMultiGradientShader(w, h)
                                          else if (isGradient && isGradientText) gradientShader
                                          else if (textureBitmap != null) {
                                              val shader = android.graphics.BitmapShader(textureBitmap!!, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                                              val matrix = Matrix()
                                              matrix.postTranslate(textureOffsetX, textureOffsetY)
                                              shader.setLocalMatrix(matrix)
                                              shader
                                          } else null

                        val colorToUse = if (fillShaderToUse != null) Color.WHITE else color
                        renderSvgManipulated(fillCanvas, fill = colorToUse, stroke = null, fillShader = fillShaderToUse)

                        // 4. Built-in Pattern Overlay
                        if (patternName != null) {
                            val context = com.astral.typer.TyperApplication.instance
                            if (context != null) {
                                val currentPatternHash = listOf(patternName, patternColor, patternScale, patternRotation, patternAlpha, textureOffsetX, textureOffsetY, patternParams).hashCode()
                                if (cachedPatternShader == null || cachedPatternHash != currentPatternHash) {
                                    val patternBmp = com.astral.typer.utils.PatternManager.getPatternBitmap(context, patternName!!, patternColor, patternParams)
                                    if (patternBmp != null) {
                                        val shader = android.graphics.BitmapShader(patternBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                                        val matrix = Matrix()
                                        matrix.postScale(patternScale, patternScale)
                                        matrix.postRotate(patternRotation, patternBmp.width * patternScale / 2f, patternBmp.height * patternScale / 2f)
                                        matrix.postTranslate(textureOffsetX, textureOffsetY)
                                        shader.setLocalMatrix(matrix)
                                        cachedPatternShader = shader
                                        cachedPatternHash = currentPatternHash
                                        cachedPatternXfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
                                    }
                                }

                                if (cachedPatternShader != null) {
                                    // Pattern overlay using SRC_ATOP over the fill
                                    fillCanvas.saveLayer(null, null)
                                    renderSvgManipulated(fillCanvas, fill = Color.WHITE, stroke = null)

                                    val p = Paint(Paint.ANTI_ALIAS_FLAG)
                                    p.shader = cachedPatternShader
                                    p.alpha = patternAlpha
                                    p.xfermode = cachedPatternXfermode
                                    fillCanvas.drawRect(0f, 0f, w, h, p)
                                    fillCanvas.restore()
                                }
                            }
                        }

                        if (hasSpeedLine) {
                            val linePaint = android.graphics.Paint().apply {
                                color = speedLineColor
                                style = android.graphics.Paint.Style.FILL
                                isAntiAlias = true
                                xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_ATOP)
                            }

                            val speedHash = com.astral.typer.utils.SpeedLineHelper.calculateSpeedLineHash(
                                w, h, speedLineType, speedLineWidth, speedLineHeight,
                                speedLineCount, speedLineThickness, speedLineLength,
                                speedLineAdditional, speedLineAngle, effectSeed, viewScale
                            )
                            if (cachedSpeedLinePath == null || cachedSpeedLineHash != speedHash) {
                                cachedSpeedLinePath = com.astral.typer.utils.SpeedLineHelper.generateSpeedLinePath(
                                    w, h, speedLineType, speedLineWidth, speedLineHeight,
                                    speedLineCount, speedLineThickness, speedLineLength,
                                    speedLineAdditional, speedLineAngle, effectSeed, viewScale
                                )
                                cachedSpeedLineHash = speedHash
                            }

                            cachedSpeedLinePath?.let { path ->
                                fillCanvas.drawPath(path, linePaint)
                            }
                        }

                        if (hasNoise && w > 0f && h > 0f) {
                            val noiseHash = com.astral.typer.utils.NoiseHelper.calculateNoiseHash(
                                w, h, noiseSeed, noiseFrequency, noiseType,
                                noiseFractalType, noiseFractalOctaves, noiseFractalLacunarity,
                                noiseFractalGain, noiseFractalWeightedStrength, noiseFractalPingPongStrength,
                                noiseCellularDistanceFunction, noiseCellularReturnType, noiseCellularJitter,
                                noiseDomainWarpType, noiseDomainWarpAmp, noiseColor, noiseOpacity,
                                noiseThreshold, noiseDensity
                            )
                            if (cachedNoiseBitmap == null || cachedNoiseHash != noiseHash) {
                                cachedNoiseBitmap = com.astral.typer.utils.NoiseHelper.generateNoiseBitmap(
                                    w, h, noiseSeed, noiseFrequency, noiseType,
                                    noiseFractalType, noiseFractalOctaves, noiseFractalLacunarity,
                                    noiseFractalGain, noiseFractalWeightedStrength, noiseFractalPingPongStrength,
                                    noiseCellularDistanceFunction, noiseCellularReturnType, noiseCellularJitter,
                                    noiseDomainWarpType, noiseDomainWarpAmp, noiseColor, noiseOpacity,
                                    noiseThreshold, noiseDensity
                                )
                                cachedNoiseHash = noiseHash
                            }
                            cachedNoiseBitmap?.let { noiseBmp ->
                                val noisePaint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG).apply {
                                    xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_ATOP)
                                }
                                fillCanvas.drawBitmap(noiseBmp, null, android.graphics.RectF(0f, 0f, w, h), noisePaint)
                            }
                        }

                        fillCanvas.restoreToCount(sc)
                        fillOverlaySuccess = true
                        } catch (e: Throwable) {
                            fillOverlaySuccess = false
                        }
                    }

                    if (!(hasSpeedLine || hasNoise) || !fillOverlaySuccess) {
                        val hasMultiGradient = currentEffect == TextEffectType.MULTI_GRADIENT || secondaryEffect == TextEffectType.MULTI_GRADIENT || tertiaryEffect == TextEffectType.MULTI_GRADIENT
                        val fillShaderToUse = if (hasMultiGradient) getMultiGradientShader(w, h)
                                          else if (isGradient && isGradientText) gradientShader
                                          else if (textureBitmap != null) {
                                              val shader = android.graphics.BitmapShader(textureBitmap!!, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                                              val matrix = Matrix()
                                              matrix.postTranslate(textureOffsetX, textureOffsetY)
                                              shader.setLocalMatrix(matrix)
                                              shader
                                          } else null

                        val colorToUse = if (fillShaderToUse != null) Color.WHITE else color
                        renderSvgManipulated(fillCanvas, fill = colorToUse, stroke = null, fillShader = fillShaderToUse)

                        // 4. Built-in Pattern Overlay
                        if (patternName != null) {
                            val context = com.astral.typer.TyperApplication.instance
                            if (context != null) {
                                val currentPatternHash = listOf(patternName, patternColor, patternScale, patternRotation, patternAlpha, textureOffsetX, textureOffsetY, patternParams).hashCode()
                                if (cachedPatternShader == null || cachedPatternHash != currentPatternHash) {
                                    val patternBmp = com.astral.typer.utils.PatternManager.getPatternBitmap(context, patternName!!, patternColor, patternParams)
                                    if (patternBmp != null) {
                                        val shader = android.graphics.BitmapShader(patternBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                                        val matrix = Matrix()
                                        matrix.postScale(patternScale, patternScale)
                                        matrix.postRotate(patternRotation, patternBmp.width * patternScale / 2f, patternBmp.height * patternScale / 2f)
                                        matrix.postTranslate(textureOffsetX, textureOffsetY)
                                        shader.setLocalMatrix(matrix)
                                        cachedPatternShader = shader
                                        cachedPatternHash = currentPatternHash
                                        cachedPatternXfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
                                    }
                                }

                                if (cachedPatternShader != null) {
                                    // Pattern overlay using SRC_ATOP over the fill
                                    fillCanvas.saveLayer(null, null)
                                    renderSvgManipulated(fillCanvas, fill = Color.WHITE, stroke = null)

                                    val p = Paint(Paint.ANTI_ALIAS_FLAG)
                                    p.shader = cachedPatternShader
                                    p.alpha = patternAlpha
                                    p.xfermode = cachedPatternXfermode
                                    fillCanvas.drawRect(0f, 0f, w, h, p)
                                    fillCanvas.restore()
                                }
                            }
                        }
                    }
                }

                val hasInnerHalftone = !skipEffects && viewScale >= 0.2f && halftoneType == "INNER" &&
                        (currentEffect == TextEffectType.HALFTONE || secondaryEffect == TextEffectType.HALFTONE || tertiaryEffect == TextEffectType.HALFTONE)

                val drawInnerHalftoneContent = { hCanvas: Canvas ->
                    if (hasInnerHalftone) {
                        var useRenderEffect = false
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && hCanvas.isHardwareAccelerated) {
                            try {
                                val padVal = calculatePadding()
                                val nodeW = (w + padVal * 2).toInt().coerceAtLeast(1)
                                val nodeH = (h + padVal * 2).toInt().coerceAtLeast(1)

                                val node = android.graphics.RenderNode("InnerHalftoneNode")
                                node.setPosition(0, 0, nodeW, nodeH)

                                val rc = node.beginRecording()
                                rc.translate(padVal, padVal)
                                drawFillContent(rc)
                                node.endRecording()

                                val shader = android.graphics.RuntimeShader(TextLayer.HALFTONE_SHADER)
                                shader.setFloatUniform("threshold", halftoneThreshold)
                                val r = Color.red(halftoneDotColor) / 255f
                                val g = Color.green(halftoneDotColor) / 255f
                                val b = Color.blue(halftoneDotColor) / 255f
                                shader.setFloatUniform("dotColor", r, g, b)
                                shader.setFloatUniform("halftoneType", 0f)
                                shader.setFloatUniform("alpha", halftoneAlpha)
                                shader.setFloatUniform("range", halftoneRange)
                                shader.setFloatUniform("density", halftoneDensity.coerceAtLeast(1f))
                                shader.setFloatUniform("fadingIntensity", halftoneFadingIntensity)
                                val shapeVal = when (halftoneShape) {
                                    "SQUARE" -> 1f
                                    "LINE" -> 2f
                                    else -> 0f
                                }
                                shader.setFloatUniform("shapeType", shapeVal)

                                node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))
                                hCanvas.save()
                                hCanvas.translate(-padVal, -padVal)
                                hCanvas.drawRenderNode(node)
                                hCanvas.restore()
                                useRenderEffect = true
                            } catch (e: Exception) {}
                        }

                        if (!useRenderEffect) {
                            val padVal = calculatePadding()
                            val nodeW = (w + padVal * 2).toInt().coerceAtLeast(1)
                            val nodeH = (h + padVal * 2).toInt().coerceAtLeast(1)
                            val bmpW = nodeW
                            val bmpH = nodeH
                            if (bmpW > 0 && bmpH > 0) {
                                val srcBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                                val srcCanvas = Canvas(srcBmp)
                                srcCanvas.translate(padVal, padVal)
                                drawFillContent(srcCanvas)

                                val outBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                                val pixels = IntArray(bmpW * bmpH)
                                srcBmp.getPixels(pixels, 0, bmpW, 0, 0, bmpW, bmpH)
                                val outPixels = IntArray(bmpW * bmpH)

                                val gridSpacing = Math.max(1f, 100f / halftoneDensity)
                                val threshold = halftoneThreshold
                                val r = Color.red(halftoneDotColor)
                                val g = Color.green(halftoneDotColor)
                                val b = Color.blue(halftoneDotColor)

                                for (y in 0 until bmpH) {
                                    for (x in 0 until bmpW) {
                                        val cellX = Math.floor(x / gridSpacing.toDouble()).toFloat()
                                        val cellY = Math.floor(y / gridSpacing.toDouble()).toFloat()
                                        val centerX = (cellX + 0.5f) * gridSpacing
                                        val centerY = (cellY + 0.5f) * gridSpacing
                                        val dist = Math.hypot((x - centerX).toDouble(), (y - centerY).toDouble()).toFloat()

                                        val originalPixel = pixels[y * bmpW + x]
                                        val originalAlpha = (originalPixel ushr 24) / 255f

                                        if (originalAlpha == 0f) continue
                                        val radius = gridSpacing * 0.5f * threshold * originalAlpha
                                        val shapeCoverage = when (halftoneShape) {
                                            "SQUARE" -> {
                                                val sqDist = Math.max(Math.abs(x - centerX), Math.abs(y - centerY))
                                                (radius - sqDist + 0.5f).coerceIn(0f, 1f)
                                            }
                                            "LINE" -> {
                                                val lineDist = Math.abs((x - centerX) - (y - centerY)) * 0.707106f
                                                (radius - lineDist + 0.5f).coerceIn(0f, 1f)
                                            }
                                            else -> {
                                                (radius - dist + 0.5f).coerceIn(0f, 1f)
                                            }
                                        }
                                        if (shapeCoverage > 0f) {
                                            val dotA = (halftoneAlpha * originalAlpha * shapeCoverage).coerceIn(0f, 1f)
                                            val origR = Color.red(originalPixel)
                                            val origG = Color.green(originalPixel)
                                            val origB = Color.blue(originalPixel)

                                            val blendedR = (origR * (1f - dotA) + r * dotA).toInt().coerceIn(0, 255)
                                            val blendedG = (origG * (1f - dotA) + g * dotA).toInt().coerceIn(0, 255)
                                            val blendedB = (origB * (1f - dotA) + b * dotA).toInt().coerceIn(0, 255)
                                            val outA = (originalAlpha * 255f).toInt().coerceIn(0, 255)

                                            outPixels[y * bmpW + x] = (outA shl 24) or (blendedR shl 16) or (blendedG shl 8) or blendedB
                                        } else {
                                            outPixels[y * bmpW + x] = originalPixel
                                        }
                                    }
                                }

                                outBmp.setPixels(outPixels, 0, bmpW, 0, 0, bmpW, bmpH)
                                hCanvas.save()
                                hCanvas.translate(-padVal, -padVal)
                                hCanvas.drawBitmap(outBmp, 0f, 0f, null)
                                hCanvas.restore()
                                srcBmp.recycle()
                                outBmp.recycle()
                            } else {
                                drawFillContent(hCanvas)
                            }
                        }
                    } else {
                        drawFillContent(hCanvas)
                    }
                }

                val hasWoodScratch = !skipEffects && viewScale >= 0.2f && (currentEffect == TextEffectType.WOOD_SCRATCH || secondaryEffect == TextEffectType.WOOD_SCRATCH || tertiaryEffect == TextEffectType.WOOD_SCRATCH)
                if (hasWoodScratch) {
                    var useRenderEffect = false
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                        try {
                            val padVal = calculatePadding()
                            val nodeW = (w + padVal * 2).toInt().coerceAtLeast(1)
                            val nodeH = (h + padVal * 2).toInt().coerceAtLeast(1)

                            val node = android.graphics.RenderNode("WoodScratchNode")
                            node.setPosition(0, 0, nodeW, nodeH)

                            val rc = node.beginRecording()
                            rc.translate(padVal, padVal)
                            drawInnerHalftoneContent(rc)
                            node.endRecording()

                            val shader = android.graphics.RuntimeShader(TextLayer.WOOD_SCRATCH_SHADER)
                            shader.setFloatUniform("intensity", woodScratchIntensity)
                            shader.setFloatUniform("seed", (woodScratchSeed % 10000).toFloat())
                            shader.setFloatUniform("scratchColor",
                                Color.red(woodScratchColor) / 255f,
                                Color.green(woodScratchColor) / 255f,
                                Color.blue(woodScratchColor) / 255f,
                                Color.alpha(woodScratchColor) / 255f
                            )

                            node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))
                            targetCanvas.save()
                            targetCanvas.translate(-padVal, -padVal)
                            targetCanvas.drawRenderNode(node)
                            targetCanvas.restore()
                            useRenderEffect = true
                        } catch (e: Exception) {}
                    }
                    if (!useRenderEffect) {
                        val padVal = calculatePadding()
                        TextLayer.drawWoodScratchSoftware(
                            targetCanvas, w, h, padVal,
                            woodScratchIntensity, woodScratchSeed, woodScratchColor, drawInnerHalftoneContent
                        )
                    }
                } else {
                    drawInnerHalftoneContent(targetCanvas)
                }
            }
        }

        val drawShadows = { targetCanvas: Canvas ->
            if (isMotionShadow && motionShadowDistance > 0) {
                val effectiveDistance = motionShadowDistance
                val iterations = kotlin.math.max(1, motionShadowKernelSize)
                val angleRad = Math.toRadians(motionShadowAngle.toDouble())
                val cos = Math.cos(angleRad).toFloat()
                val sin = Math.sin(angleRad).toFloat()
                val blurFactor = (motionShadowSmoothness / 100f).coerceIn(0f, 1f)
                val maxBlur = motionShadowThickness * blurFactor
                val normThickness = (motionShadowThickness / 20f).coerceIn(0f, 1f)
                val thicknessScale = 0.7f + 0.6f * normThickness
                val baseShadowAlpha = if (Color.alpha(shadowColor) > 0) Color.alpha(shadowColor).toFloat() else 255f
                val initialAlpha = (baseShadowAlpha * thicknessScale / kotlin.math.sqrt(iterations.toDouble()).toFloat()).coerceIn(1f, 255f)

                for (i in 1..iterations) {
                    val t = i / iterations.toFloat()
                    val fade = 1f - (i - 1) / iterations.toFloat()
                    val d = t * effectiveDistance
                    val shadowAlpha = (initialAlpha * fade).toInt().coerceIn(0, 255)
                    val blur = t * maxBlur

                    val dx = d * cos + motionShadowDx
                    val dy = d * sin + motionShadowDy

                    val strokeC = if (motionShadowThickness > 0f) shadowColor else null
                    val strokeW = if (motionShadowThickness > 0f) motionShadowThickness * 0.5f else 0f

                    val iterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        alpha = shadowAlpha
                        if (blur > 0.5f) {
                            maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
                        }
                    }

                    try {
                        isDrawingShadowPass = true

                        targetCanvas.saveLayer(null, iterPaint)
                        targetCanvas.translate(dx, dy)
                        if (isMotionShadowIncludeStroke) {
                            drawMain(targetCanvas)
                        } else {
                            renderSvgManipulated(targetCanvas, fill = shadowColor, stroke = strokeC, strokeW = strokeW)
                        }
                        targetCanvas.restore()

                        if (isMotionShadowTwoWay) {
                            targetCanvas.saveLayer(null, iterPaint)
                            targetCanvas.translate(-dx + 2f * motionShadowDx, -dy + 2f * motionShadowDy)
                            if (isMotionShadowIncludeStroke) {
                                drawMain(targetCanvas)
                            } else {
                                renderSvgManipulated(targetCanvas, fill = shadowColor, stroke = strokeC, strokeW = strokeW)
                            }
                            targetCanvas.restore()
                        }
                    } finally {
                        isDrawingShadowPass = false
                    }
                }
            }

            if (!isMotionShadow && (shadowRadius > 0f || shadowThickness > 0f)) {
                if (isDropShadowIncludeStroke) {
                    var useRenderNode = false
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S && targetCanvas.isHardwareAccelerated) {
                        try {
                            val pad = calculatePadding()
                            val nodeW = (w + pad * 2f).toInt().coerceAtLeast(1)
                            val nodeH = (h + pad * 2f).toInt().coerceAtLeast(1)
                            val node = android.graphics.RenderNode("DropShadowIncludeStrokeNode")
                            node.setPosition(0, 0, nodeW, nodeH)
                            val rc = node.beginRecording()
                            rc.translate(pad, pad)
                            try {
                                isDrawingShadowPass = true
                                drawMain(rc)
                            } finally {
                                isDrawingShadowPass = false
                            }
                            node.endRecording()
                            if (shadowRadius > 0f) {
                                node.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(shadowRadius, shadowRadius, Shader.TileMode.CLAMP))
                            }
                            targetCanvas.save()
                            targetCanvas.translate(shadowDx - pad, shadowDy - pad)
                            targetCanvas.drawRenderNode(node)
                            targetCanvas.restore()
                            useRenderNode = true
                        } catch (e: Exception) {
                            useRenderNode = false
                        }
                    }

                    if (!useRenderNode) {
                        val pad = calculatePadding()
                        val bmpW = ceil(w + pad * 2f).toInt().coerceAtLeast(1)
                        val bmpH = ceil(h + pad * 2f).toInt().coerceAtLeast(1)
                        val shadowBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                        val c = Canvas(shadowBmp)
                        c.translate(pad, pad)
                        try {
                            isDrawingShadowPass = true
                            drawMain(c)
                        } finally {
                            isDrawingShadowPass = false
                        }

                        val outputBmp = if (shadowRadius > 0f) {
                            blurBitmapSoftware(shadowBmp, shadowRadius)
                        } else {
                            shadowBmp
                        }

                        val sPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
                        targetCanvas.save()
                        targetCanvas.translate(shadowDx - pad, shadowDy - pad)
                        targetCanvas.drawBitmap(outputBmp, 0f, 0f, sPaint)
                        targetCanvas.restore()

                        if (outputBmp != shadowBmp) {
                            outputBmp.recycle()
                        }
                        shadowBmp.recycle()
                    }
                } else {
                    val pad = calculatePadding()
                    val bmpW = ceil(w + pad * 2f).toInt().coerceAtLeast(1)
                    val bmpH = ceil(h + pad * 2f).toInt().coerceAtLeast(1)
                    val shadowBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                    val c = Canvas(shadowBmp)
                    c.translate(pad, pad)
                    try {
                        isDrawingShadowPass = true
                        if (shadowThickness > 0f) {
                            renderSvgManipulated(c, fill = Color.BLACK, stroke = Color.BLACK, strokeW = shadowThickness * 0.5f)
                        } else {
                            renderSvgManipulated(c, fill = Color.BLACK, stroke = null)
                        }
                    } finally {
                        isDrawingShadowPass = false
                    }

                    val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        if (shadowRadius > 0f) {
                            maskFilter = BlurMaskFilter(shadowRadius, BlurMaskFilter.Blur.NORMAL)
                        }
                    }
                    val offset = IntArray(2)
                    val alphaBmp = shadowBmp.extractAlpha(blurPaint, offset)
                    if (alphaBmp != null && !alphaBmp.isRecycled) {
                        val sPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            isFilterBitmap = true
                            if (isGradient && isGradientShadow) {
                                shader = gradientShader
                            } else {
                                color = shadowColor
                            }
                        }
                        targetCanvas.save()
                        targetCanvas.translate(shadowDx - pad + offset[0], shadowDy - pad + offset[1])
                        targetCanvas.drawBitmap(alphaBmp, 0f, 0f, sPaint)
                        targetCanvas.restore()
                        alphaBmp.recycle()
                    }
                    shadowBmp.recycle()
                }
            }
        }

        val drawBase = { innerCanvas: Canvas ->
            if (!isDrawingClippingMask && !skipEffects) {
                drawShadows(innerCanvas)
            }

            val tempShadowRadius = shadowRadius
            val tempShadowDx = shadowDx
            val tempShadowDy = shadowDy
            val tempShadowColor = shadowColor

            if (isDrawingStrokePass) {
                shadowRadius = 0f
                shadowDx = 0f
                shadowDy = 0f
                shadowColor = Color.TRANSPARENT
            }

            try {
                drawMain(innerCanvas)
            } finally {
                shadowRadius = tempShadowRadius
                shadowDx = tempShadowDx
                shadowDy = tempShadowDy
                shadowColor = tempShadowColor
            }
        }

        val activeEffects = mutableListOf<TextEffectType>()
        if (currentEffect != TextEffectType.NONE && currentEffect != TextEffectType.MULTI_GRADIENT && currentEffect != TextEffectType.SPEED_LINE && currentEffect != TextEffectType.WOOD_SCRATCH && currentEffect != TextEffectType.TEXT_TAIL && currentEffect != TextEffectType.NOISE) activeEffects.add(currentEffect)
        if (secondaryEffect != TextEffectType.NONE && secondaryEffect != TextEffectType.MULTI_GRADIENT && secondaryEffect != TextEffectType.SPEED_LINE && secondaryEffect != TextEffectType.WOOD_SCRATCH && secondaryEffect != TextEffectType.TEXT_TAIL && secondaryEffect != TextEffectType.NOISE) activeEffects.add(secondaryEffect)
        if (tertiaryEffect != TextEffectType.NONE && tertiaryEffect != TextEffectType.MULTI_GRADIENT && tertiaryEffect != TextEffectType.SPEED_LINE && tertiaryEffect != TextEffectType.WOOD_SCRATCH && tertiaryEffect != TextEffectType.TEXT_TAIL && tertiaryEffect != TextEffectType.NOISE) activeEffects.add(tertiaryEffect)

        if (halftoneType == "INNER") {
            activeEffects.removeAll { it == TextEffectType.HALFTONE }
        }

        if (activeEffects.contains(TextEffectType.HALFTONE) && activeEffects.contains(TextEffectType.DROP_SHADOW)) {
            val hIndex = activeEffects.indexOf(TextEffectType.HALFTONE)
            val dIndex = activeEffects.indexOf(TextEffectType.DROP_SHADOW)
            if (dIndex < hIndex) {
                activeEffects[dIndex] = TextEffectType.HALFTONE
                activeEffects[hIndex] = TextEffectType.DROP_SHADOW
            }
        }

        val hasEffects = activeEffects.isNotEmpty() && !skipEffects
        if (hasEffects) {
            fun renderChain(index: Int, targetCanvas: Canvas) {
                if (index < 0) {
                    drawBase(targetCanvas)
                } else {
                    applyEffect(activeEffects[index], targetCanvas, w, h, bounds = null) { innerCanvas ->
                        renderChain(index - 1, innerCanvas)
                    }
                }
            }
            renderChain(activeEffects.size - 1, canvas)
        } else {
            drawBase(canvas)
        }

        val hasTransform = (isWarp && warpMesh != null)
        if (!hasTransform) {
            val pad = calculatePadding()
            if (eraseMask != null) {
                val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
                canvas.drawBitmap(eraseMask!!, -pad, -pad, maskPaint)
            }
            if (activeErasePath != null) {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = activeEraseSize; alpha = activeEraseOpacity; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                    if (activeEraseHardness < 100) {
                        val r = activeEraseSize / 2f
                        val b = r * (1f - (activeEraseHardness / 100f))
                        if (b > 0.5f) maskFilter = BlurMaskFilter(b, BlurMaskFilter.Blur.NORMAL)
                    }
                }
                canvas.save()
                canvas.translate(w / 2f, h / 2f)
                canvas.drawPath(activeErasePath!!, p)
                canvas.restore()
            }
        }
    }

    private fun applyEffect(effect: TextEffectType, targetCanvas: Canvas, w: Float, h: Float, bounds: RectF? = null, drawInner: (Canvas) -> Unit) {
        val pad = calculatePadding()
        val hasBounds = bounds != null
        val nodeW = if (hasBounds) bounds!!.width().toInt().coerceAtLeast(1) else (w + pad * 2).toInt().coerceAtLeast(1)
        val nodeH = if (hasBounds) bounds!!.height().toInt().coerceAtLeast(1) else (h + pad * 2).toInt().coerceAtLeast(1)

        val recordTranslateX = if (hasBounds) -bounds!!.left else pad
        val recordTranslateY = if (hasBounds) -bounds!!.top else pad

        val drawTranslateX = if (hasBounds) bounds!!.left else -pad
        val drawTranslateY = if (hasBounds) bounds!!.top else -pad

        when (effect) {
                TextEffectType.CHROMATIC_ABERRATION_2 -> {
                    com.astral.typer.utils.NewEffectsHelper.applyChromatic2(
                        this,
                        targetCanvas,
                        nodeW,
                        nodeH,
                        recordTranslateX,
                        recordTranslateY,
                        drawTranslateX,
                        drawTranslateY,
                        drawInner
                    )
                }
                TextEffectType.CHROMATIC_ABERRATION -> {
                    var useRenderEffect = false
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                        try {
                            val node = android.graphics.RenderNode("ChromaticNode")
                            node.setPosition(0, 0, nodeW, nodeH)

                            val recordingCanvas = node.beginRecording()
                            recordingCanvas.translate(recordTranslateX, recordTranslateY)
                            drawInner(recordingCanvas)
                            node.endRecording()

                            val shader = android.graphics.RuntimeShader(TextLayer.CHROMATIC_ABERRATION_SHADER)
                            val angleRad = Math.toRadians(chromaticAngle.toDouble())
                            val dx = (chromaticShift * Math.cos(angleRad)).toFloat()
                            val dy = (chromaticShift * Math.sin(angleRad)).toFloat()
                            shader.setFloatUniform("offset", dx, dy)

                            val rL = Color.red(chromaticColors[0]) / 255f
                            val gL = Color.green(chromaticColors[0]) / 255f
                            val bL = Color.blue(chromaticColors[0]) / 255f
                            shader.setFloatUniform("colorL", rL, gL, bL)

                            val rR = Color.red(chromaticColors[1]) / 255f
                            val gR = Color.green(chromaticColors[1]) / 255f
                            val bR = Color.blue(chromaticColors[1]) / 255f
                            shader.setFloatUniform("colorR", rR, gR, bR)

                            val rC = Color.red(chromaticColors[2]) / 255f
                            val gC = Color.green(chromaticColors[2]) / 255f
                            val bC = Color.blue(chromaticColors[2]) / 255f
                            shader.setFloatUniform("colorC", rC, gC, bC)

                            node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))
                            targetCanvas.save()
                            targetCanvas.translate(drawTranslateX, drawTranslateY)
                            targetCanvas.drawRenderNode(node)
                            targetCanvas.restore()
                            useRenderEffect = true
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }

                    if (!useRenderEffect) {
                        val angleRad = Math.toRadians(chromaticAngle.toDouble())
                        val dx = (chromaticShift * Math.cos(angleRad)).toFloat()
                        val dy = (chromaticShift * Math.sin(angleRad)).toFloat()

                        val bmpW = nodeW
                        val bmpH = nodeH
                        if (bmpW > 0 && bmpH > 0) {
                            val srcBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                            val srcCanvas = Canvas(srcBmp)
                            srcCanvas.translate(recordTranslateX, recordTranslateY)
                            drawInner(srcCanvas)

                            val outBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                            val pixels = IntArray(bmpW * bmpH)
                            srcBmp.getPixels(pixels, 0, bmpW, 0, 0, bmpW, bmpH)

                            val outPixels = IntArray(bmpW * bmpH)

                            val rL = Color.red(chromaticColors[0]) / 255f
                            val gL = Color.green(chromaticColors[0]) / 255f
                            val bL = Color.blue(chromaticColors[0]) / 255f

                            val rR = Color.red(chromaticColors[1]) / 255f
                            val gR = Color.green(chromaticColors[1]) / 255f
                            val bR = Color.blue(chromaticColors[1]) / 255f

                            val rC = Color.red(chromaticColors[2]) / 255f
                            val gC = Color.green(chromaticColors[2]) / 255f
                            val bC = Color.blue(chromaticColors[2]) / 255f

                            for (y in 0 until bmpH) {
                                for (x in 0 until bmpW) {
                                    val xL = Math.round(x - dx)
                                    val yL = Math.round(y - dy)
                                    val hasL = xL in 0 until bmpW && yL in 0 until bmpH
                                    val colorL = if (hasL) pixels[yL * bmpW + xL] else 0
                                    val aL = if (hasL) Color.alpha(colorL) / 255f else 0f

                                    val xR = Math.round(x + dx)
                                    val yR = Math.round(y + dy)
                                    val hasR = xR in 0 until bmpW && yR in 0 until bmpH
                                    val colorR = if (hasR) pixels[yR * bmpW + xR] else 0
                                    val aR = if (hasR) Color.alpha(colorR) / 255f else 0f

                                    val colorC = pixels[y * bmpW + x]
                                    val aC = Color.alpha(colorC) / 255f

                                    if (aL == 0f && aR == 0f && aC == 0f) {
                                        continue
                                    }

                                    val tL_r = 1f - aL * (1f - rL)
                                    val tL_g = 1f - aL * (1f - gL)
                                    val tL_b = 1f - aL * (1f - bL)

                                    val tR_r = 1f - aR * (1f - rR)
                                    val tR_g = 1f - aR * (1f - gR)
                                    val tR_b = 1f - aR * (1f - bR)

                                    val tC_r = 1f - aC * (1f - rC)
                                    val tC_g = 1f - aC * (1f - gC)
                                    val tC_b = 1f - aC * (1f - bC)

                                    val cSub_r = tL_r * tR_r * tC_r
                                    val cSub_g = tL_g * tR_g * tC_g
                                    val cSub_b = tL_b * tR_b * tC_b

                                    val wTriple = aL * aR * aC

                                    val base_r = Color.red(colorC) / 255f
                                    val base_g = Color.green(colorC) / 255f
                                    val base_b = Color.blue(colorC) / 255f

                                    val final_r = cSub_r * (1f - wTriple) + base_r * wTriple
                                    val final_g = cSub_g * (1f - wTriple) + base_g * wTriple
                                    val final_b = cSub_b * (1f - wTriple) + base_b * wTriple

                                    val finalAlpha = Math.max(aL, Math.max(aR, aC))

                                    val outColor = Color.argb(
                                        (finalAlpha * 255f).toInt().coerceIn(0, 255),
                                        (final_r * 255f).toInt().coerceIn(0, 255),
                                        (final_g * 255f).toInt().coerceIn(0, 255),
                                        (final_b * 255f).toInt().coerceIn(0, 255)
                                    )
                                    outPixels[y * bmpW + x] = outColor
                                }
                            }

                            outBmp.setPixels(outPixels, 0, bmpW, 0, 0, bmpW, bmpH)

                            targetCanvas.save()
                            targetCanvas.translate(drawTranslateX, drawTranslateY)
                            targetCanvas.drawBitmap(outBmp, 0f, 0f, null)
                            targetCanvas.restore()

                            srcBmp.recycle()
                            outBmp.recycle()
                        } else {
                            drawInner(targetCanvas)
                        }
                    }
                }
                TextEffectType.PIXELATION -> {
                    val safeBlockSize = pixelBlockSize.coerceAtLeast(1f)
                    val scaleFactor = 1f / safeBlockSize
                    val scaledW = (nodeW * scaleFactor).toInt().coerceAtLeast(1)
                    val scaledH = (nodeH * scaleFactor).toInt().coerceAtLeast(1)
                    val currentHash = listOf(shapeName, w, h, color, safeBlockSize, strokeWidth, strokeColor, doubleStrokeWidth, doubleStrokeColor, tripleStrokeWidth, tripleStrokeColor, currentEffect, secondaryEffect, pad, bounds).hashCode()
                    if (cachedPixelBitmap == null || cachedPixelBitmap!!.width != scaledW || cachedPixelBitmap!!.height != scaledH || cachedPixelHash != currentHash) {
                        cachedPixelBitmap?.recycle()
                        val tempBitmap = Bitmap.createBitmap(scaledW, scaledH, Bitmap.Config.ARGB_8888)
                        val tempCanvas = Canvas(tempBitmap)
                        tempCanvas.scale(scaleFactor, scaleFactor)
                        tempCanvas.translate(recordTranslateX, recordTranslateY)
                        drawInner(tempCanvas)
                        cachedPixelBitmap = tempBitmap
                        cachedPixelHash = currentHash
                    }
                    if (cachedPixelBitmap != null && !cachedPixelBitmap!!.isRecycled) {
                        val pixelPaint = Paint().apply { isFilterBitmap = false }
                        targetCanvas.drawBitmap(cachedPixelBitmap!!, null, RectF(drawTranslateX, drawTranslateY, drawTranslateX + nodeW, drawTranslateY + nodeH), pixelPaint)
                    }
                }
                TextEffectType.GLITCH -> {
                    val random = Random(glitchSeed)
                    val currentYStart = if (hasBounds) bounds!!.top else -pad
                    val currentYEnd = if (hasBounds) bounds!!.bottom else h + pad
                    val currentXStart = if (hasBounds) bounds!!.left else -pad
                    val currentXEnd = if (hasBounds) bounds!!.right else w + pad

                    var currentY = currentYStart
                    val maxStripHeight = (currentYEnd - currentYStart) * 0.15f
                    val minStripHeight = (currentYEnd - currentYStart) * 0.02f

                    while (currentY < currentYEnd) {
                        var stripHeight = minStripHeight + (random.nextFloat() * (maxStripHeight - minStripHeight))
                        if (stripHeight < 1f) stripHeight = 1f
                        val bottom = kotlin.math.min(currentY + stripHeight, currentYEnd)
                        val xOffset = if (random.nextFloat() < 0.5f) (random.nextFloat() - 0.5f) * 100f * glitchIntensity else 0f
                        targetCanvas.save()
                        targetCanvas.clipRect(currentXStart, currentY, currentXEnd, bottom)
                        targetCanvas.translate(xOffset, 0f)
                        drawInner(targetCanvas)
                        targetCanvas.restore()
                        if (bottom <= currentY) break
                        currentY = bottom
                    }
                }
                TextEffectType.GLITCH2 -> {
                    val bmpW = nodeW
                    val bmpH = nodeH
                    if (bmpW > 0 && bmpH > 0) {
                        val srcBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                        val srcCanvas = Canvas(srcBmp)
                        srcCanvas.translate(recordTranslateX, recordTranslateY)
                        drawInner(srcCanvas)

                        val dstBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                        val srcPixels = IntArray(bmpW * bmpH)
                        srcBmp.getPixels(srcPixels, 0, bmpW, 0, 0, bmpW, bmpH)
                        val dstPixels = srcPixels.clone()

                        val dirRad = Math.toRadians(glitchDirection.toDouble())
                        val dxDir = Math.cos(dirRad).toFloat()
                        val dyDir = Math.sin(dirRad).toFloat()
                        val dist = Math.max(1f, glitchDistance)

                        for (y in 0 until bmpH) {
                            val rowHash = hashF32(y, 0, glitchSeed)
                            if (rowHash > glitchAmount / 100f) {
                                continue
                            }
                            val dragDist = (hashF32(y, 1, glitchSeed) * dist).toInt()

                            for (x in 0 until bmpW) {
                                val sx = Math.round(x.toFloat() - dragDist.toFloat() * dxDir)
                                val sy = Math.round(y.toFloat() - dragDist.toFloat() * dyDir)
                                val clampedSx = sx.coerceIn(0, bmpW - 1)
                                val clampedSy = sy.coerceIn(0, bmpH - 1)
                                dstPixels[y * bmpW + x] = srcPixels[clampedSy * bmpW + clampedSx]
                            }
                        }

                        dstBmp.setPixels(dstPixels, 0, bmpW, 0, 0, bmpW, bmpH)

                        targetCanvas.save()
                        targetCanvas.translate(drawTranslateX, drawTranslateY)
                        targetCanvas.drawBitmap(dstBmp, 0f, 0f, null)
                        targetCanvas.restore()

                        srcBmp.recycle()
                        dstBmp.recycle()
                    } else {
                        drawInner(targetCanvas)
                    }
                }
                TextEffectType.BEVEL_EMBOSS -> {
                    val effBounds = RectF(drawTranslateX, drawTranslateY, drawTranslateX + nodeW, drawTranslateY + nodeH)
                    com.astral.typer.utils.NewEffectsHelper.renderBevelEmboss(targetCanvas, effBounds, this, drawInner)
                }
                TextEffectType.BLOCK_EXTRUDE_3D -> {
                    val effBounds = RectF(drawTranslateX, drawTranslateY, drawTranslateX + nodeW, drawTranslateY + nodeH)
                    com.astral.typer.utils.NewEffectsHelper.renderBlockExtrude3D(targetCanvas, effBounds, this, drawInner)
                }
                TextEffectType.INK_BLEED -> {
                    val effBounds = RectF(drawTranslateX, drawTranslateY, drawTranslateX + nodeW, drawTranslateY + nodeH)
                    com.astral.typer.utils.NewEffectsHelper.renderInkBleed(targetCanvas, effBounds, this, drawInner)
                }
                TextEffectType.DROP_SHADOW -> {
                    var useRenderEffect = false
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                        try {
                            val node = android.graphics.RenderNode("DropShadowNode")
                            node.setPosition(0, 0, nodeW, nodeH)

                            val recordingCanvas = node.beginRecording()
                            recordingCanvas.translate(recordTranslateX, recordTranslateY)
                            drawInner(recordingCanvas)
                            node.endRecording()

                            val shader = android.graphics.RuntimeShader(TextLayer.DROP_SHADOW_SHADER)
                            shader.setFloatUniform("uAlpha", dropShadowAlpha)
                            val r = Color.red(dropShadowColor) / 255f
                            val g = Color.green(dropShadowColor) / 255f
                            val b = Color.blue(dropShadowColor) / 255f
                            shader.setFloatUniform("uColor", floatArrayOf(r, g, b))
                            shader.setFloatUniform("uOffset", dropShadowOffsetX, dropShadowOffsetY)
                            shader.setFloatUniform("uPixelSize", dropShadowPixelSizeX, dropShadowPixelSizeY)
                            shader.setIntUniform("shadowOnly", if (dropShadowOnly) 1 else 0)
                            shader.setFloatUniform("blur", dropShadowBlur)
                            shader.setIntUniform("quality", dropShadowQuality)

                            node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))

                            targetCanvas.save()
                            targetCanvas.translate(drawTranslateX, drawTranslateY)
                            targetCanvas.drawRenderNode(node)
                            targetCanvas.restore()
                            useRenderEffect = true
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }
                    if (!useRenderEffect) {
                        drawInner(targetCanvas)
                    }
                }
                TextEffectType.NEON -> {
                    var useRenderEffect = false
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                        try {
                            val node = android.graphics.RenderNode("NeonGlowNode")
                            node.setPosition(0, 0, nodeW, nodeH)

                            val recordingCanvas = node.beginRecording()
                            recordingCanvas.translate(recordTranslateX, recordTranslateY)
                            drawInner(recordingCanvas)
                            node.endRecording()

                            val shader = android.graphics.RuntimeShader(TextLayer.NEON_GLOW_SHADER)
                            shader.setFloatUniform("outerStrength", neonOuterStrength)
                            shader.setFloatUniform("innerStrength", neonInnerStrength)
                            val r = Color.red(neonColor) / 255f
                            val g = Color.green(neonColor) / 255f
                            val b = Color.blue(neonColor) / 255f
                            val a = Color.alpha(neonColor) / 255f
                            shader.setFloatUniform("glowColor", r, g, b, a)
                            shader.setFloatUniform("glowDistance", neonRadius.coerceAtLeast(1f))
                            shader.setFloatUniform("quality", neonQuality.coerceIn(0.01f, 1.0f))
                            shader.setIntUniform("knockout", if (neonKnockout) 1 else 0)
                            shader.setFloatUniform("alpha", neonAlpha)

                            node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))
                            targetCanvas.save()
                            targetCanvas.translate(drawTranslateX, drawTranslateY)
                            targetCanvas.drawRenderNode(node)
                            targetCanvas.restore()
                            useRenderEffect = true
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }

                    if (!useRenderEffect) {
                        val prevSilhouette = silhouetteColor
                        silhouetteColor = if (neonColor != Color.CYAN) neonColor else color
                        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { maskFilter = BlurMaskFilter(neonRadius.coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL) }
                        targetCanvas.saveLayer(null, p)
                        drawInner(targetCanvas)
                        targetCanvas.restore()
                        silhouetteColor = prevSilhouette
                        drawInner(targetCanvas)
                    }
                }
                TextEffectType.LONG_SHADOW -> {
                    val prevSilhouette = silhouetteColor
                    silhouetteColor = longShadowColor
                    val shadowLen = longShadowLength.toInt().coerceAtLeast(1)
                    val rad = Math.toRadians(longShadowAngle.toDouble())
                    val xStep = cos(rad).toFloat()
                    val yStep = sin(rad).toFloat()
                    for (i in 1..shadowLen) {
                        targetCanvas.save(); targetCanvas.translate(i * xStep, i * yStep); drawInner(targetCanvas); targetCanvas.restore()
                    }
                    silhouetteColor = prevSilhouette
                    drawInner(targetCanvas)
                }
                TextEffectType.GAUSSIAN_BLUR -> {
                    if (isGradientBlur) {
                        val maxBlur = maxOf(blurLeft, blurRight)
                        if (maxBlur <= 0.1f) {
                            drawInner(targetCanvas)
                        } else {
                            val centerX = if (hasBounds) bounds!!.width() / 2f else pad + w / 2f
                            val centerY = if (hasBounds) bounds!!.height() / 2f else pad + h / 2f
                            val halfW = (if (hasBounds) (bounds!!.width() - 2f * (pad + 50f)) / 2f else w / 2f).coerceAtLeast(1f)
                            val halfH = (if (hasBounds) (bounds!!.height() - 2f * (pad + 50f)) / 2f else h / 2f).coerceAtLeast(1f)
                            val angleRad = Math.toRadians(blurAngle.toDouble())
                            val cos = Math.cos(angleRad).toFloat()
                            val sin = Math.sin(angleRad).toFloat()
                            val halfLen = (halfW * Math.abs(cos) + halfH * Math.abs(sin)).coerceAtLeast(1f)

                            var useRenderEffect = false
                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                                try {
                                    val node = android.graphics.RenderNode("GradientBlurNode")
                                    node.setPosition(0, 0, nodeW, nodeH)
                                    val rc = node.beginRecording(); rc.translate(recordTranslateX, recordTranslateY); drawInner(rc); node.endRecording()

                                    val hShader = android.graphics.RuntimeShader(TextLayer.GRADIENT_BLUR_SHADER).apply {
                                        setFloatUniform("size", nodeW.toFloat(), nodeH.toFloat())
                                        setFloatUniform("center", centerX, centerY)
                                        setFloatUniform("dir", cos, sin)
                                        setFloatUniform("halfLen", halfLen)
                                        setFloatUniform("blurLeft", blurLeft)
                                        setFloatUniform("blurRight", blurRight)
                                        setFloatUniform("axis", 1f, 0f)
                                    }
                                    val vShader = android.graphics.RuntimeShader(TextLayer.GRADIENT_BLUR_SHADER).apply {
                                        setFloatUniform("size", nodeW.toFloat(), nodeH.toFloat())
                                        setFloatUniform("center", centerX, centerY)
                                        setFloatUniform("dir", cos, sin)
                                        setFloatUniform("halfLen", halfLen)
                                        setFloatUniform("blurLeft", blurLeft)
                                        setFloatUniform("blurRight", blurRight)
                                        setFloatUniform("axis", 0f, 1f)
                                    }

                                    val hEffect = android.graphics.RenderEffect.createRuntimeShaderEffect(hShader, "content")
                                    val vEffect = android.graphics.RenderEffect.createRuntimeShaderEffect(vShader, "content")
                                    node.setRenderEffect(android.graphics.RenderEffect.createChainEffect(vEffect, hEffect))
                                    targetCanvas.save(); targetCanvas.translate(drawTranslateX, drawTranslateY); targetCanvas.drawRenderNode(node); targetCanvas.restore()
                                    useRenderEffect = true
                                } catch (e: Exception) {}
                            }
                            if (!useRenderEffect) {
                                val minBlur = minOf(blurLeft, blurRight)
                                if (Math.abs(blurLeft - blurRight) < 0.5f) {
                                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { maskFilter = BlurMaskFilter(maxBlur.coerceAtLeast(0.1f), BlurMaskFilter.Blur.NORMAL) }
                                    targetCanvas.saveLayer(null, p)
                                    drawInner(targetCanvas)
                                    targetCanvas.restore()
                                } else {
                                    if (minBlur > 0.1f) {
                                        val pMin = Paint(Paint.ANTI_ALIAS_FLAG).apply { maskFilter = BlurMaskFilter(minBlur.coerceAtLeast(0.1f), BlurMaskFilter.Blur.NORMAL) }
                                        targetCanvas.saveLayer(null, pMin)
                                        drawInner(targetCanvas)
                                        targetCanvas.restore()
                                    } else {
                                        drawInner(targetCanvas)
                                    }

                                    val tcx = centerX + drawTranslateX
                                    val tcy = centerY + drawTranslateY
                                    val layerSave = targetCanvas.saveLayer(null, null)
                                    val pMax = Paint(Paint.ANTI_ALIAS_FLAG).apply { maskFilter = BlurMaskFilter(maxBlur.coerceAtLeast(0.1f), BlurMaskFilter.Blur.NORMAL) }
                                    targetCanvas.saveLayer(null, pMax)
                                    drawInner(targetCanvas)
                                    targetCanvas.restore()

                                    val startAlphaColor = if (blurLeft <= blurRight) Color.TRANSPARENT else Color.BLACK
                                    val endAlphaColor = if (blurLeft <= blurRight) Color.BLACK else Color.TRANSPARENT
                                    val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                                        shader = LinearGradient(
                                            tcx - halfLen * cos, tcy - halfLen * sin,
                                            tcx + halfLen * cos, tcy + halfLen * sin,
                                            startAlphaColor, endAlphaColor,
                                            Shader.TileMode.CLAMP
                                        )
                                    }
                                    val maxDim = Math.max(nodeW, nodeH).toFloat() * 2f
                                    targetCanvas.drawRect(tcx - maxDim, tcy - maxDim, tcx + maxDim, tcy + maxDim, maskPaint)
                                    targetCanvas.restoreToCount(layerSave)
                                }
                            }
                        }
                    } else {
                        var useRenderEffect = false
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S && targetCanvas.isHardwareAccelerated) {
                            try {
                                val node = android.graphics.RenderNode("GaussianBlurNode")
                                node.setPosition(0, 0, nodeW, nodeH)
                                val rc = node.beginRecording(); rc.translate(recordTranslateX, recordTranslateY); drawInner(rc); node.endRecording()
                                val r = blurRadius.coerceAtLeast(0.1f)
                                node.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP))
                                targetCanvas.save(); targetCanvas.translate(drawTranslateX, drawTranslateY); targetCanvas.drawRenderNode(node); targetCanvas.restore()
                                useRenderEffect = true
                            } catch (e: Exception) {}
                        }
                        if (!useRenderEffect) {
                             val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { if (blurRadius > 0) maskFilter = BlurMaskFilter(blurRadius.coerceAtLeast(0.1f), BlurMaskFilter.Blur.NORMAL) }
                             targetCanvas.saveLayer(null, p)
                             drawInner(targetCanvas)
                             targetCanvas.restore()
                        }
                    }
                }
                TextEffectType.FIERY -> {
                    var useRenderEffect = false
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                        try {
                            val node = android.graphics.RenderNode("FieryNode")
                            node.setPosition(0, 0, nodeW, nodeH)
                            val rc = node.beginRecording(); rc.translate(recordTranslateX, recordTranslateY); drawInner(rc); node.endRecording()
                            val shader = android.graphics.RuntimeShader(TextLayer.FIERY_SHADER)
                            val staticTime = (effectSeed % 100000) / 1000f
                            shader.setFloatUniform("time", staticTime)
                            shader.setFloatUniform("intensity", fieryIntensity)
                            shader.setFloatUniform("color", Color.red(fieryColor)/255f, Color.green(fieryColor)/255f, Color.blue(fieryColor)/255f)

                            targetCanvas.save()
                            targetCanvas.translate(drawTranslateX, drawTranslateY)
                            shader.setFloatUniform("offsetX", 0f)
                            shader.setFloatUniform("offsetY", 0f)

                            node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))
                            targetCanvas.drawRenderNode(node)
                            targetCanvas.restore()
                            useRenderEffect = true
                        } catch (e: Exception) {}
                    }
                    if (!useRenderEffect) drawInner(targetCanvas)
                }
                TextEffectType.WAVY -> {
                    var useRenderEffect = false
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                        try {
                            val node = android.graphics.RenderNode("WavyNode")
                            node.setPosition(0, 0, nodeW, nodeH)
                            val rc = node.beginRecording(); rc.translate(recordTranslateX, recordTranslateY); drawInner(rc); node.endRecording()
                            val shader = android.graphics.RuntimeShader(TextLayer.WAVY_SHADER)
                            val staticTime = (effectSeed % 100000) / 1000f
                            shader.setFloatUniform("time", staticTime)
                            shader.setFloatUniform("intensity", wavyIntensity); shader.setFloatUniform("frequency", wavyFrequency)

                            targetCanvas.save()
                            targetCanvas.translate(drawTranslateX, drawTranslateY)
                            shader.setFloatUniform("offsetY", 0f)

                            node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))
                            targetCanvas.drawRenderNode(node)
                            targetCanvas.restore()
                            useRenderEffect = true
                        } catch (e: Exception) {}
                    }
                    if (!useRenderEffect) drawInner(targetCanvas)
                }
                TextEffectType.PARTICLE_DISSOLVE -> {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                        try {
                            val node = android.graphics.RenderNode("ParticleNode")
                            node.setPosition(0, 0, nodeW, nodeH)
                            val rc = node.beginRecording(); rc.translate(recordTranslateX, recordTranslateY); drawInner(rc); node.endRecording()
                            val shader = android.graphics.RuntimeShader(TextLayer.PARTICLE_SHADER)
                            shader.setFloatUniform("particleSize", particleSize); shader.setFloatUniform("spread", particleSpread); shader.setFloatUniform("seed", effectSeed.toFloat())
                            shader.setFloatUniform("angle", particleDissolveAngle); shader.setFloatUniform("size", nodeW.toFloat(), nodeH.toFloat())
                            node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))
                            targetCanvas.save(); targetCanvas.translate(drawTranslateX, drawTranslateY); targetCanvas.drawRenderNode(node); targetCanvas.restore()
                        } catch (e: Exception) {
                            drawDecaySoftware(targetCanvas, w, h, drawInner)
                        }
                    } else {
                        drawDecaySoftware(targetCanvas, w, h, drawInner)
                    }
                }
                TextEffectType.MOTION_BLUR -> {
                    var useRenderEffect = false
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                        try {
                            val node = android.graphics.RenderNode("MotionBlurNode")
                            node.setPosition(0, 0, nodeW, nodeH)
                            val rc = node.beginRecording(); rc.translate(recordTranslateX, recordTranslateY); drawInner(rc); node.endRecording()
                            val shaderStr = if (motionBlurShaderVersion == 1) TextLayer.MOTION_BLUR_SHADER_V1 else TextLayer.MOTION_BLUR_SHADER
                            val shader = android.graphics.RuntimeShader(shaderStr)
                            shader.setFloatUniform("uVelocity", motionBlurVelocityX, motionBlurVelocityY)
                            shader.setIntUniform("uKernelSize", motionBlurKernelSize)
                            shader.setFloatUniform("uOffset", motionBlurOffset)
                            if (motionBlurShaderVersion != 1) {
                                shader.setIntUniform("uWeightMode", motionBlurWeightMode)
                            }
                            node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))
                            targetCanvas.save(); targetCanvas.translate(drawTranslateX, drawTranslateY); targetCanvas.drawRenderNode(node); targetCanvas.restore()
                            useRenderEffect = true
                        } catch (e: Exception) {
                            android.util.Log.w("ShapeLayer", "Motion blur shader failed, falling back to software blur", e)
                        }
                    }
                    if (!useRenderEffect) drawInner(targetCanvas)
                }
                TextEffectType.RADIAL_BLUR -> {
                    var useRenderEffect = false
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                        try {
                            val node = android.graphics.RenderNode("RadialBlurNode")
                            node.setPosition(0, 0, nodeW, nodeH)
                            val rc = node.beginRecording(); rc.translate(recordTranslateX, recordTranslateY); drawInner(rc); node.endRecording()
                            val shader = android.graphics.RuntimeShader(TextLayer.RADIAL_BLUR_SHADER)
                            val centerX = (if (hasBounds) nodeW.toFloat() else (w + pad * 2)) * radialBlurCenterX
                            val centerY = (if (hasBounds) nodeH.toFloat() else (h + pad * 2)) * radialBlurCenterY
                            shader.setFloatUniform("center", centerX, centerY); shader.setFloatUniform("innerRadius", radialBlurInnerRadius)
                            shader.setFloatUniform("motionStrength", radialBlurMotionStrength); shader.setFloatUniform("size", nodeW.toFloat(), nodeH.toFloat())
                            node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))
                            targetCanvas.save(); targetCanvas.translate(drawTranslateX, drawTranslateY); targetCanvas.drawRenderNode(node); targetCanvas.restore()
                            useRenderEffect = true
                        } catch (e: Exception) {}
                    }
                    if (!useRenderEffect) drawInner(targetCanvas)
                }
                TextEffectType.HALFTONE -> {
                    var useRenderEffect = false
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                        try {
                            val node = android.graphics.RenderNode("HalftoneNode")
                            node.setPosition(0, 0, nodeW, nodeH)

                            val recordingCanvas = node.beginRecording()
                            recordingCanvas.translate(recordTranslateX, recordTranslateY)
                            drawInner(recordingCanvas)
                            node.endRecording()

                            val shader = android.graphics.RuntimeShader(TextLayer.HALFTONE_SHADER)
                            shader.setFloatUniform("threshold", halftoneThreshold)
                            val r = Color.red(halftoneDotColor) / 255f
                            val g = Color.green(halftoneDotColor) / 255f
                            val b = Color.blue(halftoneDotColor) / 255f
                            shader.setFloatUniform("dotColor", r, g, b)
                            shader.setFloatUniform("halftoneType", if (halftoneType == "OUTER") 1f else 0f)
                            shader.setFloatUniform("alpha", halftoneAlpha)
                            shader.setFloatUniform("range", halftoneRange)
                            shader.setFloatUniform("density", halftoneDensity.coerceAtLeast(1f))
                            shader.setFloatUniform("fadingIntensity", halftoneFadingIntensity)
                            val shapeVal = when (halftoneShape) {
                                "SQUARE" -> 1f
                                "LINE" -> 2f
                                else -> 0f // "DOT"
                            }
                            shader.setFloatUniform("shapeType", shapeVal)

                            node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))
                            targetCanvas.save()
                            targetCanvas.translate(drawTranslateX, drawTranslateY)
                            targetCanvas.drawRenderNode(node)
                            targetCanvas.restore()
                            useRenderEffect = true
                        } catch (e: Exception) {}
                    }

                    if (!useRenderEffect) {
                        val bmpW = nodeW
                        val bmpH = nodeH
                        if (bmpW > 0 && bmpH > 0) {
                            val srcBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                            val srcCanvas = Canvas(srcBmp)
                            srcCanvas.translate(recordTranslateX, recordTranslateY)
                            drawInner(srcCanvas)

                            val outBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                            val pixels = IntArray(bmpW * bmpH)
                            srcBmp.getPixels(pixels, 0, bmpW, 0, 0, bmpW, bmpH)
                            val outPixels = IntArray(bmpW * bmpH)

                            val gridSpacing = Math.max(1f, 100f / halftoneDensity)
                            val threshold = halftoneThreshold
                            val r = Color.red(halftoneDotColor)
                            val g = Color.green(halftoneDotColor)
                            val b = Color.blue(halftoneDotColor)

                            for (y in 0 until bmpH) {
                                for (x in 0 until bmpW) {
                                    val cellX = Math.floor(x / gridSpacing.toDouble()).toFloat()
                                    val cellY = Math.floor(y / gridSpacing.toDouble()).toFloat()
                                    val centerX = (cellX + 0.5f) * gridSpacing
                                    val centerY = (cellY + 0.5f) * gridSpacing
                                    val dist = Math.hypot((x - centerX).toDouble(), (y - centerY).toDouble()).toFloat()

                                    val originalPixel = pixels[y * bmpW + x]
                                    val originalAlpha = (originalPixel ushr 24) / 255f

                                    if (halftoneType == "INNER") {
                                        if (originalAlpha == 0f) continue
                                        val radius = gridSpacing * 0.5f * threshold * originalAlpha
                                        val shapeCoverage = when (halftoneShape) {
                                            "SQUARE" -> {
                                                val sqDist = Math.max(Math.abs(x - centerX), Math.abs(y - centerY))
                                                (radius - sqDist + 0.5f).coerceIn(0f, 1f)
                                            }
                                            "LINE" -> {
                                                val lineDist = Math.abs((x - centerX) - (y - centerY)) * 0.707106f
                                                (radius - lineDist + 0.5f).coerceIn(0f, 1f)
                                            }
                                            else -> { // "DOT"
                                                (radius - dist + 0.5f).coerceIn(0f, 1f)
                                            }
                                        }
                                        if (shapeCoverage > 0f) {
                                            val dotA = (halftoneAlpha * originalAlpha * shapeCoverage).coerceIn(0f, 1f)
                                            val origR = Color.red(originalPixel)
                                            val origG = Color.green(originalPixel)
                                            val origB = Color.blue(originalPixel)

                                            val blendedR = (origR * (1f - dotA) + r * dotA).toInt().coerceIn(0, 255)
                                            val blendedG = (origG * (1f - dotA) + g * dotA).toInt().coerceIn(0, 255)
                                            val blendedB = (origB * (1f - dotA) + b * dotA).toInt().coerceIn(0, 255)
                                            val outA = (originalAlpha * 255f).toInt().coerceIn(0, 255)

                                            outPixels[y * bmpW + x] = (outA shl 24) or (blendedR shl 16) or (blendedG shl 8) or blendedB
                                        } else {
                                            outPixels[y * bmpW + x] = originalPixel
                                        }
                                    } else { // "OUTER"
                                        val range = halftoneRange
                                        if (range <= 0f) {
                                            outPixels[y * bmpW + x] = originalPixel
                                            continue
                                        }

                                        // Find nearest shape pixel using a multi-directional search in 12 directions, 3 steps each
                                        var minDist = range
                                        val dirSteps = 12
                                        val stepCount = 3
                                        for (d in 0 until dirSteps) {
                                            val angle = d * (2.0 * Math.PI / dirSteps)
                                            val cosA = Math.cos(angle)
                                            val sinA = Math.sin(angle)
                                            for (s in 1..stepCount) {
                                                val stepDist = (s.toFloat() / stepCount) * range
                                                val sx = Math.round(x - cosA * stepDist).toInt()
                                                val sy = Math.round(y - sinA * stepDist).toInt()
                                                if (sx in 0 until bmpW && sy in 0 until bmpH) {
                                                    val samplePixel = pixels[sy * bmpW + sx]
                                                    val sampleAlpha = (samplePixel ushr 24) / 255f
                                                    if (sampleAlpha >= 0.5f) {
                                                        if (stepDist < minDist) {
                                                            minDist = stepDist
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        if (minDist < range) {
                                            val closeness = 1f - (minDist / range)
                                            val fadeWeight = if (halftoneFadingIntensity > 0f) {
                                                Math.pow(closeness.toDouble(), halftoneFadingIntensity.toDouble()).toFloat()
                                            } else {
                                                1f
                                            }

                                            val radius = gridSpacing * 0.5f * threshold * fadeWeight
                                            val shapeCoverage = when (halftoneShape) {
                                                "SQUARE" -> {
                                                    val sqDist = Math.max(Math.abs(x - centerX), Math.abs(y - centerY))
                                                    (radius - sqDist + 0.5f).coerceIn(0f, 1f)
                                                }
                                                "LINE" -> {
                                                    val lineDist = Math.abs((x - centerX) - (y - centerY)) * 0.707106f
                                                    (radius - lineDist + 0.5f).coerceIn(0f, 1f)
                                                }
                                                else -> { // "DOT"
                                                    (radius - dist + 0.5f).coerceIn(0f, 1f)
                                                }
                                            }

                                            if (shapeCoverage > 0f) {
                                                val shadowAlpha = (halftoneAlpha * fadeWeight * shapeCoverage).coerceIn(0f, 1f)
                                                // Blend original text on top of halftone shadow
                                                val outA = (shadowAlpha + originalAlpha * (1f - shadowAlpha)).coerceIn(0f, 1f)
                                                if (outA > 0f) {
                                                    // Blend color: original color on top of shadow color
                                                    val origR = Color.red(originalPixel)
                                                    val origG = Color.green(originalPixel)
                                                    val origB = Color.blue(originalPixel)

                                                    val blendedR = (origR * originalAlpha + r * shadowAlpha * (1f - originalAlpha)) / outA
                                                    val blendedG = (origG * originalAlpha + g * shadowAlpha * (1f - originalAlpha)) / outA
                                                    val blendedB = (origB * originalAlpha + b * shadowAlpha * (1f - originalAlpha)) / outA

                                                    outPixels[y * bmpW + x] = ((outA * 255f).toInt() shl 24) or
                                                            (blendedR.toInt().coerceIn(0, 255) shl 16) or
                                                            (blendedG.toInt().coerceIn(0, 255) shl 8) or
                                                            blendedB.toInt().coerceIn(0, 255)
                                                }
                                            } else {
                                                // No shadow pixel, just use original
                                                outPixels[y * bmpW + x] = originalPixel
                                            }
                                        } else {
                                            outPixels[y * bmpW + x] = originalPixel
                                        }
                                    }
                                }
                            }

                            outBmp.setPixels(outPixels, 0, bmpW, 0, 0, bmpW, bmpH)
                            targetCanvas.save()
                            targetCanvas.translate(drawTranslateX, drawTranslateY)
                            targetCanvas.drawBitmap(outBmp, 0f, 0f, null)
                            targetCanvas.restore()
                            srcBmp.recycle()
                            outBmp.recycle()
                        }
                    }
                }
                TextEffectType.TEXT_DECAY -> {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                        try {
                            val node = android.graphics.RenderNode("DecayNode")
                            node.setPosition(0, 0, nodeW, nodeH)
                            val rc = node.beginRecording(); rc.translate(recordTranslateX, recordTranslateY); drawInner(rc); node.endRecording()
                            val shader = android.graphics.RuntimeShader(TextLayer.TEXT_DECAY_SHADER)
                            shader.setFloatUniform("intensity", decayIntensity)
                            shader.setFloatUniform("fadingLevel", decayFadingLevel)
                            shader.setFloatUniform("seed", (decaySeed % 10000).toFloat())
                            shader.setFloatUniform("size", w, h)
                            node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))
                            targetCanvas.save(); targetCanvas.translate(drawTranslateX, drawTranslateY); targetCanvas.drawRenderNode(node); targetCanvas.restore()
                        } catch (e: Exception) { drawInner(targetCanvas) }
                    } else drawInner(targetCanvas)
                }
                TextEffectType.WOOD_SCRATCH -> {
                    var useRenderEffect = false
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                        try {
                            val node = android.graphics.RenderNode("WoodScratchNode")
                            node.setPosition(0, 0, nodeW, nodeH)
                            val rc = node.beginRecording(); rc.translate(recordTranslateX, recordTranslateY); drawInner(rc); node.endRecording()
                            val shader = android.graphics.RuntimeShader(TextLayer.WOOD_SCRATCH_SHADER)
                            shader.setFloatUniform("intensity", woodScratchIntensity)
                            shader.setFloatUniform("seed", (woodScratchSeed % 10000).toFloat())
                            shader.setFloatUniform("scratchColor",
                                Color.red(woodScratchColor) / 255f,
                                Color.green(woodScratchColor) / 255f,
                                Color.blue(woodScratchColor) / 255f,
                                Color.alpha(woodScratchColor) / 255f
                            )
                            node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))
                            targetCanvas.save(); targetCanvas.translate(drawTranslateX, drawTranslateY); targetCanvas.drawRenderNode(node); targetCanvas.restore()
                            useRenderEffect = true
                        } catch (e: Exception) {}
                    }
                    if (!useRenderEffect) {
                        TextLayer.drawWoodScratchSoftware(
                            targetCanvas, w, h, calculatePadding(),
                            woodScratchIntensity, woodScratchSeed, woodScratchColor, drawInner
                        )
                    }
                }
                TextEffectType.TWIST -> {
                    var useRenderEffect = false
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                        try {
                            val node = android.graphics.RenderNode("TwistNode")
                            node.setPosition(0, 0, nodeW, nodeH)

                            val recordingCanvas = node.beginRecording()
                            recordingCanvas.translate(recordTranslateX, recordTranslateY)
                            drawInner(recordingCanvas)
                            node.endRecording()

                            val shader = android.graphics.RuntimeShader(TextLayer.TWIST_SHADER)
                            val cx = (if (hasBounds) nodeW / 2f else w / 2f + pad) + twistOffsetX
                            val cy = (if (hasBounds) nodeH / 2f else h / 2f + pad) + twistOffsetY
                            shader.setFloatUniform("offset", cx, cy)
                            shader.setFloatUniform("radius", twistRadius)
                            shader.setFloatUniform("angle", twistAngle)

                            node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))
                            targetCanvas.save()
                            targetCanvas.translate(drawTranslateX, drawTranslateY)
                            targetCanvas.drawRenderNode(node)
                            targetCanvas.restore()
                            useRenderEffect = true
                        } catch (e: Exception) {}
                    }
                    if (!useRenderEffect) {
                        drawInner(targetCanvas)
                    }
                }
                TextEffectType.BULGE_PINCH -> {
                    var useRenderEffect = false
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                        try {
                            val node = android.graphics.RenderNode("BulgePinchNode")
                            node.setPosition(0, 0, nodeW, nodeH)

                            val recordingCanvas = node.beginRecording()
                            recordingCanvas.translate(recordTranslateX, recordTranslateY)
                            drawInner(recordingCanvas)
                            node.endRecording()

                            val shader = android.graphics.RuntimeShader(TextLayer.BULGE_PINCH_SHADER)
                            val cx = (if (hasBounds) nodeW.toFloat() else (w + pad * 2)) * bulgeCenterX
                            val cy = (if (hasBounds) nodeH.toFloat() else (h + pad * 2)) * bulgeCenterY
                            shader.setFloatUniform("center", cx, cy)
                            shader.setFloatUniform("radius", bulgeRadius)
                            shader.setFloatUniform("strength", bulgeStrength)

                            node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))
                            targetCanvas.save()
                            targetCanvas.translate(drawTranslateX, drawTranslateY)
                            targetCanvas.drawRenderNode(node)
                            targetCanvas.restore()
                            useRenderEffect = true
                        } catch (e: Exception) {}
                    }
                    if (!useRenderEffect) {
                        drawInner(targetCanvas)
                    }
                }
                TextEffectType.REFLECTION -> {
                    var useRenderEffect = false
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                        try {
                            val node = android.graphics.RenderNode("ReflectionNode")
                            node.setPosition(0, 0, nodeW, nodeH)

                            val recordingCanvas = node.beginRecording()
                            recordingCanvas.translate(recordTranslateX, recordTranslateY)
                            drawInner(recordingCanvas)
                            node.endRecording()

                            val shader = android.graphics.RuntimeShader(TextLayer.REFLECTION_SHADER)
                            shader.setFloatUniform("size", nodeW.toFloat(), nodeH.toFloat())
                            shader.setFloatUniform("mirror", if (reflectionMirror) 1.0f else 0.0f)
                            shader.setFloatUniform("boundary", reflectionBoundary)
                            shader.setFloatUniform("amplitude", reflectionAmplitudeStart, reflectionAmplitudeEnd)
                            shader.setFloatUniform("waveLength", reflectionWavelengthStart, reflectionWavelengthEnd)
                            shader.setFloatUniform("alpha", reflectionAlphaStart, reflectionAlphaEnd)
                            shader.setFloatUniform("time", reflectionTime)
                            shader.setFloatUniform("blur", reflectionBlur)

                            node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))
                            targetCanvas.save()
                            targetCanvas.translate(drawTranslateX, drawTranslateY)
                            targetCanvas.drawRenderNode(node)
                            targetCanvas.restore()
                            useRenderEffect = true
                        } catch (e: Exception) {}
                    }
                    if (!useRenderEffect) {
                        drawInner(targetCanvas)
                    }
                }
                TextEffectType.ZOOM_BLUR -> {
                    var useRenderEffect = false
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                        try {
                            val node = android.graphics.RenderNode("ZoomBlurNode")
                            node.setPosition(0, 0, nodeW, nodeH)

                            val recordingCanvas = node.beginRecording()
                            recordingCanvas.translate(recordTranslateX, recordTranslateY)
                            drawInner(recordingCanvas)
                            node.endRecording()

                            val shader = android.graphics.RuntimeShader(TextLayer.ZOOM_BLUR_SHADER)
                            val cx = (if (hasBounds) nodeW.toFloat() else (w + pad * 2)) * zoomBlurCenterX
                            val cy = (if (hasBounds) nodeH.toFloat() else (h + pad * 2)) * zoomBlurCenterY
                            shader.setFloatUniform("center", cx, cy)
                            shader.setFloatUniform("strength", zoomBlurStrength)
                            shader.setFloatUniform("innerRadius", zoomBlurInnerRadius)
                            shader.setFloatUniform("radius", zoomBlurRadius)

                            node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))
                            targetCanvas.save()
                            targetCanvas.translate(drawTranslateX, drawTranslateY)
                            targetCanvas.drawRenderNode(node)
                            targetCanvas.restore()
                            useRenderEffect = true
                        } catch (e: Exception) {}
                    }
                    if (!useRenderEffect) {
                        drawInner(targetCanvas)
                    }
                }
                TextEffectType.TEXT_TAIL -> {
                    drawInner(targetCanvas)
                }
                TextEffectType.SPEED_LINE, TextEffectType.NOISE -> {
                    drawInner(targetCanvas)
                }
                else -> drawInner(targetCanvas)
             }
    }

    private fun drawDecaySoftware(targetCanvas: Canvas, w: Float, h: Float, drawInner: (Canvas) -> Unit) {
        val pad = calculatePadding()
        val bmpW = ceil(w + pad * 2).toInt()
        val bmpH = ceil(h + pad * 2).toInt()
        if (bmpW <= 0 || bmpH <= 0) { drawInner(targetCanvas); return }

        val srcBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val srcCanvas = Canvas(srcBmp); srcCanvas.translate(pad, pad); drawInner(srcCanvas)

        val random = Random(effectSeed)
        fun generateNoise(scale: Float): Bitmap {
            val nW = (bmpW * scale).toInt().coerceAtLeast(1)
            val nH = (bmpH * scale).toInt().coerceAtLeast(1)
            val b = Bitmap.createBitmap(nW, nH, Bitmap.Config.ARGB_8888)
            for (y in 0 until nH) for (x in 0 until nW) {
                val n = random.nextInt(256); b.setPixel(x, y, Color.rgb(n, n, n))
            }
            val s = Bitmap.createScaledBitmap(b, bmpW, bmpH, true); b.recycle(); return s
        }

        val noise1 = generateNoise(0.1f); val noise2 = generateNoise(0.2f); val noise3 = generateNoise(0.4f)
        val pixels = IntArray(bmpW * bmpH); val n1 = IntArray(bmpW * bmpH); val n2 = IntArray(bmpW * bmpH); val n3 = IntArray(bmpW * bmpH)

        srcBmp.getPixels(pixels, 0, bmpW, 0, 0, bmpW, bmpH)
        noise1.getPixels(n1, 0, bmpW, 0, 0, bmpW, bmpH); noise2.getPixels(n2, 0, bmpW, 0, 0, bmpW, bmpH); noise3.getPixels(n3, 0, bmpW, 0, 0, bmpW, bmpH)

        val threshold = 1.1f - (decayIntensity * 1.1f)
        val softness = decayFadingLevel * 0.4f + 0.01f

        fun smoothstep(e0: Float, e1: Float, x: Float): Float {
            val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        for (i in pixels.indices) {
            val color = pixels[i]; val alpha = Color.alpha(color) / 255f
            if (alpha <= 0f) continue
            var n = (Color.red(n1[i]) / 255f); n += (Color.red(n2[i]) / 255f) * 0.5f; n += (Color.red(n3[i]) / 255f) * 0.25f; n /= 1.75f
            val valCombined = n + (1.0f - alpha) * 0.5f
            val mask = smoothstep(threshold - softness, threshold + softness, valCombined)
            pixels[i] = (color and 0x00FFFFFF) or ((alpha * (1.0f - mask) * 255f).toInt().coerceIn(0, 255) shl 24)
        }
        srcBmp.setPixels(pixels, 0, bmpW, 0, 0, bmpW, bmpH)
        targetCanvas.save(); targetCanvas.translate(-pad, -pad); targetCanvas.drawBitmap(srcBmp, 0f, 0f, null); targetCanvas.restore()
        srcBmp.recycle(); noise1.recycle(); noise2.recycle(); noise3.recycle()
    }

    private fun renderSvgManipulated(canvas: Canvas, fill: Int?, stroke: Int?, strokeW: Float = 0f, fillShader: Shader? = null, strokeShader: Shader? = null, viewScale: Float = 1.0f) {
        if (svgString == null) return

        var manipulated = svgString!!

        val isSilhouetteOrShadow = (silhouetteColor != null) || isDrawingShadowPass
        val targetColor = silhouetteColor ?: fill ?: stroke ?: Color.WHITE
        val shadowHex = String.format("#%06X", 0xFFFFFF and targetColor)

        if (isSmartShape) {
            val isLayerStrokePass = (fill == null && stroke != null)
            if (isLayerStrokePass) {
                // Layer stroke pass (1st, 2nd, 3rd layer strokes): draw stroke outlines only
                val strokeHex = String.format("#%06X", 0xFFFFFF and (stroke ?: Color.WHITE))
                val sw = strokeW
                val tags = listOf("<path", "<circle", "<ellipse", "<rect", "<polygon")

                for (tag in tags) {
                    val pattern = Regex("($tag)(\\s+[^>]*?)(\\s*/?>)")
                    manipulated = pattern.replace(manipulated) { match ->
                        val tagStart = match.groupValues[1]
                        var attrs = match.groupValues[2]
                        val tagEnd = match.groupValues[3]

                        val swMatch = Regex("stroke-width=(?:'([^']*)'|\"([^\"]*)\")").find(attrs)
                        val origSwStr = swMatch?.groupValues?.get(1)?.ifEmpty { null }
                            ?: swMatch?.groupValues?.get(2)?.ifEmpty { null }
                        val origSw = origSwStr?.toFloatOrNull() ?: 0f
                        val effectiveSw = origSw + sw

                        // Strip existing fill/stroke attributes
                        attrs = attrs.replace(Regex("\\s+fill=((\"[^\"]*\")|('[^']*'))"), "")
                        attrs = attrs.replace(Regex("\\s+fill-opacity=((\"[^\"]*\")|('[^']*'))"), "")
                        attrs = attrs.replace(Regex("\\s+stroke=((\"[^\"]*\")|('[^']*'))"), "")
                        attrs = attrs.replace(Regex("\\s+stroke-width=((\"[^\"]*\")|('[^']*'))"), "")
                        attrs = attrs.replace(Regex("\\s+stroke-opacity=((\"[^\"]*\")|('[^']*'))"), "")
                        attrs = attrs.replace(Regex("\\s+stroke-linejoin=((\"[^\"]*\")|('[^']*'))"), "")
                        attrs = attrs.replace(Regex("\\s+stroke-linecap=((\"[^\"]*\")|('[^']*'))"), "")

                        "$tagStart$attrs fill='none' stroke='$strokeHex' stroke-width='$effectiveSw' stroke-linejoin='round' stroke-linecap='round'$tagEnd"
                    }
                }
            } else if (isSilhouetteOrShadow) {
                // Shadow, motion shadow, long shadow, or neon silhouette pass
                val includeEmbeddedStrokes = if (isDrawingShadowPass) isDropShadowIncludeStroke else true
                val tags = listOf("<path", "<circle", "<ellipse", "<rect", "<polygon")
                for (tag in tags) {
                    val pattern = Regex("($tag)(\\s+[^>]*?)(\\s*/?>)")
                    manipulated = pattern.replace(manipulated) { match ->
                        val tagStart = match.groupValues[1]
                        var attrs = match.groupValues[2]
                        val tagEnd = match.groupValues[3]

                        val hasNonNoneFill = attrs.contains(Regex("fill=(?!'none'|\"none\")"))
                        val hasNonNoneStroke = attrs.contains(Regex("stroke=(?!'none'|\"none\")"))

                        if (hasNonNoneFill) {
                            attrs = attrs.replace(Regex("fill='[^']*'"), "fill='$shadowHex'")
                            attrs = attrs.replace(Regex("fill=\"[^\"]*\""), "fill=\"$shadowHex\"")
                        }

                        if (hasNonNoneStroke) {
                            if (includeEmbeddedStrokes) {
                                val effectiveStrokeColor = if (silhouetteColor != null) {
                                    silhouetteColor!!
                                } else {
                                    stroke ?: strokeColor
                                }
                                val strokeHexToUse = String.format("#%06X", 0xFFFFFF and effectiveStrokeColor)
                                attrs = attrs.replace(Regex("stroke='[^']*'"), "stroke='$strokeHexToUse'")
                                attrs = attrs.replace(Regex("stroke=\"[^\"]*\""), "stroke=\"$strokeHexToUse\"")
                                if (strokeW > 0f) {
                                    val swMatch = Regex("stroke-width=(?:'([^']*)'|\"([^\"]*)\")").find(attrs)
                                    val origSw = swMatch?.groupValues?.get(1)?.ifEmpty { null }
                                        ?: swMatch?.groupValues?.get(2)?.ifEmpty { null }
                                    val baseSw = origSw?.toFloatOrNull() ?: 1f
                                    val newSw = baseSw + strokeW
                                    if (swMatch != null) {
                                        attrs = attrs.replace(Regex("stroke-width='[^']*'"), "stroke-width='$newSw'")
                                        attrs = attrs.replace(Regex("stroke-width=\"[^\"]*\""), "stroke-width=\"$newSw\"")
                                    } else {
                                        attrs += " stroke-width='$newSw'"
                                    }
                                }
                            } else {
                                // Strip embedded strokes
                                attrs = attrs.replace(Regex("\\s+stroke=((\"[^\"]*\")|('[^']*'))"), " stroke='none'")
                                attrs = attrs.replace(Regex("\\s+stroke-width=((\"[^\"]*\")|('[^']*'))"), "")
                            }
                        }

                        // If element has no stroke (or stroke was stripped) and strokeW > 0f, add expanded stroke
                        if (strokeW > 0f && (!hasNonNoneStroke || !includeEmbeddedStrokes)) {
                            val strokeHexToUse = if (stroke != null) String.format("#%06X", 0xFFFFFF and stroke) else shadowHex
                            attrs += " stroke='$strokeHexToUse' stroke-width='$strokeW' stroke-linejoin='round' stroke-linecap='round'"
                        }

                        if (!attrs.contains("fill=") && !attrs.contains("stroke=")) {
                            attrs += " fill='$shadowHex'"
                        }
                        "$tagStart$attrs$tagEnd"
                    }
                }
            } else if (stroke == null && strokeShader == null) {
                // Base fill / render pass for Smart Shape
                if (fillShader != null || (isGradient && isGradientText)) {
                    // Layer-level fill shader or gradient override: replace fills
                    val hex = String.format("#%06X", 0xFFFFFF and (fill ?: Color.WHITE))
                    manipulated = manipulated.replace(Regex("fill='[^']*'"), "fill='$hex'")
                    manipulated = manipulated.replace(Regex("fill=\"[^\"]*\""), "fill=\"$hex\"")
                } else {
                    // Keep original SVG string intact (embedded colors, gradients, and strokes preserved!)
                }
            } else {
                // Layer stroke pass (1st, 2nd, 3rd layer strokes): draw stroke outlines only
                val strokeHex = String.format("#%06X", 0xFFFFFF and (stroke ?: Color.WHITE))
                val sw = strokeW
                val tags = listOf("<path", "<circle", "<ellipse", "<rect", "<polygon")

                for (tag in tags) {
                    val pattern = Regex("($tag)(\\s+[^>]*?)(\\s*/?>)")
                    manipulated = pattern.replace(manipulated) { match ->
                        val tagStart = match.groupValues[1]
                        var attrs = match.groupValues[2]
                        val tagEnd = match.groupValues[3]

                        val swMatch = Regex("stroke-width=(?:'([^']*)'|\"([^\"]*)\")").find(attrs)
                        val origSwStr = swMatch?.groupValues?.get(1)?.ifEmpty { null }
                            ?: swMatch?.groupValues?.get(2)?.ifEmpty { null }
                        val origSw = origSwStr?.toFloatOrNull() ?: 0f
                        val effectiveSw = origSw + sw

                        // Strip existing fill/stroke attributes
                        attrs = attrs.replace(Regex("\\s+fill=((\"[^\"]*\")|('[^']*'))"), "")
                        attrs = attrs.replace(Regex("\\s+fill-opacity=((\"[^\"]*\")|('[^']*'))"), "")
                        attrs = attrs.replace(Regex("\\s+stroke=((\"[^\"]*\")|('[^']*'))"), "")
                        attrs = attrs.replace(Regex("\\s+stroke-width=((\"[^\"]*\")|('[^']*'))"), "")
                        attrs = attrs.replace(Regex("\\s+stroke-opacity=((\"[^\"]*\")|('[^']*'))"), "")
                        attrs = attrs.replace(Regex("\\s+stroke-linejoin=((\"[^\"]*\")|('[^']*'))"), "")
                        attrs = attrs.replace(Regex("\\s+stroke-linecap=((\"[^\"]*\")|('[^']*'))"), "")

                        "$tagStart$attrs fill='none' stroke='$strokeHex' stroke-width='$effectiveSw' stroke-linejoin='round' stroke-linecap='round'$tagEnd"
                    }
                }
            }
        } else {
            // Simple regex-based manipulation for circle and path elements in assets
            if (fill != null || fillShader != null) {
                val hex = String.format("#%06X", 0xFFFFFF and (fill ?: Color.WHITE))
                manipulated = manipulated.replace(Regex("fill='[^']*'"), "fill='$hex'")
                manipulated = manipulated.replace(Regex("fill=\"[^\"]*\""), "fill=\"$hex\"")
            } else {
                manipulated = manipulated.replace(Regex("fill='[^']*'"), "fill='none'")
                manipulated = manipulated.replace(Regex("fill=\"[^\"]*\""), "fill=\"none\"")
            }

            if (stroke != null || strokeShader != null) {
                val hex = String.format("#%06X", 0xFFFFFF and (stroke ?: Color.WHITE))
                val sw = strokeW
                // Clean up any existing join/cap settings to enforce round joins/caps
                manipulated = manipulated.replace(Regex("stroke-linejoin='[^']*'"), "")
                manipulated = manipulated.replace(Regex("stroke-linejoin=\"[^\"]*\""), "")
                manipulated = manipulated.replace(Regex("stroke-linecap='[^']*'"), "")
                manipulated = manipulated.replace(Regex("stroke-linecap=\"[^\"]*\""), "")

                // Insert stroke attributes if not present, or replace
                if (!manipulated.contains("stroke=")) {
                     manipulated = manipulated.replace("<path ", "<path stroke='$hex' stroke-width='$sw' stroke-linejoin='round' stroke-linecap='round' ")
                     manipulated = manipulated.replace("<circle ", "<circle stroke='$hex' stroke-width='$sw' stroke-linejoin='round' stroke-linecap='round' ")
                     manipulated = manipulated.replace("<ellipse ", "<ellipse stroke='$hex' stroke-width='$sw' stroke-linejoin='round' stroke-linecap='round' ")
                     manipulated = manipulated.replace("<rect ", "<rect stroke='$hex' stroke-width='$sw' stroke-linejoin='round' stroke-linecap='round' ")
                     manipulated = manipulated.replace("<polygon ", "<polygon stroke='$hex' stroke-width='$sw' stroke-linejoin='round' stroke-linecap='round' ")
                } else {
                     manipulated = manipulated.replace(Regex("stroke='[^']*'"), "stroke='$hex'")
                     manipulated = manipulated.replace(Regex("stroke-width='[^']*'"), "stroke-width='$sw'")
                     // Enforce round join and cap on elements
                     manipulated = manipulated.replace("<path ", "<path stroke-linejoin='round' stroke-linecap='round' ")
                     manipulated = manipulated.replace("<circle ", "<circle stroke-linejoin='round' stroke-linecap='round' ")
                     manipulated = manipulated.replace("<ellipse ", "<ellipse stroke-linejoin='round' stroke-linecap='round' ")
                     manipulated = manipulated.replace("<rect ", "<rect stroke-linejoin='round' stroke-linecap='round' ")
                     manipulated = manipulated.replace("<polygon ", "<polygon stroke-linejoin='round' stroke-linecap='round' ")
                }
            }
        }

        try {
            val mSvg = SVG.getFromString(manipulated)
            mSvg.documentWidth = getWidth()
            mSvg.documentHeight = getHeight()

            val alphaToUse = if (fill != null) Color.alpha(fill) else if (stroke != null) Color.alpha(stroke) else 255
            val layerPaint = if (alphaToUse < 255) Paint(Paint.ANTI_ALIAS_FLAG).apply { alpha = alphaToUse } else null

            val targetCanvas = if (isRoughStroke && viewScale >= 0.2f) RoughCanvas(canvas, true, roughStrokeRoughness) else canvas

            val shaderToApply = fillShader ?: strokeShader
            if (shaderToApply != null) {
                // If shader is present, we render to a layer and apply shader via SRC_IN
                canvas.saveLayer(null, layerPaint)
                mSvg.renderToCanvas(targetCanvas)

                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                p.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
                p.shader = shaderToApply
                canvas.drawRect(0f, 0f, getWidth(), getHeight(), p)
                canvas.restore()
            } else {
                if (layerPaint != null) {
                    canvas.saveLayer(null, layerPaint)
                    mSvg.renderToCanvas(targetCanvas)
                    canvas.restore()
                } else {
                    mSvg.renderToCanvas(targetCanvas)
                }
            }
        } catch (e: Exception) {}
    }

    override fun calculatePadding(): Float {
        var p = strokeWidthToUse + doubleStrokeWidthToUse + tripleStrokeWidthToUse
        val shadowPadding = shadowRadius + shadowThickness / 2f + Math.max(Math.abs(shadowDx), Math.abs(shadowDy))
        p = Math.max(p, shadowPadding)
        if (isMotionShadow) p = Math.max(p, motionShadowDistance + 20f)

        var effectExpansion = 0f
        val checkEffect = { effect: TextEffectType ->
            when(effect) {
                TextEffectType.GAUSSIAN_BLUR -> {
                    val maxBlur = if (isGradientBlur) maxOf(blurLeft, blurRight) else blurRadius
                    effectExpansion = Math.max(effectExpansion, maxBlur * 2.5f)
                }
                TextEffectType.MOTION_BLUR -> {
                    val velLen = Math.hypot(motionBlurVelocityX.toDouble(), motionBlurVelocityY.toDouble()).toFloat()
                    val expansion = velLen * 0.5f + Math.abs(motionBlurOffset) + 4f
                    effectExpansion = Math.max(effectExpansion, expansion)
                }
                TextEffectType.NEON -> effectExpansion = Math.max(effectExpansion, neonRadius * 1.5f)
                TextEffectType.DROP_SHADOW -> {
                    val dsPad = Math.max(Math.abs(dropShadowOffsetX), Math.abs(dropShadowOffsetY)) + dropShadowBlur * 2f + dropShadowQuality * 4f
                    effectExpansion = Math.max(effectExpansion, dsPad)
                }
                TextEffectType.LONG_SHADOW -> effectExpansion = Math.max(effectExpansion, longShadowLength)
                TextEffectType.RADIAL_BLUR -> effectExpansion = Math.max(effectExpansion, 50f + radialBlurMotionStrength * 0.5f)
                TextEffectType.CHROMATIC_ABERRATION -> effectExpansion = Math.max(effectExpansion, chromaticShift)
                TextEffectType.CHROMATIC_ABERRATION_2 -> effectExpansion = Math.max(effectExpansion, chromaticShift + chromaticBlur * 2f)
                TextEffectType.GLITCH -> effectExpansion = Math.max(effectExpansion, 100f * glitchIntensity)
                TextEffectType.GLITCH2 -> effectExpansion = Math.max(effectExpansion, glitchDistance)
                TextEffectType.FIERY -> effectExpansion = Math.max(effectExpansion, fieryIntensity * 50f + 30f)
                TextEffectType.WAVY -> effectExpansion = Math.max(effectExpansion, wavyIntensity * 50f + 20f)
                TextEffectType.ZOOM_BLUR -> effectExpansion = Math.max(effectExpansion, Math.max(getWidth(), getHeight()) * zoomBlurStrength * 1.5f + 100f)
                TextEffectType.REFLECTION -> effectExpansion = Math.max(effectExpansion, getHeight() * 1.5f + reflectionAmplitudeEnd)
                TextEffectType.TWIST -> effectExpansion = Math.max(effectExpansion, twistRadius * 0.5f)
                TextEffectType.BULGE_PINCH -> effectExpansion = Math.max(effectExpansion, bulgeRadius * 0.5f)
                TextEffectType.HALFTONE -> {
                    if (halftoneType == "OUTER") {
                        effectExpansion = Math.max(effectExpansion, halftoneRange + 20f)
                    }
                }
                TextEffectType.SPEED_LINE -> {
                    // Speed lines are composited directly onto the shape fill using SRC_ATOP,
                    // so they are strictly clipped within the shape boundary and require zero outer padding expansion.
                }
                TextEffectType.TEXT_TAIL -> {
                    effectExpansion = Math.max(effectExpansion, tailLength + tailWavyIntensity * 5f + 20f)
                }
                TextEffectType.BLOCK_EXTRUDE_3D -> {
                    effectExpansion = Math.max(effectExpansion, extrudeDepth + extrudeOutlineWidth + 8f)
                }
                TextEffectType.INK_BLEED -> {
                    effectExpansion = Math.max(effectExpansion, inkBleedIntensity * 1.5f + 8f)
                }
                else -> {}
            }
        }
        checkEffect(currentEffect)
        checkEffect(secondaryEffect)
        checkEffect(tertiaryEffect)

        return (p + effectExpansion + 20f).coerceAtLeast(0f)
    }

    private fun getGradientShader(w: Float, h: Float): Shader? {
        if (!isGradient) return null
        val avgColor = com.astral.typer.utils.GradationHelper.getAverageColor(hasMiddleColor, gradientStartColor, gradientMiddleColor, gradientEndColor)
        val adjustedStartColor = com.astral.typer.utils.GradationHelper.applyStrength(gradientStartColor, gradientStrength, avgColor)
        val adjustedMidColor = if (hasMiddleColor) com.astral.typer.utils.GradationHelper.applyStrength(gradientMiddleColor, gradientStrength, avgColor) else gradientMiddleColor
        val adjustedEndColor = com.astral.typer.utils.GradationHelper.applyStrength(gradientEndColor, gradientStrength, avgColor)

        if (isGlobalGradient) {
            val inverse = Matrix()
            val matrix = Matrix()
            matrix.setTranslate(x, y); matrix.preRotate(rotation); matrix.preScale(scaleX, scaleY)
            if (matrix.invert(inverse)) {
                val pts = floatArrayOf(globalP1.x, globalP1.y, globalP2.x, globalP2.y); inverse.mapPoints(pts)
                val x0 = pts[0] + w/2f; val y0 = pts[1] + h/2f; val x1 = pts[2] + w/2f; val y1 = pts[3] + h/2f
                val (pStart, pMid, pEnd) = com.astral.typer.utils.GradationHelper.getSafePortions(hasMiddleColor, gradientStartPos, gradientMiddlePos, gradientEndPos)
                val sStart = pStart / 2f
                val sMid = pStart + pMid / 2f
                val sEnd = 1.0f - pEnd / 2f
                return if (hasMiddleColor) {
                    val sorted = listOf(
                        adjustedStartColor to 0.0f,
                        adjustedStartColor to sStart,
                        adjustedMidColor to sMid,
                        adjustedEndColor to sEnd,
                        adjustedEndColor to 1.0f
                    ).sortedBy { it.second }
                    val colors = sorted.map { it.first }.toIntArray()
                    val positions = sorted.map { it.second.coerceIn(0f, 1f) }.toFloatArray()
                    LinearGradient(x0, y0, x1, y1, colors, positions, Shader.TileMode.CLAMP)
                } else {
                    val sorted = listOf(
                        adjustedStartColor to 0.0f,
                        adjustedStartColor to sStart,
                        adjustedEndColor to sEnd,
                        adjustedEndColor to 1.0f
                    ).sortedBy { it.second }
                    val colors = sorted.map { it.first }.toIntArray()
                    val positions = sorted.map { it.second.coerceIn(0f, 1f) }.toFloatArray()
                    LinearGradient(x0, y0, x1, y1, colors, positions, Shader.TileMode.CLAMP)
                }
            }
        }
        return createGradient(w, h, gradientAngle, adjustedStartColor, adjustedEndColor, hasMiddleColor, adjustedMidColor, gradientStartPos, gradientMiddlePos, gradientEndPos)
    }

    private fun createGradient(
        w: Float, h: Float, angle: Int, startColor: Int, endColor: Int, hasMid: Boolean = false, midColor: Int = 0,
        startPos: Float = 0f, midPos: Float = 0.5f, endPos: Float = 1f,
        bounds: RectF? = null
    ): Shader {
        val cx = w / 2f; val cy = h / 2f
        var halfW = w / 2f; var halfH = h / 2f
        if (bounds != null) {
            halfW = Math.max(halfW, bounds.width() / 2f)
            halfH = Math.max(halfH, bounds.height() / 2f)
        }
        val angleRad = Math.toRadians(angle.toDouble())
        val cos = Math.cos(angleRad).toFloat(); val sin = Math.sin(angleRad).toFloat()
        val corners = listOf(Pair(-halfW, -halfH), Pair(halfW, -halfH), Pair(-halfW, halfH), Pair(halfW, halfH))
        var minP = Float.MAX_VALUE; var maxP = -Float.MAX_VALUE
        for ((px, py) in corners) {
            val p = px * cos + py * sin
            if (p < minP) minP = p
            if (p > maxP) maxP = p
        }
        val halfLen = (maxP - minP) / 2f
        val x0 = cx - halfLen * cos
        val y0 = cy - halfLen * sin
        val x1 = cx + halfLen * cos
        val y1 = cy + halfLen * sin

        val (pStart, pMid, pEnd) = com.astral.typer.utils.GradationHelper.getSafePortions(hasMid, startPos, midPos, endPos)
        val sStart = pStart / 2f
        val sMid = pStart + pMid / 2f
        val sEnd = 1.0f - pEnd / 2f
        val sorted = if (hasMid) {
            listOf(
                startColor to 0.0f,
                startColor to sStart,
                midColor to sMid,
                endColor to sEnd,
                endColor to 1.0f
            ).sortedBy { it.second }
        } else {
            listOf(
                startColor to 0.0f,
                startColor to sStart,
                endColor to sEnd,
                endColor to 1.0f
            ).sortedBy { it.second }
        }
        val colors = sorted.map { it.first }.toIntArray()
        val positions = sorted.map { it.second.coerceIn(0f, 1f) }.toFloatArray()

        return LinearGradient(x0, y0, x1, y1, colors, positions, Shader.TileMode.CLAMP)
    }

    private fun getMultiGradientShader(w: Float, h: Float): Shader {
        val cx = w / 2f; val cy = h / 2f; val angleRad = Math.toRadians(multiGradientAngle.toDouble())
        val cos = Math.cos(angleRad).toFloat(); val sin = Math.sin(angleRad).toFloat()
        val corners = listOf(Pair(-cx, -cy), Pair(cx, -cy), Pair(-cx, cy), Pair(cx, cy))
        var minP = Float.MAX_VALUE; var maxP = -Float.MAX_VALUE
        for ((px, py) in corners) {
            val p = px * cos + py * sin
            if (p < minP) minP = p
            if (p > maxP) maxP = p
        }
        val halfLen = (maxP - minP) / 2f
        val positions = if (multiGradientPositions != null && multiGradientPositions!!.size == multiGradientColors.size) {
            multiGradientPositions!!
        } else {
            FloatArray(multiGradientColors.size) { i -> i.toFloat() / (multiGradientColors.size - 1) }
        }
        return LinearGradient(cx - halfLen * cos, cy - halfLen * sin, cx + halfLen * cos, cy + halfLen * sin, multiGradientColors, positions, Shader.TileMode.CLAMP)
    }

    private fun getOpacityGradientShader(w: Float, h: Float, bounds: RectF? = null): Shader {
        val startColor = (opacityStart shl 24) or 0x000000; val endColor = (opacityEnd shl 24) or 0x000000
        val shader = createGradient(w, h, opacityAngle, startColor, endColor, bounds = bounds)
        val hasTransform = (isWarp && warpMesh != null) || (isPerspective && perspectivePoints != null)
        if (hasTransform) {
            val mat = Matrix()
            mat.setTranslate(-w / 2f, -h / 2f)
            shader.setLocalMatrix(mat)
        }
        return shader
    }

    private fun evaluateBezierRaw(mesh: FloatArray, rows: Int, cols: Int, u: Float, v: Float, outPoint: FloatArray) {
        var x = 0f
        var y = 0f
        for (i in 0..rows) {
            val b_i = bernstein(rows, i, v)
            for (j in 0..cols) {
                val basis = b_i * bernstein(cols, j, u)
                val idx = (i * (cols + 1) + j) * 2
                x += mesh[idx] * basis
                y += mesh[idx + 1] * basis
            }
        }
        outPoint[0] = x
        outPoint[1] = y
    }

    override fun evaluateBezierSurface(u: Float, v: Float, outPoint: FloatArray) {
        val mesh = warpMesh ?: return
        val rows = warpRows
        val cols = warpCols
        if (u in 0f..1f && v in 0f..1f) {
            evaluateBezierRaw(mesh, rows, cols, u, v, outPoint)
            return
        }
        val uc = u.coerceIn(0f, 1f)
        val vc = v.coerceIn(0f, 1f)
        evaluateBezierRaw(mesh, rows, cols, uc, vc, outPoint)
        val baseX = outPoint[0]
        val baseY = outPoint[1]
        var rx = baseX
        var ry = baseY
        val eps = 0.01f
        val tmp = FloatArray(2)
        if (u != uc) {
            val u2 = if (uc < 0.5f) uc + eps else uc - eps
            evaluateBezierRaw(mesh, rows, cols, u2, vc, tmp)
            val du = (u - uc) / (u2 - uc)
            rx += (tmp[0] - baseX) * du
            ry += (tmp[1] - baseY) * du
        }
        if (v != vc) {
            val v2 = if (vc < 0.5f) vc + eps else vc - eps
            evaluateBezierRaw(mesh, rows, cols, uc, v2, tmp)
            val dv = (v - vc) / (v2 - vc)
            rx += (tmp[0] - baseX) * dv
            ry += (tmp[1] - baseY) * dv
        }
        outPoint[0] = rx
        outPoint[1] = ry
    }

    private fun bernstein(n: Int, i: Int, t: Float): Float {
        var coeff = 1f; for (k in 1..i) coeff = coeff * (n - k + 1) / k
        return coeff * Math.pow(t.toDouble(), i.toDouble()).toFloat() * Math.pow((1f - t).toDouble(), (n - i).toDouble()).toFloat()
    }

    private fun calculatePerspectiveMatrix(src: RectF, dst: FloatArray): Matrix {
        val matrix = Matrix(); val srcPts = floatArrayOf(src.left, src.top, src.right, src.top, src.right, src.bottom, src.left, src.bottom)
        matrix.setPolyToPoly(srcPts, 0, dst, 0, 4); return matrix
    }

    override fun addErasePath(path: Path, size: Float, opacity: Int, hardness: Float, points: List<ErasePoint>) {
        erasePaths.add(ErasePathData(Path(path), size, opacity, hardness, points))
        if (eraseMask == null) {
            val pad = calculatePadding()
            val baseW = getWidth().toInt().coerceAtLeast(1)
            val baseH = getHeight().toInt().coerceAtLeast(1)
            val maskW = (baseW + pad * 2).toInt().coerceAtLeast(1)
            val maskH = (baseH + pad * 2).toInt().coerceAtLeast(1)
            eraseMask = Bitmap.createBitmap(maskW, maskH, Bitmap.Config.ARGB_8888)
        }
        val c = Canvas(eraseMask!!)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
             color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = size; this.alpha = opacity; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
             if (hardness < 100) {
                 val r = size / 2f; val b = r * (1f - (hardness / 100f))
                 if (b > 0.5f) maskFilter = BlurMaskFilter(b, BlurMaskFilter.Blur.NORMAL)
             }
        }
        c.save()
        val pad = calculatePadding()
        c.translate(getWidth() / 2f + pad, getHeight() / 2f + pad)
        c.drawPath(path, p)
        c.restore()
        fullEffectBitmapHash = 0
    }

    override fun undoLastErasePath(baseMask: Bitmap?) {
        if (erasePaths.isNotEmpty()) { erasePaths.removeAt(erasePaths.size - 1); rebuildEraseMask(baseMask) }
    }

    override fun rebuildEraseMask(baseMask: Bitmap?) {
        val pad = calculatePadding()
        val baseW = getWidth().toInt().coerceAtLeast(1)
        val baseH = getHeight().toInt().coerceAtLeast(1)
        val maskW = (baseW + pad * 2).toInt().coerceAtLeast(1)
        val maskH = (baseH + pad * 2).toInt().coerceAtLeast(1)
        val newMask = Bitmap.createBitmap(maskW, maskH, Bitmap.Config.ARGB_8888); val c = Canvas(newMask)
        if (baseMask != null) c.drawBitmap(baseMask, 0f, 0f, null)
        c.save()
        c.translate(baseW / 2f + pad, baseH / 2f + pad)
        for (data in erasePaths) {
             val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                 color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = data.size; this.alpha = data.opacity; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
                 if (data.hardness < 100) {
                     val r = data.size / 2f; val b = r * (1f - (data.hardness / 100f))
                     if (b > 0.5f) maskFilter = BlurMaskFilter(b, BlurMaskFilter.Blur.NORMAL)
                 }
             }
             c.drawPath(data.path, p)
        }
        c.restore()
        eraseMask = newMask
        fullEffectBitmapHash = 0
    }

    override fun clone(): Layer {
        val newLayer = ShapeLayer(shapeName, color)
        newLayer.isSmartShape = isSmartShape
        newLayer.customWidth = customWidth
        newLayer.customHeight = customHeight
        newLayer.x = x; newLayer.y = y; newLayer.rotation = rotation; newLayer.scaleX = scaleX; newLayer.scaleY = scaleY
        newLayer.isSelected = isSelected; newLayer.isVisible = isVisible; newLayer.isLocked = isLocked; newLayer.isClipped = isClipped; newLayer.groupId = groupId; newLayer.groupName = groupName; newLayer.name = name
        newLayer.opacity = opacity; newLayer.blendMode = blendMode; newLayer.isOpacityGradient = isOpacityGradient; newLayer.opacityStart = opacityStart; newLayer.opacityEnd = opacityEnd; newLayer.opacityAngle = opacityAngle
        newLayer.shadowColor = shadowColor; newLayer.shadowRadius = shadowRadius; newLayer.shadowDx = shadowDx; newLayer.shadowDy = shadowDy
        newLayer.isDropShadowIncludeStroke = isDropShadowIncludeStroke
        newLayer.isMotionShadow = isMotionShadow; newLayer.isMotionShadowIncludeStroke = isMotionShadowIncludeStroke; newLayer.isMotionShadowTwoWay = isMotionShadowTwoWay; newLayer.motionShadowAngle = motionShadowAngle; newLayer.motionShadowDistance = motionShadowDistance; newLayer.motionShadowDx = motionShadowDx; newLayer.motionShadowDy = motionShadowDy; newLayer.motionShadowThickness = motionShadowThickness; newLayer.motionShadowSmoothness = motionShadowSmoothness; newLayer.motionShadowKernelSize = motionShadowKernelSize; newLayer.shadowThickness = shadowThickness; newLayer.isTextBlending = isTextBlending; newLayer.blendingStrength = blendingStrength
        newLayer.isGradient = isGradient; newLayer.gradientStartColor = gradientStartColor; newLayer.gradientEndColor = gradientEndColor; newLayer.gradientAngle = gradientAngle; newLayer.hasMiddleColor = hasMiddleColor; newLayer.gradientMiddleColor = gradientMiddleColor; newLayer.isGradientText = isGradientText; newLayer.isGradientStroke1 = isGradientStroke1; newLayer.isGradientStroke2 = isGradientStroke2; newLayer.isGradientStroke3 = isGradientStroke3; newLayer.isGradientShadow = isGradientShadow
        newLayer.gradientStartPos = gradientStartPos; newLayer.gradientMiddlePos = gradientMiddlePos; newLayer.gradientEndPos = gradientEndPos
        newLayer.isGlobalGradient = isGlobalGradient; newLayer.globalP1 = PointF(globalP1.x, globalP1.y); newLayer.globalP2 = PointF(globalP2.x, globalP2.y)
        newLayer.strokeColor = strokeColor; newLayer.strokeWidth = strokeWidth; newLayer.doubleStrokeColor = doubleStrokeColor; newLayer.doubleStrokeWidth = doubleStrokeWidth; newLayer.tripleStrokeColor = tripleStrokeColor; newLayer.tripleStrokeWidth = tripleStrokeWidth
        newLayer.isRoughStroke = isRoughStroke
        newLayer.roughStrokeRoughness = roughStrokeRoughness
        newLayer.isPerspective = isPerspective; newLayer.perspectivePoints = perspectivePoints?.clone()
        newLayer.isWarp = isWarp; newLayer.warpRows = warpRows; newLayer.warpCols = warpCols; newLayer.warpMesh = warpMesh?.clone()
        newLayer.textureBitmap = textureBitmap; newLayer.textureOffsetX = textureOffsetX; newLayer.textureOffsetY = textureOffsetY
        newLayer.patternName = patternName; newLayer.patternColor = patternColor; newLayer.patternAlpha = patternAlpha; newLayer.patternScale = patternScale; newLayer.patternRotation = patternRotation; newLayer.patternParams = patternParams
        if (eraseMask != null) newLayer.eraseMask = eraseMask!!.copy(eraseMask!!.config, true)
        for (p in erasePaths) newLayer.erasePaths.add(ErasePathData(Path(p.path), p.size, p.opacity, p.hardness, p.points.toList()))
        newLayer.currentEffect = currentEffect; newLayer.secondaryEffect = secondaryEffect; newLayer.tertiaryEffect = tertiaryEffect; newLayer.blurRadius = blurRadius; newLayer.isGradientBlur = isGradientBlur; newLayer.blurLeft = blurLeft; newLayer.blurRight = blurRight; newLayer.blurAngle = blurAngle; newLayer.longShadowLength = longShadowLength; newLayer.longShadowColor = longShadowColor; newLayer.longShadowAngle = longShadowAngle; newLayer.motionBlurLength = motionBlurLength; newLayer.motionBlurAngle = motionBlurAngle
        newLayer.motionBlurKernelSize = motionBlurKernelSize; newLayer.motionBlurOffset = motionBlurOffset; newLayer.motionBlurVelocityX = motionBlurVelocityX; newLayer.motionBlurVelocityY = motionBlurVelocityY
        newLayer.motionBlurWeightMode = motionBlurWeightMode
        newLayer.motionBlurShaderVersion = motionBlurShaderVersion
        newLayer.halftoneDotSize = halftoneDotSize; newLayer.halftoneDotColor = halftoneDotColor; newLayer.halftoneThreshold = halftoneThreshold
        newLayer.halftoneType = halftoneType; newLayer.halftoneAlpha = halftoneAlpha; newLayer.halftoneRange = halftoneRange; newLayer.halftoneDensity = halftoneDensity; newLayer.halftoneFadingIntensity = halftoneFadingIntensity; newLayer.halftoneShape = halftoneShape; newLayer.neonRadius = neonRadius; newLayer.neonColor = neonColor; newLayer.neonAlpha = neonAlpha; newLayer.neonInnerStrength = neonInnerStrength; newLayer.neonOuterStrength = neonOuterStrength; newLayer.neonKnockout = neonKnockout; newLayer.neonQuality = neonQuality; newLayer.glitchIntensity = glitchIntensity; newLayer.glitchAmount = glitchAmount; newLayer.glitchDistance = glitchDistance; newLayer.glitchDirection = glitchDirection; newLayer.pixelBlockSize = pixelBlockSize; newLayer.chromaticShift = chromaticShift; newLayer.chromaticColors = chromaticColors.clone(); newLayer.chromaticAngle = chromaticAngle; newLayer.chromaticBlur = chromaticBlur; newLayer.effectSeed = effectSeed; newLayer.glitchSeed = glitchSeed; newLayer.decaySeed = decaySeed; newLayer.fieryColor = fieryColor; newLayer.fieryIntensity = fieryIntensity; newLayer.wavyIntensity = wavyIntensity; newLayer.wavyFrequency = wavyFrequency; newLayer.particleSize = particleSize; newLayer.particleSpread = particleSpread; newLayer.particleDissolveAngle = particleDissolveAngle; newLayer.multiGradientColors = multiGradientColors.clone(); newLayer.multiGradientAngle = multiGradientAngle; newLayer.multiGradientPositions = multiGradientPositions?.clone(); newLayer.radialBlurInnerRadius = radialBlurInnerRadius; newLayer.radialBlurMotionStrength = radialBlurMotionStrength
        newLayer.radialBlurCenterX = radialBlurCenterX; newLayer.radialBlurCenterY = radialBlurCenterY
        newLayer.decaySeed = decaySeed; newLayer.woodScratchSeed = woodScratchSeed
        newLayer.woodScratchIntensity = woodScratchIntensity; newLayer.woodScratchColor = woodScratchColor

        // Twist
        newLayer.twistAngle = twistAngle
        newLayer.twistOffsetX = twistOffsetX
        newLayer.twistOffsetY = twistOffsetY
        newLayer.twistRadius = twistRadius

        // Bulge & Pinch
        newLayer.bulgeCenterX = bulgeCenterX
        newLayer.bulgeCenterY = bulgeCenterY
        newLayer.bulgeRadius = bulgeRadius
        newLayer.bulgeStrength = bulgeStrength

        // Reflection
        newLayer.reflectionAlphaStart = reflectionAlphaStart
        newLayer.reflectionAlphaEnd = reflectionAlphaEnd
        newLayer.reflectionAmplitudeStart = reflectionAmplitudeStart
        newLayer.reflectionAmplitudeEnd = reflectionAmplitudeEnd
        newLayer.reflectionBoundary = reflectionBoundary
        newLayer.reflectionMirror = reflectionMirror
        newLayer.reflectionTime = reflectionTime
        newLayer.reflectionWavelengthStart = reflectionWavelengthStart
        newLayer.reflectionWavelengthEnd = reflectionWavelengthEnd
        newLayer.reflectionBlur = reflectionBlur

        // Zoom Blur
        newLayer.zoomBlurCenterX = zoomBlurCenterX
        newLayer.zoomBlurCenterY = zoomBlurCenterY
        newLayer.zoomBlurInnerRadius = zoomBlurInnerRadius
        newLayer.zoomBlurRadius = zoomBlurRadius
        newLayer.zoomBlurStrength = zoomBlurStrength

        // Speed Line
        newLayer.speedLineType = speedLineType
        newLayer.speedLineWidth = speedLineWidth
        newLayer.speedLineHeight = speedLineHeight
        newLayer.speedLineCount = speedLineCount
        newLayer.speedLineThickness = speedLineThickness
        newLayer.speedLineLength = speedLineLength
        newLayer.speedLineAdditional = speedLineAdditional
        newLayer.speedLineColor = speedLineColor
        newLayer.speedLineAngle = speedLineAngle

        // Noise
        newLayer.noiseType = noiseType
        newLayer.noiseSeed = noiseSeed
        newLayer.noiseFrequency = noiseFrequency
        newLayer.noiseColor = noiseColor
        newLayer.noiseOpacity = noiseOpacity
        newLayer.noiseThreshold = noiseThreshold
        newLayer.noiseDensity = noiseDensity
        newLayer.noiseFractalType = noiseFractalType
        newLayer.noiseFractalOctaves = noiseFractalOctaves
        newLayer.noiseFractalLacunarity = noiseFractalLacunarity
        newLayer.noiseFractalGain = noiseFractalGain
        newLayer.noiseFractalWeightedStrength = noiseFractalWeightedStrength
        newLayer.noiseFractalPingPongStrength = noiseFractalPingPongStrength
        newLayer.noiseCellularDistanceFunction = noiseCellularDistanceFunction
        newLayer.noiseCellularReturnType = noiseCellularReturnType
        newLayer.noiseCellularJitter = noiseCellularJitter
        newLayer.noiseDomainWarpType = noiseDomainWarpType
        newLayer.noiseDomainWarpAmp = noiseDomainWarpAmp

        // Text Tail
        newLayer.tailLength = tailLength
        newLayer.tailWavyIntensity = tailWavyIntensity
        newLayer.tailAngle = tailAngle
        newLayer.tailArrowPoint = tailArrowPoint
        newLayer.tailOffsetX = tailOffsetX
        newLayer.tailOffsetY = tailOffsetY
        newLayer.tailSeed = tailSeed
        newLayer.tailThickness = tailThickness

        // Bevel & Emboss
        newLayer.bevelDepth = bevelDepth
        newLayer.bevelAngle = bevelAngle
        newLayer.bevelHighlightAlpha = bevelHighlightAlpha
        newLayer.bevelShadowAlpha = bevelShadowAlpha
        newLayer.bevelSoftness = bevelSoftness

        // 3D Block Extrude
        newLayer.extrudeDepth = extrudeDepth
        newLayer.extrudeAngle = extrudeAngle
        newLayer.extrudeColor = extrudeColor
        newLayer.extrudeOutlineColor = extrudeOutlineColor
        newLayer.extrudeOutlineWidth = extrudeOutlineWidth

        // Ink Bleed
        newLayer.inkBleedIntensity = inkBleedIntensity
        newLayer.inkBleedRoughness = inkBleedRoughness
        newLayer.inkBleedSeed = inkBleedSeed

        // Decay & Gradient strength
        newLayer.decayIntensity = decayIntensity
        newLayer.decayFadingLevel = decayFadingLevel
        newLayer.gradientStrength = gradientStrength

        // Highlight
        newLayer.highlightCornerRadius = highlightCornerRadius
        newLayer.highlightPaddingTop = highlightPaddingTop
        newLayer.highlightPaddingRight = highlightPaddingRight
        newLayer.highlightPaddingBottom = highlightPaddingBottom
        newLayer.highlightPaddingLeft = highlightPaddingLeft

        newLayer.silhouetteColor = silhouetteColor
        newLayer.selectedWarpIndex = selectedWarpIndex

        return newLayer
    }

    override fun updateDenseWarpMesh() {
        if (warpMesh == null) return
        val denseCols = 20; val denseRows = 20; val size = (denseCols + 1) * (denseRows + 1) * 2
        if (denseRenderMesh == null || denseRenderMesh!!.size != size) denseRenderMesh = FloatArray(size)
        val outPoint = FloatArray(2); var idx = 0
        for (i in 0..denseRows) {
            val v = i.toFloat() / denseRows
            for (j in 0..denseCols) {
                val u = j.toFloat() / denseCols
                evaluateBezierSurface(u, v, outPoint)
                denseRenderMesh!![idx++] = outPoint[0]; denseRenderMesh!![idx++] = outPoint[1]
            }
        }
    }

    private fun hashU32(x: Int): Int {
        var h = x
        h = h * 0x9E3779B9.toLong().toInt()
        h = h xor (h ushr 16)
        h = h * 0x85EBCA6B.toLong().toInt()
        h = h xor (h ushr 13)
        h = h * 0xC2B2AE35.toLong().toInt()
        h = h xor (h ushr 16)
        return h
    }

    private fun hashF32(x: Int, y: Int, seed: Long): Float {
        val seedInt = (seed and 0xFFFFFFFFL).toInt()
        val valX = x * 374761393
        val valY = y * 668265263
        val sum = valX + valY + seedInt
        val h = hashU32(sum)
        return (h and 0x00FFFFFF) / 16777216f
    }

    override fun doubleResolution() {
        customWidth = getWidth() * 2f
        customHeight = getHeight() * 2f

        strokeWidth *= 2f
        doubleStrokeWidth *= 2f
        tripleStrokeWidth *= 2f
        shadowRadius *= 2f
        shadowDx *= 2f
        shadowDy *= 2f
        motionShadowDistance *= 2f
        motionShadowDx *= 2f
        motionShadowDy *= 2f
        motionShadowThickness *= 2f
        shadowThickness *= 2f
        blurRadius *= 2f
        blurLeft *= 2f
        blurRight *= 2f
        longShadowLength *= 2f
        neonRadius *= 2f
        chromaticShift *= 2f
        chromaticBlur *= 2f
        pixelBlockSize *= 2f
        twistRadius *= 2f
        twistOffsetX *= 2f
        twistOffsetY *= 2f
        bulgeRadius *= 2f
        reflectionAmplitudeStart *= 2f
        reflectionAmplitudeEnd *= 2f
        reflectionWavelengthStart *= 2f
        reflectionWavelengthEnd *= 2f
        zoomBlurRadius *= 2f

        // Super Resolution Effect Scaling
        woodScratchIntensity *= 2f
        tailLength *= 2f
        tailThickness *= 2f
        tailOffsetX *= 2f
        tailOffsetY *= 2f
        tailWavyIntensity *= 2f
        halftoneDotSize *= 2f
        halftoneRange *= 2f
        halftoneDensity /= 2f
        wavyIntensity *= 2f
        fieryIntensity *= 2f
        glitchIntensity *= 2f
        glitchDistance *= 2f
        particleSize *= 2f
        particleSpread *= 2f
        radialBlurInnerRadius *= 2f
        radialBlurMotionStrength *= 2f
        zoomBlurInnerRadius *= 2f
        speedLineWidth *= 2f
        speedLineHeight *= 2f
        speedLineThickness *= 2f
        speedLineLength *= 2f

        perspectivePoints?.let { pts ->
            for (i in pts.indices) {
                pts[i] *= 2f
            }
        }

        warpMesh?.let { mesh ->
            for (i in mesh.indices) {
                mesh[i] *= 2f
            }
        }

        if (erasePaths.isNotEmpty()) {
            val matrix = Matrix()
            matrix.setScale(2f, 2f)
            val scaledPaths = erasePaths.map { ep ->
                val newPath = Path(ep.path)
                newPath.transform(matrix)
                val scaledPoints = ep.points.map { ErasePoint(it.x * 2f, it.y * 2f) }
                ErasePathData(newPath, ep.size * 2f, ep.opacity, ep.hardness, scaledPoints)
            }
            erasePaths.clear()
            erasePaths.addAll(scaledPaths)
            if (eraseMask != null) {
                rebuildEraseMask(null)
            }
        }

        scaleX /= 2f
        scaleY /= 2f
    }

    companion object {
        fun blurBitmapSoftware(src: Bitmap, radius: Float): Bitmap {
            val r = radius.toInt().coerceIn(1, 100)
            val w = src.width
            val h = src.height
            if (w <= 0 || h <= 0) return src

            val pixels = IntArray(w * h)
            src.getPixels(pixels, 0, w, 0, 0, w, h)

            val outPixels = IntArray(w * h)
            val wm = w - 1
            val hm = h - 1
            val div = r + r + 1

            for (y in 0 until h) {
                var a = 0; var red = 0; var g = 0; var b = 0
                for (i in -r..r) {
                    val px = pixels[y * w + i.coerceIn(0, wm)]
                    a += (px ushr 24)
                    red += (px ushr 16 and 0xFF)
                    g += (px ushr 8 and 0xFF)
                    b += (px and 0xFF)
                }
                for (x in 0 until w) {
                    outPixels[y * w + x] = ((a / div) shl 24) or ((red / div) shl 16) or ((g / div) shl 8) or (b / div)

                    val p1 = pixels[y * w + (x + r + 1).coerceAtMost(wm)]
                    val p2 = pixels[y * w + (x - r).coerceAtLeast(0)]

                    a += (p1 ushr 24) - (p2 ushr 24)
                    red += (p1 ushr 16 and 0xFF) - (p2 ushr 16 and 0xFF)
                    g += (p1 ushr 8 and 0xFF) - (p2 ushr 8 and 0xFF)
                    b += (p1 and 0xFF) - (p2 and 0xFF)
                }
            }

            val finalPixels = IntArray(w * h)
            for (x in 0 until w) {
                var a = 0; var red = 0; var g = 0; var b = 0
                for (i in -r..r) {
                    val px = outPixels[i.coerceIn(0, hm) * w + x]
                    a += (px ushr 24)
                    red += (px ushr 16 and 0xFF)
                    g += (px ushr 8 and 0xFF)
                    b += (px and 0xFF)
                }
                for (y in 0 until h) {
                    finalPixels[y * w + x] = ((a / div) shl 24) or ((red / div) shl 16) or ((g / div) shl 8) or (b / div)

                    val p1 = outPixels[(y + r + 1).coerceAtMost(hm) * w + x]
                    val p2 = outPixels[(y - r).coerceAtLeast(0) * w + x]

                    a += (p1 ushr 24) - (p2 ushr 24)
                    red += (p1 ushr 16 and 0xFF) - (p2 ushr 16 and 0xFF)
                    g += (p1 ushr 8 and 0xFF) - (p2 ushr 8 and 0xFF)
                    b += (p1 and 0xFF) - (p2 and 0xFF)
                }
            }

            val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            result.setPixels(finalPixels, 0, w, 0, 0, w, h)
            return result
        }
    }
}

@Suppress("DEPRECATION")
class RoughCanvas(private val delegate: Canvas, val isRough: Boolean, val roughness: Float = 3f) : Canvas() {
    override fun getWidth(): Int = delegate.width
    override fun getHeight(): Int = delegate.height
    override fun getDensity(): Int = delegate.density
    override fun setDensity(density: Int) { delegate.density = density }
    override fun isHardwareAccelerated(): Boolean = delegate.isHardwareAccelerated

    override fun save(): Int = delegate.save()
    override fun saveLayer(bounds: android.graphics.RectF?, paint: Paint?): Int = delegate.saveLayer(bounds, paint)
    override fun saveLayer(bounds: android.graphics.RectF?, paint: Paint?, saveFlags: Int): Int = delegate.saveLayer(bounds, paint, saveFlags)
    override fun saveLayer(left: Float, top: Float, right: Float, bottom: Float, paint: Paint?): Int = delegate.saveLayer(left, top, right, bottom, paint)
    override fun saveLayer(left: Float, top: Float, right: Float, bottom: Float, paint: Paint?, saveFlags: Int): Int = delegate.saveLayer(left, top, right, bottom, paint, saveFlags)

    override fun restore() = delegate.restore()
    override fun getSaveCount(): Int = delegate.saveCount
    override fun restoreToCount(saveCount: Int) = delegate.restoreToCount(saveCount)

    override fun translate(dx: Float, dy: Float) = delegate.translate(dx, dy)
    override fun scale(sx: Float, sy: Float) = delegate.scale(sx, sy)
    override fun concat(matrix: android.graphics.Matrix?) = delegate.concat(matrix)

    override fun clipRect(rect: android.graphics.RectF): Boolean = delegate.clipRect(rect)
    override fun clipRect(rect: android.graphics.Rect): Boolean = delegate.clipRect(rect)
    override fun clipRect(left: Float, top: Float, right: Float, bottom: Float): Boolean = delegate.clipRect(left, top, right, bottom)
    override fun clipPath(path: android.graphics.Path): Boolean = delegate.clipPath(path)

    override fun getMatrix(matrix: android.graphics.Matrix) = delegate.getMatrix(matrix)
    override fun setMatrix(matrix: android.graphics.Matrix?) {
        delegate.setMatrix(matrix)
    }

    override fun drawPath(path: android.graphics.Path, paint: Paint) {
        val originalEffect = paint.pathEffect
        if (isRough && paint.style == Paint.Style.STROKE) {
            paint.pathEffect = android.graphics.DiscretePathEffect(6f, roughness)
        }
        delegate.drawPath(path, paint)
        paint.pathEffect = originalEffect
    }

    override fun drawRect(rect: android.graphics.RectF, paint: Paint) {
        val originalEffect = paint.pathEffect
        if (isRough && paint.style == Paint.Style.STROKE) {
            paint.pathEffect = android.graphics.DiscretePathEffect(6f, roughness)
        }
        delegate.drawRect(rect, paint)
        paint.pathEffect = originalEffect
    }

    override fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) {
        val originalEffect = paint.pathEffect
        if (isRough && paint.style == Paint.Style.STROKE) {
            paint.pathEffect = android.graphics.DiscretePathEffect(6f, roughness)
        }
        delegate.drawCircle(cx, cy, radius, paint)
        paint.pathEffect = originalEffect
    }

    override fun drawOval(oval: android.graphics.RectF, paint: Paint) {
        val originalEffect = paint.pathEffect
        if (isRough && paint.style == Paint.Style.STROKE) {
            paint.pathEffect = android.graphics.DiscretePathEffect(6f, roughness)
        }
        delegate.drawOval(oval, paint)
        paint.pathEffect = originalEffect
    }

    override fun drawLine(startX: Float, startY: Float, stopX: Float, stopY: Float, paint: Paint) {
        val originalEffect = paint.pathEffect
        if (isRough && paint.style == Paint.Style.STROKE) {
            paint.pathEffect = android.graphics.DiscretePathEffect(6f, roughness)
        }
        delegate.drawLine(startX, startY, stopX, stopY, paint)
        paint.pathEffect = originalEffect
    }

    override fun drawBitmap(bitmap: Bitmap, left: Float, top: Float, paint: Paint?) = delegate.drawBitmap(bitmap, left, top, paint)
    override fun drawBitmap(bitmap: Bitmap, src: android.graphics.Rect?, dst: android.graphics.RectF, paint: Paint?) = delegate.drawBitmap(bitmap, src, dst, paint)
    override fun drawBitmap(bitmap: Bitmap, src: android.graphics.Rect?, dst: android.graphics.Rect, paint: Paint?) = delegate.drawBitmap(bitmap, src, dst, paint)
    override fun drawBitmap(bitmap: Bitmap, matrix: android.graphics.Matrix, paint: Paint?) = delegate.drawBitmap(bitmap, matrix, paint)
}
