package com.astral.typer.models

import com.astral.typer.utils.BlendUtils
import com.astral.typer.utils.CustomTypefaceSpan
import com.astral.typer.utils.LetterSpacingSpan
import com.astral.typer.utils.StrokeSpan
import android.text.Spannable
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.text.style.StrikethroughSpan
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
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.StaticLayout
import android.text.TextPaint
import java.util.Random
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

class TextLayer(
    initialText: String = "Double tap to edit",
    override var color: Int = Color.BLACK
) : Layer(), StylableLayer {

    private var _text: SpannableStringBuilder = SpannableStringBuilder(initialText)

    var isBold: Boolean = false
    var isItalic: Boolean = false
    var isUnderline: Boolean = false
    var isStrikethrough: Boolean = false
    var caseType: String = "NORMAL"
    var transformTypes: MutableSet<String> = mutableSetOf()
    var transformSizeMultiplier: Float = 1f
    var transformAngleMultiplier: Float = 1f
    var transformDotsMultiplier: Float = 0.4f
    var flagIntensity: Float = 1f

    var text: SpannableStringBuilder
        get() = _text
        set(value) {
            val oldStr = try { _text.toString() } catch (e: Exception) { "" } ?: ""
            val newStr = try { value.toString() } catch (e: Exception) { "" } ?: ""
            _text = value
            if (oldStr != newStr) {
                letterWarpMeshes.clear()
                letterWarpRows.clear()
                letterWarpCols.clear()
                selectedWarpIndex = -1
                invalidateWarpRenderCaches()
            }
            enforceFormattingStyles()
        }

    fun enforceFormattingStyles() {
        val len = _text.length
        if (len > 0) {
            if (isBold) {
                val existing = _text.getSpans(0, len, StyleSpan::class.java)
                if (existing.none { it.style == Typeface.BOLD || it.style == Typeface.BOLD_ITALIC }) {
                    _text.setSpan(StyleSpan(Typeface.BOLD), 0, len, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            if (isItalic) {
                val existing = _text.getSpans(0, len, StyleSpan::class.java)
                if (existing.none { it.style == Typeface.ITALIC || it.style == Typeface.BOLD_ITALIC }) {
                    _text.setSpan(StyleSpan(Typeface.ITALIC), 0, len, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            if (isUnderline) {
                val existing = _text.getSpans(0, len, UnderlineSpan::class.java)
                if (existing.isEmpty()) {
                    _text.setSpan(UnderlineSpan(), 0, len, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            if (isStrikethrough) {
                val existing = _text.getSpans(0, len, StrikethroughSpan::class.java)
                if (existing.isEmpty()) {
                    _text.setSpan(StrikethroughSpan(), 0, len, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }
    }

    fun syncFlagsFromSpans() {
        val len = _text.length
        if (len > 0) {
            val spans = _text.getSpans(0, len, StyleSpan::class.java)
            isBold = spans.any { (it.style == Typeface.BOLD || it.style == Typeface.BOLD_ITALIC) && _text.getSpanStart(it) == 0 && _text.getSpanEnd(it) == len } || typeface.isBold
            isItalic = spans.any { (it.style == Typeface.ITALIC || it.style == Typeface.BOLD_ITALIC) && _text.getSpanStart(it) == 0 && _text.getSpanEnd(it) == len } || typeface.isItalic
            isUnderline = _text.getSpans(0, len, UnderlineSpan::class.java).any { _text.getSpanStart(it) == 0 && _text.getSpanEnd(it) == len }
            isStrikethrough = _text.getSpans(0, len, StrikethroughSpan::class.java).any { _text.getSpanStart(it) == 0 && _text.getSpanEnd(it) == len }
        }
    }
    var fontSize: Float = 100f
    var typeface: Typeface = Typeface.DEFAULT ?: (Typeface.create(Typeface.DEFAULT, Typeface.NORMAL) ?: createDefaultTypeface())
    var fontPath: String? = null // Identifier for the font (e.g., "Standard:Serif" or "/path/to/font.ttf")
    var textAlign: Layout.Alignment = Layout.Alignment.ALIGN_CENTER

    // Cached Reshape variants so switching variants does not regenerate
    @Transient
    var cachedReshapeVariants: List<com.astral.typer.utils.TyperLayoutSolver.LayoutResult>? = null
    @Transient
    var reshapeCachedForWidth: Float? = null
    var isJustified: Boolean = false

    // Spacing & Weight
    var letterSpacing: Float = 0f
    var lineSpacing: Float = 0f
    // Manipulated font weight: -100f (thinner) to +100f (thicker), 0f = normal
    var textWeight: Float = 0f

    fun getTextWeightStrokePx(): Float {
        if (textWeight == 0f) return 0f
        return if (textWeight > 0f) {
            fontSize * (textWeight / 100f) * 0.12f
        } else {
            fontSize * (textWeight / 100f) * 0.08f
        }
    }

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
    override var isGradientText: Boolean = true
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
        get() = isWarp && (_warpMesh != null || letterWarpMeshes.isNotEmpty())

    val strokeWidthToUse: Float
        get() = if (isWarpActive) strokeWidth * 0.5f else strokeWidth

    val doubleStrokeWidthToUse: Float
        get() = if (isWarpActive) doubleStrokeWidth * 0.5f else doubleStrokeWidth

    val tripleStrokeWidthToUse: Float
        get() = if (isWarpActive) tripleStrokeWidth * 0.5f else tripleStrokeWidth

    private var _warpRows: Int = 2
    override var warpRows: Int
        get() = if (selectedWarpIndex == -1) _warpRows else (letterWarpRows[selectedWarpIndex] ?: 2)
        set(value) {
            if (selectedWarpIndex == -1) {
                _warpRows = value
            } else {
                letterWarpRows[selectedWarpIndex] = value
            }
        }

    private var _warpCols: Int = 2
    override var warpCols: Int
        get() = if (selectedWarpIndex == -1) _warpCols else (letterWarpCols[selectedWarpIndex] ?: 2)
        set(value) {
            if (selectedWarpIndex == -1) {
                _warpCols = value
            } else {
                letterWarpCols[selectedWarpIndex] = value
            }
        }

    private var _warpMesh: FloatArray? = null
    override var warpMesh: FloatArray?
        get() = if (selectedWarpIndex == -1) _warpMesh else letterWarpMeshes[selectedWarpIndex]
        set(value) {
            if (selectedWarpIndex == -1) {
                _warpMesh = value
            } else {
                if (value != null) {
                    letterWarpMeshes[selectedWarpIndex] = value
                } else {
                    letterWarpMeshes.remove(selectedWarpIndex)
                }
            }
        }

    override var selectedWarpIndex: Int = -1
    var letterWarpMeshes: MutableMap<Int, FloatArray> = mutableMapOf()
    var letterWarpRows: MutableMap<Int, Int> = mutableMapOf()
    var letterWarpCols: MutableMap<Int, Int> = mutableMapOf()

    val mainWarpMesh: FloatArray?
        get() = _warpMesh
    val mainWarpRows: Int
        get() = _warpRows
    val mainWarpCols: Int
        get() = _warpCols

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

    // Erase Paths for Granular Undo (Runtime only, lost on save/load if not serialized, but acceptable for session undo)
    override val erasePaths = mutableListOf<ErasePathData>()

    // Live erase path for preview
    @Transient
    override var activeErasePath: Path? = null
    @Transient
    override var activeEraseSize: Float = 0f
    @Transient
    override var activeEraseOpacity: Int = 0
    @Transient
    override var activeEraseHardness: Float = 0f
    override var eraseDragRevision: Int = 0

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
    override var chromaticColors: IntArray = intArrayOf(0xFF00FFFF.toInt(), 0xFFFFFF00.toInt(), 0xFFFF00FF.toInt()) // Left, Right, Center (Magenta in middle)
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
    override var multiGradientColors: IntArray = intArrayOf(0xFFFF0000.toInt(), 0xFFFF7F00.toInt(), 0xFFFFFF00.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt(), 0xFF4B0082.toInt(), 0xFF9400D3.toInt()) // Classic Rainbow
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
    private var cachedTailPath: Path? = null
    private var cachedTailPathHash: Int = 0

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

    // Shape
    var isOval: Boolean = false

    // Random Seed for Glitch effect
    override var effectSeed: Long = System.currentTimeMillis()
    override var glitchSeed: Long = System.currentTimeMillis()
    override var decaySeed: Long = System.currentTimeMillis()
    override var woodScratchSeed: Long = System.currentTimeMillis()

    // Caching for Pixelation
    @Transient
    private var cachedPixelBitmap: Bitmap? = null
    @Transient
    private var cachedPixelHash: Int = 0

    // Caching for Wavy fallback
    @Transient
    private var cachedWavyBitmap: Bitmap? = null
    @Transient
    private var cachedWavyHash: Int = 0

    // Caching for Motion Blur fallback
    @Transient
    private var cachedMotionBlurBitmap: Bitmap? = null
    @Transient
    private var cachedMotionBlurHash: Int = 0

    // Caching for Pattern Shader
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

    // Base Content Caching for Warp & Perspective optimization (Dual-slot for skipEffects)
    @Transient
    var cleanContentCache: Bitmap? = null
    @Transient
    var cleanContentHash: Int = 0

    @Transient
    private var fastCleanContentCache: Bitmap? = null
    @Transient
    private var fastCleanContentHash: Int = 0

    // Dirty-Hash Effect Bitmap Cache (Dual-slot for skipEffects)
    @Transient
    private var fullEffectBitmapCache: Bitmap? = null
    @Transient
    private var fullEffectBitmapHash: Int = 0
    @Transient
    private var fastEffectBitmapCache: Bitmap? = null
    @Transient
    private var fastEffectBitmapHash: Int = 0

    @Transient
    var erasedContentCache: Bitmap? = null
    @Transient
    var erasedContentHash: Int = -1

    @Transient
    var assembledWarpBmpCache: Bitmap? = null
    @Transient
    var assembledWarpBmpHash: Int = 0

    @Transient var morphedBmpCache: Bitmap? = null
    @Transient var morphedBmpHash: Int = 0

    @Transient var stroke1BmpCache: Bitmap? = null
    @Transient var stroke1BmpHash: Int = 0
    @Transient val stroke1Offset = IntArray(2)

    @Transient var stroke2BmpCache: Bitmap? = null
    @Transient var stroke2BmpHash: Int = 0
    @Transient val stroke2Offset = IntArray(2)

    @Transient var stroke3BmpCache: Bitmap? = null
    @Transient var stroke3BmpHash: Int = 0
    @Transient val stroke3Offset = IntArray(2)

    @Transient val morphedCharBmpCache = mutableMapOf<Int, Bitmap>()
    @Transient val morphedCharBmpHash = mutableMapOf<Int, Int>()

    @Transient val unwarpedCharBmpCache = mutableMapOf<Int, Bitmap>()
    @Transient val unwarpedCharBmpHash = mutableMapOf<Int, Int>()

    private class CachedCharLayout(
        val layout: StaticLayout,
        val offsetX: Float,
        val offsetY: Float
    )
    @Transient private val charLayoutCache = mutableMapOf<Int, CachedCharLayout>()
    @Transient private var charLayoutCacheKey: Int = 0

    @Transient val stroke1CharBmpCache = mutableMapOf<Int, Bitmap>()
    @Transient val stroke1CharBmpHash = mutableMapOf<Int, Int>()
    @Transient val stroke1CharOffset = mutableMapOf<Int, IntArray>()

    @Transient val stroke2CharBmpCache = mutableMapOf<Int, Bitmap>()
    @Transient val stroke2CharBmpHash = mutableMapOf<Int, Int>()
    @Transient val stroke2CharOffset = mutableMapOf<Int, IntArray>()

    @Transient val stroke3CharBmpCache = mutableMapOf<Int, Bitmap>()
    @Transient val stroke3CharBmpHash = mutableMapOf<Int, Int>()
    @Transient val stroke3CharOffset = mutableMapOf<Int, IntArray>()

    fun recycleMorphedCaches() {
        morphedBmpCache?.recycle(); morphedBmpCache = null; morphedBmpHash = 0
        stroke1BmpCache?.recycle(); stroke1BmpCache = null; stroke1BmpHash = 0
        stroke2BmpCache?.recycle(); stroke2BmpCache = null; stroke2BmpHash = 0
        stroke3BmpCache?.recycle(); stroke3BmpCache = null; stroke3BmpHash = 0

        morphedCharBmpCache.values.forEach { it.recycle() }; morphedCharBmpCache.clear(); morphedCharBmpHash.clear()
        unwarpedCharBmpCache.values.forEach { it.recycle() }; unwarpedCharBmpCache.clear(); unwarpedCharBmpHash.clear()
        charLayoutCache.clear(); charLayoutCacheKey = 0
        stroke1CharBmpCache.values.forEach { it.recycle() }; stroke1CharBmpCache.clear(); stroke1CharBmpHash.clear(); stroke1CharOffset.clear()
        stroke2CharBmpCache.values.forEach { it.recycle() }; stroke2CharBmpCache.clear(); stroke2CharBmpHash.clear(); stroke2CharOffset.clear()
        stroke3CharBmpCache.values.forEach { it.recycle() }; stroke3CharBmpCache.clear(); stroke3CharBmpHash.clear(); stroke3CharOffset.clear()
    }

    private class SpanInfo(val start: Int, val end: Int, val pVal: Int, val classNameHash: Int) : Comparable<SpanInfo> {
        override fun compareTo(other: SpanInfo): Int {
            var cmp = start.compareTo(other.start)
            if (cmp != 0) return cmp
            cmp = end.compareTo(other.end)
            if (cmp != 0) return cmp
            cmp = pVal.compareTo(other.pVal)
            if (cmp != 0) return cmp
            return classNameHash.compareTo(other.classNameHash)
        }
    }

    private var silhouetteColor: Int? = null

    private fun getSpansHash(): Int {
        var hashResult = 1
        val len = text.length
        val spans = text.getSpans(0, len, Any::class.java) ?: emptyArray()
        val list = mutableListOf<SpanInfo>()
        for (span in spans) {
            val start = text.getSpanStart(span)
            val end = text.getSpanEnd(span)
            val pVal = when (span) {
                is android.text.style.StyleSpan -> span.style
                is android.text.style.ForegroundColorSpan -> span.foregroundColor
                is android.text.style.BackgroundColorSpan -> span.backgroundColor
                is android.text.style.UnderlineSpan -> 1
                is android.text.style.StrikethroughSpan -> 2
                is CustomTypefaceSpan -> span.fontPath?.hashCode() ?: 0
                is android.text.style.AbsoluteSizeSpan -> span.size
                is LetterSpacingSpan -> span.spacing.hashCode()
                is StrokeSpan -> span.strokeColor.hashCode() + span.strokeWidth.hashCode()
                is com.astral.typer.utils.PositionShiftSpan -> span.shiftX.hashCode() + span.shiftY.hashCode()
                is com.astral.typer.utils.BaselineShiftSpan -> span.shiftY.hashCode()
                else -> span.hashCode()
            }
            list.add(SpanInfo(start, end, pVal, span.javaClass.name.hashCode()))
        }
        list.sort()
        for (item in list) {
            hashResult = 31 * hashResult + item.start
            hashResult = 31 * hashResult + item.end
            hashResult = 31 * hashResult + item.pVal
            hashResult = 31 * hashResult + item.classNameHash
        }
        return hashResult
    }

    fun calculateCleanContentHash(w: Float, ch: Float, pad: Float, qualityScale: Float, skipEffects: Boolean, viewScale: Float = 1.0f): Int {
        var result = text.toString().hashCode()
        result = 31 * result + getSpansHash()
        result = 31 * result + transformTypes.hashCode()
        result = 31 * result + transformSizeMultiplier.hashCode()
        result = 31 * result + transformAngleMultiplier.hashCode()
        result = 31 * result + transformDotsMultiplier.hashCode()
        result = 31 * result + flagIntensity.hashCode()
        result = 31 * result + w.hashCode()
        result = 31 * result + ch.hashCode()
        result = 31 * result + pad.hashCode()
        result = 31 * result + qualityScale.hashCode()
        result = 31 * result + skipEffects.hashCode()
        result = 31 * result + (viewScale >= 0.2f).hashCode()
        result = 31 * result + color
        result = 31 * result + fontSize.hashCode()
        result = 31 * result + (fontPath?.hashCode() ?: 0)
        result = 31 * result + textAlign.hashCode()
        result = 31 * result + isJustified.hashCode()
        result = 31 * result + letterSpacing.hashCode()
        result = 31 * result + lineSpacing.hashCode()
        result = 31 * result + textWeight.hashCode()
        result = 31 * result + shadowColor
        result = 31 * result + shadowRadius.hashCode()
        result = 31 * result + shadowDx.hashCode()
        result = 31 * result + shadowDy.hashCode()
        result = 31 * result + isDropShadowIncludeStroke.hashCode()
        result = 31 * result + isMotionShadow.hashCode()
        result = 31 * result + isMotionShadowIncludeStroke.hashCode()
        result = 31 * result + isMotionShadowTwoWay.hashCode()
        result = 31 * result + motionShadowAngle
        result = 31 * result + motionShadowDistance.hashCode()
        result = 31 * result + motionShadowDx.hashCode()
        result = 31 * result + motionShadowDy.hashCode()
        result = 31 * result + motionShadowThickness.hashCode()
        result = 31 * result + motionShadowSmoothness
        result = 31 * result + motionShadowKernelSize
        result = 31 * result + shadowThickness.hashCode()
        result = 31 * result + highlightCornerRadius.hashCode()
        result = 31 * result + highlightPaddingTop.hashCode()
        result = 31 * result + highlightPaddingRight.hashCode()
        result = 31 * result + highlightPaddingBottom.hashCode()
        result = 31 * result + highlightPaddingLeft.hashCode()
        result = 31 * result + isGradient.hashCode()
        result = 31 * result + gradientStartColor
        result = 31 * result + gradientEndColor
        result = 31 * result + gradientAngle
        result = 31 * result + hasMiddleColor.hashCode()
        result = 31 * result + gradientMiddleColor
        result = 31 * result + gradientStartPos.hashCode()
        result = 31 * result + gradientMiddlePos.hashCode()
        result = 31 * result + gradientEndPos.hashCode()
        result = 31 * result + gradientStrength.hashCode()
        result = 31 * result + isGradientText.hashCode()
        result = 31 * result + isGradientStroke1.hashCode()
        result = 31 * result + isGradientStroke2.hashCode()
        result = 31 * result + isGradientStroke3.hashCode()
        result = 31 * result + isGradientShadow.hashCode()
        result = 31 * result + isGlobalGradient.hashCode()
        result = 31 * result + globalP1.x.hashCode()
        result = 31 * result + globalP1.y.hashCode()
        result = 31 * result + globalP2.x.hashCode()
        result = 31 * result + globalP2.y.hashCode()
        result = 31 * result + strokeColor
        result = 31 * result + strokeWidth.hashCode()
        result = 31 * result + doubleStrokeColor
        result = 31 * result + doubleStrokeWidth.hashCode()
        result = 31 * result + tripleStrokeColor
        result = 31 * result + tripleStrokeWidth.hashCode()
        result = 31 * result + isRoughStroke.hashCode()
        result = 31 * result + roughStrokeRoughness.hashCode()
        result = 31 * result + (textureBitmap?.hashCode() ?: 0)
        result = 31 * result + textureOffsetX.hashCode()
        result = 31 * result + textureOffsetY.hashCode()
        result = 31 * result + (patternName?.hashCode() ?: 0)
        result = 31 * result + patternColor
        result = 31 * result + patternAlpha
        result = 31 * result + patternScale.hashCode()
        result = 31 * result + patternRotation.hashCode()
        result = 31 * result + (patternParams?.hashCode() ?: 0)
        result = 31 * result + currentEffect.hashCode()
        result = 31 * result + secondaryEffect.hashCode()
        result = 31 * result + tertiaryEffect.hashCode()
        result = 31 * result + effectSeed.hashCode()
        result = 31 * result + glitchSeed.hashCode()
        result = 31 * result + decaySeed.hashCode()
        result = 31 * result + woodScratchSeed.hashCode()
        result = 31 * result + blurRadius.hashCode()
        result = 31 * result + isGradientBlur.hashCode()
        result = 31 * result + blurLeft.hashCode()
        result = 31 * result + blurRight.hashCode()
        result = 31 * result + blurAngle.hashCode()
        result = 31 * result + longShadowLength.hashCode()
        result = 31 * result + longShadowColor
        result = 31 * result + longShadowAngle.hashCode()
        result = 31 * result + motionBlurLength.hashCode()
        result = 31 * result + motionBlurAngle
        result = 31 * result + motionBlurKernelSize
        result = 31 * result + motionBlurOffset.hashCode()
        result = 31 * result + motionBlurVelocityX.hashCode()
        result = 31 * result + motionBlurVelocityY.hashCode()
        result = 31 * result + motionBlurWeightMode
        result = 31 * result + motionBlurShaderVersion
        result = 31 * result + halftoneDotSize.hashCode()
        result = 31 * result + halftoneDotColor
        result = 31 * result + halftoneThreshold.hashCode()
        result = 31 * result + halftoneType.hashCode()
        result = 31 * result + halftoneAlpha.hashCode()
        result = 31 * result + halftoneRange.hashCode()
        result = 31 * result + halftoneDensity.hashCode()
        result = 31 * result + halftoneFadingIntensity.hashCode()
        result = 31 * result + halftoneShape.hashCode()
        result = 31 * result + neonRadius.hashCode()
        result = 31 * result + neonColor
        result = 31 * result + neonAlpha.hashCode()
        result = 31 * result + neonInnerStrength.hashCode()
        result = 31 * result + neonOuterStrength.hashCode()
        result = 31 * result + neonKnockout.hashCode()
        result = 31 * result + neonQuality.hashCode()
        result = 31 * result + glitchIntensity.hashCode()
        result = 31 * result + pixelBlockSize.hashCode()
        result = 31 * result + chromaticShift.hashCode()
        result = 31 * result + chromaticColors.contentHashCode()
        result = 31 * result + chromaticAngle.hashCode()
        result = 31 * result + chromaticBlur.hashCode()
        result = 31 * result + multiGradientColors.contentHashCode()
        result = 31 * result + multiGradientAngle.hashCode()
        result = 31 * result + (multiGradientPositions?.contentHashCode() ?: 0)
        result = 31 * result + particleSize.hashCode()
        result = 31 * result + particleSpread.hashCode()
        result = 31 * result + particleDissolveAngle.hashCode()
        result = 31 * result + radialBlurInnerRadius.hashCode()
        result = 31 * result + radialBlurMotionStrength.hashCode()
        result = 31 * result + radialBlurCenterX.hashCode()
        result = 31 * result + radialBlurCenterY.hashCode()
        result = 31 * result + decayIntensity.hashCode()
        result = 31 * result + decayFadingLevel.hashCode()
        result = 31 * result + woodScratchIntensity.hashCode()
        result = 31 * result + woodScratchColor.hashCode()

        // Wavy & Fiery
        result = 31 * result + fieryColor
        result = 31 * result + fieryIntensity.hashCode()
        result = 31 * result + wavyIntensity.hashCode()
        result = 31 * result + wavyFrequency.hashCode()

        // Text Tail
        result = 31 * result + tailLength.hashCode()
        result = 31 * result + tailWavyIntensity.hashCode()
        result = 31 * result + tailAngle.hashCode()
        result = 31 * result + tailArrowPoint.hashCode()
        result = 31 * result + tailOffsetX.hashCode()
        result = 31 * result + tailOffsetY.hashCode()
        result = 31 * result + tailSeed.hashCode()
        result = 31 * result + tailThickness.hashCode()

        // Twist
        result = 31 * result + twistAngle.hashCode()
        result = 31 * result + twistOffsetX.hashCode()
        result = 31 * result + twistOffsetY.hashCode()
        result = 31 * result + twistRadius.hashCode()

        // Bulge & Pinch
        result = 31 * result + bulgeCenterX.hashCode()
        result = 31 * result + bulgeCenterY.hashCode()
        result = 31 * result + bulgeRadius.hashCode()
        result = 31 * result + bulgeStrength.hashCode()

        // Reflection
        result = 31 * result + reflectionAlphaStart.hashCode()
        result = 31 * result + reflectionAlphaEnd.hashCode()
        result = 31 * result + reflectionAmplitudeStart.hashCode()
        result = 31 * result + reflectionAmplitudeEnd.hashCode()
        result = 31 * result + reflectionBoundary.hashCode()
        result = 31 * result + reflectionMirror.hashCode()
        result = 31 * result + reflectionTime.hashCode()
        result = 31 * result + reflectionWavelengthStart.hashCode()
        result = 31 * result + reflectionWavelengthEnd.hashCode()
        result = 31 * result + reflectionBlur.hashCode()

        // Zoom Blur
        result = 31 * result + zoomBlurCenterX.hashCode()
        result = 31 * result + zoomBlurCenterY.hashCode()
        result = 31 * result + zoomBlurInnerRadius.hashCode()
        result = 31 * result + zoomBlurRadius.hashCode()
        result = 31 * result + zoomBlurStrength.hashCode()

        // Speed Line
        result = 31 * result + speedLineType.hashCode()
        result = 31 * result + speedLineWidth.hashCode()
        result = 31 * result + speedLineHeight.hashCode()
        result = 31 * result + speedLineCount.hashCode()
        result = 31 * result + speedLineThickness.hashCode()
        result = 31 * result + speedLineLength.hashCode()
        result = 31 * result + speedLineAdditional.hashCode()
        result = 31 * result + speedLineColor.hashCode()
        result = 31 * result + speedLineAngle.hashCode()

        // Noise
        result = 31 * result + noiseType
        result = 31 * result + noiseSeed
        result = 31 * result + noiseFrequency.hashCode()
        result = 31 * result + noiseColor
        result = 31 * result + noiseOpacity.hashCode()
        result = 31 * result + noiseThreshold.hashCode()
        result = 31 * result + noiseDensity.hashCode()
        result = 31 * result + noiseFractalType
        result = 31 * result + noiseFractalOctaves
        result = 31 * result + noiseFractalLacunarity.hashCode()
        result = 31 * result + noiseFractalGain.hashCode()
        result = 31 * result + noiseFractalWeightedStrength.hashCode()
        result = 31 * result + noiseFractalPingPongStrength.hashCode()
        result = 31 * result + noiseCellularDistanceFunction
        result = 31 * result + noiseCellularReturnType
        result = 31 * result + noiseCellularJitter.hashCode()
        result = 31 * result + noiseDomainWarpType
        result = 31 * result + noiseDomainWarpAmp.hashCode()

        // Bevel & Emboss
        result = 31 * result + bevelDepth.hashCode()
        result = 31 * result + bevelAngle
        result = 31 * result + bevelHighlightAlpha.hashCode()
        result = 31 * result + bevelShadowAlpha.hashCode()
        result = 31 * result + bevelSoftness.hashCode()

        // 3D Block Extrude
        result = 31 * result + extrudeDepth.hashCode()
        result = 31 * result + extrudeAngle
        result = 31 * result + extrudeColor
        result = 31 * result + extrudeOutlineColor
        result = 31 * result + extrudeOutlineWidth.hashCode()

        // Ink Bleed
        result = 31 * result + inkBleedIntensity.hashCode()
        result = 31 * result + inkBleedRoughness.hashCode()
        result = 31 * result + inkBleedSeed

        return result
    }

    /**
     * Drops the warp/morph caches that were baked for the previous string. The caches are also
     * keyed by content hashes, but clearing them here guarantees that an edited text layer can
     * never render one frame of stale glyphs (or stale effect silhouettes) while warping.
     */
    private fun invalidateWarpRenderCaches() {
        assembledWarpBmpCache?.recycle()
        assembledWarpBmpCache = null
        assembledWarpBmpHash = 0
        morphedBmpCache?.recycle()
        morphedBmpCache = null
        morphedBmpHash = 0
        erasedContentHash = -1 // force erased content to be rebuilt on the next draw
    }

    private fun getErasedContentBitmap(layout: StaticLayout, w: Float, ch: Float, pad: Float, qualityScale: Float, bmpW: Int, bmpH: Int, skipEffects: Boolean = false, viewScale: Float = 1.0f): Bitmap {
        // Dual-slot cache for skipEffects:
        // Slot A (cleanContentCache) = full effects; Slot B (fastCleanContentCache) = fast-pan.
        val fullHash = calculateCleanContentHash(w, ch, pad, qualityScale, skipEffects = false, viewScale = viewScale)
        val fullValid = cleanContentCache != null && !cleanContentCache!!.isRecycled &&
                cleanContentCache!!.width == bmpW && cleanContentCache!!.height == bmpH &&
                cleanContentHash == fullHash

        val activeCleanBmp: Bitmap
        if (skipEffects) {
            if (fullValid) {
                activeCleanBmp = cleanContentCache!!
            } else {
                val fastHash = calculateCleanContentHash(w, ch, pad, qualityScale, skipEffects = true, viewScale = viewScale)
                val fastValid = fastCleanContentCache != null && !fastCleanContentCache!!.isRecycled &&
                        fastCleanContentCache!!.width == bmpW && fastCleanContentCache!!.height == bmpH &&
                        fastCleanContentHash == fastHash
                if (!fastValid) {
                    fastCleanContentCache?.recycle()
                    val newFast = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                    val c = Canvas(newFast)
                    c.scale(qualityScale, qualityScale)
                    c.translate(pad, pad)
                    drawCleanContent(c, layout, w, ch, skipEffects = true, viewScale = viewScale)
                    fastCleanContentCache = newFast
                    fastCleanContentHash = fastHash
                    erasedContentHash = -1
                }
                activeCleanBmp = fastCleanContentCache!!
            }
        } else {
            if (!fullValid) {
                cleanContentCache?.recycle()
                val newClean = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                val c = Canvas(newClean)
                c.scale(qualityScale, qualityScale)
                c.translate(pad, pad)
                drawCleanContent(c, layout, w, ch, skipEffects = false, viewScale = viewScale)
                cleanContentCache = newClean
                cleanContentHash = fullHash
                erasedContentHash = -1 // force update erased content
            }
            activeCleanBmp = cleanContentCache!!
        }

        // 2. Ensure erasedContentCache has matching size
        if (erasedContentCache == null || erasedContentCache!!.isRecycled ||
            erasedContentCache!!.width != bmpW || erasedContentCache!!.height != bmpH) {
            erasedContentCache?.recycle()
            erasedContentCache = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            erasedContentHash = -1 // force update
        }

        // 3. Update erasedContentCache if eraseDragRevision has changed
        if (erasedContentHash != eraseDragRevision) {
            val erasedBmp = erasedContentCache!!
            val c = Canvas(erasedBmp)
            c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

            // Draw clean content
            c.drawBitmap(activeCleanBmp, 0f, 0f, null)

            // Apply Erase Mask (with scale since clean content is qualityScale-scaled)
            val isWarpActive = isWarp && (_warpMesh != null || letterWarpMeshes.isNotEmpty())
            val hasTransform = isWarpActive
            if (!hasTransform) {
                if (eraseMask != null) {
                    val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                    maskPaint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                    c.drawBitmap(eraseMask!!, null, RectF(0f, 0f, bmpW.toFloat(), bmpH.toFloat()), maskPaint)
                }

                // Apply active erase path preview (c is already scaled by qualityScale)
                if (activeErasePath != null) {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.BLACK
                        style = Paint.Style.STROKE
                        strokeWidth = activeEraseSize
                        alpha = activeEraseOpacity
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                        if (activeEraseHardness < 100) {
                            val radius = activeEraseSize / 2f
                            val blur = radius * (1f - (activeEraseHardness / 100f))
                            if (blur > 0.5f) {
                                maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
                            }
                        }
                    }
                    c.save()
                    c.scale(qualityScale, qualityScale)
                    c.translate(w / 2f + pad, getHeight() / 2f + pad)
                    c.drawPath(activeErasePath!!, p)
                    c.restore()
                }
            }
            erasedContentHash = eraseDragRevision
        }

        return erasedContentCache!!
    }

    fun recycleCache() {
        cleanContentCache?.recycle()
        cleanContentCache = null
        cleanContentHash = 0
        fastCleanContentCache?.recycle()
        fastCleanContentCache = null
        fastCleanContentHash = 0
        fullEffectBitmapCache?.recycle()
        fullEffectBitmapCache = null
        fullEffectBitmapHash = 0
        fastEffectBitmapCache?.recycle()
        fastEffectBitmapCache = null
        fastEffectBitmapHash = 0
        erasedContentCache?.recycle()
        erasedContentCache = null
        assembledWarpBmpCache?.recycle()
        assembledWarpBmpCache = null
        assembledWarpBmpHash = 0
        cachedPixelBitmap?.recycle()
        cachedPixelBitmap = null
        cachedWavyBitmap?.recycle()
        cachedWavyBitmap = null
        cachedMotionBlurBitmap?.recycle()
        cachedMotionBlurBitmap = null
        cachedMotionBlurHash = 0
        recycleMorphedCaches()
    }

    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var cachedLayout: StaticLayout? = null

    var boxWidth: Float? = null
    var fixedHeight: Float? = null

    init {
        name = "Text Layer"
        syncFlagsFromSpans()
    }

    fun generateSvgPathString(): String {
        ensureLayout()
        val layout = cachedLayout ?: return ""
        val fullText = text.toString()
        if (fullText.isEmpty()) return ""

        val w = getWidth()
        val h = getContentHeight()
        val pad = calculatePadding()

        val svgW = (w + pad * 2f).coerceAtLeast(1f)
        val svgH = (h + pad * 2f).coerceAtLeast(1f)

        // Helper to format color to SVG hex & opacity
        fun colorToHex(c: Int): String = String.format(java.util.Locale.US, "#%06X", 0xFFFFFF and c)
        fun colorToOpacity(c: Int): String = String.format(java.util.Locale.US, "%.2f", Color.alpha(c) / 255f)

        val srcRect = RectF(-w / 2f, -h / 2f, w / 2f, h / 2f)
        val perspectiveMatrix = if (isPerspective && perspectivePoints != null) calculatePerspectiveMatrix(srcRect, perspectivePoints!!) else null

        // Collect character paths with transforms applied
        val combinedGlyphPath = Path()
        val tempPaint = TextPaint(textPaint)

        val lineCount = layout.lineCount
        for (line in 0 until lineCount) {
            val lineStart = layout.getLineStart(line)
            val lineEnd = layout.getLineEnd(line)
            val baseline = layout.getLineBaseline(line).toFloat()

            for (i in lineStart until lineEnd) {
                val c = fullText[i]
                if (c.isWhitespace()) continue

                val charPath = Path()
                val xPos = layout.getPrimaryHorizontal(i)
                tempPaint.getTextPath(fullText, i, i + 1, xPos, baseline, charPath)

                // Check spans (PositionShiftSpan / BaselineShiftSpan)
                val posSpans = text.getSpans(i, i + 1, com.astral.typer.utils.PositionShiftSpan::class.java)
                val baseSpans = text.getSpans(i, i + 1, com.astral.typer.utils.BaselineShiftSpan::class.java)
                var shiftX = 0f
                var shiftY = 0f
                if (posSpans.isNotEmpty()) {
                    shiftX += posSpans[0].shiftX
                    shiftY += posSpans[0].shiftY
                }
                if (baseSpans.isNotEmpty()) {
                    shiftY += baseSpans[0].shiftY
                }
                if (shiftX != 0f || shiftY != 0f) {
                    charPath.offset(shiftX, shiftY)
                }

                // Apply Warp or Perspective if active
                if (isWarpActive || isPerspective) {
                    val segments = androidx.core.graphics.PathUtils.flatten(charPath, 0.1f)
                    val warpedPath = Path()
                    var subpathStartX = Float.NaN
                    var subpathStartY = Float.NaN
                    var lastX = Float.NaN
                    var lastY = Float.NaN
                    val outPoint = FloatArray(2)

                    for (seg in segments) {
                        var sx = seg.start.x
                        var sy = seg.start.y
                        var ex = seg.end.x
                        var ey = seg.end.y

                        if (isWarpActive) {
                            val charMesh = letterWarpMeshes[i]
                            if (charMesh != null) {
                                val bounds = getWarpTargetBounds(i)
                                var u = if (bounds.width() > 0) (sx - bounds.left) / bounds.width() else 0.5f
                                var v = if (bounds.height() > 0) (sy - bounds.top) / bounds.height() else 0.5f
                                evaluateBezierSurfaceForCharacter(i, u, v, outPoint)
                                sx = outPoint[0] + w / 2f
                                sy = outPoint[1] + h / 2f

                                u = if (bounds.width() > 0) (ex - bounds.left) / bounds.width() else 0.5f
                                v = if (bounds.height() > 0) (ey - bounds.top) / bounds.height() else 0.5f
                                evaluateBezierSurfaceForCharacter(i, u, v, outPoint)
                                ex = outPoint[0] + w / 2f
                                ey = outPoint[1] + h / 2f
                            } else if (_warpMesh != null) {
                                var u = if (w > 0) sx / w else 0.5f
                                var v = if (h > 0) sy / h else 0.5f
                                evaluateFullLayerBezierSurface(u, v, outPoint)
                                sx = outPoint[0] + w / 2f
                                sy = outPoint[1] + h / 2f

                                u = if (w > 0) ex / w else 0.5f
                                v = if (h > 0) ey / h else 0.5f
                                evaluateFullLayerBezierSurface(u, v, outPoint)
                                ex = outPoint[0] + w / 2f
                                ey = outPoint[1] + h / 2f
                            }
                        }

                        if (isPerspective && perspectiveMatrix != null) {
                            val pts = floatArrayOf(sx - w / 2f, sy - h / 2f, ex - w / 2f, ey - h / 2f)
                            perspectiveMatrix.mapPoints(pts)
                            sx = pts[0] + w / 2f
                            sy = pts[1] + h / 2f
                            ex = pts[2] + w / 2f
                            ey = pts[3] + h / 2f
                        }

                        if (sx != lastX || sy != lastY) {
                            if (!subpathStartX.isNaN()) {
                                warpedPath.close()
                            }
                            warpedPath.moveTo(sx, sy)
                            subpathStartX = sx
                            subpathStartY = sy
                        }
                        warpedPath.lineTo(ex, ey)
                        lastX = ex
                        lastY = ey
                    }
                    if (!subpathStartX.isNaN()) {
                        warpedPath.close()
                    }
                    combinedGlyphPath.addPath(warpedPath)
                } else {
                    combinedGlyphPath.addPath(charPath)
                }
            }
        }

        // Convert combinedGlyphPath to SVG 'd' string with padding offset and closed subpaths
        val dBuilder = StringBuilder()
        val segments = androidx.core.graphics.PathUtils.flatten(combinedGlyphPath, 0.1f)
        var subpathStartX = Float.NaN
        var subpathStartY = Float.NaN
        var lastX = Float.NaN
        var lastY = Float.NaN

        for (seg in segments) {
            val startX = seg.start.x + pad
            val startY = seg.start.y + pad
            val endX = seg.end.x + pad
            val endY = seg.end.y + pad

            if (startX != lastX || startY != lastY) {
                if (!subpathStartX.isNaN()) {
                    dBuilder.append("Z ")
                }
                dBuilder.append(String.format(java.util.Locale.US, "M %.2f %.2f ", startX, startY))
                subpathStartX = startX
                subpathStartY = startY
            }
            dBuilder.append(String.format(java.util.Locale.US, "L %.2f %.2f ", endX, endY))
            lastX = endX
            lastY = endY
        }
        if (!subpathStartX.isNaN()) {
            dBuilder.append("Z ")
        }

        val glyphD = dBuilder.toString().trim()
        if (glyphD.isEmpty()) return ""

        val defsBuilder = StringBuilder()

        // Helper to generate SVG linearGradient
        fun addLinearGradient(id: String, angle: Int, startCol: Int, midCol: Int, endCol: Int, hasMid: Boolean, startPos: Float, midPos: Float, endPos: Float) {
            val angleRad = Math.toRadians(angle.toDouble())
            val cos = Math.cos(angleRad).toFloat()
            val sin = Math.sin(angleRad).toFloat()
            val cx = pad + w / 2f
            val cy = pad + h / 2f
            val halfLen = Math.hypot((w / 2f).toDouble(), (h / 2f).toDouble()).toFloat()

            val x1 = cx - halfLen * cos
            val y1 = cy - halfLen * sin
            val x2 = cx + halfLen * cos
            val y2 = cy + halfLen * sin

            val (pStart, pMid, pEnd) = com.astral.typer.utils.GradationHelper.getSafePortions(hasMid, startPos, midPos, endPos)
            val sStart = pStart / 2f
            val sMid = pStart + pMid / 2f
            val sEnd = 1.0f - pEnd / 2f

            defsBuilder.append("    <linearGradient id=\"$id\" x1=\"${String.format(java.util.Locale.US, "%.2f", x1)}\" y1=\"${String.format(java.util.Locale.US, "%.2f", y1)}\" x2=\"${String.format(java.util.Locale.US, "%.2f", x2)}\" y2=\"${String.format(java.util.Locale.US, "%.2f", y2)}\" gradientUnits=\"userSpaceOnUse\">\n")
            defsBuilder.append("      <stop offset=\"0%\" stop-color=\"${colorToHex(startCol)}\" stop-opacity=\"${colorToOpacity(startCol)}\"/>\n")
            defsBuilder.append("      <stop offset=\"${(sStart * 100).toInt()}%\" stop-color=\"${colorToHex(startCol)}\" stop-opacity=\"${colorToOpacity(startCol)}\"/>\n")
            if (hasMid) {
                defsBuilder.append("      <stop offset=\"${(sMid * 100).toInt()}%\" stop-color=\"${colorToHex(midCol)}\" stop-opacity=\"${colorToOpacity(midCol)}\"/>\n")
            }
            defsBuilder.append("      <stop offset=\"${(sEnd * 100).toInt()}%\" stop-color=\"${colorToHex(endCol)}\" stop-opacity=\"${colorToOpacity(endCol)}\"/>\n")
            defsBuilder.append("      <stop offset=\"100%\" stop-color=\"${colorToHex(endCol)}\" stop-opacity=\"${colorToOpacity(endCol)}\"/>\n")
            defsBuilder.append("    </linearGradient>\n")
        }

        // Fill Reference
        val fillRef = if (isGradient && isGradientText) {
            addLinearGradient("textFillGrad", gradientAngle, gradientStartColor, gradientMiddleColor, gradientEndColor, hasMiddleColor, gradientStartPos, gradientMiddlePos, gradientEndPos)
            "url(#textFillGrad)"
        } else {
            colorToHex(color)
        }
        val fillOpacityAttr = if (isGradient && isGradientText) "" else " fill-opacity=\"${colorToOpacity(color)}\""

        val elementsBuilder = StringBuilder()

        // 3rd Stroke
        if (tripleStrokeWidthToUse > 0f && doubleStrokeWidthToUse > 0f && strokeWidthToUse > 0f) {
            val stroke3W = (strokeWidthToUse + doubleStrokeWidthToUse * 2f + tripleStrokeWidthToUse * 2f) * 2f
            val stroke3Ref = if (isGradient && isGradientStroke3) {
                addLinearGradient("stroke3Grad", gradientAngle, gradientStartColor, gradientMiddleColor, gradientEndColor, hasMiddleColor, gradientStartPos, gradientMiddlePos, gradientEndPos)
                "url(#stroke3Grad)"
            } else {
                colorToHex(tripleStrokeColor)
            }
            val stroke3Opacity = if (isGradient && isGradientStroke3) "" else " stroke-opacity=\"${colorToOpacity(tripleStrokeColor)}\""
            elementsBuilder.append("  <path d=\"$glyphD\" fill=\"none\" stroke=\"$stroke3Ref\"$stroke3Opacity stroke-width=\"${String.format(java.util.Locale.US, "%.2f", stroke3W)}\" stroke-linejoin=\"round\" stroke-linecap=\"round\" />\n")
        }

        // 2nd Stroke
        if (doubleStrokeWidthToUse > 0f && strokeWidthToUse > 0f) {
            val stroke2W = (strokeWidthToUse + doubleStrokeWidthToUse * 2f) * 2f
            val stroke2Ref = if (isGradient && isGradientStroke2) {
                addLinearGradient("stroke2Grad", gradientAngle, gradientStartColor, gradientMiddleColor, gradientEndColor, hasMiddleColor, gradientStartPos, gradientMiddlePos, gradientEndPos)
                "url(#stroke2Grad)"
            } else {
                colorToHex(doubleStrokeColor)
            }
            val stroke2Opacity = if (isGradient && isGradientStroke2) "" else " stroke-opacity=\"${colorToOpacity(doubleStrokeColor)}\""
            elementsBuilder.append("  <path d=\"$glyphD\" fill=\"none\" stroke=\"$stroke2Ref\"$stroke2Opacity stroke-width=\"${String.format(java.util.Locale.US, "%.2f", stroke2W)}\" stroke-linejoin=\"round\" stroke-linecap=\"round\" />\n")
        }

        // 1st Stroke
        if (strokeWidthToUse > 0f) {
            val stroke1W = strokeWidthToUse * 2f
            val stroke1Ref = if (isGradient && isGradientStroke1) {
                addLinearGradient("stroke1Grad", gradientAngle, gradientStartColor, gradientMiddleColor, gradientEndColor, hasMiddleColor, gradientStartPos, gradientMiddlePos, gradientEndPos)
                "url(#stroke1Grad)"
            } else {
                colorToHex(strokeColor)
            }
            val stroke1Opacity = if (isGradient && isGradientStroke1) "" else " stroke-opacity=\"${colorToOpacity(strokeColor)}\""
            elementsBuilder.append("  <path d=\"$glyphD\" fill=\"none\" stroke=\"$stroke1Ref\"$stroke1Opacity stroke-width=\"${String.format(java.util.Locale.US, "%.2f", stroke1W)}\" stroke-linejoin=\"round\" stroke-linecap=\"round\" />\n")
        }

        // Text Fill Path
        elementsBuilder.append("  <path d=\"$glyphD\" fill=\"$fillRef\"$fillOpacityAttr stroke=\"none\" />\n")

        val svgBuilder = StringBuilder()
        svgBuilder.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        svgBuilder.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"${svgW.toInt()}\" height=\"${svgH.toInt()}\" viewBox=\"0 0 ${String.format(java.util.Locale.US, "%.2f %.2f", svgW, svgH)}\">\n")
        if (defsBuilder.isNotEmpty()) {
            svgBuilder.append("  <defs>\n")
            svgBuilder.append(defsBuilder.toString())
            svgBuilder.append("  </defs>\n")
        }
        svgBuilder.append(elementsBuilder.toString())
        svgBuilder.append("</svg>")

        return svgBuilder.toString()
    }

    override fun clone(): Layer {
        val str = try { this._text.toString() } catch (e: Exception) { "Double tap to edit" } ?: "Double tap to edit"
        val newLayer = TextLayer(str, this.color)
        newLayer.isBold = this.isBold
        newLayer.isItalic = this.isItalic
        newLayer.isUnderline = this.isUnderline
        newLayer.isStrikethrough = this.isStrikethrough
        newLayer.caseType = this.caseType
        newLayer.transformTypes = this.transformTypes.toMutableSet()
        newLayer.transformSizeMultiplier = this.transformSizeMultiplier
        newLayer.transformAngleMultiplier = this.transformAngleMultiplier
        newLayer.transformDotsMultiplier = this.transformDotsMultiplier
        newLayer.flagIntensity = this.flagIntensity
        newLayer.text = SpannableStringBuilder(this.text)
        newLayer.fontSize = this.fontSize
        newLayer.typeface = this.typeface
        newLayer.fontPath = this.fontPath
        newLayer.textAlign = this.textAlign
        newLayer.isJustified = this.isJustified
        newLayer.letterSpacing = this.letterSpacing
        newLayer.lineSpacing = this.lineSpacing
        newLayer.textWeight = this.textWeight

        newLayer.isSelected = this.isSelected
        newLayer.opacity = this.opacity
        newLayer.blendMode = this.blendMode
        newLayer.isOpacityGradient = this.isOpacityGradient
        newLayer.opacityStart = this.opacityStart
        newLayer.opacityEnd = this.opacityEnd
        newLayer.opacityAngle = this.opacityAngle

        newLayer.shadowColor = this.shadowColor
        newLayer.shadowRadius = this.shadowRadius
        newLayer.shadowDx = this.shadowDx
        newLayer.shadowDy = this.shadowDy
        newLayer.isDropShadowIncludeStroke = this.isDropShadowIncludeStroke
        newLayer.isMotionShadow = this.isMotionShadow
        newLayer.isMotionShadowIncludeStroke = this.isMotionShadowIncludeStroke
        newLayer.isMotionShadowTwoWay = this.isMotionShadowTwoWay
        newLayer.motionShadowAngle = this.motionShadowAngle
        newLayer.motionShadowDistance = this.motionShadowDistance
        newLayer.motionShadowDx = this.motionShadowDx
        newLayer.motionShadowDy = this.motionShadowDy
        newLayer.motionShadowThickness = this.motionShadowThickness
        newLayer.motionShadowSmoothness = this.motionShadowSmoothness
        newLayer.motionShadowKernelSize = this.motionShadowKernelSize
        newLayer.shadowThickness = this.shadowThickness
        newLayer.isTextBlending = this.isTextBlending
        newLayer.highlightCornerRadius = this.highlightCornerRadius
        newLayer.highlightPaddingTop = this.highlightPaddingTop
        newLayer.highlightPaddingRight = this.highlightPaddingRight
        newLayer.highlightPaddingBottom = this.highlightPaddingBottom
        newLayer.highlightPaddingLeft = this.highlightPaddingLeft
        newLayer.blendingStrength = this.blendingStrength

        newLayer.isGradient = this.isGradient
        newLayer.gradientStartColor = this.gradientStartColor
        newLayer.gradientEndColor = this.gradientEndColor
        newLayer.gradientAngle = this.gradientAngle
        newLayer.hasMiddleColor = this.hasMiddleColor
        newLayer.gradientMiddleColor = this.gradientMiddleColor
        newLayer.gradientStartPos = this.gradientStartPos
        newLayer.gradientMiddlePos = this.gradientMiddlePos
        newLayer.gradientEndPos = this.gradientEndPos
        newLayer.isGradientText = this.isGradientText
        newLayer.isGradientStroke1 = this.isGradientStroke1
        newLayer.isGradientStroke2 = this.isGradientStroke2
        newLayer.isGradientStroke3 = this.isGradientStroke3
        newLayer.isGradientShadow = this.isGradientShadow
        newLayer.isGlobalGradient = this.isGlobalGradient
        newLayer.globalP1 = PointF(this.globalP1.x, this.globalP1.y)
        newLayer.globalP2 = PointF(this.globalP2.x, this.globalP2.y)
        newLayer.strokeColor = this.strokeColor
        newLayer.strokeWidth = this.strokeWidth
        newLayer.doubleStrokeColor = this.doubleStrokeColor
        newLayer.doubleStrokeWidth = this.doubleStrokeWidth
        newLayer.tripleStrokeColor = this.tripleStrokeColor
        newLayer.tripleStrokeWidth = this.tripleStrokeWidth
        newLayer.isRoughStroke = this.isRoughStroke
        newLayer.roughStrokeRoughness = this.roughStrokeRoughness
        newLayer.boxWidth = this.boxWidth
        newLayer.fixedHeight = this.fixedHeight
        newLayer.isOval = this.isOval

        newLayer.isPerspective = this.isPerspective
        newLayer.perspectivePoints = this.perspectivePoints?.clone()

        newLayer.isWarp = this.isWarp
        newLayer._warpRows = this._warpRows
        newLayer._warpCols = this._warpCols
        newLayer._warpMesh = this._warpMesh?.clone()

        newLayer.selectedWarpIndex = this.selectedWarpIndex
        newLayer.letterWarpMeshes = this.letterWarpMeshes.mapValues { it.value.clone() }.toMutableMap()
        newLayer.letterWarpRows = this.letterWarpRows.toMutableMap()
        newLayer.letterWarpCols = this.letterWarpCols.toMutableMap()

        newLayer.textureBitmap = this.textureBitmap
        newLayer.textureOffsetX = this.textureOffsetX
        newLayer.textureOffsetY = this.textureOffsetY

        newLayer.patternName = this.patternName
        newLayer.patternColor = this.patternColor
        newLayer.patternAlpha = this.patternAlpha
        newLayer.patternScale = this.patternScale
        newLayer.patternRotation = this.patternRotation
        newLayer.patternParams = this.patternParams

        if (this.eraseMask != null) {
            newLayer.eraseMask = this.eraseMask!!.copy(this.eraseMask!!.config, true)
        }

        // Clone paths (Paths are mutable, need deep copy)
        for (p in this.erasePaths) {
            newLayer.erasePaths.add(ErasePathData(Path(p.path), p.size, p.opacity, p.hardness, p.points.toList()))
        }

        newLayer.currentEffect = this.currentEffect
        newLayer.secondaryEffect = this.secondaryEffect
        newLayer.tertiaryEffect = this.tertiaryEffect
        newLayer.blurRadius = this.blurRadius
        newLayer.longShadowLength = this.longShadowLength
        newLayer.longShadowColor = this.longShadowColor
        newLayer.longShadowAngle = this.longShadowAngle
        newLayer.motionBlurLength = this.motionBlurLength
        newLayer.motionBlurAngle = this.motionBlurAngle
        newLayer.motionBlurKernelSize = this.motionBlurKernelSize
        newLayer.motionBlurOffset = this.motionBlurOffset
        newLayer.motionBlurVelocityX = this.motionBlurVelocityX
        newLayer.motionBlurVelocityY = this.motionBlurVelocityY
        newLayer.motionBlurWeightMode = this.motionBlurWeightMode
        newLayer.motionBlurShaderVersion = this.motionBlurShaderVersion
        newLayer.halftoneDotSize = this.halftoneDotSize
        newLayer.halftoneDotColor = this.halftoneDotColor
        newLayer.halftoneThreshold = this.halftoneThreshold
        newLayer.halftoneType = this.halftoneType
        newLayer.halftoneAlpha = this.halftoneAlpha
        newLayer.halftoneRange = this.halftoneRange
        newLayer.halftoneDensity = this.halftoneDensity
        newLayer.halftoneFadingIntensity = this.halftoneFadingIntensity
        newLayer.halftoneShape = this.halftoneShape
        newLayer.neonRadius = this.neonRadius
        newLayer.neonColor = this.neonColor
        newLayer.neonAlpha = this.neonAlpha
        newLayer.neonInnerStrength = this.neonInnerStrength
        newLayer.neonOuterStrength = this.neonOuterStrength
        newLayer.neonKnockout = this.neonKnockout
        newLayer.neonQuality = this.neonQuality
        newLayer.glitchIntensity = this.glitchIntensity
        newLayer.glitchAmount = this.glitchAmount
        newLayer.glitchDistance = this.glitchDistance
        newLayer.glitchDirection = this.glitchDirection
        newLayer.pixelBlockSize = this.pixelBlockSize
        newLayer.chromaticShift = this.chromaticShift
        newLayer.chromaticColors = this.chromaticColors.clone()
        newLayer.chromaticAngle = this.chromaticAngle
        newLayer.chromaticBlur = this.chromaticBlur
        newLayer.effectSeed = this.effectSeed
        newLayer.glitchSeed = this.glitchSeed
        newLayer.decaySeed = this.decaySeed
        newLayer.woodScratchSeed = this.woodScratchSeed

        newLayer.fieryColor = this.fieryColor
        newLayer.fieryIntensity = this.fieryIntensity
        newLayer.wavyIntensity = this.wavyIntensity
        newLayer.wavyFrequency = this.wavyFrequency
        newLayer.particleSize = this.particleSize
        newLayer.particleSpread = this.particleSpread
        newLayer.particleDissolveAngle = this.particleDissolveAngle

        newLayer.multiGradientColors = this.multiGradientColors.clone()
        newLayer.multiGradientAngle = this.multiGradientAngle
        newLayer.multiGradientPositions = this.multiGradientPositions?.clone()

        newLayer.radialBlurInnerRadius = this.radialBlurInnerRadius
        newLayer.radialBlurMotionStrength = this.radialBlurMotionStrength
        newLayer.radialBlurCenterX = this.radialBlurCenterX
        newLayer.radialBlurCenterY = this.radialBlurCenterY
        newLayer.decayIntensity = this.decayIntensity
        newLayer.decayFadingLevel = this.decayFadingLevel
        newLayer.woodScratchIntensity = this.woodScratchIntensity
        newLayer.woodScratchColor = this.woodScratchColor

        // Twist
        newLayer.twistAngle = this.twistAngle
        newLayer.twistOffsetX = this.twistOffsetX
        newLayer.twistOffsetY = this.twistOffsetY
        newLayer.twistRadius = this.twistRadius

        // Bulge & Pinch
        newLayer.bulgeCenterX = this.bulgeCenterX
        newLayer.bulgeCenterY = this.bulgeCenterY
        newLayer.bulgeRadius = this.bulgeRadius
        newLayer.bulgeStrength = this.bulgeStrength

        // Reflection
        newLayer.reflectionAlphaStart = this.reflectionAlphaStart
        newLayer.reflectionAlphaEnd = this.reflectionAlphaEnd
        newLayer.reflectionAmplitudeStart = this.reflectionAmplitudeStart
        newLayer.reflectionAmplitudeEnd = this.reflectionAmplitudeEnd
        newLayer.reflectionBoundary = this.reflectionBoundary
        newLayer.reflectionMirror = this.reflectionMirror
        newLayer.reflectionTime = this.reflectionTime
        newLayer.reflectionWavelengthStart = this.reflectionWavelengthStart
        newLayer.reflectionWavelengthEnd = this.reflectionWavelengthEnd
        newLayer.reflectionBlur = this.reflectionBlur

        // Bevel & Emboss
        newLayer.bevelDepth = this.bevelDepth
        newLayer.bevelAngle = this.bevelAngle
        newLayer.bevelHighlightAlpha = this.bevelHighlightAlpha
        newLayer.bevelShadowAlpha = this.bevelShadowAlpha
        newLayer.bevelSoftness = this.bevelSoftness

        // 3D Block Extrude
        newLayer.extrudeDepth = this.extrudeDepth
        newLayer.extrudeAngle = this.extrudeAngle
        newLayer.extrudeColor = this.extrudeColor
        newLayer.extrudeOutlineColor = this.extrudeOutlineColor
        newLayer.extrudeOutlineWidth = this.extrudeOutlineWidth

        // Ink Bleed
        newLayer.inkBleedIntensity = this.inkBleedIntensity
        newLayer.inkBleedRoughness = this.inkBleedRoughness
        newLayer.inkBleedSeed = this.inkBleedSeed

        // Blur & Gradient strength
        newLayer.gradientStrength = this.gradientStrength
        newLayer.isGradientBlur = this.isGradientBlur
        newLayer.blurLeft = this.blurLeft
        newLayer.blurRight = this.blurRight
        newLayer.blurAngle = this.blurAngle
        newLayer.silhouetteColor = this.silhouetteColor

        // Zoom Blur
        newLayer.zoomBlurCenterX = this.zoomBlurCenterX
        newLayer.zoomBlurCenterY = this.zoomBlurCenterY
        newLayer.zoomBlurInnerRadius = this.zoomBlurInnerRadius
        newLayer.zoomBlurRadius = this.zoomBlurRadius
        newLayer.zoomBlurStrength = this.zoomBlurStrength

        // Speed Line
        newLayer.speedLineType = this.speedLineType
        newLayer.speedLineWidth = this.speedLineWidth
        newLayer.speedLineHeight = this.speedLineHeight
        newLayer.speedLineCount = this.speedLineCount
        newLayer.speedLineThickness = this.speedLineThickness
        newLayer.speedLineLength = this.speedLineLength
        newLayer.speedLineAdditional = this.speedLineAdditional
        newLayer.speedLineColor = this.speedLineColor
        newLayer.speedLineAngle = this.speedLineAngle

        // Noise
        newLayer.noiseType = this.noiseType
        newLayer.noiseSeed = this.noiseSeed
        newLayer.noiseFrequency = this.noiseFrequency
        newLayer.noiseColor = this.noiseColor
        newLayer.noiseOpacity = this.noiseOpacity
        newLayer.noiseThreshold = this.noiseThreshold
        newLayer.noiseDensity = this.noiseDensity
        newLayer.noiseFractalType = this.noiseFractalType
        newLayer.noiseFractalOctaves = this.noiseFractalOctaves
        newLayer.noiseFractalLacunarity = this.noiseFractalLacunarity
        newLayer.noiseFractalGain = this.noiseFractalGain
        newLayer.noiseFractalWeightedStrength = this.noiseFractalWeightedStrength
        newLayer.noiseFractalPingPongStrength = this.noiseFractalPingPongStrength
        newLayer.noiseCellularDistanceFunction = this.noiseCellularDistanceFunction
        newLayer.noiseCellularReturnType = this.noiseCellularReturnType
        newLayer.noiseCellularJitter = this.noiseCellularJitter
        newLayer.noiseDomainWarpType = this.noiseDomainWarpType
        newLayer.noiseDomainWarpAmp = this.noiseDomainWarpAmp

        // Text Tail
        newLayer.tailLength = this.tailLength
        newLayer.tailWavyIntensity = this.tailWavyIntensity
        newLayer.tailAngle = this.tailAngle
        newLayer.tailArrowPoint = this.tailArrowPoint
        newLayer.tailOffsetX = this.tailOffsetX
        newLayer.tailOffsetY = this.tailOffsetY
        newLayer.tailSeed = this.tailSeed
        newLayer.tailThickness = this.tailThickness

        newLayer.x = this.x
        newLayer.y = this.y
        newLayer.rotation = this.rotation
        newLayer.scaleX = this.scaleX
        newLayer.scaleY = this.scaleY
        newLayer.isVisible = this.isVisible
        newLayer.isLocked = this.isLocked
        newLayer.isClipped = this.isClipped
        newLayer.groupId = this.groupId
        newLayer.groupName = this.groupName
        newLayer.name = this.name

        return newLayer
    }

    override fun addErasePath(path: Path, size: Float, opacity: Int, hardness: Float, points: List<ErasePoint>) {
        erasePaths.add(ErasePathData(Path(path), size, opacity, hardness, points))
        // We also need to update the bitmap to reflect this change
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
             color = Color.BLACK
             style = Paint.Style.STROKE
             strokeWidth = size
             this.alpha = opacity
             strokeCap = Paint.Cap.ROUND
             strokeJoin = Paint.Join.ROUND
             if (hardness < 100) {
                 val radius = size / 2f
                 val blur = radius * (1f - (hardness / 100f))
                 if (blur > 0.5f) {
                    maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
                 }
             }
        }
        c.save()
        val pad = calculatePadding()
        c.translate(getWidth() / 2f + pad, getHeight() / 2f + pad)
        c.drawPath(path, p)
        c.restore()
        erasedContentHash = -1
    }

    override fun undoLastErasePath(baseMask: Bitmap?) {
        if (erasePaths.isNotEmpty()) {
            erasePaths.removeAt(erasePaths.size - 1)
            rebuildEraseMask(baseMask)
        }
    }

    override fun rebuildEraseMask(baseMask: Bitmap?) {
        val pad = calculatePadding()
        val baseW = getWidth().toInt().coerceAtLeast(1)
        val baseH = getHeight().toInt().coerceAtLeast(1)
        val maskW = (baseW + pad * 2).toInt().coerceAtLeast(1)
        val maskH = (baseH + pad * 2).toInt().coerceAtLeast(1)

        // New clean bitmap
        val newMask = Bitmap.createBitmap(maskW, maskH, Bitmap.Config.ARGB_8888)
        val c = Canvas(newMask)
        c.drawColor(Color.TRANSPARENT)

        // Draw base mask if exists (loaded from file)
        if (baseMask != null) {
             c.drawBitmap(baseMask, 0f, 0f, null)
        }

        // Draw all paths with center-origin translation
        c.save()
        c.translate(baseW / 2f + pad, baseH / 2f + pad)
        for (data in erasePaths) {
             val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                 color = Color.BLACK
                 style = Paint.Style.STROKE
                 strokeWidth = data.size
                 this.alpha = data.opacity
                 strokeCap = Paint.Cap.ROUND
                 strokeJoin = Paint.Join.ROUND
                 if (data.hardness < 100) {
                     val radius = data.size / 2f
                     val blur = radius * (1f - (data.hardness / 100f))
                     if (blur > 0.5f) {
                        maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
                     }
                 }
             }
             c.drawPath(data.path, p)
        }
        c.restore()
        eraseMask = newMask
        erasedContentHash = -1
    }

    fun getBaseWidth(): Float {
        ensureLayout()
        if (boxWidth != null && boxWidth!! > 0) return boxWidth!!
        return (cachedLayout?.width?.toFloat() ?: 0f)
    }

    fun getBaseHeight(): Float {
        ensureLayout()
        if (fixedHeight != null && fixedHeight!! > 0) return fixedHeight!!
        return (cachedLayout?.height?.toFloat() ?: 0f)
    }

    override fun getWidth(): Float {
        ensureLayout()
        if (boxWidth != null && boxWidth!! > 0) return boxWidth!!
        return (cachedLayout?.width?.toFloat() ?: 0f)
    }

    override fun getHeight(): Float {
        ensureLayout()
        if (fixedHeight != null && fixedHeight!! > 0) return fixedHeight!!
        return (cachedLayout?.height?.toFloat() ?: 0f)
    }

    // Internal method to get actual content height (for scrolling/positioning if needed)
    fun getContentHeight(): Float {
        ensureLayout()
        return cachedLayout?.height?.toFloat() ?: 0f
    }

    override fun calculatePadding(): Float {
        val maxSpanStroke = (_text as? Spannable)?.let {
            try {
                it.getSpans(0, it.length, StrokeSpan::class.java)?.maxOfOrNull { s -> s.strokeWidth } ?: 0f
            } catch (e: Throwable) {
                0f
            }
        } ?: 0f
        val weightExpansion = kotlin.math.max(0f, getTextWeightStrokePx())
        var p = Math.max(strokeWidthToUse, maxSpanStroke) + doubleStrokeWidthToUse + tripleStrokeWidthToUse + weightExpansion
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
                    // Speed lines are composited directly onto the text fill using SRC_ATOP,
                    // so they are strictly clipped within the text boundary and require zero outer padding expansion.
                }
                TextEffectType.TEXT_TAIL -> {
                    if (tailLength > 0f) {
                        val rad = Math.toRadians(tailAngle.toDouble())
                        val extX = tailLength * Math.abs(Math.cos(rad)).toFloat() + Math.abs(tailOffsetX)
                        val extY = tailLength * Math.abs(Math.sin(rad)).toFloat() + Math.abs(tailOffsetY)
                        val waveMargin = tailWavyIntensity * 1.25f
                        val arrowMargin = if (tailArrowPoint) (fontSize * 0.35f).coerceAtLeast(24f) else 0f
                        val expansion = (Math.max(extX, extY) + waveMargin + tailThickness * 0.5f + arrowMargin + 16f)
                            .coerceAtMost(600f)
                        effectExpansion = Math.max(effectExpansion, expansion)
                    }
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

    private fun ensureLayout() {
        textPaint.textSize = fontSize
        textPaint.color = color
        textPaint.typeface = typeface
        textPaint.alpha = 255
        textPaint.letterSpacing = letterSpacing
        textPaint.clearShadowLayer()

        // Texture Application (Legacy)
        if (textureBitmap != null) {
            val shader = android.graphics.BitmapShader(textureBitmap!!, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            val matrix = Matrix()
            matrix.postTranslate(textureOffsetX, textureOffsetY)
            shader.setLocalMatrix(matrix)
            textPaint.shader = shader
        } else {
            textPaint.shader = null
        }

        // Apply Transforms to a temporary SpannableStringBuilder
        val tempText = SpannableStringBuilder(text)
        val len = tempText.length

        if (len > 0) {
            val hasB2S = transformTypes.contains("Bigger to Smaller")
            val hasS2B = transformTypes.contains("Smaller to Bigger")
            val hasZigZag = transformTypes.contains("Zig-Zag")
            val hasConvex = transformTypes.contains("Convex Upward")
            val hasConcave = transformTypes.contains("Concave Downward")
            val hasFlag = transformTypes.contains("Flag")
            val hasFlipFlag = transformTypes.contains("Flip Flag")
            val hasDots = transformTypes.contains("Centered Double/Triple Dots")

            val baseSizes: FloatArray? = if (hasB2S || hasS2B) {
                FloatArray(len) { idx ->
                    text.getSpans(idx, idx + 1, android.text.style.AbsoluteSizeSpan::class.java)
                        .lastOrNull { text.getSpanStart(it) <= idx && text.getSpanEnd(it) >= idx + 1 }
                        ?.size?.toFloat() ?: fontSize
                }.also {
                    val existingSizeSpans = tempText.getSpans(0, len, android.text.style.AbsoluteSizeSpan::class.java)
                    for (s in existingSizeSpans) tempText.removeSpan(s)
                }
            } else null

            for (i in 0 until len) {
                val c = tempText[i]
                if (c.isWhitespace()) {
                    if (baseSizes != null && baseSizes[i] != fontSize) {
                        tempText.setSpan(android.text.style.AbsoluteSizeSpan(baseSizes[i].toInt().coerceAtLeast(10)), i, i + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    continue
                }

                val progress = if (len > 1) i.toFloat() / (len - 1) else 0.5f

                    // Size transforms (combine with any manual per-character AbsoluteSizeSpan)
                    val charBaseSize = baseSizes?.get(i) ?: fontSize
                    if (hasB2S) {
                        val newSize = (charBaseSize * (1f + (0.5f - progress) * transformSizeMultiplier)).toInt().coerceAtLeast(10)
                        tempText.setSpan(android.text.style.AbsoluteSizeSpan(newSize), i, i + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    } else if (hasS2B) {
                        val newSize = (charBaseSize * (1f + (progress - 0.5f) * transformSizeMultiplier)).toInt().coerceAtLeast(10)
                        tempText.setSpan(android.text.style.AbsoluteSizeSpan(newSize), i, i + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }

                    // Position transforms
                    var shiftY = 0f
                    if (hasZigZag) {
                        shiftY = if (i % 2 == 0) -fontSize * 0.3f else fontSize * 0.3f
                    } else if (hasFlag) {
                        shiftY = Math.sin(progress * Math.PI * 2.0).toFloat() * (fontSize * 0.2f * flagIntensity)
                    } else if (hasFlipFlag) {
                        // Same wave, opposite direction
                        shiftY = -Math.sin(progress * Math.PI * 2.0).toFloat() * (fontSize * 0.2f * flagIntensity)
                    } else if (hasConvex) {
                        // Parabola pointing down (middle is higher)
                        val x = progress * 2f - 1f // -1 to 1
                        shiftY = (x * x - 1f) * (fontSize * 0.5f * transformAngleMultiplier)
                    } else if (hasConcave) {
                        // Parabola pointing up (middle is lower)
                        val x = progress * 2f - 1f
                        shiftY = (1f - x * x) * (fontSize * 0.5f * transformAngleMultiplier)
                    }

                    // Check if there's already a PositionShiftSpan from manual D-pad
                    val existingPosSpans = tempText.getSpans(i, i + 1, com.astral.typer.utils.PositionShiftSpan::class.java)
                    if (existingPosSpans.isNotEmpty()) {
                        val posSpan = existingPosSpans[0]
                        // Combine shifts into a single PositionShiftSpan to avoid Android rendering only one ReplacementSpan
                        val combinedShiftY = shiftY + posSpan.shiftY
                        tempText.removeSpan(posSpan)
                        tempText.setSpan(com.astral.typer.utils.PositionShiftSpan(posSpan.shiftX, combinedShiftY), i, i + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    } else if (shiftY != 0f) {
                    tempText.setSpan(com.astral.typer.utils.BaselineShiftSpan(shiftY), i, i + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }

            // Centered Double/Triple Dots
            if (hasDots) {
                // Find all sequences of 2 or 3 dots.
                // Regex matches 2 or 3 dots that are NOT part of a longer sequence of dots.
                val regex = Regex("(?<!\\.)\\.{2,3}(?!\\.)")
                val matches = regex.findAll(tempText.toString())
                for (match in matches) {
                    // Shift the dots up by half the font size to center them vertically
                    tempText.setSpan(com.astral.typer.utils.BaselineShiftSpan(-fontSize * transformDotsMultiplier), match.range.first, match.range.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }

        val desiredWidth = StaticLayout.getDesiredWidth(tempText, textPaint)
        val layoutWidth = if (boxWidth != null && boxWidth!! > 0) {
            boxWidth!!.toInt()
        } else {
            desiredWidth.toInt() + 10
        }

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {

            // Helper to create a fresh builder (Builders cannot be reused after build())
            fun createBuilder(): StaticLayout.Builder {
                val b = StaticLayout.Builder.obtain(
                    tempText, 0, tempText.length, textPaint, layoutWidth.coerceAtLeast(10)
                ).setAlignment(textAlign)
                 .setLineSpacing(lineSpacing, 1.0f)
                 .setHyphenationFrequency(if (isJustified) Layout.HYPHENATION_FREQUENCY_NORMAL else Layout.HYPHENATION_FREQUENCY_NONE)
                 .setBreakStrategy(if (isJustified) Layout.BREAK_STRATEGY_BALANCED else Layout.BREAK_STRATEGY_HIGH_QUALITY)

                if (isJustified && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    b.setJustificationMode(1)
                }
                return b
            }

            var builder = createBuilder()

            // Oval Shape Support (API 23+)
            if (isOval && boxWidth != null && boxWidth!! > 0) {
                // Heuristic: Iterate to find height and indents
                // Pass 1: Build basic layout to estimate height (Rectangular)
                // This consumes the first builder
                val tempLayout = builder.build()
                val rectHeight = tempLayout.height

                // Estimate target height for Oval (Area compensation: Oval fits less text than Rect)
                // A_rect = w*h. A_oval = (PI/4)*w*h_oval. To wrap same text: h_oval approx 1.27 * h_rect.
                val targetHeight = (rectHeight * 1.3f).toInt()

                val halfH = targetHeight / 2f
                val halfW = layoutWidth / 2f

                // Estimate lines based on temp layout
                val lineCount = tempLayout.lineCount
                val avgLineHeight = if(lineCount > 0) rectHeight.toFloat() / lineCount else (textPaint.textSize + lineSpacing)

                // Allocate enough slots for increased height
                val estLines = (targetHeight / avgLineHeight).toInt() + 5

                val lIndents = IntArray(estLines)
                val rIndents = IntArray(estLines)

                val minWidthFactor = if (tempText.contains('\n')) 0.70f else 0.50f
                for (i in 0 until estLines) {
                    // Calculate Y for this line relative to oval center
                    val lineY = (i * avgLineHeight) + (avgLineHeight / 2f)
                    val yRel = lineY - (targetHeight / 2f) // Center is at targetHeight/2

                    // Normalize Y to -1..1 range, clamping inside to avoid 0-width edge cases
                    val normalizedY = (yRel / halfH).coerceIn(-0.85f, 0.85f)

                    // Oval width factor at this Y: sqrt(1 - y^2)
                    val widthFactor = kotlin.math.sqrt(1f - normalizedY * normalizedY).coerceAtLeast(minWidthFactor)

                    // Available width at this Y
                    val availW = (layoutWidth * widthFactor).coerceAtLeast(40f)

                    // Indent required on each side
                    val indent = ((layoutWidth - availW) / 2f).toInt().coerceAtLeast(0)

                    lIndents[i] = indent
                    rIndents[i] = indent
                }

                // Obtain a NEW builder for the final layout
                builder = createBuilder()
                builder.setIndents(lIndents, rIndents)
            }

            cachedLayout = builder.build()
        } else {
            cachedLayout = StaticLayout(
                text, textPaint, layoutWidth.coerceAtLeast(10),
                textAlign, 1.0f, lineSpacing, false
            )
        }
    }

    private fun getTextHorizontalBounds(layout: StaticLayout, defaultW: Float): Pair<Float, Float> {
        val linesCount = layout.lineCount
        if (linesCount == 0) return Pair(0f, defaultW)
        var actualLeft = Float.MAX_VALUE
        var actualRight = -Float.MAX_VALUE
        for (i in 0 until linesCount) {
            val lineLeft = layout.getLineLeft(i)
            val lineRight = layout.getLineRight(i)
            if (lineLeft < actualLeft) actualLeft = lineLeft
            if (lineRight > actualRight) actualRight = lineRight
        }
        if (actualLeft >= actualRight) {
            return Pair(0f, defaultW)
        }
        return Pair(actualLeft, actualRight)
    }

    private fun getGradientShader(w: Float, h: Float, layout: StaticLayout): Shader? {
        if (!isGradient) return null
        val avgColor = com.astral.typer.utils.GradationHelper.getAverageColor(hasMiddleColor, gradientStartColor, gradientMiddleColor, gradientEndColor)
        val adjustedStartColor = com.astral.typer.utils.GradationHelper.applyStrength(gradientStartColor, gradientStrength, avgColor)
        val adjustedMidColor = if (hasMiddleColor) com.astral.typer.utils.GradationHelper.applyStrength(gradientMiddleColor, gradientStrength, avgColor) else gradientMiddleColor
        val adjustedEndColor = com.astral.typer.utils.GradationHelper.applyStrength(gradientEndColor, gradientStrength, avgColor)

        if (isGlobalGradient) {
            val inverse = Matrix()
            val matrix = Matrix()
            matrix.setTranslate(x, y)
            matrix.preRotate(rotation)
            matrix.preScale(scaleX, scaleY)
            if (matrix.invert(inverse)) {
                val pts = floatArrayOf(globalP1.x, globalP1.y, globalP2.x, globalP2.y)
                inverse.mapPoints(pts)
                // Points are now relative to center. Convert to top-left relative.
                val x0 = pts[0] + w / 2f
                val y0 = pts[1] + h / 2f
                val x1 = pts[2] + w / 2f
                val y1 = pts[3] + h / 2f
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
        return createGradient(w, h, layout, gradientAngle, adjustedStartColor, adjustedEndColor, hasMiddleColor, adjustedMidColor, gradientStartPos, gradientMiddlePos, gradientEndPos)
    }

    private fun getOpacityGradientShader(w: Float, h: Float, layout: StaticLayout, bounds: RectF? = null): Shader {
        val startColor = (opacityStart shl 24) or 0x000000
        val endColor = (opacityEnd shl 24) or 0x000000
        val shader = createGradient(w, h, layout, opacityAngle, startColor, endColor, bounds = bounds)
        val isWarpActive = isWarp && (_warpMesh != null || letterWarpMeshes.isNotEmpty())
        if (isWarpActive) {
            val textBounds = getTextHorizontalBounds(layout, w)
            val cx = (textBounds.first + textBounds.second) / 2f
            val cy = h / 2f
            val mat = Matrix()
            mat.setTranslate(-cx, -cy)
            shader.setLocalMatrix(mat)
        }
        return shader
    }

    private fun createGradient(
        w: Float, h: Float, layout: StaticLayout, angle: Int,
        startColor: Int, endColor: Int, hasMid: Boolean = false, midColor: Int = 0,
        startPos: Float = 0f, midPos: Float = 0.5f, endPos: Float = 1f,
        bounds: RectF? = null
    ): Shader {
        val textBounds = getTextHorizontalBounds(layout, w)
        val actualLeft = textBounds.first
        val actualRight = textBounds.second

        val cx = (actualLeft + actualRight) / 2f
        val cy = h / 2f
        var halfW = (actualRight - actualLeft) / 2f
        var halfH = h / 2f

        if (bounds != null) {
            halfW = Math.max(halfW, bounds.width() / 2f)
            halfH = Math.max(halfH, bounds.height() / 2f)
        }

        val angleRad = Math.toRadians(angle.toDouble())
        val cos = Math.cos(angleRad).toFloat()
        val sin = Math.sin(angleRad).toFloat()

        val corners = listOf(
            Pair(-halfW, -halfH), Pair(halfW, -halfH), Pair(-halfW, halfH), Pair(halfW, halfH)
        )

        var minP = Float.MAX_VALUE
        var maxP = -Float.MAX_VALUE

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

    private fun getMultiGradientShader(w: Float, h: Float, layout: StaticLayout): Shader {
        val bounds = getTextHorizontalBounds(layout, w)
        val actualLeft = bounds.first
        val actualRight = bounds.second

        val cx = (actualLeft + actualRight) / 2f
        val cy = h / 2f
        val halfW = (actualRight - actualLeft) / 2f
        val halfH = h / 2f

        val angleRad = Math.toRadians(multiGradientAngle.toDouble())
        val cos = Math.cos(angleRad).toFloat()
        val sin = Math.sin(angleRad).toFloat()

        val corners = listOf(
            Pair(-halfW, -halfH), Pair(halfW, -halfH), Pair(-halfW, halfH), Pair(halfW, halfH)
        )

        var minP = Float.MAX_VALUE
        var maxP = -Float.MAX_VALUE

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

        val positions = if (multiGradientPositions != null && multiGradientPositions!!.size == multiGradientColors.size) {
            multiGradientPositions!!
        } else {
            FloatArray(multiGradientColors.size) { i ->
                i.toFloat() / (multiGradientColors.size - 1)
            }
        }

        return LinearGradient(x0, y0, x1, y1, multiGradientColors, positions, Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        draw(canvas, false, 1.0f)
    }

    override fun draw(canvas: Canvas, skipEffects: Boolean, viewScale: Float) {
        if (!isVisible) return
        ensureLayout()
        val layout = cachedLayout ?: return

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
        val ch = getContentHeight()
        val hScale = if (h > 0) ch / h else 1f

        val isWarpActive = isWarp && (_warpMesh != null || letterWarpMeshes.isNotEmpty())

        val bounds = if (isWarpActive) {
            val b = RectF()
            val expanded = getExpandedRenderBounds(layout, w, h, ch, pad)
            val renderW = expanded.renderRight - expanded.renderLeft
            val renderH = expanded.renderBottom - expanded.renderTop

            if (_warpMesh != null && selectedWarpIndex == -1) {
                val steps = 10
                val out = FloatArray(2)
                for (i in 0..steps) {
                    val ly = expanded.renderTop + (i / steps.toFloat()) * renderH
                    val v = (ly + h / 2f) / h
                    for (j in 0..steps) {
                        val lx = expanded.renderLeft + (j / steps.toFloat()) * renderW
                        val u = (lx + w / 2f) / w
                        evaluateFullLayerBezierSurface(u, v, out)
                        if (i == 0 && j == 0) b.set(out[0], out[1], out[0], out[1]) else b.union(out[0], out[1])
                    }
                }
            } else {
                b.set(expanded.renderLeft, expanded.renderTop, expanded.renderRight, expanded.renderBottom)
            }
            b.inset(-50f, -50f)
            b
        } else {
            RectF(-w / 2f - pad, -h / 2f - pad, w / 2f + pad, h / 2f + pad)
        }
        val hasLayerErase = eraseMask != null || activeErasePath != null
        val hasLayerSpeedLine = !skipEffects && (currentEffect == TextEffectType.SPEED_LINE || secondaryEffect == TextEffectType.SPEED_LINE || tertiaryEffect == TextEffectType.SPEED_LINE)
        val hasLayerNoise = !skipEffects && (currentEffect == TextEffectType.NOISE || secondaryEffect == TextEffectType.NOISE || tertiaryEffect == TextEffectType.NOISE)
        val needsSaveLayer = layerPaint.alpha < 255 ||
                blendMode != "NORMAL" ||
                isOpacityGradient ||
                hasLayerErase ||
                (isWarpActive && (erasePaths.isNotEmpty() || activeErasePath != null)) ||
                hasLayerSpeedLine ||
                hasLayerNoise ||
                patternName != null
        val saveCount = if (needsSaveLayer) canvas.saveLayer(bounds, layerPaint) else canvas.save()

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

        val hasTransform = isWarpActive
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

        val prevShadowRadius = shadowRadius
        val prevShadowDx = shadowDx
        val prevShadowDy = shadowDy
        val prevShadowColor = shadowColor

        if (hasTransform) {
            val hasHighlight = (cachedLayout?.text as? android.text.Spannable)?.let {
                it.getSpans(0, it.length, android.text.style.BackgroundColorSpan::class.java).isNotEmpty()
            } ?: false
            isDrawingStrokePass = !isRoughStroke && shadowRadius <= 0f && shadowThickness <= 0f && !(isMotionShadow && motionShadowDistance > 0f) && !hasHighlight
        }

        val qualityScale = RenderQuality.effectQualityScale(
            Math.max(Math.abs(scaleX), Math.abs(scaleY)),
            viewScale,
            maxScale = 4f,
            contentWidth = w + pad * 2,
            contentHeight = ch + pad * 2
        )

        try {
            if (useHardwareTransformEffects) {
                val drawTransformed = { targetCanvas: Canvas ->
                    if (isWarpActive) {
                        if (_warpMesh != null) {
                            drawWarped(targetCanvas, layout, w, h, ch, _warpRows, _warpCols, _warpMesh!!, qualityScale, skipEffects = true, bounds = bounds, viewScale = viewScale)
                        } else {
                            drawCharacterByCharacter(targetCanvas, layout, w, h, ch, qualityScale, skipEffects = true, viewScale = viewScale)
                        }
                    }
                }

                fun renderChain(index: Int, targetCanvas: Canvas) {
                    if (index < 0) {
                        drawTransformed(targetCanvas)
                    } else {
                        applyEffect(activeEffects[index], targetCanvas, w, h, layout.paint, bounds) { innerCanvas ->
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
                if (isWarpActive) {
                    if (_warpMesh != null) {
                        drawWarped(canvas, layout, w, h, ch, _warpRows, _warpCols, _warpMesh!!, qualityScale, skipEffects = skipEffects, bounds = bounds, viewScale = viewScale)
                    } else {
                        drawCharacterByCharacter(canvas, layout, w, h, ch, qualityScale, skipEffects = skipEffects, viewScale = viewScale)
                    }
                } else {
                 val pad = calculatePadding()
                 val hasErase = eraseMask != null || activeErasePath != null
                 if (hasErase) {
                     val rawW = (w + pad * 2).coerceAtLeast(1f)
                     val rawH = (ch + pad * 2).coerceAtLeast(1f)
                     val maxDimScale = Math.min(2048f / rawW, 2048f / rawH).coerceAtMost(1f)
                     val eraseQualityScale = (qualityScale * maxDimScale).coerceAtLeast(0.1f)
                     val bmpW = ceil(rawW * eraseQualityScale).toInt().coerceIn(1, 2048)
                     val bmpH = ceil(rawH * eraseQualityScale).toInt().coerceIn(1, 2048)
                     if (bmpW > 0 && bmpH > 0) {
                         // 1. Ensure cleanContentCache is valid
                         val cleanHash = calculateCleanContentHash(w, ch, pad, eraseQualityScale, skipEffects = false, viewScale = viewScale)
                         val cleanValid = cleanContentCache != null && !cleanContentCache!!.isRecycled &&
                                 cleanContentCache!!.width == bmpW && cleanContentCache!!.height == bmpH &&
                                 cleanContentHash == cleanHash

                         if (!cleanValid) {
                             cleanContentCache?.recycle()
                             cleanContentCache = null
                             try {
                                 val newClean = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                                 val c = Canvas(newClean)
                                 c.scale(eraseQualityScale, eraseQualityScale)
                                 c.translate(pad, pad)
                                 drawCleanContent(c, layout, w, ch, skipEffects = false, viewScale = viewScale)
                                 cleanContentCache = newClean
                                 cleanContentHash = cleanHash
                                 erasedContentHash = -1 // force update erased content
                             } catch (_: OutOfMemoryError) {
                                 cleanContentCache = null
                                 cleanContentHash = -1
                             }
                         }

                         val cachedClean = cleanContentCache
                         if (cachedClean != null && !cachedClean.isRecycled) {
                             // 2. Composite cleanContentCache + eraseMask + activeErasePath in software
                             // into erasedContentCache so hardware saveLayer + DST_OUT never shifts
                             // mask coordinates when zoomed in on a clipped viewport.
                             val targetErasedHash = listOf(
                                 cleanContentHash,
                                 eraseDragRevision,
                                 erasePaths.size,
                                 System.identityHashCode(eraseMask),
                                 activeErasePath != null,
                                 w, h, ch, pad, eraseQualityScale
                             ).hashCode()

                             val erasedValid = erasedContentCache != null && !erasedContentCache!!.isRecycled &&
                                     erasedContentCache!!.width == bmpW && erasedContentCache!!.height == bmpH &&
                                     erasedContentHash == targetErasedHash

                             if (!erasedValid) {
                                 if (erasedContentCache == null || erasedContentCache!!.isRecycled ||
                                     erasedContentCache!!.width != bmpW || erasedContentCache!!.height != bmpH) {
                                     erasedContentCache?.recycle()
                                     erasedContentCache = try {
                                         Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                                     } catch (_: OutOfMemoryError) {
                                         null
                                     }
                                 }
                                 val erasedBmp = erasedContentCache
                                 if (erasedBmp != null && !erasedBmp.isRecycled) {
                                     val ec = Canvas(erasedBmp)
                                     ec.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                                     ec.drawBitmap(cachedClean, 0f, 0f, null)

                                     if (eraseMask != null) {
                                         val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                             xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                                         }
                                         ec.save()
                                         ec.scale(eraseQualityScale, eraseQualityScale)
                                         ec.drawBitmap(eraseMask!!, null, RectF(0f, 0f, w + pad * 2, h + pad * 2), maskPaint)
                                         ec.restore()
                                     }
                                     if (activeErasePath != null) {
                                         val previewPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                             color = Color.BLACK
                                             style = Paint.Style.STROKE
                                             strokeWidth = activeEraseSize
                                             alpha = activeEraseOpacity
                                             strokeCap = Paint.Cap.ROUND
                                             strokeJoin = Paint.Join.ROUND
                                             xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                                             if (activeEraseHardness < 100) {
                                                 val radius = activeEraseSize / 2f
                                                 val blur = radius * (1f - (activeEraseHardness / 100f))
                                                 if (blur > 0.5f) {
                                                     maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
                                                 }
                                             }
                                         }
                                         ec.save()
                                         ec.scale(eraseQualityScale, eraseQualityScale)
                                         ec.translate(w / 2f + pad, h / 2f + pad)
                                         ec.drawPath(activeErasePath!!, previewPaint)
                                         ec.restore()
                                     }
                                     erasedContentHash = targetErasedHash
                                 }
                             }

                             val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
                             val destRect = RectF(
                                 -w / 2f - pad,
                                 -h / 2f - pad,
                                 -w / 2f - pad + cachedClean.width / eraseQualityScale,
                                 -h / 2f - pad + cachedClean.height / eraseQualityScale
                             )
                             val bmpToDraw = erasedContentCache?.takeIf { !it.isRecycled } ?: cachedClean

                             if (fixedHeight != null && fixedHeight!! > 0) {
                                 canvas.save()
                                 canvas.clipRect(-w / 2f - pad, -h / 2f - pad, w / 2f + pad, h / 2f + pad)
                                 canvas.drawBitmap(bmpToDraw, null, destRect, paint)
                                 canvas.restore()
                             } else {
                                 canvas.drawBitmap(bmpToDraw, null, destRect, paint)
                             }
                         } else {
                             canvas.translate(dx, dy)
                             drawContent(canvas, layout, w, h, skipEffects = skipEffects, viewScale = viewScale)
                         }
                     }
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
                     val canUseEffectCache = shouldCacheEffects && !hasGpuShaderEffect && bmpW in 1..2048 && bmpH in 1..2048 && (fixedHeight == null || fixedHeight!! <= 0)

                     if (canUseEffectCache) {
                         val fullHash = calculateCleanContentHash(w, ch, pad, qualityScale, skipEffects = false, viewScale = viewScale)
                         val fullValid = fullEffectBitmapCache != null && !fullEffectBitmapCache!!.isRecycled &&
                                 fullEffectBitmapCache!!.width == bmpW && fullEffectBitmapCache!!.height == bmpH &&
                                 fullEffectBitmapHash == fullHash

                         var cachedBmp: Bitmap? = null
                         if (skipEffects) {
                             if (fullValid) {
                                 // Dual-slot: reuse hot full-effect cache during pan/zoom without overwriting it
                                 cachedBmp = fullEffectBitmapCache
                             } else {
                                 val fastHash = calculateCleanContentHash(w, ch, pad, qualityScale, skipEffects = true, viewScale = viewScale)
                                 val fastValid = fastEffectBitmapCache != null && !fastEffectBitmapCache!!.isRecycled &&
                                         fastEffectBitmapCache!!.width == bmpW && fastEffectBitmapCache!!.height == bmpH &&
                                         fastEffectBitmapHash == fastHash
                                 if (!fastValid) {
                                     fastEffectBitmapCache?.recycle()
                                     fastEffectBitmapCache = null
                                     try {
                                         val newFast = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                                         val c = Canvas(newFast)
                                         c.scale(qualityScale, qualityScale)
                                         c.translate(pad, pad)
                                         drawContent(c, layout, w, h, skipEffects = true, viewScale = viewScale)
                                         fastEffectBitmapCache = newFast
                                         fastEffectBitmapHash = fastHash
                                     } catch (_: OutOfMemoryError) {
                                         fastEffectBitmapCache = null
                                         fastEffectBitmapHash = -1
                                     }
                                 }
                                 cachedBmp = fastEffectBitmapCache
                             }
                         } else {
                             if (!fullValid) {
                                 fullEffectBitmapCache?.recycle()
                                 fullEffectBitmapCache = null
                                 try {
                                     val newFull = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                                     val c = Canvas(newFull)
                                     c.scale(qualityScale, qualityScale)
                                     c.translate(pad, pad)
                                     drawContent(c, layout, w, h, skipEffects = false, viewScale = viewScale)
                                     fullEffectBitmapCache = newFull
                                     fullEffectBitmapHash = fullHash
                                 } catch (_: OutOfMemoryError) {
                                     fullEffectBitmapCache = null
                                     fullEffectBitmapHash = -1
                                 }
                             }
                             cachedBmp = fullEffectBitmapCache
                         }

                         if (cachedBmp != null && !cachedBmp.isRecycled) {
                             val destRect = RectF(
                                 -w / 2f - pad,
                                 -h / 2f - pad,
                                 -w / 2f - pad + cachedBmp.width / qualityScale,
                                 -h / 2f - pad + cachedBmp.height / qualityScale
                             )
                             canvas.drawBitmap(cachedBmp, null, destRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                         } else {
                             canvas.translate(dx, dy)
                             drawContent(canvas, layout, w, h, skipEffects = skipEffects, viewScale = viewScale)
                         }
                     } else {
                         // If fixedHeight is set, we need to clip the content area
                         if (fixedHeight != null && fixedHeight!! > 0) {
                             canvas.save()
                             canvas.clipRect(-w/2f - pad, -h/2f - pad, w/2f + pad, h/2f + pad)
                             canvas.translate(dx, dy)
                             drawContent(canvas, layout, w, h, skipEffects = skipEffects, viewScale = viewScale)
                             canvas.restore()
                         } else {
                             canvas.translate(dx, dy)
                             drawContent(canvas, layout, w, h, skipEffects = skipEffects, viewScale = viewScale)
                         }
                     }
                 }
            }
        }
        } finally {
            if (hasTransform) {
                isDrawingStrokePass = false
            }
            shadowRadius = prevShadowRadius
            shadowDx = prevShadowDx
            shadowDy = prevShadowDy
            shadowColor = prevShadowColor
        }

        if (isOpacityGradient) {
            val maskPaint = Paint()
            maskPaint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            val maxDimension = Math.max(Math.max(w, h), Math.max(bounds.width(), bounds.height()))
            val size = maxDimension * 3f
            maskPaint.shader = getOpacityGradientShader(w, h, layout, bounds)
            canvas.drawRect(-size, -size, size, size, maskPaint)
        }

        if (hasTransform) {
            for (data in erasePaths) {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK
                    style = Paint.Style.STROKE
                    strokeWidth = data.size
                    alpha = data.opacity
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                    if (data.hardness < 100) {
                        val radius = data.size / 2f
                        val blur = radius * (1f - (data.hardness / 100f))
                        if (blur > 0.5f) {
                            maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
                        }
                    }
                }
                canvas.drawPath(data.path, p)
            }
            if (activeErasePath != null) {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK
                    style = Paint.Style.STROKE
                    strokeWidth = activeEraseSize
                    alpha = activeEraseOpacity
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                    if (activeEraseHardness < 100) {
                        val radius = activeEraseSize / 2f
                        val blur = radius * (1f - (activeEraseHardness / 100f))
                        if (blur > 0.5f) {
                            maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
                        }
                    }
                }
                canvas.drawPath(activeErasePath!!, p)
            }
        }

        canvas.restoreToCount(saveCount)
        canvas.restore()
    }

    private fun drawPerspective(canvas: Canvas, layout: StaticLayout, w: Float, h: Float, ch: Float, skipEffects: Boolean = false, bounds: RectF, viewScale: Float = 1.0f) {
        val srcRect = RectF(-w / 2f, -h / 2f, w / 2f, h / 2f)
        val matrix = calculatePerspectiveMatrix(srcRect, perspectivePoints!!)
        val pad = calculatePadding()

        val qualityScale = RenderQuality.effectQualityScale(
            Math.max(Math.abs(scaleX), Math.abs(scaleY)),
            viewScale,
            maxScale = 3f,
            contentWidth = w + pad * 2,
            contentHeight = ch + pad * 2
        )
        val bmpW = ceil((w + pad * 2) * qualityScale).toInt()
        val bmpH = ceil((ch + pad * 2) * qualityScale).toInt()

        if (bmpW > 0 && bmpH > 0) {
            val finalBmp = getErasedContentBitmap(layout, w, ch, pad, qualityScale, bmpW, bmpH, skipEffects = skipEffects)

            val targetBmpW = ceil(bounds.width() * qualityScale).toInt()
            val targetBmpH = ceil(bounds.height() * qualityScale).toInt()

            val shapeHash = listOf(cleanContentHash, erasedContentHash, perspectivePoints?.contentHashCode() ?: 0, qualityScale).hashCode()
            if (morphedBmpCache == null || morphedBmpCache!!.isRecycled || morphedBmpCache!!.width != targetBmpW || morphedBmpCache!!.height != targetBmpH || morphedBmpHash != shapeHash) {
                recycleMorphedCaches()
                val morphedBmp = Bitmap.createBitmap(targetBmpW, targetBmpH, Bitmap.Config.ARGB_8888)
                val tempCanvas = Canvas(morphedBmp)
                tempCanvas.scale(qualityScale, qualityScale)
                tempCanvas.translate(-bounds.left, -bounds.top)

                tempCanvas.save()
                tempCanvas.concat(matrix)
                val destRect = RectF(
                    -w / 2f - pad,
                    -h / 2f - pad,
                    -w / 2f - pad + finalBmp.width / qualityScale,
                    -h / 2f - pad + finalBmp.height / qualityScale
                )
                val tempPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
                tempCanvas.drawBitmap(finalBmp, null, destRect, tempPaint)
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
                                val sh = getGradientShader(getWidth(), getContentHeight(), cachedLayout ?: layout)
                                if (sh != null) {
                                    val mat = android.graphics.Matrix()
                                    mat.setTranslate(-w / 2f, -ch / 2f)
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
                                val sh = getGradientShader(getWidth(), getContentHeight(), cachedLayout ?: layout)
                                if (sh != null) {
                                    val mat = android.graphics.Matrix()
                                    mat.setTranslate(-w / 2f, -ch / 2f)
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
                                val sh = getGradientShader(getWidth(), getContentHeight(), cachedLayout ?: layout)
                                if (sh != null) {
                                    val mat = android.graphics.Matrix()
                                    mat.setTranslate(-w / 2f, -ch / 2f)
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
                // Punch hole
                val erasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    isFilterBitmap = true
                    xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT)
                    val maxAlpha = if (isGradient) 255f else android.graphics.Color.alpha(color).toFloat().coerceAtLeast(1f)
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

    class WarpTarget(val index: Int, val label: String)

    fun getWarpTargets(): List<WarpTarget> {
        val targets = mutableListOf<WarpTarget>()
        val fullText = text.toString()
        targets.add(WarpTarget(-1, fullText))
        for (i in 0 until fullText.length) {
            val char = fullText[i]
            if (!char.isWhitespace()) {
                targets.add(WarpTarget(i, char.toString()))
            }
        }
        return targets
    }

    fun getWarpTargetBounds(targetIndex: Int): RectF {
        if (targetIndex == -1) {
            val w = getWidth()
            val h = getHeight()
            return RectF(-w / 2f, -h / 2f, w / 2f, h / 2f)
        }
        ensureLayout()
        val layout = cachedLayout ?: return RectF(0f, 0f, 0f, 0f)
        val textStr = text.toString()
        if (targetIndex < 0 || targetIndex >= textStr.length) {
            return RectF(0f, 0f, 0f, 0f)
        }
        val line = layout.getLineForOffset(targetIndex)
        val xStart = layout.getPrimaryHorizontal(targetIndex)
        val xEnd = layout.getPrimaryHorizontal(targetIndex + 1)
        val yTop = layout.getLineTop(line).toFloat()
        val yBottom = layout.getLineBottom(line).toFloat()

        val baseW = getBaseWidth()
        val baseH = getBaseHeight()
        val left = Math.min(xStart, xEnd)
        val right = Math.max(xStart, xEnd)

        return RectF(
            -baseW / 2f + left,
            -baseH / 2f + yTop,
            -baseW / 2f + right,
            -baseH / 2f + yBottom
        )
    }

    fun initWarpMeshForTarget(targetIndex: Int, rows: Int, cols: Int, forceReset: Boolean = false) {
        val bounds = getWarpTargetBounds(targetIndex)
        val oldMesh = if (targetIndex == -1) _warpMesh else letterWarpMeshes[targetIndex]
        val oldRows = if (targetIndex == -1) _warpRows else (letterWarpRows[targetIndex] ?: 2)
        val oldCols = if (targetIndex == -1) _warpCols else (letterWarpCols[targetIndex] ?: 2)
        val expectedOldSize = (oldRows + 1) * (oldCols + 1) * 2
        val hasOldMesh = !forceReset && oldMesh != null && oldRows >= 1 && oldCols >= 1 && oldMesh.size >= expectedOldSize

        val mesh = if (hasOldMesh) {
            com.astral.typer.utils.BezierWarpHelper.resampleBezierMesh(oldMesh!!, oldRows, oldCols, rows, cols)
        } else {
            val count = (rows + 1) * (cols + 1)
            val fresh = FloatArray(count * 2)
            var index = 0
            for (r in 0..rows) {
                val v = r / rows.toFloat()
                for (c in 0..cols) {
                    val u = c / cols.toFloat()
                    val y = bounds.top + (bounds.height() * v)
                    val x = bounds.left + (bounds.width() * u)
                    fresh[index++] = x
                    fresh[index++] = y
                }
            }
            fresh
        }

        if (targetIndex == -1) {
            _warpMesh = mesh
            _warpRows = rows
            _warpCols = cols
        } else {
            letterWarpMeshes[targetIndex] = mesh
            letterWarpRows[targetIndex] = rows
            letterWarpCols[targetIndex] = cols
        }
    }

    class RenderBounds(
        val renderLeft: Float,
        val renderRight: Float,
        val renderTop: Float,
        val renderBottom: Float
    )

    fun getExpandedRenderBounds(layout: StaticLayout, w: Float, h: Float, ch: Float, pad: Float): RenderBounds {
        val fullText = text.toString()
        var minX = -w / 2f - pad
        var maxX = w / 2f + pad
        var minY = -h / 2f - pad
        var maxY = -h / 2f + ch + pad

        if (letterWarpMeshes.isNotEmpty()) {
            var first = true
            for (i in 0 until fullText.length) {
                val char = fullText[i]
                if (char.isWhitespace()) continue

                val mesh = letterWarpMeshes[i]
                if (mesh != null) {
                    for (idx in 0 until (mesh.size / 2)) {
                        val mx = mesh[idx * 2]
                        val my = mesh[idx * 2 + 1]
                        if (first) {
                            minX = mx - pad; maxX = mx + pad; minY = my - pad; maxY = my + pad
                            first = false
                        } else {
                            if (mx - pad < minX) minX = mx - pad
                            if (mx + pad > maxX) maxX = mx + pad
                            if (my - pad < minY) minY = my - pad
                            if (my + pad > maxY) maxY = my + pad
                        }
                    }
                } else {
                    val line = layout.getLineForOffset(i)
                    val xStart = layout.getPrimaryHorizontal(i)
                    val xEnd = layout.getPrimaryHorizontal(i + 1)
                    val yTop = layout.getLineTop(line).toFloat()
                    val yBottom = layout.getLineBottom(line).toFloat()

                    val left = Math.min(xStart, xEnd)
                    val right = Math.max(xStart, xEnd)

                    val xL = -w / 2f + left
                    val xR = -w / 2f + right
                    val yT = -h / 2f + yTop
                    val yB = -h / 2f + yBottom

                    if (first) {
                        minX = xL - pad; maxX = xR + pad; minY = yT - pad; maxY = yB + pad
                        first = false
                    } else {
                        if (xL - pad < minX) minX = xL - pad
                        if (xR + pad > maxX) maxX = xR + pad
                        if (yT - pad < minY) minY = yT - pad
                        if (yB + pad > maxY) maxY = yB + pad
                    }
                }
            }
        }

        return RenderBounds(
            renderLeft = minX,
            renderRight = maxX,
            renderTop = minY,
            renderBottom = maxY
        )
    }

    private fun evaluateFullLayerBezierRaw(mesh: FloatArray, rows: Int, cols: Int, u: Float, v: Float, outPoint: FloatArray) {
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

    fun evaluateFullLayerBezierSurface(u: Float, v: Float, outPoint: FloatArray) {
        val mesh = _warpMesh
        if (mesh == null) {
            outPoint[0] = -getWidth() / 2f + u * getWidth()
            outPoint[1] = -getHeight() / 2f + v * getHeight()
            return
        }
        val rows = _warpRows
        val cols = _warpCols
        if (u in 0f..1f && v in 0f..1f) {
            evaluateFullLayerBezierRaw(mesh, rows, cols, u, v, outPoint)
            return
        }
        // Linear tangent extrapolation outside [0, 1] prevents higher-order Bernstein polynomials
        // from exploding to tens of thousands of pixels when large padding (e.g. TEXT_TAIL) extends
        // far outside the text box.
        val uc = u.coerceIn(0f, 1f)
        val vc = v.coerceIn(0f, 1f)
        evaluateFullLayerBezierRaw(mesh, rows, cols, uc, vc, outPoint)
        val baseX = outPoint[0]
        val baseY = outPoint[1]
        var rx = baseX
        var ry = baseY
        val eps = 0.01f
        val tmp = FloatArray(2)
        if (u != uc) {
            val u2 = if (uc < 0.5f) uc + eps else uc - eps
            evaluateFullLayerBezierRaw(mesh, rows, cols, u2, vc, tmp)
            val du = (u - uc) / (u2 - uc)
            rx += (tmp[0] - baseX) * du
            ry += (tmp[1] - baseY) * du
        }
        if (v != vc) {
            val v2 = if (vc < 0.5f) vc + eps else vc - eps
            evaluateFullLayerBezierRaw(mesh, rows, cols, uc, v2, tmp)
            val dv = (v - vc) / (v2 - vc)
            rx += (tmp[0] - baseX) * dv
            ry += (tmp[1] - baseY) * dv
        }
        outPoint[0] = rx
        outPoint[1] = ry
    }

    fun evaluateBezierSurfaceForCharacter(charIndex: Int, u: Float, v: Float, outPoint: FloatArray) {
        val charMesh = letterWarpMeshes[charIndex] ?: return
        val charRows = letterWarpRows[charIndex] ?: 2
        val charCols = letterWarpCols[charIndex] ?: 2
        var x = 0f
        var y = 0f
        for (i in 0..charRows) {
            val b_i = bernstein(charRows, i, v)
            for (j in 0..charCols) {
                val basis = b_i * bernstein(charCols, j, u)
                val idx = (i * (charCols + 1) + j) * 2
                x += charMesh[idx] * basis
                y += charMesh[idx + 1] * basis
            }
        }
        outPoint[0] = x
        outPoint[1] = y
    }

    /**
     * Maps a desired displacement (dx, dy) in final local layer space back to the corresponding
     * displacement in un-main-warped character mesh space via the local Jacobian of _warpMesh.
     */
    fun mapLocalDeltaToCharWarpDelta(charIndex: Int, u: Float, v: Float, dx: Float, dy: Float, outDelta: FloatArray) {
        if (_warpMesh == null) {
            outDelta[0] = dx
            outDelta[1] = dy
            return
        }
        val w = getWidth()
        val h = getHeight()
        if (w <= 1e-4f || h <= 1e-4f) {
            outDelta[0] = dx
            outDelta[1] = dy
            return
        }
        val charPt = FloatArray(2)
        evaluateBezierSurfaceForCharacter(charIndex, u, v, charPt)
        val nu = (charPt[0] + w / 2f) / w
        val nv = (charPt[1] + h / 2f) / h
        val f0 = FloatArray(2)
        val fx = FloatArray(2)
        val fy = FloatArray(2)
        val eps = 1e-3f
        evaluateFullLayerBezierSurface(nu, nv, f0)
        evaluateFullLayerBezierSurface(nu + eps, nv, fx)
        evaluateFullLayerBezierSurface(nu, nv + eps, fy)
        val j00 = (fx[0] - f0[0]) / (eps * w)
        val j10 = (fx[1] - f0[1]) / (eps * w)
        val j01 = (fy[0] - f0[0]) / (eps * h)
        val j11 = (fy[1] - f0[1]) / (eps * h)
        val det = j00 * j11 - j01 * j10
        if (kotlin.math.abs(det) > 1e-6f) {
            outDelta[0] = (j11 * dx - j01 * dy) / det
            outDelta[1] = (-j10 * dx + j00 * dy) / det
        } else {
            outDelta[0] = dx
            outDelta[1] = dy
        }
    }

    private fun evaluateCharacterBezierGrid(
        charMesh: FloatArray,
        charRows: Int,
        charCols: Int,
        meshW: Int,
        meshH: Int,
        charW: Float,
        charH: Float,
        pad: Float,
        outVerts: FloatArray
    ) {
        val numRowCtrl = charRows + 1
        val numColCtrl = charCols + 1
        if (charMesh.size < numRowCtrl * numColCtrl * 2) return

        val uSpan = (charW + pad * 2f) / charW
        val uOff = pad / charW
        val vSpan = (charH + pad * 2f) / charH
        val vOff = pad / charH

        val bu = FloatArray((meshW + 1) * numColCtrl)
        for (colIdx in 0..meshW) {
            val u = (colIdx.toFloat() / meshW) * uSpan - uOff
            val base = colIdx * numColCtrl
            for (j in 0..charCols) {
                bu[base + j] = bernstein(charCols, j, u)
            }
        }

        val bv = FloatArray((meshH + 1) * numRowCtrl)
        for (rowIdx in 0..meshH) {
            val v = (rowIdx.toFloat() / meshH) * vSpan - vOff
            val base = rowIdx * numRowCtrl
            for (i in 0..charRows) {
                bv[base + i] = bernstein(charRows, i, v)
            }
        }

        val rowX = FloatArray(numColCtrl)
        val rowY = FloatArray(numColCtrl)
        var outIdx = 0
        for (rowIdx in 0..meshH) {
            val vBase = rowIdx * numRowCtrl
            for (j in 0..charCols) {
                var rx = 0f
                var ry = 0f
                for (i in 0..charRows) {
                    val b_i = bv[vBase + i]
                    val mIdx = (i * numColCtrl + j) * 2
                    rx += charMesh[mIdx] * b_i
                    ry += charMesh[mIdx + 1] * b_i
                }
                rowX[j] = rx
                rowY[j] = ry
            }
            for (colIdx in 0..meshW) {
                val uBase = colIdx * numColCtrl
                var x = 0f
                var y = 0f
                for (j in 0..charCols) {
                    val b_j = bu[uBase + j]
                    x += rowX[j] * b_j
                    y += rowY[j] * b_j
                }
                outVerts[outIdx++] = x
                outVerts[outIdx++] = y
            }
        }
    }

    override fun evaluateBezierSurface(u: Float, v: Float, outPoint: FloatArray) {
        if (selectedWarpIndex != -1) {
            evaluateBezierSurfaceForCharacter(selectedWarpIndex, u, v, outPoint)
            if (_warpMesh != null) {
                // outPoint holds un-main-warped point (x, y) relative to bounds.
                val x = outPoint[0]
                val y = outPoint[1]
                val w = getWidth()
                val h = getHeight()
                val nu = (x + w / 2f) / w
                val nv = (y + h / 2f) / h
                evaluateFullLayerBezierSurface(nu, nv, outPoint)
            }
            return
        }
        val mesh = warpMesh ?: return
        val rows = warpRows
        val cols = warpCols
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

    private fun bernstein(n: Int, i: Int, t: Float): Float {
        var coeff = 1f
        for (k in 1..i) {
            coeff = coeff * (n - k + 1) / k
        }
        var powT = 1f
        for (k in 0 until i) powT *= t
        val oneMinusT = 1f - t
        var powOneMinusT = 1f
        for (k in 0 until (n - i)) powOneMinusT *= oneMinusT
        return coeff * powT * powOneMinusT
    }

    override fun updateDenseWarpMesh() {
        // TextLayer evaluates warp meshes on demand during rendering; denseRenderMesh is unused.
    }

    private fun getOrCreateCharLayout(
        i: Int,
        char: Char,
        layout: StaticLayout,
        layoutSpanned: android.text.Spanned,
        line: Int,
        yTop: Float
    ): CachedCharLayout {
        charLayoutCache[i]?.let { return it }

        val charSb = SpannableStringBuilder(char.toString())
        val spans = layoutSpanned.getSpans(i, i + 1, Any::class.java)
        var shiftX = 0f
        var shiftY = 0f
        for (span in spans) {
            val start = layoutSpanned.getSpanStart(span)
            val end = layoutSpanned.getSpanEnd(span)
            if (i in start until end) {
                when (span) {
                    is com.astral.typer.utils.BaselineShiftSpan -> {
                        shiftY += span.shiftY
                    }
                    is com.astral.typer.utils.PositionShiftSpan -> {
                        shiftX += span.shiftX
                        shiftY += span.shiftY
                    }
                    is android.text.style.ForegroundColorSpan -> {
                        charSb.setSpan(android.text.style.ForegroundColorSpan(span.foregroundColor), 0, 1, SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    is android.text.style.BackgroundColorSpan -> {
                        charSb.setSpan(android.text.style.BackgroundColorSpan(span.backgroundColor), 0, 1, SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    is android.text.style.StyleSpan -> {
                        charSb.setSpan(android.text.style.StyleSpan(span.style), 0, 1, SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    is android.text.style.UnderlineSpan -> {
                        charSb.setSpan(android.text.style.UnderlineSpan(), 0, 1, SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    is android.text.style.StrikethroughSpan -> {
                        charSb.setSpan(android.text.style.StrikethroughSpan(), 0, 1, SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    is CustomTypefaceSpan -> {
                        charSb.setSpan(CustomTypefaceSpan(span.typeface, span.fontPath ?: ""), 0, 1, SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    is android.text.style.AbsoluteSizeSpan -> {
                        charSb.setSpan(android.text.style.AbsoluteSizeSpan(span.size), 0, 1, SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    is LetterSpacingSpan -> {
                        charSb.setSpan(LetterSpacingSpan(span.spacing), 0, 1, SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    is StrokeSpan -> {
                        charSb.setSpan(StrokeSpan(span.strokeColor, span.strokeWidth), 0, 1, SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                }
            }
        }

        val charPaint = TextPaint(textPaint)
        charPaint.textSize = fontSize
        charPaint.color = color
        charPaint.typeface = typeface
        charPaint.alpha = 255
        charPaint.letterSpacing = letterSpacing

        val charLayoutWidth = Math.ceil(StaticLayout.getDesiredWidth(charSb, charPaint).toDouble()).toFloat().coerceAtLeast(5f)
        val charLayout = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            StaticLayout.Builder.obtain(charSb, 0, charSb.length, charPaint, (charLayoutWidth + 10).toInt())
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.0f)
                .build()
        } else {
            StaticLayout(charSb, charPaint, (charLayoutWidth + 10).toInt(), Layout.Alignment.ALIGN_NORMAL, 1.0f, 0f, false)
        }

        val lineBaseline = layout.getLineBaseline(line).toFloat()
        val charBaseline = charLayout.getLineBaseline(0).toFloat()
        val entry = CachedCharLayout(
            layout = charLayout,
            offsetX = shiftX,
            offsetY = (lineBaseline - yTop) - charBaseline + shiftY
        )
        charLayoutCache[i] = entry
        return entry
    }

    private fun drawCharacterByCharacter(canvas: Canvas, layout: StaticLayout, w: Float, h: Float, ch: Float, qualityScale: Float, skipEffects: Boolean = false, viewScale: Float = 1.0f) {
        val fullText = text.toString()
        val pad = calculatePadding()
        val layoutSpanned = layout.text as? android.text.Spanned ?: text
        val baseW = getBaseWidth()
        val baseH = getBaseHeight()

        val cleanHashNoSkip = calculateCleanContentHash(w, ch, pad, qualityScale, skipEffects = false, viewScale = viewScale)
        val cleanHash = if (skipEffects) calculateCleanContentHash(w, ch, pad, qualityScale, skipEffects = true, viewScale = viewScale) else cleanHashNoSkip
        if (charLayoutCacheKey != cleanHashNoSkip) {
            charLayoutCache.clear()
            charLayoutCacheKey = cleanHashNoSkip
        }

        val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
        val strokeAlphaFilter = android.graphics.ColorMatrixColorFilter(
            android.graphics.ColorMatrix(floatArrayOf(
                1f, 0f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f, 0f,
                0f, 0f, 1f, 0f, 0f,
                0f, 0f, 0f, 100f, -250f
            ))
        )
        val charWarpedBounds = RectF()
        val hasStrokes = !isDrawingClippingMask && strokeWidthToUse > 0f && !isRoughStroke && isDrawingStrokePass

        for (i in 0 until fullText.length) {
            val char = fullText[i]
            if (char.isWhitespace()) continue

            // Find unwarped bounds inside full layout
            val line = layout.getLineForOffset(i)
            val xStart = layout.getPrimaryHorizontal(i)
            val xEnd = layout.getPrimaryHorizontal(i + 1)
            val yTop = layout.getLineTop(line).toFloat()
            val yBottom = layout.getLineBottom(line).toFloat()

            val left = Math.min(xStart, xEnd)
            val right = Math.max(xStart, xEnd)
            val charW = (right - left).coerceAtLeast(5f)
            val charH = (yBottom - yTop).coerceAtLeast(5f)

            val mesh = letterWarpMeshes[i]
            if (mesh != null && mesh.size >= 2) {
                for (idx in 0 until (mesh.size / 2)) {
                    val mx = mesh[idx * 2]
                    val my = mesh[idx * 2 + 1]
                    if (idx == 0) {
                        charWarpedBounds.set(mx, my, mx, my)
                    } else {
                        charWarpedBounds.union(mx, my)
                    }
                }
                charWarpedBounds.inset(-pad, -pad)

                val targetBmpW = ceil(charWarpedBounds.width() * qualityScale).toInt()
                val targetBmpH = ceil(charWarpedBounds.height() * qualityScale).toInt()
                val bmpW = ceil((charW + pad * 2) * qualityScale).toInt()
                val bmpH = ceil((charH + pad * 2) * qualityScale).toInt()

                if (bmpW > 0 && bmpH > 0 && targetBmpW > 0 && targetBmpH > 0) {
                    // Translation-invariant mesh hash: translating the character (dragging)
                    // preserves morphedCharBmpCache and stroke caches with zero recomputation!
                    val originX = charWarpedBounds.left
                    val originY = charWarpedBounds.top
                    var relMeshHash = 1
                    for (idx in 0 until (mesh.size / 2)) {
                        relMeshHash = 31 * relMeshHash + Math.round((mesh[idx * 2] - originX) * 10f)
                        relMeshHash = 31 * relMeshHash + Math.round((mesh[idx * 2 + 1] - originY) * 10f)
                    }

                    val charHashNoSkip = listOf(cleanHashNoSkip, i, charW, charH, relMeshHash, qualityScale).hashCode()
                    val charHash = if (skipEffects) listOf(cleanHash, i, charW, charH, relMeshHash, qualityScale).hashCode() else charHashNoSkip

                    val cachedMorphed = morphedCharBmpCache[i]
                    val cachedMorphedHash = morphedCharBmpHash[i]
                    val isMorphedCacheHit = cachedMorphed != null && !cachedMorphed.isRecycled &&
                        cachedMorphed.width == targetBmpW && cachedMorphed.height == targetBmpH &&
                        (cachedMorphedHash == charHashNoSkip || cachedMorphedHash == charHash)

                    if (!isMorphedCacheHit) {
                        // Obtain or build cached unwarped source bitmap for this character
                        val unwarpedHashNoSkip = listOf(cleanHashNoSkip, i, charW, charH, qualityScale).hashCode()
                        val unwarpedHash = if (skipEffects) listOf(cleanHash, i, charW, charH, qualityScale).hashCode() else unwarpedHashNoSkip
                        var srcBmp = unwarpedCharBmpCache[i]
                        val srcHash = unwarpedCharBmpHash[i]
                        val isUnwarpedHit = srcBmp != null && !srcBmp.isRecycled &&
                            srcBmp.width == bmpW && srcBmp.height == bmpH &&
                            (srcHash == unwarpedHashNoSkip || srcHash == unwarpedHash)

                        if (!isUnwarpedHit) {
                            srcBmp?.recycle()
                            val charEntry = getOrCreateCharLayout(i, char, layout, layoutSpanned, line, yTop)
                            val newSrcBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                            val tempCanvas = Canvas(newSrcBmp)
                            tempCanvas.scale(qualityScale, qualityScale)
                            tempCanvas.save()
                            tempCanvas.translate(pad + charEntry.offsetX, pad + charEntry.offsetY)
                            drawContent(tempCanvas, charEntry.layout, charW, charH, left + charEntry.offsetX, yTop + charEntry.offsetY, isCharByChar = true, skipEffects = skipEffects)
                            tempCanvas.restore()
                            unwarpedCharBmpCache[i] = newSrcBmp
                            unwarpedCharBmpHash[i] = if (skipEffects) unwarpedHash else unwarpedHashNoSkip
                            srcBmp = newSrcBmp
                        }

                        val charRows = letterWarpRows[i] ?: 2
                        val charCols = letterWarpCols[i] ?: 2

                        // Fast interactive path while dragging mesh points: draw warped mesh directly
                        // to canvas without allocating/recycling morphedBmp or running CPU blur strokes.
                        if (skipEffects) {
                            val fastMeshW = 12
                            val fastMeshH = 12
                            val fastVerts = FloatArray((fastMeshW + 1) * (fastMeshH + 1) * 2)
                            evaluateCharacterBezierGrid(mesh, charRows, charCols, fastMeshW, fastMeshH, charW, charH, pad, fastVerts)
                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                                canvas.drawBitmapMesh(srcBmp!!, fastMeshW, fastMeshH, fastVerts, 0, null, 0, drawPaint)
                            } else {
                                canvas.drawBitmapMesh(srcBmp!!, fastMeshW, fastMeshH, fastVerts, 0, null, 0, null)
                            }
                            continue
                        }

                        val meshW = 20
                        val meshH = 20
                        val paddedVerts = FloatArray((meshW + 1) * (meshH + 1) * 2)
                        evaluateCharacterBezierGrid(mesh, charRows, charCols, meshW, meshH, charW, charH, pad, paddedVerts)

                        morphedCharBmpCache[i]?.recycle()
                        val morphedBmp = Bitmap.createBitmap(targetBmpW, targetBmpH, Bitmap.Config.ARGB_8888)
                        val morphedCanvas = Canvas(morphedBmp)
                        morphedCanvas.scale(qualityScale, qualityScale)
                        morphedCanvas.translate(-charWarpedBounds.left, -charWarpedBounds.top)
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                            morphedCanvas.drawBitmapMesh(srcBmp!!, meshW, meshH, paddedVerts, 0, null, 0, drawPaint)
                        } else {
                            morphedCanvas.drawBitmapMesh(srcBmp!!, meshW, meshH, paddedVerts, 0, null, 0, null)
                        }
                        morphedCharBmpCache[i] = morphedBmp
                        morphedCharBmpHash[i] = charHashNoSkip
                    }

                    val morphedBmp = morphedCharBmpCache[i]!!
                    val effectiveCharHash = morphedCharBmpHash[i] ?: charHashNoSkip

                    if (hasStrokes) {
                        val holeLayerId = canvas.saveLayer(null, null)
                        // 3rd stroke
                        if (tripleStrokeWidthToUse > 0f && doubleStrokeWidthToUse > 0f) {
                            val radius = (strokeWidthToUse + doubleStrokeWidthToUse * 2 + tripleStrokeWidthToUse * 2) * qualityScale
                            val stroke3Hash = listOf(effectiveCharHash, strokeWidthToUse, doubleStrokeWidthToUse, tripleStrokeWidthToUse, tripleStrokeColor, isGradient, isGradientStroke3).hashCode()
                            if (stroke3CharBmpCache[i] == null || stroke3CharBmpCache[i]!!.isRecycled || stroke3CharBmpHash[i] != stroke3Hash) {
                                stroke3CharBmpCache[i]?.recycle()
                                val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                    maskFilter = android.graphics.BlurMaskFilter(Math.max(1f, radius), android.graphics.BlurMaskFilter.Blur.NORMAL)
                                }
                                val offset = IntArray(2)
                                stroke3CharBmpCache[i] = morphedBmp.extractAlpha(blurPaint, offset)!!
                                stroke3CharOffset[i] = offset
                                stroke3CharBmpHash[i] = stroke3Hash
                            }
                            val blurredAlphaBmp = stroke3CharBmpCache[i]
                            val offset = stroke3CharOffset[i]
                            if (blurredAlphaBmp != null && !blurredAlphaBmp.isRecycled && offset != null) {
                                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                    isFilterBitmap = true
                                    if (isGradient && isGradientStroke3) {
                                        val sh = getGradientShader(getWidth(), getContentHeight(), cachedLayout ?: layout)
                                        if (sh != null) {
                                            val mat = android.graphics.Matrix()
                                            mat.setTranslate(-w / 2f, -ch / 2f)
                                            sh.setLocalMatrix(mat)
                                        }
                                        this.shader = sh
                                        color = android.graphics.Color.WHITE
                                    } else {
                                        this.shader = null
                                        color = tripleStrokeColor
                                    }
                                    colorFilter = strokeAlphaFilter
                                }
                                canvas.save()
                                canvas.scale(1f / qualityScale, 1f / qualityScale)
                                canvas.drawBitmap(blurredAlphaBmp, (offset[0] + charWarpedBounds.left * qualityScale), (offset[1] + charWarpedBounds.top * qualityScale), strokePaint)
                                canvas.restore()
                            }
                        }

                        // 2nd stroke
                        if (doubleStrokeWidthToUse > 0f) {
                            val radius = (strokeWidthToUse + doubleStrokeWidthToUse * 2) * qualityScale
                            val stroke2Hash = listOf(effectiveCharHash, strokeWidthToUse, doubleStrokeWidthToUse, doubleStrokeColor, isGradient, isGradientStroke2).hashCode()
                            if (stroke2CharBmpCache[i] == null || stroke2CharBmpCache[i]!!.isRecycled || stroke2CharBmpHash[i] != stroke2Hash) {
                                stroke2CharBmpCache[i]?.recycle()
                                val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                    maskFilter = android.graphics.BlurMaskFilter(Math.max(1f, radius), android.graphics.BlurMaskFilter.Blur.NORMAL)
                                }
                                val offset = IntArray(2)
                                stroke2CharBmpCache[i] = morphedBmp.extractAlpha(blurPaint, offset)!!
                                stroke2CharOffset[i] = offset
                                stroke2CharBmpHash[i] = stroke2Hash
                            }
                            val blurredAlphaBmp = stroke2CharBmpCache[i]
                            val offset = stroke2CharOffset[i]
                            if (blurredAlphaBmp != null && !blurredAlphaBmp.isRecycled && offset != null) {
                                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                    isFilterBitmap = true
                                    if (isGradient && isGradientStroke2) {
                                        val sh = getGradientShader(getWidth(), getContentHeight(), cachedLayout ?: layout)
                                        if (sh != null) {
                                            val mat = android.graphics.Matrix()
                                            mat.setTranslate(-w / 2f, -ch / 2f)
                                            sh.setLocalMatrix(mat)
                                        }
                                        this.shader = sh
                                        color = android.graphics.Color.WHITE
                                    } else {
                                        this.shader = null
                                        color = doubleStrokeColor
                                    }
                                    colorFilter = strokeAlphaFilter
                                }
                                canvas.save()
                                canvas.scale(1f / qualityScale, 1f / qualityScale)
                                canvas.drawBitmap(blurredAlphaBmp, (offset[0] + charWarpedBounds.left * qualityScale), (offset[1] + charWarpedBounds.top * qualityScale), strokePaint)
                                canvas.restore()
                            }
                        }

                        // 1st stroke
                        if (strokeWidthToUse > 0f) {
                            val radius = strokeWidthToUse * qualityScale
                            val stroke1Hash = listOf(effectiveCharHash, strokeWidthToUse, strokeColor, isGradient, isGradientStroke1).hashCode()
                            if (stroke1CharBmpCache[i] == null || stroke1CharBmpCache[i]!!.isRecycled || stroke1CharBmpHash[i] != stroke1Hash) {
                                stroke1CharBmpCache[i]?.recycle()
                                val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                    maskFilter = android.graphics.BlurMaskFilter(Math.max(1f, radius), android.graphics.BlurMaskFilter.Blur.NORMAL)
                                }
                                val offset = IntArray(2)
                                stroke1CharBmpCache[i] = morphedBmp.extractAlpha(blurPaint, offset)!!
                                stroke1CharOffset[i] = offset
                                stroke1CharBmpHash[i] = stroke1Hash
                            }
                            val blurredAlphaBmp = stroke1CharBmpCache[i]
                            val offset = stroke1CharOffset[i]
                            if (blurredAlphaBmp != null && !blurredAlphaBmp.isRecycled && offset != null) {
                                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                    isFilterBitmap = true
                                    if (isGradient && isGradientStroke1) {
                                        val sh = getGradientShader(getWidth(), getContentHeight(), cachedLayout ?: layout)
                                        if (sh != null) {
                                            val mat = android.graphics.Matrix()
                                            mat.setTranslate(-w / 2f, -ch / 2f)
                                            sh.setLocalMatrix(mat)
                                        }
                                        this.shader = sh
                                        color = android.graphics.Color.WHITE
                                    } else {
                                        this.shader = null
                                        color = strokeColor
                                    }
                                    colorFilter = strokeAlphaFilter
                                }
                                canvas.save()
                                canvas.scale(1f / qualityScale, 1f / qualityScale)
                                canvas.drawBitmap(blurredAlphaBmp, (offset[0] + charWarpedBounds.left * qualityScale), (offset[1] + charWarpedBounds.top * qualityScale), strokePaint)
                                canvas.restore()
                            }
                        }
                        // Punch hole (only punch hole if fill color is not fully transparent, or if gradient is enabled)
                        val fillAlpha = if (isGradient) 255 else android.graphics.Color.alpha(color)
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
                            canvas.drawBitmap(morphedBmp, charWarpedBounds.left * qualityScale, charWarpedBounds.top * qualityScale, erasePaint)
                            canvas.restore()
                        }
                        canvas.restoreToCount(holeLayerId)
                    } else {
                        stroke1CharBmpCache[i]?.recycle(); stroke1CharBmpCache.remove(i); stroke1CharBmpHash.remove(i); stroke1CharOffset.remove(i)
                        stroke2CharBmpCache[i]?.recycle(); stroke2CharBmpCache.remove(i); stroke2CharBmpHash.remove(i); stroke2CharOffset.remove(i)
                        stroke3CharBmpCache[i]?.recycle(); stroke3CharBmpCache.remove(i); stroke3CharBmpHash.remove(i); stroke3CharOffset.remove(i)
                    }

                    canvas.save()
                    canvas.scale(1f / qualityScale, 1f / qualityScale)
                    canvas.drawBitmap(morphedBmp, charWarpedBounds.left * qualityScale, charWarpedBounds.top * qualityScale, drawPaint)
                    canvas.restore()
                }
            } else {
                val charEntry = getOrCreateCharLayout(i, char, layout, layoutSpanned, line, yTop)
                canvas.save()
                canvas.translate(-baseW / 2f + left + charEntry.offsetX, -baseH / 2f + yTop + charEntry.offsetY)
                val prevPass = isDrawingStrokePass
                isDrawingStrokePass = false
                try {
                    drawContent(canvas, charEntry.layout, charW, charH, left + charEntry.offsetX, yTop + charEntry.offsetY, isCharByChar = true, skipEffects = skipEffects, viewScale = viewScale)
                } finally {
                    isDrawingStrokePass = prevPass
                }
                canvas.restore()
            }
        }
    }

    private fun getAssembledLetterWarpBitmapCached(bounds: RenderBounds, layout: StaticLayout, w: Float, h: Float, ch: Float, pad: Float, qualityScale: Float, bmpW: Int, bmpH: Int, skipEffects: Boolean = false, viewScale: Float = 1.0f): Bitmap {
        val cleanHash = calculateCleanContentHash(w, ch, pad, qualityScale, skipEffects, viewScale = viewScale)
        var meshHash = 0
        for ((key, value) in letterWarpMeshes) {
            meshHash = 31 * meshHash + key
            meshHash = 31 * meshHash + value.contentHashCode()
        }
        val combinedHash = listOf(cleanHash, meshHash, qualityScale, bmpW, bmpH).hashCode()

        if (assembledWarpBmpCache == null || assembledWarpBmpCache!!.isRecycled ||
            assembledWarpBmpCache!!.width != bmpW || assembledWarpBmpCache!!.height != bmpH ||
            assembledWarpBmpHash != combinedHash) {
            assembledWarpBmpCache?.recycle()
            val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.scale(qualityScale, qualityScale)
            canvas.translate(-bounds.renderLeft, -bounds.renderTop)
            drawCharacterByCharacter(canvas, layout, w, h, ch, qualityScale, skipEffects = skipEffects, viewScale = viewScale)
            assembledWarpBmpCache = bmp
            assembledWarpBmpHash = combinedHash
        }
        return assembledWarpBmpCache!!
    }

    private fun drawWarped(canvas: Canvas, layout: StaticLayout, w: Float, h: Float, ch: Float, rows: Int, cols: Int, mesh: FloatArray, qualityScale: Float = 1.0f, skipEffects: Boolean = false, bounds: RectF, viewScale: Float = 1.0f) {
        val pad = calculatePadding()
        val isFreshBmp = letterWarpMeshes.isNotEmpty()

        val srcBounds = if (isFreshBmp) {
            getExpandedRenderBounds(layout, w, h, ch, pad)
        } else {
            RenderBounds(
                renderLeft = -w / 2f - pad,
                renderRight = w / 2f + pad,
                renderTop = -h / 2f - pad,
                renderBottom = -h / 2f + ch + pad
            )
        }

        val renderW = srcBounds.renderRight - srcBounds.renderLeft
        val renderH = srcBounds.renderBottom - srcBounds.renderTop
        val bmpW = ceil(renderW * qualityScale).toInt()
        val bmpH = ceil(renderH * qualityScale).toInt()

        if (bmpW > 0 && bmpH > 0) {
            val finalBmp = if (isFreshBmp) {
                getAssembledLetterWarpBitmapCached(srcBounds, layout, w, h, ch, pad, qualityScale, bmpW, bmpH, skipEffects = skipEffects, viewScale = viewScale)
            } else {
                getErasedContentBitmap(layout, w, ch, pad, qualityScale, bmpW, bmpH, skipEffects = skipEffects, viewScale = viewScale)
            }

            // Scale mesh density proportionally when padding (e.g. TEXT_TAIL) makes renderW/renderH
            // much larger than w/h, so the main text keeps ~20 subdivisions instead of 2-4 coarse
            // triangles that cause visible wavy distortion.
            val maxMesh = if (skipEffects) 64 else 80
            val meshW = ceil(20f * (renderW / w.coerceAtLeast(1f))).toInt().coerceIn(20, maxMesh)
            val meshH = ceil(20f * (renderH / h.coerceAtLeast(1f))).toInt().coerceIn(20, maxMesh)
            val paddedVerts = FloatArray((meshW + 1) * (meshH + 1) * 2)
            val outPoint = FloatArray(2)
            var idx = 0
            for (i in 0..meshH) {
                val ly = srcBounds.renderTop + (i.toFloat() / meshH) * renderH
                val v = (ly + h / 2f) / h
                for (j in 0..meshW) {
                    val lx = srcBounds.renderLeft + (j.toFloat() / meshW) * renderW
                    val u = (lx + w / 2f) / w
                    evaluateFullLayerBezierSurface(u, v, outPoint)
                    paddedVerts[idx++] = outPoint[0]
                    paddedVerts[idx++] = outPoint[1]
                }
            }

            val hasStrokes = !isDrawingClippingMask && strokeWidthToUse > 0f && !isRoughStroke && !isFreshBmp && isDrawingStrokePass
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }

            // Fast path during active interaction (pan/zoom/warp drag/slider) when post-warp strokes
            // are not needed: draw the mesh directly to canvas and avoid allocating/recycling a large
            // morphed bitmap every frame.
            if (skipEffects && !hasStrokes) {
                stroke1BmpCache?.recycle(); stroke1BmpCache = null; stroke1BmpHash = 0
                stroke2BmpCache?.recycle(); stroke2BmpCache = null; stroke2BmpHash = 0
                stroke3BmpCache?.recycle(); stroke3BmpCache = null; stroke3BmpHash = 0
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    canvas.drawBitmapMesh(finalBmp, meshW, meshH, paddedVerts, 0, null, 0, paint)
                } else {
                    canvas.drawBitmapMesh(finalBmp, meshW, meshH, paddedVerts, 0, null, 0, null)
                }
                return
            }

            val boundsW = bounds.width().coerceAtLeast(1f)
            val boundsH = bounds.height().coerceAtLeast(1f)
            val maxMorphDim = 2048f
            val maxMorphPixels = 2048f * 2048f
            val dimCap = Math.min(maxMorphDim / boundsW, maxMorphDim / boundsH)
            val areaCap = kotlin.math.sqrt((maxMorphPixels / (boundsW * boundsH)).toDouble()).toFloat()
            val morphScale = qualityScale.coerceAtMost(Math.min(dimCap, areaCap)).coerceAtLeast(0.05f)
            val targetBmpW = ceil(boundsW * morphScale).toInt().coerceIn(1, 2048)
            val targetBmpH = ceil(boundsH * morphScale).toInt().coerceIn(1, 2048)

            val contentHash = if (isFreshBmp) assembledWarpBmpHash else erasedContentHash
            // `cleanContentHash` is only refreshed by the CPU effects path. When effects are drawn on
            // the GPU after the warp (skipEffects = true), it stays stale, so hashing it made the
            // morphed warp bitmap keep rendering the previous text until Box Scale changed the key.
            // Recompute the hash from live content so edits always invalidate the warped output.
            val liveContentHash = calculateCleanContentHash(w, ch, pad, qualityScale, skipEffects, viewScale = viewScale)
            val shapeHash = listOf(liveContentHash, contentHash, _warpRows, _warpCols, _warpMesh?.contentHashCode() ?: 0, bounds.left, bounds.top, morphScale).hashCode()
            if (morphedBmpCache == null || morphedBmpCache!!.isRecycled || morphedBmpCache!!.width != targetBmpW || morphedBmpCache!!.height != targetBmpH || morphedBmpHash != shapeHash) {
                recycleMorphedCaches()
                try {
                    val morphedBmp = Bitmap.createBitmap(targetBmpW, targetBmpH, Bitmap.Config.ARGB_8888)
                    val tempCanvas = Canvas(morphedBmp)
                    tempCanvas.scale(morphScale, morphScale)
                    tempCanvas.translate(-bounds.left, -bounds.top)
                    val tempPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        tempCanvas.drawBitmapMesh(finalBmp, meshW, meshH, paddedVerts, 0, null, 0, tempPaint)
                    } else {
                        tempCanvas.drawBitmapMesh(finalBmp, meshW, meshH, paddedVerts, 0, null, 0, null)
                    }
                    morphedBmpCache = morphedBmp
                    morphedBmpHash = shapeHash
                } catch (_: OutOfMemoryError) {
                    recycleMorphedCaches()
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        canvas.drawBitmapMesh(finalBmp, meshW, meshH, paddedVerts, 0, null, 0, paint)
                    } else {
                        canvas.drawBitmapMesh(finalBmp, meshW, meshH, paddedVerts, 0, null, 0, null)
                    }
                    return
                }
            }

            val morphedBmp = morphedBmpCache ?: return

            if (hasStrokes) {
                val holeLayerId = canvas.saveLayer(null, null)
                // 3rd stroke
                if (tripleStrokeWidthToUse > 0f && doubleStrokeWidthToUse > 0f) {
                    val radius = (strokeWidthToUse + doubleStrokeWidthToUse * 2 + tripleStrokeWidthToUse * 2) * morphScale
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
                                val sh = getGradientShader(getWidth(), getContentHeight(), cachedLayout ?: layout)
                                if (sh != null) {
                                    val mat = android.graphics.Matrix()
                                    mat.setTranslate(-w / 2f, -ch / 2f)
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
                        canvas.scale(1f / morphScale, 1f / morphScale)
                        canvas.drawBitmap(blurredAlphaBmp, (stroke3Offset[0] + bounds.left * morphScale), (stroke3Offset[1] + bounds.top * morphScale), strokePaint)
                        canvas.restore()
                    }
                }

                // 2nd stroke
                if (doubleStrokeWidthToUse > 0f) {
                    val radius = (strokeWidthToUse + doubleStrokeWidthToUse * 2) * morphScale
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
                                val sh = getGradientShader(getWidth(), getContentHeight(), cachedLayout ?: layout)
                                if (sh != null) {
                                    val mat = android.graphics.Matrix()
                                    mat.setTranslate(-w / 2f, -ch / 2f)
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
                        canvas.scale(1f / morphScale, 1f / morphScale)
                        canvas.drawBitmap(blurredAlphaBmp, (stroke2Offset[0] + bounds.left * morphScale), (stroke2Offset[1] + bounds.top * morphScale), strokePaint)
                        canvas.restore()
                    }
                }

                // 1st stroke
                if (strokeWidthToUse > 0f) {
                    val radius = strokeWidthToUse * morphScale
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
                                val sh = getGradientShader(getWidth(), getContentHeight(), cachedLayout ?: layout)
                                if (sh != null) {
                                    val mat = android.graphics.Matrix()
                                    mat.setTranslate(-w / 2f, -ch / 2f)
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
                        canvas.scale(1f / morphScale, 1f / morphScale)
                        canvas.drawBitmap(blurredAlphaBmp, (stroke1Offset[0] + bounds.left * morphScale), (stroke1Offset[1] + bounds.top * morphScale), strokePaint)
                        canvas.restore()
                    }
                }
                // Punch hole (only punch hole if fill color is not fully transparent, or if gradient is enabled)
                val fillAlpha = if (isGradient) 255 else android.graphics.Color.alpha(color)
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
                    canvas.scale(1f / morphScale, 1f / morphScale)
                    canvas.drawBitmap(morphedBmp, bounds.left * morphScale, bounds.top * morphScale, erasePaint)
                    canvas.restore()
                }
                canvas.restoreToCount(holeLayerId)
            } else {
                stroke1BmpCache?.recycle(); stroke1BmpCache = null; stroke1BmpHash = 0
                stroke2BmpCache?.recycle(); stroke2BmpCache = null; stroke2BmpHash = 0
                stroke3BmpCache?.recycle(); stroke3BmpCache = null; stroke3BmpHash = 0
            }

            canvas.save()
            canvas.scale(1f / morphScale, 1f / morphScale)
            canvas.drawBitmap(morphedBmp, bounds.left * morphScale, bounds.top * morphScale, paint)
            canvas.restore()
        }
    }

    private fun drawCleanContent(canvas: Canvas, layout: StaticLayout, w: Float, h: Float, charLeft: Float = 0f, charTop: Float = 0f, isCharByChar: Boolean = false, skipEffects: Boolean = false, viewScale: Float = 1.0f) {
        val isRough = isRoughStroke && viewScale >= 0.2f
        val paint = layout.paint
        val fullW = getWidth()
        val fullH = getContentHeight()

        val gradientShader = if (isCharByChar) {
            val shader = getGradientShader(fullW, fullH, cachedLayout ?: layout)
            if (shader != null) {
                val mat = Matrix()
                mat.postTranslate(-charLeft, -charTop)
                shader.setLocalMatrix(mat)
            }
            shader
        } else {
            getGradientShader(w, h, layout)
        }

        silhouetteColor = null
        var isDrawingShadowPass = false

        val tailPath = if (currentEffect == TextEffectType.TEXT_TAIL || secondaryEffect == TextEffectType.TEXT_TAIL || tertiaryEffect == TextEffectType.TEXT_TAIL) {
            if (layout.lineCount > 0 && tailLength > 0f) {
                val lastLine = layout.lineCount - 1
                // 1. Tambahkan tailOffsetX dan tailOffsetY ke titik awal (Origin)
                val startX = layout.getLineRight(lastLine) - (fontSize * 0.15f) + tailOffsetX
                val startY = (layout.getLineBaseline(lastLine) + layout.getLineTop(lastLine)) / 2f + (fontSize * 0.1f) + tailOffsetY

                var hash = 17
                hash = 31 * hash + startX.toBits()
                hash = 31 * hash + startY.toBits()
                hash = 31 * hash + tailLength.toBits()
                hash = 31 * hash + tailWavyIntensity.toBits()
                hash = 31 * hash + tailAngle.toBits()
                hash = 31 * hash + tailSeed.hashCode()
                hash = 31 * hash + tailArrowPoint.hashCode()
                hash = 31 * hash + fontSize.toBits()

                if (cachedTailPath != null && cachedTailPathHash == hash) {
                    cachedTailPath
                } else {
                    val path = android.graphics.Path()
                    path.moveTo(startX, startY)

                    val rad = Math.toRadians(tailAngle.toDouble())
                    val dirX = Math.cos(rad).toFloat()
                    val dirY = Math.sin(rad).toFloat()

                    var lastX: Float
                    var lastY: Float
                    var prevX = startX
                    var prevY = startY

                    if (tailWavyIntensity <= 0.01f) {
                        // Straight tail fast path: single segment, zero trigonometry loop
                        lastX = startX + tailLength * dirX
                        lastY = startY + tailLength * dirY
                        path.lineTo(lastX, lastY)
                    } else {
                        val perpX = -dirY
                        val perpY = dirX
                        val steps = Math.ceil(tailLength.toDouble() / 6.0).toInt().coerceIn(8, 64)
                        lastX = startX
                        lastY = startY

                        // 2. Inisialisasi Random menggunakan tailSeed untuk membuat variasi fase gelombang
                        val tailRandom = java.util.Random(tailSeed)
                        val phase1 = tailRandom.nextDouble() * Math.PI * 2
                        val phase2 = tailRandom.nextDouble() * Math.PI * 2
                        val phase3 = tailRandom.nextDouble() * Math.PI * 2

                        var curX = startX
                        var curY = startY
                        for (i in 1..steps) {
                            val t = i.toFloat() / steps
                            val d = t * tailLength

                            // 3. Masukkan phase offset ke dalam gelombang dengan frekuensi dan amplop yang dinormalisasi agar gelombang proporsional dan tidak radikal
                            val envelope = (t * 3f).coerceAtMost(1f)
                            val wave1 = Math.sin(d * 0.035 + phase1)
                            val wave2 = Math.sin(d * 0.08 + phase2) * 0.35
                            val wave3 = Math.sin(d * 0.015 + phase3) * 0.5
                            val waveOffset = (wave1 + wave2 + wave3).toFloat() * envelope * (tailWavyIntensity * 0.6f)

                            val px = startX + d * dirX + waveOffset * perpX
                            val py = startY + d * dirY + waveOffset * perpY
                            if (i == 1) {
                                path.lineTo(px, py)
                            } else {
                                val midX = (curX + px) * 0.5f
                                val midY = (curY + py) * 0.5f
                                path.quadTo(curX, curY, midX, midY)
                            }
                            if (i == steps) {
                                path.lineTo(px, py)
                                prevX = curX
                                prevY = curY
                                lastX = px
                                lastY = py
                            }
                            curX = px
                            curY = py
                        }
                    }

                    if (tailArrowPoint) {
                        val tipAngle = Math.atan2((lastY - prevY).toDouble(), (lastX - prevX).toDouble())
                        val arrowLen = (fontSize * 0.25f).coerceAtLeast(20f)
                        val tipX = lastX + Math.cos(tipAngle).toFloat() * (arrowLen * 0.3f)
                        val tipY = lastY + Math.sin(tipAngle).toFloat() * (arrowLen * 0.3f)

                        val leftAngle = tipAngle + Math.toRadians(145.0)
                        val rightAngle = tipAngle - Math.toRadians(145.0)

                        val leftX = tipX + arrowLen * Math.cos(leftAngle).toFloat()
                        val leftY = tipY + arrowLen * Math.sin(leftAngle).toFloat()

                        val rightX = tipX + arrowLen * Math.cos(rightAngle).toFloat()
                        val rightY = tipY + arrowLen * Math.sin(rightAngle).toFloat()

                        path.moveTo(leftX, leftY)
                        path.lineTo(tipX, tipY)
                        path.lineTo(rightX, rightY)
                    }
                    cachedTailPath = path
                    cachedTailPathHash = hash
                    path
                }
            } else null
        } else null

        val drawTailPath = { targetCanvas: Canvas, drawPaint: Paint ->
            if (tailPath != null) {
                val oldStyle = drawPaint.style
                val oldWidth = drawPaint.strokeWidth
                if (oldStyle == Paint.Style.FILL) {
                    drawPaint.style = Paint.Style.STROKE
                    drawPaint.strokeWidth = tailThickness
                } else {
                    drawPaint.strokeWidth = oldWidth + tailThickness
                }
                targetCanvas.drawPath(tailPath, drawPaint)
                drawPaint.style = oldStyle
                drawPaint.strokeWidth = oldWidth
            }
        }


        fun drawLayoutSafe(
            canvas: android.graphics.Canvas,
            suppressBg: Boolean,
            suppressFg: Boolean = false,
            suppressStrokeSpan: Boolean = false
        ) {
            val spannable = layout.text as? android.text.Spannable
            val bgSpans = if (suppressBg) spannable?.getSpans(0, spannable.length, android.text.style.BackgroundColorSpan::class.java) else null
            val fgSpans = if (suppressFg) spannable?.getSpans(0, spannable.length, android.text.style.ForegroundColorSpan::class.java) else null
            val strokeSpans = if (suppressStrokeSpan) spannable?.getSpans(0, spannable.length, StrokeSpan::class.java) else null

            val bgSpanData = if (bgSpans != null && bgSpans.isNotEmpty()) {
                val data = bgSpans.map { it to Pair(spannable!!.getSpanStart(it), spannable.getSpanEnd(it)) }
                bgSpans.forEach { spannable!!.removeSpan(it) }
                data
            } else null

            val fgSpanData = if (fgSpans != null && fgSpans.isNotEmpty()) {
                val data = fgSpans.map { it to Pair(spannable!!.getSpanStart(it), spannable.getSpanEnd(it)) }
                fgSpans.forEach { spannable!!.removeSpan(it) }
                data
            } else null

            val strokeSpanData = if (strokeSpans != null && strokeSpans.isNotEmpty()) {
                val data = strokeSpans.map { it to Pair(spannable!!.getSpanStart(it), spannable.getSpanEnd(it)) }
                strokeSpans.forEach { spannable!!.removeSpan(it) }
                data
            } else null

            try {
                layout.draw(canvas)
            } finally {
                strokeSpanData?.forEach { spannable!!.setSpan(it.first, it.second.first, it.second.second, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE) }
                fgSpanData?.forEach { spannable!!.setSpan(it.first, it.second.first, it.second.second, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE) }
                bgSpanData?.forEach { spannable!!.setSpan(it.first, it.second.first, it.second.second, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE) }
            }
        }

        val weightPx = getTextWeightStrokePx()

        fun drawErosionCut(targetCanvas: Canvas, erosionWidth: Float) {
            val prevStyle = paint.style
            val prevStrokeWidth = paint.strokeWidth
            val prevJoin = paint.strokeJoin
            val prevCap = paint.strokeCap
            val prevShader = paint.shader
            val prevColor = paint.color
            val prevAlpha = paint.alpha
            val prevMaskFilter = paint.maskFilter
            val prevPathEffect = paint.pathEffect
            val prevXfermode = paint.xfermode
            try {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = erosionWidth
                paint.strokeJoin = Paint.Join.ROUND
                paint.strokeCap = Paint.Cap.ROUND
                paint.shader = null
                paint.color = Color.BLACK
                paint.alpha = 255
                paint.maskFilter = null
                paint.pathEffect = null
                paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                drawLayoutSafe(targetCanvas, true, suppressFg = true, suppressStrokeSpan = true)
            } finally {
                paint.style = prevStyle
                paint.strokeWidth = prevStrokeWidth
                paint.strokeJoin = prevJoin
                paint.strokeCap = prevCap
                paint.shader = prevShader
                paint.color = prevColor
                paint.alpha = prevAlpha
                paint.maskFilter = prevMaskFilter
                paint.pathEffect = prevPathEffect
                paint.xfermode = prevXfermode
            }
        }

        fun drawWeightedPass(
            targetCanvas: Canvas,
            netWidth: Float,
            preferStrokeOnlyWhenZeroWeight: Boolean,
            suppressBg: Boolean,
            suppressFg: Boolean = false,
            drawTail: Boolean = true
        ) {
            if (netWidth > 0f) {
                paint.style = if (preferStrokeOnlyWhenZeroWeight && weightPx == 0f) Paint.Style.STROKE else Paint.Style.FILL_AND_STROKE
                paint.strokeWidth = netWidth
                drawLayoutSafe(targetCanvas, suppressBg, suppressFg)
                if (drawTail) drawTailPath(targetCanvas, paint)
            } else if (netWidth == 0f) {
                paint.style = Paint.Style.FILL
                paint.strokeWidth = 0f
                drawLayoutSafe(targetCanvas, suppressBg, suppressFg)
                if (drawTail) drawTailPath(targetCanvas, paint)
            } else {
                val erosionWidth = -netWidth
                val layerMargin = kotlin.math.max(erosionWidth, fontSize * 0.5f) + 20f
                val savedMaskFilter = paint.maskFilter
                val savedAlpha = paint.alpha
                val layerPaint = if (savedMaskFilter != null || savedAlpha < 255) {
                    Paint().apply {
                        maskFilter = savedMaskFilter
                        alpha = savedAlpha
                    }
                } else null
                val sc = targetCanvas.saveLayer(-layerMargin, -layerMargin, w + layerMargin, h + layerMargin, layerPaint)
                try {
                    if (layerPaint != null) {
                        paint.maskFilter = null
                        paint.alpha = 255
                    }
                    paint.style = Paint.Style.FILL
                    paint.strokeWidth = 0f
                    drawLayoutSafe(targetCanvas, suppressBg, suppressFg)
                    if (drawTail) drawTailPath(targetCanvas, paint)
                    drawErosionCut(targetCanvas, erosionWidth)
                } finally {
                    paint.maskFilter = savedMaskFilter
                    paint.alpha = savedAlpha
                    targetCanvas.restoreToCount(sc)
                }
            }
        }

        val drawMain = { targetCanvas: Canvas ->

            val spannableForBg = layout.text as? android.text.Spannable
            val hasBg = spannableForBg?.getSpans(0, spannableForBg.length, android.text.style.BackgroundColorSpan::class.java)?.isNotEmpty() == true

            if (!isDrawingStrokePass && !isDrawingShadowPass && !isDrawingClippingMask && hasBg) {
                val bgSpans = spannableForBg?.getSpans(0, spannableForBg.length, android.text.style.BackgroundColorSpan::class.java)
                if (bgSpans != null && bgSpans.isNotEmpty()) {
                    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.FILL
                    }
                    for (span in bgSpans) {
                        if (span.backgroundColor == Color.TRANSPARENT) continue
                        val start = spannableForBg.getSpanStart(span)
                        val end = spannableForBg.getSpanEnd(span)
                        if (start >= end) continue
                        bgPaint.color = span.backgroundColor

                        val startLine = layout.getLineForOffset(start)
                        val endLine = layout.getLineForOffset(end)
                        for (l in startLine..endLine) {
                            val lineStart = layout.getLineStart(l)
                            val lineEnd = layout.getLineEnd(l)
                            val selStart = Math.max(start, lineStart)
                            val selEnd = Math.min(end, lineEnd)
                            if (selStart < selEnd) {
                                val left = layout.getPrimaryHorizontal(selStart)
                                val right = layout.getPrimaryHorizontal(selEnd)
                                val top = layout.getLineTop(l).toFloat()
                                val bottom = layout.getLineBottom(l).toFloat()
                                val rect = RectF(
                                    Math.min(left, right) - highlightPaddingLeft,
                                    top - highlightPaddingTop,
                                    Math.max(left, right) + highlightPaddingRight,
                                    bottom + highlightPaddingBottom
                                )
                                targetCanvas.drawRoundRect(rect, highlightCornerRadius, highlightCornerRadius, bgPaint)
                            }
                        }
                    }
                }
            }


            val originalShader = paint.shader
            val originalColor = paint.color
            val originalStyle = paint.style
            val originalStrokeWidth = paint.strokeWidth
            val originalMaskFilter = paint.maskFilter
            val originalAlpha = paint.alpha
            val originalStrokeJoin = paint.strokeJoin
            val originalStrokeCap = paint.strokeCap
            val originalPathEffect = paint.pathEffect

            paint.strokeJoin = Paint.Join.ROUND
            paint.strokeCap = Paint.Cap.ROUND

            val iterationAlpha = originalAlpha / 255f

            fun modulateColor(c: Int, ignoreOriginalAlpha: Boolean = false): Int {
                if (!isDrawingShadowPass) return c
                val baseAlpha = if (ignoreOriginalAlpha) 1.0f else (Color.alpha(c) / 255f)
                val a = (baseAlpha * iterationAlpha * 255).toInt().coerceIn(0, 255)
                return (c and 0x00FFFFFF) or (a shl 24)
            }

            val extraShadowThickness = if (isDrawingShadowPass && shadowThickness > 0f) shadowThickness else 0f

            // 0. Triple Stroke
            if (!isDrawingClippingMask && !isDrawingStrokePass && tripleStrokeWidth > 0f && doubleStrokeWidth > 0f && strokeWidth > 0f) {
                val netStroke3 = strokeWidth + doubleStrokeWidth * 2 + tripleStrokeWidth * 2 + extraShadowThickness + weightPx
                if (silhouetteColor != null) {
                    paint.shader = null
                    paint.color = modulateColor(silhouetteColor!!, ignoreOriginalAlpha = isDrawingShadowPass)
                } else if (isGradient && isGradientStroke3) {
                    paint.shader = gradientShader
                    paint.color = modulateColor(Color.WHITE, ignoreOriginalAlpha = isDrawingShadowPass)
                } else {
                    paint.shader = null
                    paint.color = modulateColor(tripleStrokeColor, ignoreOriginalAlpha = isDrawingShadowPass)
                }
                paint.clearShadowLayer()
                paint.pathEffect = if (isRough) {
                    android.graphics.ComposePathEffect(
                        android.graphics.CornerPathEffect(roughStrokeRoughness * 1.5f),
                        android.graphics.DiscretePathEffect(2f, roughStrokeRoughness)
                    )
                } else null
                drawWeightedPass(targetCanvas, netStroke3, preferStrokeOnlyWhenZeroWeight = true, suppressBg = true, suppressFg = true)
            }

            // 1. Double Stroke
            if (!isDrawingClippingMask && !isDrawingStrokePass && doubleStrokeWidth > 0f && strokeWidth > 0f) {
                val netStroke2 = strokeWidth + doubleStrokeWidth * 2 + extraShadowThickness + weightPx
                if (silhouetteColor != null) {
                    paint.shader = null
                    paint.color = modulateColor(silhouetteColor!!, ignoreOriginalAlpha = isDrawingShadowPass)
                } else if (isGradient && isGradientStroke2) {
                    paint.shader = gradientShader
                    paint.color = modulateColor(Color.WHITE, ignoreOriginalAlpha = isDrawingShadowPass)
                } else {
                    paint.shader = null
                    paint.color = modulateColor(doubleStrokeColor, ignoreOriginalAlpha = isDrawingShadowPass)
                }
                paint.clearShadowLayer()
                paint.pathEffect = if (isRough) {
                    android.graphics.ComposePathEffect(
                        android.graphics.CornerPathEffect(roughStrokeRoughness * 1.5f),
                        android.graphics.DiscretePathEffect(2f, roughStrokeRoughness)
                    )
                } else null
                drawWeightedPass(targetCanvas, netStroke2, preferStrokeOnlyWhenZeroWeight = true, suppressBg = true, suppressFg = true)
            }

            // 2. Stroke
            val hasStrokeSpans = (layout.text as? Spannable)?.let {
                it.getSpans(0, it.length, StrokeSpan::class.java).isNotEmpty()
            } ?: false

            if (!isDrawingClippingMask && !isDrawingStrokePass && (strokeWidth > 0f || hasStrokeSpans)) {
                val netStroke1 = strokeWidth + extraShadowThickness + weightPx
                if (strokeWidth == 0f && hasStrokeSpans) {
                    paint.shader = null
                    paint.color = Color.TRANSPARENT
                } else if (silhouetteColor != null) {
                    paint.shader = null
                    paint.color = modulateColor(silhouetteColor!!, ignoreOriginalAlpha = isDrawingShadowPass)
                } else if (isGradient && isGradientStroke1) {
                    paint.shader = gradientShader
                    paint.color = modulateColor(Color.WHITE, ignoreOriginalAlpha = isDrawingShadowPass)
                } else {
                    paint.shader = null
                    paint.color = modulateColor(strokeColor, ignoreOriginalAlpha = isDrawingShadowPass)
                }
                paint.clearShadowLayer()
                paint.pathEffect = if (isRough) {
                    android.graphics.ComposePathEffect(
                        // Membulatkan sudut tajam dari patahan agar terlihat seperti rembesan organik
                        android.graphics.CornerPathEffect(roughStrokeRoughness * 1.5f),
                        // Mengecilkan segmen dari 6f ke 2f agar teksturnya jauh lebih rapat (gritty)
                        android.graphics.DiscretePathEffect(2f, roughStrokeRoughness)
                    )
                } else null

                val prevOverride = StrokeSpan.overrideColor
                val prevExtra = StrokeSpan.extraWidth
                try {
                    if (silhouetteColor != null) {
                        StrokeSpan.overrideColor = modulateColor(silhouetteColor!!, ignoreOriginalAlpha = isDrawingShadowPass)
                    } else if (isDrawingShadowPass) {
                        StrokeSpan.overrideColor = modulateColor(shadowColor, ignoreOriginalAlpha = isDrawingShadowPass)
                    } else {
                        StrokeSpan.overrideColor = null
                    }
                    StrokeSpan.extraWidth = extraShadowThickness + weightPx
                    if (strokeWidth == 0f && hasStrokeSpans) {
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = 0f
                        drawLayoutSafe(targetCanvas, true, suppressFg = true)
                        drawTailPath(targetCanvas, paint)
                    } else {
                        drawWeightedPass(targetCanvas, netStroke1, preferStrokeOnlyWhenZeroWeight = true, suppressBg = true, suppressFg = true)
                    }
                } finally {
                    StrokeSpan.overrideColor = prevOverride
                    StrokeSpan.extraWidth = prevExtra
                }
            }

            // 3. Fill
            paint.style = Paint.Style.FILL
            paint.strokeWidth = 0f
            paint.pathEffect = null
            if (silhouetteColor != null) {
                paint.shader = null
                paint.color = modulateColor(silhouetteColor!!)
                paint.clearShadowLayer()
                drawWeightedPass(targetCanvas, weightPx, preferStrokeOnlyWhenZeroWeight = false, suppressBg = true, suppressFg = true)
            } else if (isDrawingShadowPass) {
                paint.shader = if (isGradient && isGradientShadow) gradientShader else null
                paint.color = modulateColor(shadowColor)
                paint.clearShadowLayer()
                val hasLayerStrokes = tripleStrokeWidthToUse > 0f || doubleStrokeWidthToUse > 0f || strokeWidthToUse > 0f
                val shadowFillStroke = if (shadowThickness > 0f && (!isDropShadowIncludeStroke || !hasLayerStrokes)) {
                    paint.pathEffect = if (isRough) android.graphics.DiscretePathEffect(6f, roughStrokeRoughness) else null
                    shadowThickness * 0.5f
                } else {
                    paint.pathEffect = null
                    0f
                }
                drawWeightedPass(targetCanvas, shadowFillStroke + weightPx, preferStrokeOnlyWhenZeroWeight = false, suppressBg = true, suppressFg = true)
            } else {
                val drawFillContent = { fillCanvas: Canvas ->
                    val needsWeightErosion = weightPx < 0f
                    val weightLayerMargin = if (needsWeightErosion) kotlin.math.max(-weightPx, fontSize * 0.5f) + 20f else 0f
                    val weightSaveCount = if (needsWeightErosion) {
                        fillCanvas.saveLayer(-weightLayerMargin, -weightLayerMargin, w + weightLayerMargin, h + weightLayerMargin, null)
                    } else -1
                    if (weightPx > 0f) {
                        paint.style = Paint.Style.FILL_AND_STROKE
                        paint.strokeWidth = weightPx
                    } else {
                        paint.style = Paint.Style.FILL
                        paint.strokeWidth = 0f
                    }
                    try {
                    val hasSpeedLine = !skipEffects && (currentEffect == TextEffectType.SPEED_LINE || secondaryEffect == TextEffectType.SPEED_LINE || tertiaryEffect == TextEffectType.SPEED_LINE)
                    val hasNoise = !skipEffects && (currentEffect == TextEffectType.NOISE || secondaryEffect == TextEffectType.NOISE || tertiaryEffect == TextEffectType.NOISE)
                    var fillOverlaySuccess = false
                    if (hasSpeedLine || hasNoise) {
                        try {
                            val slMargin = 20f
                            val sc = fillCanvas.saveLayer(-slMargin, -slMargin, w + slMargin, h + slMargin, null)
                        val prevColor = paint.color
                        val prevShader = paint.shader
                        val prevAlpha = paint.alpha

                        val hasMultiGradient = currentEffect == TextEffectType.MULTI_GRADIENT || secondaryEffect == TextEffectType.MULTI_GRADIENT || tertiaryEffect == TextEffectType.MULTI_GRADIENT
                        if (hasMultiGradient) {
                            val mShader = if (isCharByChar) {
                                val shader = getMultiGradientShader(fullW, fullH, cachedLayout ?: layout)
                                val mat = Matrix()
                                mat.postTranslate(-charLeft, -charTop)
                                shader.setLocalMatrix(mat)
                                shader
                            } else {
                                getMultiGradientShader(w, h, layout)
                            }
                            paint.shader = mShader
                            paint.color = Color.WHITE
                        } else if (isGradient && isGradientText) {
                            paint.shader = gradientShader
                            paint.color = Color.WHITE
                        } else if (textureBitmap != null) {
                            val shader = android.graphics.BitmapShader(textureBitmap!!, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                            val matrix = Matrix()
                            matrix.postTranslate(textureOffsetX, textureOffsetY)
                            shader.setLocalMatrix(matrix)
                            paint.shader = shader
                        } else {
                            paint.color = modulateColor(color)
                        }

                        paint.clearShadowLayer()
                        drawLayoutSafe(fillCanvas, true)
                        drawTailPath(fillCanvas, paint)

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
                            val nOffX = if (isCharByChar) charLeft else 0f
                            val nOffY = if (isCharByChar) charTop else 0f
                            val noiseHash = com.astral.typer.utils.NoiseHelper.calculateNoiseHash(
                                w, h, noiseSeed, noiseFrequency, noiseType,
                                noiseFractalType, noiseFractalOctaves, noiseFractalLacunarity,
                                noiseFractalGain, noiseFractalWeightedStrength, noiseFractalPingPongStrength,
                                noiseCellularDistanceFunction, noiseCellularReturnType, noiseCellularJitter,
                                noiseDomainWarpType, noiseDomainWarpAmp, noiseColor, noiseOpacity,
                                noiseThreshold, noiseDensity, nOffX, nOffY
                            )
                            if (cachedNoiseBitmap == null || cachedNoiseHash != noiseHash) {
                                cachedNoiseBitmap = com.astral.typer.utils.NoiseHelper.generateNoiseBitmap(
                                    w, h, noiseSeed, noiseFrequency, noiseType,
                                    noiseFractalType, noiseFractalOctaves, noiseFractalLacunarity,
                                    noiseFractalGain, noiseFractalWeightedStrength, noiseFractalPingPongStrength,
                                    noiseCellularDistanceFunction, noiseCellularReturnType, noiseCellularJitter,
                                    noiseDomainWarpType, noiseDomainWarpAmp, noiseColor, noiseOpacity,
                                    noiseThreshold, noiseDensity, nOffX, nOffY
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
                        paint.color = prevColor
                        paint.shader = prevShader
                        paint.alpha = prevAlpha
                        fillOverlaySuccess = true
                        } catch (e: Throwable) {
                            fillOverlaySuccess = false
                        }
                    }

                    if (!(hasSpeedLine || hasNoise) || !fillOverlaySuccess) {
                        val hasMultiGradient = currentEffect == TextEffectType.MULTI_GRADIENT || secondaryEffect == TextEffectType.MULTI_GRADIENT || tertiaryEffect == TextEffectType.MULTI_GRADIENT
                        if (hasMultiGradient) {
                            val mShader = if (isCharByChar) {
                                val shader = getMultiGradientShader(fullW, fullH, cachedLayout ?: layout)
                                val mat = Matrix()
                                mat.postTranslate(-charLeft, -charTop)
                                shader.setLocalMatrix(mat)
                                shader
                            } else {
                                getMultiGradientShader(w, h, layout)
                            }
                            paint.shader = mShader
                            paint.color = Color.WHITE
                        } else if (isGradient && isGradientText) {
                            paint.shader = gradientShader
                            paint.color = Color.WHITE
                        } else if (textureBitmap != null) {
                            val shader = android.graphics.BitmapShader(textureBitmap!!, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                            val matrix = Matrix()
                            matrix.postTranslate(textureOffsetX, textureOffsetY)
                            shader.setLocalMatrix(matrix)
                            paint.shader = shader
                            paint.color = Color.WHITE
                        } else {
                            paint.shader = null
                            paint.color = modulateColor(color)
                        }

                        paint.clearShadowLayer()
                        drawLayoutSafe(fillCanvas, true)
                    drawTailPath(fillCanvas, paint)
                    }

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
                                } else {
                                    cachedPatternShader = null
                                }
                            }

                            if (cachedPatternShader != null) {
                                val prevShader = paint.shader
                                val prevColor = paint.color
                                val prevAlpha = paint.alpha
                                val prevXfermode = paint.xfermode

                                paint.shader = cachedPatternShader
                                paint.color = Color.WHITE
                                paint.alpha = patternAlpha
                                paint.xfermode = cachedPatternXfermode
                                drawLayoutSafe(fillCanvas, true)
                                drawTailPath(fillCanvas, paint)

                                // Restore
                                paint.shader = prevShader
                                paint.color = prevColor
                                paint.alpha = prevAlpha
                                paint.xfermode = prevXfermode
                            }
                        }
                    }
                    if (needsWeightErosion) {
                        drawErosionCut(fillCanvas, -weightPx)
                    }
                    } finally {
                        if (weightSaveCount != -1) {
                            fillCanvas.restoreToCount(weightSaveCount)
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

                                val recordingCanvas = node.beginRecording()
                                recordingCanvas.translate(padVal, padVal)
                                drawFillContent(recordingCanvas)
                                node.endRecording()

                                val shader = android.graphics.RuntimeShader(HALFTONE_SHADER)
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

                            val recordingCanvas = node.beginRecording()
                            recordingCanvas.translate(padVal, padVal)
                            drawInnerHalftoneContent(recordingCanvas)
                            node.endRecording()

                            val shader = android.graphics.RuntimeShader(WOOD_SCRATCH_SHADER)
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
                        drawWoodScratchSoftware(targetCanvas, w, h, padVal, woodScratchIntensity, woodScratchSeed, woodScratchColor, drawInnerHalftoneContent)
                    }
                } else {
                    drawInnerHalftoneContent(targetCanvas)
                }
            }

            // Restore
            paint.shader = originalShader
            paint.color = originalColor
            paint.style = originalStyle
            paint.strokeWidth = originalStrokeWidth
            paint.maskFilter = originalMaskFilter
            paint.alpha = originalAlpha
            paint.strokeJoin = originalStrokeJoin
            paint.strokeCap = originalStrokeCap
            paint.pathEffect = originalPathEffect
        }

        val drawShadows = { targetCanvas: Canvas ->
            val originalShader = paint.shader
            val originalColor = paint.color
            val originalStyle = paint.style
            val originalStrokeWidth = paint.strokeWidth
            val originalMaskFilter = paint.maskFilter
            val originalAlpha = paint.alpha
            val originalStrokeJoin = paint.strokeJoin
            val originalStrokeCap = paint.strokeCap
            val originalPathEffect = paint.pathEffect

            paint.strokeJoin = Paint.Join.ROUND
            paint.strokeCap = Paint.Cap.ROUND

            // 1. Motion Shadow
            if (isMotionShadow && motionShadowDistance > 0) {
                paint.style = Paint.Style.FILL
                paint.shader = if (isGradient && isGradientShadow) gradientShader else null
                paint.color = shadowColor

                val effectiveDistance = motionShadowDistance
                val iterations = kotlin.math.max(1, motionShadowKernelSize)
                val angleRad = Math.toRadians(motionShadowAngle.toDouble())
                val cos = Math.cos(angleRad).toFloat()
                val sin = Math.sin(angleRad).toFloat()
                val blurFactor = (motionShadowSmoothness / 100f).coerceIn(0f, 1f)
                val maxBlur = motionShadowThickness * blurFactor
                val normThickness = (motionShadowThickness / 20f).coerceIn(0f, 1f)
                val thicknessScale = 0.7f + 0.6f * normThickness
                val motionShadowStroke = if (motionShadowThickness > 0f) motionShadowThickness * 0.5f else 0f
                val baseShadowAlpha = if (Color.alpha(shadowColor) > 0) Color.alpha(shadowColor).toFloat() else 255f
                val initialAlpha = (baseShadowAlpha * thicknessScale / kotlin.math.sqrt(iterations.toDouble()).toFloat()).coerceIn(1f, 255f)

                for (i in 1..iterations) {
                    val t = i / iterations.toFloat()
                    val fade = 1f - (i - 1) / iterations.toFloat()
                    val d = t * effectiveDistance
                    val iterationAlpha = (initialAlpha * fade).toInt().coerceIn(0, 255)
                    paint.alpha = iterationAlpha
                    val blur = t * maxBlur
                    if (blur > 0.5f) {
                        paint.maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
                    } else {
                        paint.maskFilter = null
                    }
                    val dx = d * cos + motionShadowDx
                    val dy = d * sin + motionShadowDy

                    val drawIteration = { canvas: Canvas ->
                        if (isMotionShadowIncludeStroke) {
                            isDrawingShadowPass = true
                            drawMain(canvas)
                            isDrawingShadowPass = false
                        } else {
                            drawWeightedPass(canvas, motionShadowStroke + weightPx, preferStrokeOnlyWhenZeroWeight = false, suppressBg = true, suppressFg = true)
                        }
                    }

                    targetCanvas.save()
                    targetCanvas.translate(dx, dy)
                    drawIteration(targetCanvas)
                    targetCanvas.restore()

                    if (isMotionShadowTwoWay) {
                        targetCanvas.save()
                        targetCanvas.translate(-dx + 2f * motionShadowDx, -dy + 2f * motionShadowDy)
                        drawIteration(targetCanvas)
                        targetCanvas.restore()
                    }
                }
                paint.maskFilter = null
                paint.alpha = originalAlpha
            }

            // 2. Standard Shadow
            if (!isMotionShadow && (shadowRadius > 0f || shadowThickness > 0f)) {
                paint.clearShadowLayer()
                val mask = if (shadowRadius > 0f) BlurMaskFilter(shadowRadius, BlurMaskFilter.Blur.NORMAL) else null
                if (isDropShadowIncludeStroke) {
                    paint.shader = if (isGradient && isGradientShadow) gradientShader else null
                    paint.color = if (isGradient && isGradientShadow) Color.WHITE else shadowColor
                    paint.maskFilter = mask
                    targetCanvas.save()
                    targetCanvas.translate(shadowDx, shadowDy)
                    try {
                        isDrawingShadowPass = true
                        drawMain(targetCanvas)
                    } finally {
                        isDrawingShadowPass = false
                    }
                    targetCanvas.restore()
                } else if (isGradient && isGradientShadow) {
                    val shadowStyle = paint.style
                    val shadowStrokeWidth = paint.strokeWidth
                    paint.shader = gradientShader
                    paint.color = Color.WHITE
                    paint.maskFilter = mask
                    targetCanvas.save()
                    targetCanvas.translate(shadowDx, shadowDy)
                    val dropStroke = if (shadowThickness > 0f) {
                        paint.pathEffect = if (isRough) android.graphics.DiscretePathEffect(6f, roughStrokeRoughness) else null
                        shadowThickness * 0.5f
                    } else {
                        paint.pathEffect = null
                        0f
                    }
                    drawWeightedPass(targetCanvas, dropStroke + weightPx, preferStrokeOnlyWhenZeroWeight = false, suppressBg = true, suppressFg = true)
                    paint.style = shadowStyle
                    paint.strokeWidth = shadowStrokeWidth
                    paint.pathEffect = null
                    targetCanvas.restore()
                } else {
                    val shadowStyle = paint.style
                    val shadowStrokeWidth = paint.strokeWidth
                    val shadowShader = paint.shader
                    val shadowOrigColor = paint.color
                    val shadowMaskFilter = paint.maskFilter

                    paint.shader = null
                    paint.color = shadowColor
                    paint.maskFilter = mask

                    targetCanvas.save()
                    targetCanvas.translate(shadowDx, shadowDy)

                    val dropStroke = if (shadowThickness > 0f) {
                        paint.pathEffect = if (isRough) android.graphics.DiscretePathEffect(6f, roughStrokeRoughness) else null
                        shadowThickness * 0.5f
                    } else {
                        paint.pathEffect = null
                        0f
                    }
                    drawWeightedPass(targetCanvas, dropStroke + weightPx, preferStrokeOnlyWhenZeroWeight = false, suppressBg = true, suppressFg = true)

                    targetCanvas.restore()

                    paint.style = shadowStyle
                    paint.strokeWidth = shadowStrokeWidth
                    paint.shader = shadowShader
                    paint.color = shadowOrigColor
                    paint.maskFilter = shadowMaskFilter
                    paint.pathEffect = null
                }
            }

            // Restore
            paint.shader = originalShader
            paint.color = originalColor
            paint.style = originalStyle
            paint.strokeWidth = originalStrokeWidth
            paint.maskFilter = originalMaskFilter
            paint.alpha = originalAlpha
            paint.strokeJoin = originalStrokeJoin
            paint.strokeCap = originalStrokeCap
            paint.pathEffect = originalPathEffect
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

        // Setup effects chain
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
                    applyEffect(activeEffects[index], targetCanvas, w, h, paint, bounds = null) { innerCanvas ->
                        renderChain(index - 1, innerCanvas)
                    }
                }
            }
            renderChain(activeEffects.size - 1, canvas)
        } else {
            drawBase(canvas)
        }
    }

    private fun applyEffect(effect: TextEffectType, targetCanvas: Canvas, w: Float, h: Float, paint: Paint, bounds: RectF? = null, drawInner: (Canvas) -> Unit) {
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

                            val shader = android.graphics.RuntimeShader(CHROMATIC_ABERRATION_SHADER)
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

                    val currentHash = listOf(
                        text.toString(), w, h, color, fontSize, safeBlockSize,
                        strokeWidth, strokeColor, doubleStrokeWidth, doubleStrokeColor,
                        shadowRadius, shadowColor, shadowDx, shadowDy,
                        isGradient, isGradientStroke, isGradientShadow, isGradientText,
                        currentEffect, secondaryEffect, letterSpacing, lineSpacing, textWeight, typeface, pad, bounds
                    ).hashCode()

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
                        val pixelPaint = Paint()
                        pixelPaint.isFilterBitmap = false
                        val destRect = RectF(drawTranslateX, drawTranslateY, drawTranslateX + nodeW, drawTranslateY + nodeH)
                        targetCanvas.drawBitmap(cachedPixelBitmap!!, null, destRect, pixelPaint)
                    }
                }
                TextEffectType.GLITCH -> {
                    val random = Random(glitchSeed)
                    val slices = mutableListOf<Pair<RectF, Float>>()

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

                        val xOffset = if (random.nextFloat() < 0.5f) {
                            (random.nextFloat() - 0.5f) * 100f * glitchIntensity
                        } else {
                            0f
                        }

                        slices.add(Pair(RectF(currentXStart, currentY, currentXEnd, bottom), xOffset))

                        if (bottom <= currentY) {
                            break
                        }
                        currentY = bottom
                    }

                    for (slice in slices) {
                        val rect = slice.first
                        val xOffset = slice.second

                        targetCanvas.save()
                        targetCanvas.clipRect(rect)
                        targetCanvas.translate(xOffset, 0f)

                        drawInner(targetCanvas)

                        targetCanvas.restore()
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

                            val shader = android.graphics.RuntimeShader(DROP_SHADOW_SHADER)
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

                            val shader = android.graphics.RuntimeShader(NEON_GLOW_SHADER)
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
                        val originalColor = paint.color
                        val originalStyle = paint.style
                        val originalMaskFilter = paint.maskFilter
                        val prevSilhouette = silhouetteColor

                        paint.style = Paint.Style.FILL
                        silhouetteColor = if (neonColor != Color.CYAN) neonColor else color
                        paint.maskFilter = BlurMaskFilter(neonRadius.coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)

                        drawInner(targetCanvas)

                        paint.maskFilter = null
                        silhouetteColor = prevSilhouette
                        drawInner(targetCanvas)

                        paint.color = originalColor
                        paint.style = originalStyle
                        paint.maskFilter = originalMaskFilter
                    }
                }
                TextEffectType.LONG_SHADOW -> {
                    val originalColor = paint.color
                    val prevSilhouette = silhouetteColor
                    silhouetteColor = longShadowColor
                    val shadowLen = longShadowLength.toInt().coerceAtLeast(1)
                    val rad = Math.toRadians(longShadowAngle.toDouble())
                    val xStep = cos(rad).toFloat()
                    val yStep = sin(rad).toFloat()

                    for (i in 1..shadowLen) {
                        targetCanvas.save()
                        targetCanvas.translate(i.toFloat() * xStep, i.toFloat() * yStep)
                        drawInner(targetCanvas)
                        targetCanvas.restore()
                    }

                    silhouetteColor = prevSilhouette
                    drawInner(targetCanvas)
                    paint.color = originalColor
                }
                TextEffectType.FIERY -> {
                    var useRenderEffect = false
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                        try {
                            val node = android.graphics.RenderNode("FieryNode")
                            node.setPosition(0, 0, nodeW, nodeH)
                            val recordingCanvas = node.beginRecording()
                            recordingCanvas.translate(recordTranslateX, recordTranslateY)
                            drawInner(recordingCanvas)
                            node.endRecording()

                            val shader = android.graphics.RuntimeShader(FIERY_SHADER)
                            val staticTime = (effectSeed % 100000) / 1000f
                            shader.setFloatUniform("time", staticTime)
                            shader.setFloatUniform("intensity", fieryIntensity)
                            val r = Color.red(fieryColor) / 255f
                            val g = Color.green(fieryColor) / 255f
                            val b = Color.blue(fieryColor) / 255f
                            shader.setFloatUniform("color", r, g, b)

                            targetCanvas.save()
                            targetCanvas.translate(drawTranslateX, drawTranslateY)
                            shader.setFloatUniform("offsetX", 0f)
                            shader.setFloatUniform("offsetY", 0f)

                            node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))
                            targetCanvas.drawRenderNode(node)
                            targetCanvas.restore()
                            useRenderEffect = true
                        } catch(e: Exception) {}
                    }
                    if (!useRenderEffect) drawInner(targetCanvas)
                }
                TextEffectType.WAVY -> {
                    var useRenderEffect = false
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                        try {
                            val node = android.graphics.RenderNode("WavyNode")
                            node.setPosition(0, 0, nodeW, nodeH)
                            val recordingCanvas = node.beginRecording()
                            recordingCanvas.translate(recordTranslateX, recordTranslateY)
                            drawInner(recordingCanvas)
                            node.endRecording()

                            val shader = android.graphics.RuntimeShader(WAVY_SHADER)
                            val staticTime = (effectSeed % 100000) / 1000f
                            shader.setFloatUniform("time", staticTime)
                            shader.setFloatUniform("intensity", wavyIntensity)
                            shader.setFloatUniform("frequency", wavyFrequency)

                            targetCanvas.save()
                            targetCanvas.translate(drawTranslateX, drawTranslateY)
                            shader.setFloatUniform("offsetY", 0f)

                            node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))
                            targetCanvas.drawRenderNode(node)
                            targetCanvas.restore()
                            useRenderEffect = true
                        } catch(e: Exception) {}
                    }
                    if (!useRenderEffect) {
                        val bmpW = nodeW
                        val bmpH = nodeH

                        if (bmpW > 0 && bmpH > 0) {
                            val currentHash = listOf(
                                text.toString(), w, h, color, fontSize,
                                strokeWidth, strokeColor, doubleStrokeWidth, doubleStrokeColor,
                                letterSpacing, lineSpacing, textWeight, typeface, pad, bounds
                            ).hashCode()

                            if (cachedWavyBitmap == null || cachedWavyBitmap!!.width != bmpW || cachedWavyBitmap!!.height != bmpH || cachedWavyHash != currentHash) {
                                cachedWavyBitmap?.recycle()
                                val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                                val c = Canvas(bitmap)
                                c.translate(recordTranslateX, recordTranslateY)
                                drawInner(c)
                                cachedWavyBitmap = bitmap
                                cachedWavyHash = currentHash
                            }

                            val meshW = 40
                            val meshH = 120
                            val verts = FloatArray((meshW + 1) * (meshH + 1) * 2)
                            val time = (effectSeed % 100000) / 1000f
                            var idx = 0
                            for (i in 0..meshH) {
                                val v = i.toFloat() / meshH
                                val y = v * bmpH
                                val offset = sin(y * 0.05 * wavyFrequency + time * 5.0).toFloat() * wavyIntensity * 10.0f
                                for (j in 0..meshW) {
                                    val u = j.toFloat() / meshW
                                    val x = u * bmpW
                                    verts[idx++] = x + offset
                                    verts[idx++] = y
                                }
                            }
                            targetCanvas.save()
                            targetCanvas.translate(drawTranslateX, drawTranslateY)
                            val meshPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
                            targetCanvas.drawBitmapMesh(cachedWavyBitmap!!, meshW, meshH, verts, 0, null, 0, meshPaint)
                            targetCanvas.restore()
                        } else {
                            drawInner(targetCanvas)
                        }
                    }
                }
                TextEffectType.PARTICLE_DISSOLVE -> {
                    var useRenderEffect = false
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                        try {
                            val node = android.graphics.RenderNode("ParticleNode")
                            node.setPosition(0, 0, nodeW, nodeH)
                            val recordingCanvas = node.beginRecording()
                            recordingCanvas.translate(recordTranslateX, recordTranslateY)
                            drawInner(recordingCanvas)
                            node.endRecording()

                            val shader = android.graphics.RuntimeShader(PARTICLE_SHADER)
                            shader.setFloatUniform("particleSize", particleSize)
                            shader.setFloatUniform("spread", particleSpread)
                            shader.setFloatUniform("seed", effectSeed.toFloat())
                            shader.setFloatUniform("angle", particleDissolveAngle)
                            shader.setFloatUniform("size", nodeW.toFloat(), nodeH.toFloat())

                            node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))
                            targetCanvas.save()
                            targetCanvas.translate(drawTranslateX, drawTranslateY)
                            targetCanvas.drawRenderNode(node)
                            targetCanvas.restore()
                            useRenderEffect = true
                        } catch(e: Exception) {}
                    }
                    if (!useRenderEffect) drawInner(targetCanvas)
                }
                TextEffectType.GAUSSIAN_BLUR -> {
                    if (isGradientBlur) {
                        val maxBlur = maxOf(blurLeft, blurRight)
                        if (maxBlur <= 0.1f) {
                            drawInner(targetCanvas)
                        } else {
                            val textBounds = if (!hasBounds) cachedLayout?.let { getTextHorizontalBounds(it, w) } else null
                            val centerX = if (hasBounds) bounds!!.width() / 2f else pad + ((textBounds?.let { (it.first + it.second) / 2f }) ?: (w / 2f))
                            val centerY = if (hasBounds) bounds!!.height() / 2f else pad + h / 2f
                            val halfW = (if (hasBounds) (bounds!!.width() - 2f * (pad + 50f)) / 2f else (textBounds?.let { (it.second - it.first) / 2f } ?: (w / 2f))).coerceAtLeast(1f)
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

                                    val recordingCanvas = node.beginRecording()
                                    recordingCanvas.translate(recordTranslateX, recordTranslateY)
                                    drawInner(recordingCanvas)
                                    node.endRecording()

                                    val hShader = android.graphics.RuntimeShader(GRADIENT_BLUR_SHADER).apply {
                                        setFloatUniform("size", nodeW.toFloat(), nodeH.toFloat())
                                        setFloatUniform("center", centerX, centerY)
                                        setFloatUniform("dir", cos, sin)
                                        setFloatUniform("halfLen", halfLen)
                                        setFloatUniform("blurLeft", blurLeft)
                                        setFloatUniform("blurRight", blurRight)
                                        setFloatUniform("axis", 1f, 0f)
                                    }
                                    val vShader = android.graphics.RuntimeShader(GRADIENT_BLUR_SHADER).apply {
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
                                    targetCanvas.save()
                                    targetCanvas.translate(drawTranslateX, drawTranslateY)
                                    targetCanvas.drawRenderNode(node)
                                    targetCanvas.restore()
                                    useRenderEffect = true
                                } catch (e: Exception) {}
                            }

                            if (!useRenderEffect) {
                                val minBlur = minOf(blurLeft, blurRight)
                                val originalMask = paint.maskFilter
                                if (Math.abs(blurLeft - blurRight) < 0.5f) {
                                    paint.maskFilter = BlurMaskFilter(maxBlur.coerceAtLeast(0.1f), BlurMaskFilter.Blur.NORMAL)
                                    drawInner(targetCanvas)
                                    paint.maskFilter = originalMask
                                } else {
                                    if (minBlur > 0.1f) {
                                        paint.maskFilter = BlurMaskFilter(minBlur.coerceAtLeast(0.1f), BlurMaskFilter.Blur.NORMAL)
                                    }
                                    drawInner(targetCanvas)
                                    paint.maskFilter = originalMask

                                    val tcx = centerX + drawTranslateX
                                    val tcy = centerY + drawTranslateY
                                    val layerSave = targetCanvas.saveLayer(null, null)
                                    paint.maskFilter = BlurMaskFilter(maxBlur.coerceAtLeast(0.1f), BlurMaskFilter.Blur.NORMAL)
                                    drawInner(targetCanvas)
                                    paint.maskFilter = originalMask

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

                                val recordingCanvas = node.beginRecording()
                                recordingCanvas.translate(recordTranslateX, recordTranslateY)
                                drawInner(recordingCanvas)
                                node.endRecording()

                                val r = blurRadius.coerceAtLeast(0.1f)
                                node.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP))

                                targetCanvas.save()
                                targetCanvas.translate(drawTranslateX, drawTranslateY)
                                targetCanvas.drawRenderNode(node)
                                targetCanvas.restore()
                                useRenderEffect = true
                            } catch (e: Exception) {}
                        }

                        if (!useRenderEffect) {
                            val originalMask = paint.maskFilter
                            if (blurRadius > 0) {
                                paint.maskFilter = BlurMaskFilter(blurRadius.coerceAtLeast(0.1f), BlurMaskFilter.Blur.NORMAL)
                            }
                            drawInner(targetCanvas)
                            paint.maskFilter = originalMask
                        }
                    }
                }
                TextEffectType.MOTION_BLUR -> {
                    // Coordinate space note:
                    // applyEffect executes in unscaled layer-local coordinates (w, h, calculatePadding())
                    // before outer canvas view scale / export quality scale transformations are applied.
                    // uVelocity (motionBlurVelocityX/Y) and uOffset are expressed directly in layer-local points/pixels,
                    // preserving uniform blur extent relative to the text across interactive preview, zoom levels,
                    // and high-resolution bitmap export.
                    var useRenderEffect = false
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                        try {
                            val node = android.graphics.RenderNode("MotionBlurNode")
                            node.setPosition(0, 0, nodeW, nodeH)

                            val recordingCanvas = node.beginRecording()
                            recordingCanvas.translate(recordTranslateX, recordTranslateY)
                            drawInner(recordingCanvas)
                            node.endRecording()

                            val shaderStr = if (motionBlurShaderVersion == 1) MOTION_BLUR_SHADER_V1 else MOTION_BLUR_SHADER
                            val shader = android.graphics.RuntimeShader(shaderStr)
                            shader.setFloatUniform("uVelocity", motionBlurVelocityX, motionBlurVelocityY)
                            shader.setIntUniform("uKernelSize", motionBlurKernelSize)
                            shader.setFloatUniform("uOffset", motionBlurOffset)
                            if (motionBlurShaderVersion != 1) {
                                shader.setIntUniform("uWeightMode", motionBlurWeightMode)
                            }

                            node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))
                            targetCanvas.save()
                            targetCanvas.translate(drawTranslateX, drawTranslateY)
                            targetCanvas.drawRenderNode(node)
                            targetCanvas.restore()
                            useRenderEffect = true
                        } catch (e: Exception) {
                            android.util.Log.w("TextLayer", "Motion blur shader failed, falling back to software blur", e)
                        }
                    }

                    if (!useRenderEffect) {
                        val velLen = Math.hypot(motionBlurVelocityX.toDouble(), motionBlurVelocityY.toDouble()).toFloat()
                        if (velLen < 0.01f || motionBlurKernelSize <= 0) {
                            drawInner(targetCanvas)
                        } else {
                            val bmpW = nodeW
                            val bmpH = nodeH
                            if (bmpW > 0 && bmpH > 0) {
                                val currentHash = listOf(
                                    text.toString(), w, h, color, fontSize,
                                    strokeWidth, strokeColor, doubleStrokeWidth, doubleStrokeColor,
                                    letterSpacing, lineSpacing, textWeight, typeface, pad, bounds
                                ).hashCode()

                                if (cachedMotionBlurBitmap == null || cachedMotionBlurBitmap!!.isRecycled ||
                                    cachedMotionBlurBitmap!!.width != bmpW || cachedMotionBlurBitmap!!.height != bmpH ||
                                    cachedMotionBlurHash != currentHash) {
                                    cachedMotionBlurBitmap?.recycle()
                                    val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                                    val c = Canvas(bitmap)
                                    c.translate(recordTranslateX, recordTranslateY)
                                    drawInner(c)
                                    cachedMotionBlurBitmap = bitmap
                                    cachedMotionBlurHash = currentHash
                                }

                                val srcBmp = cachedMotionBlurBitmap
                                if (srcBmp != null && !srcBmp.isRecycled) {
                                    // Directional blur matching shader math: symmetric sampling in [-0.5, 0.5]
                                    val n = Math.max(motionBlurKernelSize, Math.ceil(velLen.toDouble()).toInt()).coerceIn(2, 64)
                                    val denom = (n - 1).toFloat()
                                    val offsetT = motionBlurOffset / velLen

                                    val weights = FloatArray(n)
                                    var totalWeight = 0f
                                    for (i in 0 until n) {
                                        val t = i.toFloat() / denom - 0.5f
                                        val weight = if (motionBlurWeightMode == 1) {
                                            Math.max(0.001f, 1f - 2f * Math.abs(t))
                                        } else {
                                            1f
                                        }
                                        weights[i] = weight
                                        totalWeight += weight
                                    }

                                    // Render directional blur into an offscreen buffer and composite to targetCanvas
                                    val accumBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                                    val accumCanvas = Canvas(accumBmp)
                                    val samplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                        isFilterBitmap = true
                                    }

                                    // Iterative blending: each sample i is blended with alpha = w_i / runningTotal
                                    var runningWeight = 0f
                                    for (i in 0 until n) {
                                        val t = i.toFloat() / denom - 0.5f
                                        val dx = motionBlurVelocityX * (t + offsetT)
                                        val dy = motionBlurVelocityY * (t + offsetT)
                                        val w = weights[i]
                                        runningWeight += w
                                        val alpha = (w / runningWeight).coerceIn(0f, 1f)

                                        samplePaint.alpha = Math.round(alpha * 255f).coerceIn(1, 255)
                                        accumCanvas.drawBitmap(srcBmp, dx, dy, samplePaint)
                                    }

                                    targetCanvas.save()
                                    targetCanvas.translate(drawTranslateX, drawTranslateY)
                                    targetCanvas.drawBitmap(accumBmp, 0f, 0f, null)
                                    targetCanvas.restore()
                                    accumBmp.recycle()
                                } else {
                                    drawInner(targetCanvas)
                                }
                            } else {
                                drawInner(targetCanvas)
                            }
                        }
                    }
                }
                TextEffectType.RADIAL_BLUR -> {
                    var useRenderEffect = false
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                        try {
                            val node = android.graphics.RenderNode("RadialBlurNode")
                            node.setPosition(0, 0, nodeW, nodeH)

                            val recordingCanvas = node.beginRecording()
                            recordingCanvas.translate(recordTranslateX, recordTranslateY)
                            drawInner(recordingCanvas)
                            node.endRecording()

                            val shader = android.graphics.RuntimeShader(RADIAL_BLUR_SHADER)
                            val centerX = (if (hasBounds) nodeW.toFloat() else (w + pad * 2)) * radialBlurCenterX
                            val centerY = (if (hasBounds) nodeH.toFloat() else (h + pad * 2)) * radialBlurCenterY
                            shader.setFloatUniform("center", centerX, centerY)
                            shader.setFloatUniform("innerRadius", radialBlurInnerRadius)
                            shader.setFloatUniform("motionStrength", radialBlurMotionStrength)
                            shader.setFloatUniform("size", nodeW.toFloat(), nodeH.toFloat())

                            node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))
                            targetCanvas.save()
                            targetCanvas.translate(drawTranslateX, drawTranslateY)
                            targetCanvas.drawRenderNode(node)
                            targetCanvas.restore()
                            useRenderEffect = true
                        } catch (e: Exception) {}
                    }
                    if (!useRenderEffect) {
                        // Software Fallback for Warp/Perspective or older devices
                        val bmpW = nodeW
                        val bmpH = nodeH
                        if (bmpW > 0 && bmpH > 0) {
                            val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                            val c = Canvas(bitmap)
                            c.translate(recordTranslateX, recordTranslateY)
                            drawInner(c)

                            val center = PointF(bmpW * radialBlurCenterX, bmpH * radialBlurCenterY)
                            val motionRad = Math.toRadians(radialBlurMotionStrength.toDouble())
                            val zoomBase = (1.0 - (radialBlurMotionStrength / 180.0).coerceIn(0.0, 1.0)) * 0.03

                            val fbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }

                            targetCanvas.save()
                            targetCanvas.translate(drawTranslateX, drawTranslateY)

                            // Multi-pass iterative rendering for software fallback (Warp/Perspective)
                            // We need to blend multiple blurred copies to avoid "ghosting" artifacts

                            // 1. Create a pre-blurred source to smooth out iterations
                            val preBlurredBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                            val preBlurCanvas = Canvas(preBlurredBmp)
                            val preBlurPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                // Add a light blur to the source to smear iterations together
                                maskFilter = BlurMaskFilter(5f, BlurMaskFilter.Blur.NORMAL)
                            }
                            preBlurCanvas.drawBitmap(bitmap, 0f, 0f, preBlurPaint)

                            // 2. Iterative Drawing
                            val blurBitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                            val blurCanvas = Canvas(blurBitmap)
                            val iterations = 15 // Increased iterations for smoothness
                            val itPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }

                            // Boost zoomBase slightly for software fallback to make it more noticeable
                            val effectiveZoomBase = zoomBase * 1.5

                            for (i in -iterations..iterations) {
                                val t = i / iterations.toFloat()
                                val angle = t * motionRad
                                val zoom = 1.0 + (t * effectiveZoomBase)

                                val m = Matrix()
                                m.postTranslate(-center.x, -center.y)
                                m.postScale(zoom.toFloat(), zoom.toFloat())
                                m.postRotate(Math.toDegrees(angle).toFloat())
                                m.postTranslate(center.x, center.y)

                                // Exponential falloff for weights to favor the center
                                val weight = (1.0 - Math.abs(t) * 0.5) / (iterations * 1.5)
                                itPaint.alpha = (weight * 255).toInt().coerceIn(1, 255)
                                blurCanvas.drawBitmap(preBlurredBmp, m, itPaint)
                            }

                            // 3. Prepare Final Composite
                            val finalBitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                            val finalCanvas = Canvas(finalBitmap)

                            // a. Draw Blurred Base
                            finalCanvas.drawBitmap(blurBitmap, 0f, 0f, null)

                            // b. Draw Sharp Center using masking
                            val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                            maskPaint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)

                            val sharpBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, true)
                            val sharpCanvas = Canvas(sharpBitmap)

                            val transitionWidth = Math.max(80f, radialBlurInnerRadius * 0.4f)
                            val grad = android.graphics.RadialGradient(
                                center.x, center.y, radialBlurInnerRadius + transitionWidth,
                                intArrayOf(Color.TRANSPARENT, Color.BLACK),
                                floatArrayOf(radialBlurInnerRadius / (radialBlurInnerRadius + transitionWidth), 1f),
                                Shader.TileMode.CLAMP
                            )
                            maskPaint.shader = grad
                            sharpCanvas.drawCircle(center.x, center.y, radialBlurInnerRadius + transitionWidth, maskPaint)

                            finalCanvas.drawBitmap(sharpBitmap, 0f, 0f, null)

                            // 4. Output to target
                            targetCanvas.drawBitmap(finalBitmap, 0f, 0f, fbPaint)

                            // Cleanup
                            preBlurredBmp.recycle()
                            blurBitmap.recycle()
                            finalBitmap.recycle()
                            sharpBitmap.recycle()

                            targetCanvas.restore()
                            bitmap.recycle()
                            blurBitmap.recycle()
                        } else {
                            drawInner(targetCanvas)
                        }
                    }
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

                            val shader = android.graphics.RuntimeShader(HALFTONE_SHADER)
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

                                        // Find nearest text pixel using a multi-directional search in 12 directions, 3 steps each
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
                    var useRenderEffect = false
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                        try {
                            val node = android.graphics.RenderNode("DecayNode")
                            node.setPosition(0, 0, nodeW, nodeH)

                            val recordingCanvas = node.beginRecording()
                            recordingCanvas.translate(recordTranslateX, recordTranslateY)
                            drawInner(recordingCanvas)
                            node.endRecording()

                            val shader = android.graphics.RuntimeShader(TEXT_DECAY_SHADER)
                            shader.setFloatUniform("intensity", decayIntensity)
                            shader.setFloatUniform("fadingLevel", decayFadingLevel)
                            shader.setFloatUniform("seed", (decaySeed % 10000).toFloat())
                            shader.setFloatUniform("size", w, h)

                            node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))
                            targetCanvas.save()
                            targetCanvas.translate(drawTranslateX, drawTranslateY)
                            targetCanvas.drawRenderNode(node)
                            targetCanvas.restore()
                            useRenderEffect = true
                        } catch (e: Exception) {}
                    }
                    if (!useRenderEffect) {
                        drawTextDecaySoftware(targetCanvas, w, h, drawInner)
                    }
                }
                TextEffectType.WOOD_SCRATCH -> {
                    var useRenderEffect = false
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && targetCanvas.isHardwareAccelerated) {
                        try {
                            val node = android.graphics.RenderNode("WoodScratchNode")
                            node.setPosition(0, 0, nodeW, nodeH)

                            val recordingCanvas = node.beginRecording()
                            recordingCanvas.translate(recordTranslateX, recordTranslateY)
                            drawInner(recordingCanvas)
                            node.endRecording()

                            val shader = android.graphics.RuntimeShader(WOOD_SCRATCH_SHADER)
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
                            targetCanvas.translate(drawTranslateX, drawTranslateY)
                            targetCanvas.drawRenderNode(node)
                            targetCanvas.restore()
                            useRenderEffect = true
                        } catch (e: Exception) {}
                    }
                    if (!useRenderEffect) {
                        drawWoodScratchSoftware(targetCanvas, w, h, drawInner)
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

                            val shader = android.graphics.RuntimeShader(TWIST_SHADER)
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

                            val shader = android.graphics.RuntimeShader(BULGE_PINCH_SHADER)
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

                            val shader = android.graphics.RuntimeShader(REFLECTION_SHADER)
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

                            val shader = android.graphics.RuntimeShader(ZOOM_BLUR_SHADER)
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
                else -> {
                    drawInner(targetCanvas)
                }
            }
    }

    private fun drawContent(canvas: Canvas, layout: StaticLayout, w: Float, h: Float, charLeft: Float = 0f, charTop: Float = 0f, isCharByChar: Boolean = false, skipEffects: Boolean = false, viewScale: Float = 1.0f) {
        drawCleanContent(canvas, layout, w, h, charLeft, charTop, isCharByChar, skipEffects = skipEffects, viewScale = viewScale)

        val pad = calculatePadding()
        val isWarpActive = isWarp && (_warpMesh != null || letterWarpMeshes.isNotEmpty())
        val hasTransform = isWarpActive
        if (!hasTransform) {
            // Apply Erase Mask
            if (eraseMask != null) {
                val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                maskPaint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                canvas.drawBitmap(eraseMask!!, -pad, -pad, maskPaint)
            }

            // Apply active erase path preview
            if (activeErasePath != null) {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK
                    style = Paint.Style.STROKE
                    strokeWidth = activeEraseSize
                    alpha = activeEraseOpacity
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                    if (activeEraseHardness < 100) {
                        val radius = activeEraseSize / 2f
                        val blur = radius * (1f - (activeEraseHardness / 100f))
                        if (blur > 0.5f) {
                            maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
                        }
                    }
                }
                canvas.save()
                canvas.translate(-pad, -pad)
                canvas.drawPath(activeErasePath!!, p)
                canvas.restore()
            }
        }
    }

    private fun drawTextDecaySoftware(targetCanvas: Canvas, w: Float, h: Float, drawInner: (Canvas) -> Unit) {
        val pad = calculatePadding()
        val bmpW = ceil(w + pad * 2).toInt()
        val bmpH = ceil(h + pad * 2).toInt()

        if (bmpW <= 0 || bmpH <= 0) {
            drawInner(targetCanvas)
            return
        }

        // 1. Render source text to bitmap
        val srcBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val srcCanvas = Canvas(srcBmp)
        srcCanvas.translate(pad, pad)
        drawInner(srcCanvas)

        // 2. Generate multi-octave noise
        val random = Random(decaySeed)
        fun generateNoise(scale: Float): Bitmap {
            val nW = (bmpW * scale).toInt().coerceAtLeast(1)
            val nH = (bmpH * scale).toInt().coerceAtLeast(1)
            val b = Bitmap.createBitmap(nW, nH, Bitmap.Config.ARGB_8888)
            for (y in 0 until nH) for (x in 0 until nW) {
                val n = random.nextInt(256)
                b.setPixel(x, y, Color.rgb(n, n, n))
            }
            val scaled = Bitmap.createScaledBitmap(b, bmpW, bmpH, true)
            b.recycle()
            return scaled
        }

        val noise1 = generateNoise(0.1f)
        val noise2 = generateNoise(0.2f)
        val noise3 = generateNoise(0.4f)

        val pixels = IntArray(bmpW * bmpH)
        val n1 = IntArray(bmpW * bmpH)
        val n2 = IntArray(bmpW * bmpH)
        val n3 = IntArray(bmpW * bmpH)

        srcBmp.getPixels(pixels, 0, bmpW, 0, 0, bmpW, bmpH)
        noise1.getPixels(n1, 0, bmpW, 0, 0, bmpW, bmpH)
        noise2.getPixels(n2, 0, bmpW, 0, 0, bmpW, bmpH)
        noise3.getPixels(n3, 0, bmpW, 0, 0, bmpW, bmpH)

        val threshold = 1.1f - (decayIntensity * 1.1f)
        val softness = decayFadingLevel * 0.4f + 0.01f

        fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
            val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        for (i in pixels.indices) {
            val color = pixels[i]
            val alpha = Color.alpha(color) / 255f
            if (alpha <= 0f) continue

            // Combine noise octaves (normalized to 0..1)
            var n = (Color.red(n1[i]) / 255f)
            n += (Color.red(n2[i]) / 255f) * 0.5f
            n += (Color.red(n3[i]) / 255f) * 0.25f
            n /= 1.75f

            // Edge weight heuristic from shader
            val edgeWeight = (1.0f - alpha) * 0.5f
            val valCombined = n + edgeWeight

            // Apply smoothstep mask
            val mask = smoothstep(threshold - softness, threshold + softness, valCombined)
            val finalAlpha = (alpha * (1.0f - mask) * 255f).toInt().coerceIn(0, 255)

            pixels[i] = (color and 0x00FFFFFF) or (finalAlpha shl 24)
        }

        srcBmp.setPixels(pixels, 0, bmpW, 0, 0, bmpW, bmpH)

        targetCanvas.save()
        targetCanvas.translate(-pad, -pad)
        targetCanvas.drawBitmap(srcBmp, 0f, 0f, null)
        targetCanvas.restore()

        // Cleanup
        srcBmp.recycle()
        noise1.recycle()
        noise2.recycle()
        noise3.recycle()
    }

    private fun drawWoodScratchSoftware(targetCanvas: Canvas, w: Float, h: Float, drawInner: (Canvas) -> Unit) {
        drawWoodScratchSoftware(targetCanvas, w, h, calculatePadding(), woodScratchIntensity, woodScratchSeed, woodScratchColor, drawInner)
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

    private fun calculatePerspectiveMatrix(src: RectF, dst: FloatArray): Matrix {
        val matrix = Matrix()
        val srcPts = floatArrayOf(
            src.left, src.top,
            src.right, src.top,
            src.right, src.bottom,
            src.left, src.bottom
        )
        matrix.setPolyToPoly(srcPts, 0, dst, 0, 4)
        return matrix
    }

    companion object {
        private fun createDefaultTypeface(): Typeface {
            return try {
                Typeface.DEFAULT
            } catch (e: Throwable) {
                val constructor = Typeface::class.java.getDeclaredConstructor()
                constructor.isAccessible = true
                constructor.newInstance()
            }
        }

        const val DROP_SHADOW_SHADER = """
            uniform shader content;
            uniform float uAlpha;
            uniform float3 uColor;
            uniform float2 uOffset;
            uniform float2 uPixelSize;
            uniform int shadowOnly;
            uniform float blur;
            uniform int quality;

            half4 main(float2 coord) {
                half4 original = content.eval(coord);
                float shadowAlpha = 0.0;

                // Box blur implementation
                float radius = blur;
                int q = quality;
                if (q < 1) q = 1;

                int samples = 0;
                for (int x = -10; x <= 10; x++) {
                    if (x < -q || x > q) continue;
                    for (int y = -10; y <= 10; y++) {
                        if (y < -q || y > q) continue;
                        float2 offsetCoord = float2(float(x), float(y)) * uPixelSize * (radius / float(q));
                        shadowAlpha += content.eval(coord - uOffset + offsetCoord).a;
                        samples++;
                    }
                }

                if (samples > 0) {
                    shadowAlpha /= float(samples);
                }

                half4 shadow = half4(uColor * shadowAlpha * uAlpha, shadowAlpha * uAlpha);

                if (shadowOnly == 1) {
                    return shadow;
                }

                // Composite: original OVER shadow
                return original + shadow * (1.0 - original.a);
            }
        """

        const val CHROMATIC_ABERRATION_SHADER = """
            uniform shader content;
            uniform float2 offset;
            uniform float3 colorL;
            uniform float3 colorR;
            uniform float3 colorC;

            half4 main(float2 coord) {
                half4 sL = content.eval(coord - offset);
                half4 sR = content.eval(coord + offset);
                half4 sC = content.eval(coord);

                float aL = sL.a;
                float aR = sR.a;
                float aC = sC.a;

                // Subtractive filter factors
                float3 tL = mix(float3(1.0), colorL, aL);
                float3 tR = mix(float3(1.0), colorR, aR);
                float3 tC = mix(float3(1.0), colorC, aC);

                float3 cSub = tL * tR * tC;

                // Triple overlap weight
                float wTriple = aL * aR * aC;

                // Base color is from center pass (unshifted)
                float3 baseColor = sC.a > 0.0 ? sC.rgb / sC.a : sC.rgb;

                float3 finalColor = mix(cSub, baseColor, wTriple);
                float finalAlpha = max(aL, max(aR, aC));

                return half4(finalColor * finalAlpha, finalAlpha);
            }
        """

        /*
         * MOTION_BLUR_SHADER_V1 (Shader 1)
         * Legacy motion blur shader implementation.
         */
        const val MOTION_BLUR_SHADER_V1 = """
            uniform shader content;
            uniform float2 uVelocity;
            uniform int uKernelSize;
            uniform float uOffset;

            half4 main(float2 coord) {
                half4 color = content.eval(coord);

                if (uKernelSize <= 0) {
                    return color;
                }

                float len = length(uVelocity);
                if (len < 0.01) {
                    return color;
                }

                float offsetVal = -uOffset / len - 0.5;
                int k = uKernelSize - 1;

                for (int i = 0; i < 256; i++) {
                    if (i >= k) {
                        break;
                    }
                    float2 bias = uVelocity * (float(i) / float(k) + offsetVal);
                    color += content.eval(coord + bias);
                }

                return color / float(uKernelSize);
            }
        """

        /*
         * MOTION_BLUR_SHADER_V2 / MOTION_BLUR_SHADER (Shader 2)
         * Upgraded directional linear motion blur matching Photoshop / Clip Studio Paint standards.
         * - Symmetric sampling along the motion vector: t in [-0.5, +0.5] inclusive.
         * - Preserves user offset semantics: sampleCoord = coord + uVelocity * (t + uOffset / len).
         * - Dynamic sample count: n = clamp(max(uKernelSize, ceil(len / stepPx)), 2, 128) with stepPx = 1.0.
         * - Interleaved gradient noise jitter for large blurs (len > 128) to eliminate banding without noise artifacts.
         * - Premultiplied color accumulation with selectable weighting mode:
         *     uWeightMode == 0: Uniform box weighting (Photoshop standard)
         *     uWeightMode == 1: Soft triangular/tent falloff toward edges (CSP standard)
         */
        const val MOTION_BLUR_SHADER = """
            uniform shader content;
            uniform float2 uVelocity;
            uniform int uKernelSize;
            uniform float uOffset;
            uniform int uWeightMode;

            half4 main(float2 coord) {
                float len = length(uVelocity);
                if (len < 0.01 || uKernelSize <= 0) {
                    return content.eval(coord);
                }

                // Dynamic sample count: scale samples with blur length to avoid banding on long blurs
                int n = clamp(max(uKernelSize, int(ceil(len))), 2, 128);

                // Interleaved gradient noise per-pixel jitter when blur length exceeds MAX_SAMPLES (128)
                float jitter = 0.0;
                if (len > 128.0) {
                    jitter = fract(52.9829189 * fract(dot(coord, float2(0.06711056, 0.00583715)))) - 0.5;
                }

                float offsetT = uOffset / len;
                float denom = float(n - 1);
                half4 sum = half4(0.0);
                float totalWeight = 0.0;

                for (int i = 0; i < 128; i++) {
                    if (i >= n) {
                        break;
                    }
                    // t evenly spans [-0.5, +0.5] inclusive
                    float t = (float(i) + jitter) / denom - 0.5;
                    float2 sampleCoord = coord + uVelocity * (t + offsetT);
                    half4 sampleColor = content.eval(sampleCoord);

                    float weight = 1.0;
                    if (uWeightMode == 1) {
                        // Soft triangular/tent falloff (1.0 at center, decreasing to 0.0 at ends)
                        weight = max(0.001, 1.0 - 2.0 * abs(t));
                    }

                    sum += sampleColor * weight;
                    totalWeight += weight;
                }

                return (totalWeight > 0.0) ? (sum / totalWeight) : content.eval(coord);
            }
        """

        const val HALFTONE_SHADER = """
            uniform shader content;
            uniform float threshold;
            uniform float3 dotColor;
            uniform float halftoneType; // 0.0 for INNER, 1.0 for OUTER
            uniform float alpha;
            uniform float range;
            uniform float density; // spacing = 100.0 / density
            uniform float fadingIntensity;
            uniform float shapeType; // 0.0 for DOT, 1.0 for SQUARE, 2.0 for LINE

            half4 main(float2 coord) {
                half4 original = content.eval(coord);

                // Spacing calculation based on density
                float spacing = max(1.0, 100.0 / density);

                // Find grid cell center
                float2 gridPos = floor(coord / spacing);
                float2 center = (gridPos + 0.5) * spacing;
                float dist = distance(coord, center);

                if (halftoneType < 0.5) {
                    // INNER Halftone
                    if (original.a == 0.0) {
                        return half4(0.0);
                    }

                    // For inner halftone, the size depends on original pixel alpha and the threshold
                    float radius = spacing * 0.5 * threshold * original.a;
                    float shapeCoverage = 0.0;

                    if (shapeType < 0.5) {
                        // DOT (Circle)
                        shapeCoverage = clamp(radius - dist + 0.5, 0.0, 1.0);
                    } else if (shapeType < 1.5) {
                        // SQUARE
                        float sqDist = max(abs(coord.x - center.x), abs(coord.y - center.y));
                        shapeCoverage = clamp(radius - sqDist + 0.5, 0.0, 1.0);
                    } else {
                        // LINE (Diagonal)
                        float lineDist = abs((coord.x - center.x) - (coord.y - center.y)) * 0.707106;
                        shapeCoverage = clamp(radius - lineDist + 0.5, 0.0, 1.0);
                    }

                    if (shapeCoverage > 0.0) {
                        half4 shadowDot = half4(dotColor * alpha * original.a, alpha * original.a);
                        return mix(original, shadowDot, alpha * shapeCoverage);
                    }
                    return original;
                } else {
                    // OUTER Halftone
                    if (range <= 0.0) {
                        return original;
                    }

                    // Multidirectional lookup around coord up to 'range' to find closeness to original shape
                    float min_dist = range;
                    float max_alpha = 0.0;
                    const int DIR_STEPS = 12;
                    const int STEP_COUNT = 3;

                    for (int d = 0; d < DIR_STEPS; d++) {
                        float angle = float(d) * (2.0 * 3.14159265 / float(DIR_STEPS));
                        float2 dir = float2(cos(angle), sin(angle));
                        for (int s = 1; s <= STEP_COUNT; s++) {
                            float stepDist = (float(s) / float(STEP_COUNT)) * range;
                            float2 sampleCoord = coord - dir * stepDist;
                            float sampleAlpha = content.eval(sampleCoord).a;
                            if (sampleAlpha >= 0.5) {
                                min_dist = min(min_dist, stepDist);
                                max_alpha = max(max_alpha, sampleAlpha);
                            }
                        }
                    }

                    if (min_dist < range) {
                        // Closeness factor starts at 1.0 (text edge) and decreases to 0.0 (range limit)
                        float closeness = 1.0 - (min_dist / range);
                        float fadeWeight = 1.0;
                        if (fadingIntensity > 0.0) {
                            fadeWeight = pow(closeness, fadingIntensity);
                        }

                        // Determine the halftone dot size/radius at this cell
                        float radius = spacing * 0.5 * threshold * fadeWeight;
                        float shapeCoverage = 0.0;

                        if (shapeType < 0.5) {
                            // DOT (Circle)
                            shapeCoverage = clamp(radius - dist + 0.5, 0.0, 1.0);
                        } else if (shapeType < 1.5) {
                            // SQUARE
                            float sqDist = max(abs(coord.x - center.x), abs(coord.y - center.y));
                            shapeCoverage = clamp(radius - sqDist + 0.5, 0.0, 1.0);
                        } else {
                            // LINE (Diagonal)
                            float lineDist = abs((coord.x - center.x) - (coord.y - center.y)) * 0.707106;
                            shapeCoverage = clamp(radius - lineDist + 0.5, 0.0, 1.0);
                        }

                        if (shapeCoverage > 0.0) {
                            half4 shadowDot = half4(dotColor * alpha * fadeWeight * shapeCoverage, alpha * fadeWeight * shapeCoverage);
                            // Blend original text on top of the outer halftone shadow
                            return mix(shadowDot, original, original.a);
                        }
                    }

                    return original;
                }
            }
        """

        const val CRT_SHADER = """
            uniform shader content;
            uniform float lineHeight;
            uniform float intensity;

            half4 main(float2 coord) {
                half4 c = content.eval(coord);
                if (c.a == 0.0) return half4(0);

                float line = sin(coord.y * 3.14159 / lineHeight);
                float factor = 1.0 - (intensity * 0.5 * (1.0 - line));

                return half4(c.rgb * factor, c.a);
            }
        """

        const val FIERY_SHADER = """
            uniform shader content;
            uniform float time;
            uniform float intensity;
            uniform float3 color;
            uniform float offsetX;
            uniform float offsetY;

            float hash(float2 p) {
                return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453123);
            }

            float noise(float2 p) {
                float2 i = floor(p);
                float2 f = fract(p);
                float2 u = f * f * (3.0 - 2.0 * f);
                return mix(mix(hash(i + float2(0.0,0.0)), hash(i + float2(1.0,0.0)), u.x),
                           mix(hash(i + float2(0.0,1.0)), hash(i + float2(1.0,1.0)), u.x), u.y);
            }

            half4 main(float2 coord) {
                float2 localCoord = coord - float2(offsetX, offsetY);
                float2 noiseCoord = localCoord * 0.02 + float2(0.0, -time * 2.0);
                float n = noise(noiseCoord);
                float n2 = noise(localCoord * 0.05 + float2(0.0, -time * 3.5));

                float2 uv = coord;
                uv.y += (n * 0.7 + n2 * 0.3) * intensity * 40.0;
                uv.x += sin(localCoord.y * 0.05 - time * 6.0) * intensity * 8.0;

                half4 displaced = content.eval(uv);
                if (displaced.a == 0.0) return half4(0.0);

                float flameFactor = n * intensity;
                half4 fireColor = half4(color, displaced.a);
                return mix(displaced, fireColor, flameFactor);
            }
        """

        const val WAVY_SHADER = """
            uniform shader content;
            uniform float time;
            uniform float intensity;
            uniform float frequency;
            uniform float offsetY;

            half4 main(float2 coord) {
                float offset = sin((coord.y - offsetY) * 0.05 * frequency + time * 5.0) * intensity * 10.0;
                return content.eval(coord + float2(offset, 0));
            }
        """

        const val RADIAL_BLUR_SHADER = """
            uniform shader content;
            uniform float2 center;
            uniform float innerRadius;
            uniform float motionStrength;
            uniform float2 size;

            half4 main(float2 coord) {
                float dist = distance(coord, center);

                // Smooth transition: 0 blur inside innerRadius
                // Increased transition zone for better smoothness at larger radii
                float transitionWidth = max(80.0, innerRadius * 0.4);
                float blurAmount = smoothstep(innerRadius, innerRadius + transitionWidth, dist);

                if (blurAmount <= 0.0) {
                    return content.eval(coord);
                }

                half4 color = half4(0);
                float totalWeight = 0.0;

                float angleRad = radians(motionStrength);

                // Samples along the arc (Clockwise and Counter-Clockwise)
                // If motionStrength is 0, angleRad is 0, effectively no spin.
                // We add a base zoom blur if motionStrength is small to satisfy "regular radial blur"

                float zoomBase = (1.0 - clamp(motionStrength / 30.0, 0.0, 1.0)) * 0.03;

                for (float i = -10.0; i <= 10.0; i += 1.0) {
                    float t = i / 10.0;
                    // Rotation should also scale with blurAmount for smooth transition
                    float currentAngle = t * angleRad * blurAmount;

                    float s = sin(currentAngle);
                    float c = cos(currentAngle);

                    float2 rel = coord - center;
                    float2 rotatedRel = float2(
                        rel.x * c - rel.y * s,
                        rel.x * s + rel.y * c
                    );

                    // Zoom component: 1.0 is no zoom, >1.0 is zoom in
                    // We apply more zoom at the edges
                    float zoom = 1.0 + (t * zoomBase * blurAmount);

                    float2 sampledCoord = center + rotatedRel * zoom;

                    half4 sampleColor = content.eval(sampledCoord);

                    // Fade weight for smoother motion trail
                    float weight = 1.0 - abs(t) * 0.3;
                    color += sampleColor * weight;
                    totalWeight += weight;
                }

                return color / totalWeight;
            }
        """

        const val TEXT_DECAY_SHADER = """
            uniform shader content;
            uniform float intensity;
            uniform float fadingLevel;
            uniform float seed;
            uniform float2 size;

            float rand(float2 co) {
                return fract(sin(dot(co, float2(12.9898, 78.233))) * 43758.5453);
            }

            float noise(float2 p) {
                float2 i = floor(p);
                float2 f = fract(p);
                f = f * f * (3.0 - 2.0 * f);
                float a = rand(i);
                float b = rand(i + float2(1.0, 0.0));
                float c = rand(i + float2(0.0, 1.0));
                float d = rand(i + float2(1.0, 1.0));
                return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
            }

            half4 main(float2 coord) {
                half4 c = content.eval(coord);
                if (c.a == 0.0) return half4(0);

                float n = noise(coord * 0.1 + seed);
                n += noise(coord * 0.2 + seed * 1.1) * 0.5;
                n += noise(coord * 0.4 + seed * 1.2) * 0.25;
                n /= 1.75;

                float edgeWeight = (1.0 - c.a) * 0.5;
                float val = n + edgeWeight;

                float threshold = 1.1 - (intensity * 1.1);
                float softness = fadingLevel * 0.4 + 0.01;
                float mask = smoothstep(threshold - softness, threshold + softness, val);

                return half4(c.rgb, c.a * (1.0 - mask));
            }
        """

        const val TWIST_SHADER = """
            uniform shader content;
            uniform float radius;
            uniform float angle;
            uniform float2 offset;

            half4 main(float2 coord) {
                float2 uv = coord;
                uv -= offset;
                float dist = length(uv);
                if (dist < radius) {
                    float ratioDist = (radius - dist) / radius;
                    float angleMod = ratioDist * ratioDist * angle;
                    float s = sin(angleMod);
                    float c = cos(angleMod);
                    uv = float2(uv.x * c - uv.y * s, uv.x * s + uv.y * c);
                }
                uv += offset;
                return content.eval(uv);
            }
        """

        const val BULGE_PINCH_SHADER = """
            uniform shader content;
            uniform float radius;
            uniform float strength;
            uniform float2 center;

            half4 main(float2 coord) {
                float2 uv = coord;
                uv -= center;
                float dist = length(uv);
                if (dist < radius) {
                    float percent = dist / radius;
                    if (strength > 0.0) {
                        uv *= mix(1.0, smoothstep(0.0, radius / dist, percent), strength * 0.75);
                    } else {
                        uv *= mix(1.0, pow(percent, 1.0 + strength * 0.75) * radius / dist, 1.0 - percent);
                    }
                }
                uv += center;
                return content.eval(uv);
            }
        """

        const val REFLECTION_SHADER = """
            uniform shader content;
            uniform float2 size;
            uniform float mirror;
            uniform float boundary;
            uniform float2 amplitude;
            uniform float2 waveLength;
            uniform float2 alpha;
            uniform float time;
            uniform float blur;

            half4 main(float2 coord) {
                float2 normCoord = coord / size;
                if (normCoord.y < boundary) {
                    return content.eval(coord);
                }

                float k = (normCoord.y - boundary) / (1.0 - boundary + 0.0001);
                float v = boundary + boundary - normCoord.y;
                float normY = (mirror > 0.5) ? v : normCoord.y;
                float targetY = normY * size.y;

                float _amplitude = (amplitude.y - amplitude.x) * k + amplitude.x;
                float _waveLength = (waveLength.y - waveLength.x) * k + waveLength.x;
                float _alpha = (alpha.y - alpha.x) * k + alpha.x;

                float x = coord.x + cos(v * size.y * 6.28 / _waveLength - time) * _amplitude;
                x = clamp(x, 0.0, size.x);

                if (blur <= 0.01) {
                    return content.eval(float2(x, targetY)) * _alpha;
                }

                // 2D Gaussian Blur terkalibrasi halus (smooth Gaussian distribution)
                half4 sum = half4(0.0);
                float totalWeight = 0.0;
                float sigma = max(0.5, blur * 0.35);
                float twoSigmaSq = 2.0 * sigma * sigma;
                float stepScale = max(0.5, blur / 4.0);

                for (float dy = -4.0; dy <= 4.0; dy += 1.0) {
                    float offsetY = dy * stepScale;
                    float sy = clamp(targetY + offsetY, 0.0, size.y);
                    for (float dx = -4.0; dx <= 4.0; dx += 1.0) {
                        float offsetX = dx * stepScale;
                        float sx = clamp(x + offsetX, 0.0, size.x);
                        float distSq = offsetX * offsetX + offsetY * offsetY;
                        float weight = exp(-distSq / twoSigmaSq);
                        sum += content.eval(float2(sx, sy)) * weight;
                        totalWeight += weight;
                    }
                }

                return (sum / totalWeight) * _alpha;
            }
        """

        const val GRADIENT_BLUR_SHADER = """
            uniform shader content;
            uniform float2 size;
            uniform float2 center;
            uniform float2 dir;
            uniform float halfLen;
            uniform float blurLeft;
            uniform float blurRight;
            uniform float2 axis;

            half4 main(float2 fragCoord) {
                float proj = dot(fragCoord - center, dir);
                float t = clamp((proj / halfLen) * 0.5 + 0.5, 0.0, 1.0);
                float r = mix(blurLeft, blurRight, t);

                if (r <= 0.1) {
                    return content.eval(clamp(fragCoord, float2(0.0), size));
                }

                half4 sum = half4(0.0);
                float totalWeight = 0.0;
                float sigma = max(0.35, r * 0.65);
                float twoSigmaSq = 2.0 * sigma * sigma;
                float stepScale = max(0.25, (r * 1.75) / 20.0);

                for (float d = -20.0; d <= 20.0; d += 1.0) {
                    float offset = d * stepScale;
                    float2 sampleCoord = clamp(fragCoord + axis * offset, float2(0.0), size);
                    float weight = exp(-(offset * offset) / twoSigmaSq);
                    sum += content.eval(sampleCoord) * weight;
                    totalWeight += weight;
                }

                return sum / totalWeight;
            }
        """

        const val PARTICLE_SHADER = """
            uniform shader content;
            uniform float particleSize;
            uniform float spread;
            uniform float seed;
            uniform float angle;
            uniform float2 size;

            float noise(float2 co) {
                 return fract(sin(dot(co, float2(12.9898, 78.233))) * 43758.5453);
            }

            half4 main(float2 coord) {
                // Snap to grid
                float2 grid = floor(coord / particleSize) * particleSize;
                float n = noise(grid + seed);

                // Calculate direction
                float rad = radians(angle);
                float2 dir = float2(cos(rad), sin(rad));

                // Project coordinate onto direction
                float2 center = size / 2.0;
                float2 p = coord - center;
                float dist = dot(p, dir);

                // Max distance approx
                float maxDist = length(size) / 2.0;
                float normDist = dist / maxDist; // -1 to 1

                // Probability of survival
                // spread controls the extent of the dissolve region
                // We map normDist to a threshold.
                // We want: if spread is 0, full survival.
                // If spread is 1, full dissolve (eventually).
                // Let's model it such that pixels 'further' in the direction are more likely to dissolve.

                // Threshold ramp:
                // We want survival probability to decrease as normDist increases.
                // t goes from 0 (at -dir) to 1 (at +dir)
                float t = (normDist + 1.0) / 2.0;

                // Effective threshold based on spread.
                // If spread is 0.5, we want the last 50% to start dissolving?
                // Or maybe spread controls density.

                // User Request: "Dissolve into particles at the edges"
                // Let's say:
                // If t > (1.0 - spread), we start dissolving.
                // The probability of keeping the pixel decreases linearly or smoothly.

                float startDissolve = 1.0 - spread;
                float prob = 1.0;

                if (t > startDissolve) {
                     // Remap t from [startDissolve, 1.0] to [1.0, 0.0]
                     prob = 1.0 - ((t - startDissolve) / max(0.001, spread));
                }

                if (n > prob) return half4(0);

                return content.eval(coord);
            }
        """

        const val ZOOM_BLUR_SHADER = """
            uniform shader content;
            uniform float2 center;
            uniform float strength;
            uniform float innerRadius;
            uniform float radius;

            // author: http://byteblacksmith.com/improvements-to-the-canonical-one-liner-glsl-rand-for-opengl-es-2-0/
            float rand(float2 co, float seed) {
                const float a = 12.9898, b = 78.233, c = 43758.5453;
                float dt = dot(co + seed, float2(a, b));
                float sn = mod(dt, 3.14159);
                return fract(sin(sn) * c + seed);
            }

            half4 main(float2 coord) {
                float minGradient = innerRadius * 0.3;
                float innerRadWithGrad = innerRadius + minGradient * 0.5;

                float gradient = radius * 0.3;
                float radiusWithGrad = radius - gradient * 0.5;

                float countLimit = 32.0;

                float dist = distance(coord, center);
                float strengthVal = strength;

                float delta = 0.0;
                float gap = 0.0;
                if (dist < innerRadWithGrad) {
                    delta = innerRadWithGrad - dist;
                    gap = minGradient;
                } else if (radius >= 0.0 && dist > radiusWithGrad) { // radius < 0 means it's infinity
                    delta = dist - radiusWithGrad;
                    gap = gradient;
                }

                if (delta > 0.0) {
                    if (gap <= 0.0001) {
                        return content.eval(coord);
                    }
                    float normalCount = gap;
                    delta = (normalCount - delta) / normalCount;
                    countLimit *= delta;
                    strengthVal *= delta;
                    if (countLimit < 1.0) {
                        return content.eval(coord);
                    }
                }

                // randomize the lookup values to hide the fixed number of samples
                float offset = rand(coord, 0.0);

                float total = 0.0;
                half4 color = half4(0.0);

                float2 dir = center - coord;
                dir *= strengthVal;

                for (float t = 0.0; t < 32.0; t++) {
                    float percent = (t + offset) / 32.0;
                    float weight = 4.0 * (percent - percent * percent);
                    float2 p = coord + dir * percent;
                    half4 sampleColor = content.eval(p);

                    color += sampleColor * weight;
                    total += weight;

                    if (t > countLimit) {
                        break;
                    }
                }

                if (total > 0.0) {
                    return color / total;
                } else {
                    return content.eval(coord);
                }
            }
        """

        const val NEON_GLOW_SHADER = """
            uniform shader content;
            uniform float outerStrength;
            uniform float innerStrength;
            uniform float4 glowColor;
            uniform float glowDistance;
            uniform float quality;
            uniform int knockout;
            uniform float alpha;

            half4 main(float2 coord) {
                float PI = 3.14159265358979323846264;

                // Constant limits are mandatory for AGSL/SkSL loop compatibility
                const int ANGLE_STEPS = 16;
                const int DIST_STEPS = 16;

                float totalAlpha = 0.0;
                // Quality scales step size dynamically so quality = 1.0 covers full glowDistance with high density
                float clampedQuality = clamp(quality, 0.01, 1.0);
                float stepSize = max(0.1, (glowDistance / float(DIST_STEPS)) * clampedQuality);

                float maxPossibleAlpha = float(ANGLE_STEPS) * float(DIST_STEPS) * (float(DIST_STEPS) + 1.0) / 2.0;

                for (int i = 0; i < ANGLE_STEPS; i++) {
                    float angle = float(i) * (2.0 * PI / float(ANGLE_STEPS));
                    float2 direction = float2(cos(angle), sin(angle));

                    for (int j = 0; j < DIST_STEPS; j++) {
                        float curDist = float(j + 1) * stepSize;
                        float2 displaced = coord + direction * curDist;
                        half4 curColor = content.eval(displaced);
                        totalAlpha += (float(DIST_STEPS) - float(j)) * curColor.a;
                    }
                }

                half4 curColor = content.eval(coord);
                float alphaRatio = totalAlpha / maxPossibleAlpha;

                float innerGlowAlpha = (1.0 - alphaRatio) * innerStrength * curColor.a;
                float innerGlowStrength = min(1.0, innerGlowAlpha);

                half4 innerColor = mix(curColor, glowColor, innerGlowStrength);

                float outerGlowAlpha = alphaRatio * outerStrength * (1.0 - curColor.a);
                float outerGlowStrength = min(1.0 - innerColor.a, outerGlowAlpha);

                if (knockout != 0) {
                    float resultAlpha = (outerGlowAlpha + innerGlowAlpha) * alpha;
                    return half4(glowColor.rgb * resultAlpha, resultAlpha);
                } else {
                    half4 outerGlowColor = outerGlowStrength * glowColor * alpha;
                    return innerColor + outerGlowColor;
                }
            }
        """

        const val WOOD_SCRATCH_SHADER = """
            uniform shader content;
            uniform float intensity;
            uniform float seed;
            uniform float4 scratchColor;

            float rand(float2 co) {
                return fract(sin(dot(co, float2(12.9898, 78.233))) * 43758.5453);
            }

            float noise(float2 p) {
                float2 i = floor(p);
                float2 f = fract(p);
                f = f * f * (3.0 - 2.0 * f);
                float a = rand(i);
                float b = rand(i + float2(1.0, 0.0));
                float c = rand(i + float2(0.0, 1.0));
                float d = rand(i + float2(1.0, 1.0));
                return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
            }

            half4 main(float2 coord) {
                half4 c = content.eval(coord);
                if (c.a == 0.0) return half4(0);

                // Group 1: 30 degrees slanted scratches
                float2 p1 = float2(coord.x * 0.866 - coord.y * 0.5, coord.x * 0.5 + coord.y * 0.866);
                float n1 = noise(float2(p1.x * 0.02, p1.y * 0.6) + seed);
                n1 += noise(float2(p1.x * 0.05, p1.y * 1.2) + seed * 1.3) * 0.5;
                n1 /= 1.5;
                float scratch1 = 1.0 - smoothstep(0.0, 0.08 * intensity, abs(n1 - 0.5));

                // Group 2: -60 degrees slanted scratches (perpendicular angle, finer lines)
                float2 p2 = float2(coord.x * 0.5 + coord.y * 0.866, -coord.x * 0.866 + coord.y * 0.5);
                float n2 = noise(float2(p2.x * 0.04, p2.y * 0.9) + seed * 2.1);
                n2 += noise(float2(p2.x * 0.09, p2.y * 1.8) + seed * 2.7) * 0.5;
                n2 /= 1.5;
                float scratch2 = 1.0 - smoothstep(0.0, 0.06 * intensity, abs(n2 - 0.5));

                // Combine scratch masks
                float scratchMask = max(scratch1, scratch2);

                if (scratchColor.a == 0.0) {
                    return half4(c.rgb, c.a * (1.0 - scratchMask));
                } else {
                    float blendAlpha = scratchMask * scratchColor.a;
                    return half4(mix(c.rgb, scratchColor.rgb, blendAlpha), c.a);
                }
            }
        """

        fun drawWoodScratchSoftware(
            targetCanvas: Canvas,
            w: Float,
            h: Float,
            pad: Float,
            woodScratchIntensity: Float,
            woodScratchSeed: Long,
            woodScratchColor: Int,
            drawInner: (Canvas) -> Unit
        ) {
            val values = FloatArray(9)
            targetCanvas.matrix.getValues(values)
            val scaleX = Math.sqrt((values[android.graphics.Matrix.MSCALE_X] * values[android.graphics.Matrix.MSCALE_X] + values[android.graphics.Matrix.MSKEW_Y] * values[android.graphics.Matrix.MSKEW_Y]).toDouble()).toFloat()
            val scaleY = Math.sqrt((values[android.graphics.Matrix.MSCALE_Y] * values[android.graphics.Matrix.MSCALE_Y] + values[android.graphics.Matrix.MSKEW_X] * values[android.graphics.Matrix.MSKEW_X]).toDouble()).toFloat()
            val scale = Math.max(scaleX, scaleY).coerceAtMost(10f).coerceAtLeast(1f)

            val bmpW = Math.ceil(((w + pad * 2) * scale).toDouble()).toInt()
            val bmpH = Math.ceil(((h + pad * 2) * scale).toDouble()).toInt()

            if (bmpW <= 0 || bmpH <= 0) {
                drawInner(targetCanvas)
                return
            }

            // Render source to bitmap
            val srcBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            val srcCanvas = Canvas(srcBmp)
            srcCanvas.scale(scale, scale)
            srcCanvas.translate(pad, pad)
            drawInner(srcCanvas)

            // Draw scratch lines onto srcBmp
            val scratchCanvas = Canvas(srcBmp)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
            }

            val isCarveOut = Color.alpha(woodScratchColor) == 0
            if (isCarveOut) {
                paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                paint.color = Color.BLACK // DST_OUT uses alpha of the paint to clear
            } else {
                paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
                paint.color = woodScratchColor
            }

            val random = java.util.Random(woodScratchSeed)

            // Number of scratches based on intensity
            val scratchCount = (150 * woodScratchIntensity).toInt()

            // Draw group 1: 30 degrees slanted lines
            val cos30 = 0.866f
            val sin30 = 0.5f

            for (i in 0 until scratchCount) {
                val startX = random.nextFloat() * bmpW
                val startY = random.nextFloat() * bmpH
                val length = (20f + random.nextFloat() * 80f) * scale
                val thickness = (0.5f + random.nextFloat() * 1.5f) * scale

                paint.strokeWidth = thickness
                if (isCarveOut) {
                    paint.alpha = (50 + random.nextInt(206))
                } else {
                    paint.alpha = Color.alpha(woodScratchColor)
                }

                val endX = startX + cos30 * length
                val endY = startY + sin30 * length
                scratchCanvas.drawLine(startX, startY, endX, endY, paint)
            }

            // Draw group 2: -60 degrees slanted lines
            val cosMinus60 = 0.5f
            val sinMinus60 = -0.866f
            val scratchCount2 = (100 * woodScratchIntensity).toInt()
            for (i in 0 until scratchCount2) {
                val startX = random.nextFloat() * bmpW
                val startY = random.nextFloat() * bmpH
                val length = (15f + random.nextFloat() * 50f) * scale
                val thickness = (0.3f + random.nextFloat() * 1.0f) * scale

                paint.strokeWidth = thickness
                if (isCarveOut) {
                    paint.alpha = (40 + random.nextInt(150))
                } else {
                    paint.alpha = Color.alpha(woodScratchColor)
                }

                val endX = startX + cosMinus60 * length
                val endY = startY + sinMinus60 * length
                scratchCanvas.drawLine(startX, startY, endX, endY, paint)
            }

            targetCanvas.save()
            targetCanvas.scale(1f / scale, 1f / scale)
            targetCanvas.translate(-pad * scale, -pad * scale)
            targetCanvas.drawBitmap(srcBmp, 0f, 0f, null)
            targetCanvas.restore()

            srcBmp.recycle()
        }
    }

    override fun doubleResolution() {
        fontSize *= 2f
        letterSpacing *= 2f
        lineSpacing *= 2f
        boxWidth?.let { boxWidth = it * 2f }
        fixedHeight?.let { fixedHeight = it * 2f }

        for ((key, value) in letterWarpMeshes) {
            for (i in value.indices) {
                value[i] *= 2f
            }
        }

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
        bevelDepth *= 2f
        bevelSoftness *= 2f
        extrudeDepth *= 2f
        extrudeOutlineWidth *= 2f
        inkBleedIntensity *= 2f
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

        recycleCache()

        scaleX /= 2f
        scaleY /= 2f
    }
}
