package com.astral.typer.models

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.LinearGradient
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import com.astral.typer.TyperApplication
import com.astral.typer.utils.BlendUtils

class BrushTile(val tileX: Int, val tileY: Int, var bitmap: Bitmap, var canvas: Canvas)

data class StrokePoint(val x: Float, val y: Float, val pressure: Float)

class BrushLayer(var canvasWidth: Int, var canvasHeight: Int) : Layer(), StylableLayer {

    init {
        name = "Brush Layer"
        x = canvasWidth / 2f
        y = canvasHeight / 2f
    }

    private val TILE_SIZE = 1024
    val tiles = HashMap<Pair<Int, Int>, BrushTile>()

    private var dummyBitmap: Bitmap? = try {
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    } catch (e: Throwable) {
        null
    }
    internal var drawCanvas: Canvas = dummyBitmap?.let { try { Canvas(it) } catch (e: Throwable) { Canvas() } } ?: Canvas()

    var bitmap: Bitmap
        get() = getCompositeBitmap()
        set(value) {
            initTilesFromBitmap(value)
        }

    fun getCompositeBitmap(): Bitmap {
        try {
            val bmp = Bitmap.createBitmap(canvasWidth.coerceAtLeast(1), canvasHeight.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            for ((key, tile) in tiles) {
                if (!tile.bitmap.isRecycled) {
                    c.drawBitmap(tile.bitmap, (key.first * TILE_SIZE).toFloat(), (key.second * TILE_SIZE).toFloat(), null)
                }
            }
            return bmp
        } catch (e: OutOfMemoryError) {
            android.util.Log.e("BrushLayer", "OOM generating composite bitmap", e)
            return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        }
    }

    private var cachedContentBounds: RectF? = null
    private var isBoundsDirty: Boolean = true

    fun invalidateContentBounds() {
        isBoundsDirty = true
        cachedContentBounds = null
    }

    fun updateBoundsWithDab(x: Float, y: Float, radius: Float) {
        val r = radius + 5f
        val left = (x - r).coerceIn(0f, canvasWidth.toFloat())
        val top = (y - r).coerceIn(0f, canvasHeight.toFloat())
        val right = (x + r).coerceIn(0f, canvasWidth.toFloat())
        val bottom = (y + r).coerceIn(0f, canvasHeight.toFloat())
        val current = cachedContentBounds
        if (current == null || isBoundsDirty) {
            cachedContentBounds = RectF(left, top, right, bottom)
            isBoundsDirty = false
        } else {
            current.union(left, top, right, bottom)
        }
    }

    fun getContentBounds(): RectF {
        if (!isBoundsDirty && cachedContentBounds != null) {
            return cachedContentBounds!!
        }

        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var hasTiles = false

        for ((key, tile) in tiles) {
            if (tile.bitmap.isRecycled) continue
            hasTiles = true
            val tileLeft = (key.first * TILE_SIZE).toFloat()
            val tileTop = (key.second * TILE_SIZE).toFloat()
            val tileRight = ((key.first + 1) * TILE_SIZE).toFloat().coerceAtMost(canvasWidth.toFloat())
            val tileBottom = ((key.second + 1) * TILE_SIZE).toFloat().coerceAtMost(canvasHeight.toFloat())

            if (tileLeft < minX) minX = tileLeft
            if (tileTop < minY) minY = tileTop
            if (tileRight > maxX) maxX = tileRight
            if (tileBottom > maxY) maxY = tileBottom
        }

        val bounds = if (hasTiles) {
            RectF(minX, minY, maxX, maxY)
        } else {
            RectF(0f, 0f, canvasWidth.toFloat(), canvasHeight.toFloat())
        }

        cachedContentBounds = bounds
        isBoundsDirty = false
        return bounds
    }

    fun initTilesFromBitmap(source: Bitmap) {
        recycleTiles()
        val w = source.width
        val h = source.height
        for (y in 0 until h step TILE_SIZE) {
            for (x in 0 until w step TILE_SIZE) {
                val tileW = minOf(TILE_SIZE, w - x)
                val tileH = minOf(TILE_SIZE, h - y)
                val tileBitmap = Bitmap.createBitmap(source, x, y, tileW, tileH)
                if (!isTileEmpty(tileBitmap)) {
                    val tx = x / TILE_SIZE
                    val ty = y / TILE_SIZE
                    val tileCanvas = Canvas(tileBitmap)
                    tiles[Pair(tx, ty)] = BrushTile(tx, ty, tileBitmap, tileCanvas)
                } else {
                    tileBitmap.recycle()
                }
            }
        }
        invalidateContentBounds()
    }

    private fun isTileEmpty(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        for (pixel in pixels) {
            if (pixel != 0) return false
        }
        return true
    }

    fun recycleTiles() {
        for (tile in tiles.values) {
            if (!tile.bitmap.isRecycled) {
                tile.bitmap.recycle()
            }
        }
        tiles.clear()
        invalidateContentBounds()
    }

    private fun getOrCreateTile(tx: Int, ty: Int): BrushTile {
        val key = Pair(tx, ty)
        var tile = tiles[key]
        if (tile == null || tile.bitmap == null || tile.bitmap.isRecycled) {
            val tileW = minOf(TILE_SIZE, canvasWidth - tx * TILE_SIZE).coerceAtLeast(1)
            val tileH = minOf(TILE_SIZE, canvasHeight - ty * TILE_SIZE).coerceAtLeast(1)
            val bmp = try {
                Bitmap.createBitmap(tileW, tileH, Bitmap.Config.ARGB_8888)
            } catch (e: Throwable) {
                null
            }
            if (bmp != null) {
                val c = Canvas(bmp)
                tile = BrushTile(tx, ty, bmp, c)
                tiles[key] = tile
            }
        }
        return tile ?: BrushTile(tx, ty, dummyBitmap ?: Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888), Canvas())
    }

    fun getPixel(x: Int, y: Int): Int {
        if (x < 0 || x >= canvasWidth || y < 0 || y >= canvasHeight) return 0
        val tx = x / TILE_SIZE
        val ty = y / TILE_SIZE
        val tile = tiles[Pair(tx, ty)] ?: return 0
        if (tile.bitmap.isRecycled) return 0
        val lx = x - tx * TILE_SIZE
        val ly = y - ty * TILE_SIZE
        if (lx < 0 || lx >= tile.bitmap.width || ly < 0 || ly >= tile.bitmap.height) return 0
        return tile.bitmap.getPixel(lx, ly)
    }

    private fun drawDabCircle(
        x: Float,
        y: Float,
        radius: Float,
        scaleY: Float,
        ellipticalDabAngle: Float,
        paint: Paint
    ) {
        val r = radius * maxOf(1f, scaleY) + 5f
        val minTx = kotlin.math.floor((x - r) / TILE_SIZE).toInt().coerceAtLeast(0)
        val maxTx = kotlin.math.floor((x + r) / TILE_SIZE).toInt().coerceAtMost((canvasWidth - 1) / TILE_SIZE)
        val minTy = kotlin.math.floor((y - r) / TILE_SIZE).toInt().coerceAtLeast(0)
        val maxTy = kotlin.math.floor((y + r) / TILE_SIZE).toInt().coerceAtMost((canvasHeight - 1) / TILE_SIZE)

        for (tx in minTx..maxTx) {
            for (ty in minTy..maxTy) {
                if (isDrawingStroke) {
                    backupTileStateIfNeeded(tx, ty)
                }
                val tile = getOrCreateTile(tx, ty)
                val tileCanvas = tile.canvas
                tileCanvas.save()
                tileCanvas.translate(x - tx * TILE_SIZE, y - ty * TILE_SIZE)
                tileCanvas.rotate(ellipticalDabAngle)
                tileCanvas.scale(1f, scaleY)
                tileCanvas.drawCircle(0f, 0f, radius, paint)
                tileCanvas.restore()
            }
        }
        updateBoundsWithDab(x, y, radius * maxOf(1f, scaleY))
    }

    // Brush State Properties
    var brushName: String = "pencil"
    var brushColor: Int = Color.BLACK
    var brushSize: Float = 20f
    var brushHardness: Float = 0.5f
    var brushOpacity: Int = 255

    // Extra .myb parameters
    var brushDabsPerActualRadius: Float = 4.0f
    var brushDabsPerBasicRadius: Float = 0.0f
    var brushDabsPerSecond: Float = 0.0f
    var brushOffsetByRandom: Float = 0.0f
    var brushRadiusByRandom: Float = 0.0f
    var brushEllipticalDabRatio: Float = 1.0f
    var brushEllipticalDabAngle: Float = 90.0f
    var brushSmudge: Float = 0.0f
    var brushSmudgeLength: Float = 0.5f
    var brushSlowTracking: Float = 1.0f
    var brushCorrection: Int = 0

    // Stroke Correction Snapshots
    private var isReapplying = false
    private val lastStrokePoints = ArrayList<StrokePoint>()
    private val preStrokeTileSnapshots = HashMap<Pair<Int, Int>, Bitmap>()

    private fun backupTileStateIfNeeded(tx: Int, ty: Int) {
        val key = Pair(tx, ty)
        if (!preStrokeTileSnapshots.containsKey(key)) {
            val tile = tiles[key]
            if (tile != null && !tile.bitmap.isRecycled) {
                val copyBmp = try {
                    val cfg = tile.bitmap.config ?: Bitmap.Config.ARGB_8888
                    tile.bitmap.copy(cfg, true)
                } catch (e: Throwable) {
                    null
                }
                if (copyBmp != null) {
                    preStrokeTileSnapshots[key] = copyBmp
                }
            } else {
                val empty = try { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) } catch (e: Throwable) { null }
                if (empty != null) {
                    preStrokeTileSnapshots[key] = empty
                }
            }
        }
    }

    private fun clearLastStrokeSnapshots() {
        for (bmp in preStrokeTileSnapshots.values) {
            if (!bmp.isRecycled) {
                bmp.recycle()
            }
        }
        preStrokeTileSnapshots.clear()
        lastStrokePoints.clear()
    }

    // Standard touch stroke points
    private var lastX: Float = 0f
    private var lastY: Float = 0f

    // Dynamic input state variables
    private var lastEventTime: Long = 0L

    // MyPaint brush engine state variables (Matching libmypaint 1.4+ exactly)
    private val states = FloatArray(STATES_COUNT)
    private val smudgeBuckets = FloatArray(256 * 9)
    private val settingsValue = HashMap<String, Float>()

    private var skip: Float = 0f
    private var skipLastX: Float = 0f
    private var skipLastY: Float = 0f
    private var skippedDtime: Float = 0f
    private var randomInput: Float = 0f

    private val speedMappingGamma = FloatArray(2)
    private val speedMappingM = FloatArray(2)
    private val speedMappingQ = FloatArray(2)

    companion object {
        const val STATE_X = 0
        const val STATE_Y = 1
        const val STATE_PRESSURE = 2
        const val STATE_PARTIAL_DABS = 3
        const val STATE_ACTUAL_RADIUS = 4
        const val STATE_SMUDGE_RA = 5
        const val STATE_SMUDGE_GA = 6
        const val STATE_SMUDGE_BA = 7
        const val STATE_SMUDGE_A = 8
        const val STATE_LAST_GETCOLOR_R = 9
        const val STATE_LAST_GETCOLOR_G = 10
        const val STATE_LAST_GETCOLOR_B = 11
        const val STATE_LAST_GETCOLOR_A = 12
        const val STATE_LAST_GETCOLOR_RECENTNESS = 13
        const val STATE_ACTUAL_X = 14
        const val STATE_ACTUAL_Y = 15
        const val STATE_NORM_DX_SLOW = 16
        const val STATE_NORM_DY_SLOW = 17
        const val STATE_NORM_SPEED1_SLOW = 18
        const val STATE_NORM_SPEED2_SLOW = 19
        const val STATE_STROKE = 20
        const val STATE_STROKE_STARTED = 21
        const val STATE_CUSTOM_INPUT = 22
        const val STATE_RNG_SEED = 23
        const val STATE_ACTUAL_ELLIPTICAL_DAB_RATIO = 24
        const val STATE_ACTUAL_ELLIPTICAL_DAB_ANGLE = 25
        const val STATE_DIRECTION_DX = 26
        const val STATE_DIRECTION_DY = 27
        const val STATE_DECLINATION = 28
        const val STATE_ASCENSION = 29
        const val STATE_VIEWZOOM = 30
        const val STATE_VIEWROTATION = 31
        const val STATE_DIRECTION_ANGLE_DX = 32
        const val STATE_DIRECTION_ANGLE_DY = 33
        const val STATE_ATTACK_ANGLE = 34
        const val STATE_FLIP = 35
        const val STATE_GRIDMAP_X = 36
        const val STATE_GRIDMAP_Y = 37
        const val STATE_DECLINATIONX = 38
        const val STATE_DECLINATIONY = 39
        const val STATE_DABS_PER_BASIC_RADIUS = 40
        const val STATE_DABS_PER_ACTUAL_RADIUS = 41
        const val STATE_DABS_PER_SECOND = 42
        const val STATE_BARREL_ROTATION = 43
        const val STATES_COUNT = 44

        const val BUCKET_SMUDGE_R = 0
        const val BUCKET_SMUDGE_G = 1
        const val BUCKET_SMUDGE_B = 2
        const val BUCKET_SMUDGE_A = 3
        const val BUCKET_PREV_COL_R = 4
        const val BUCKET_PREV_COL_G = 5
        const val BUCKET_PREV_COL_B = 6
        const val BUCKET_PREV_COL_A = 7
        const val BUCKET_PREV_COL_RECENTNESS = 8
    }

    var activePreset: com.astral.typer.utils.MyPaintBrushHelper.BrushPreset? = null

    fun getPreset(context: android.content.Context): com.astral.typer.utils.MyPaintBrushHelper.BrushPreset {
        var preset = activePreset
        if (preset == null || preset.name != brushName) {
            val assetPath = com.astral.typer.utils.MyPaintBrushHelper.findBrushAssetPath(context, brushName)
            preset = com.astral.typer.utils.MyPaintBrushHelper.loadPreset(context, assetPath)
            activePreset = preset
        }
        return preset!!
    }

    // Implement StylableLayer overrides
    override var color: Int
        get() = brushColor
        set(value) { brushColor = value }

    // Dummy styling properties to satisfy StylableLayer interface
    override var shadowColor: Int = Color.TRANSPARENT
    override var shadowRadius: Float = 0f
    override var shadowDx: Float = 0f
    override var shadowDy: Float = 0f
    override var isDropShadowIncludeStroke: Boolean = false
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

    override var isGradient: Boolean = false
    override var gradientStartColor: Int = Color.TRANSPARENT
    override var gradientEndColor: Int = Color.TRANSPARENT
    override var gradientAngle: Int = 0
    override var hasMiddleColor: Boolean = false
    override var gradientMiddleColor: Int = Color.TRANSPARENT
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

    override var strokeColor: Int = Color.TRANSPARENT
    override var strokeWidth: Float = 0f
    override var doubleStrokeColor: Int = Color.TRANSPARENT
    override var doubleStrokeWidth: Float = 0f
    override var tripleStrokeColor: Int = Color.TRANSPARENT
    override var tripleStrokeWidth: Float = 0f
    override var isRoughStroke: Boolean = false
    override var roughStrokeRoughness: Float = 3f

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
    override var isWarp: Boolean = false
    override var warpRows: Int = 2
    override var warpCols: Int = 2
    override var warpMesh: FloatArray? = null
    override var selectedWarpIndex: Int = -1
    override fun updateDenseWarpMesh() {}

    override var textureBitmap: Bitmap? = null
    override var textureOffsetX: Float = 0f
    override var textureOffsetY: Float = 0f
    override var patternName: String? = null
    override var patternColor: Int = Color.BLACK
    override var patternAlpha: Int = 255
    override var patternScale: Float = 1f
    override var patternRotation: Float = 0f
    override var patternParams: String? = null

    override var currentEffect: TextEffectType = TextEffectType.NONE
    override var secondaryEffect: TextEffectType = TextEffectType.NONE
    override var tertiaryEffect: TextEffectType = TextEffectType.NONE
    override var effectSeed: Long = 0L
    override var glitchSeed: Long = 0L
    override var decaySeed: Long = 0L
    override var woodScratchSeed: Long = 0L
    override var blurRadius: Float = 0f
    override var isGradientBlur: Boolean = false
    override var blurLeft: Float = 0f
    override var blurRight: Float = 20f
    override var blurAngle: Float = 0f
    override var longShadowLength: Float = 0f
    override var longShadowColor: Int = Color.TRANSPARENT
    override var longShadowAngle: Float = 0f
    override var motionBlurLength: Float = 0f
    override var motionBlurAngle: Int = 0
    override var motionBlurKernelSize: Int = 5
    override var motionBlurOffset: Float = 0f
    override var motionBlurVelocityX: Float = 0f
    override var motionBlurVelocityY: Float = 0f
    override var motionBlurWeightMode: Int = 0
    override var motionBlurShaderVersion: Int = 2
    override var halftoneDotSize: Float = 0f
    override var halftoneDotColor: Int = Color.TRANSPARENT
    override var halftoneThreshold: Float = 0f
    override var halftoneType: String = "INNER"
    override var halftoneAlpha: Float = 1.0f
    override var halftoneRange: Float = 20f
    override var halftoneDensity: Float = 10f
    override var halftoneFadingIntensity: Float = 1.0f
    override var halftoneShape: String = "DOT"
    override var isHalftoneSecondColor: Boolean = false
    override var halftoneSecondColor: Int = 0xFFFFB74D.toInt()
    override var halftoneGradientAngle: Int = 90
    override var neonRadius: Float = 0f
    override var neonColor: Int = Color.TRANSPARENT
    override var neonAlpha: Float = 1.0f
    override var neonInnerStrength: Float = 0.0f
    override var neonOuterStrength: Float = 4.0f
    override var neonKnockout: Boolean = false
    override var neonQuality: Float = 1.0f
    override var glitchIntensity: Float = 0f
    override var glitchAmount: Float = 20f
    override var glitchDistance: Float = 15f
    override var glitchDirection: Float = 0f
    override var pixelBlockSize: Float = 0f
    override var chromaticShift: Float = 0f
    override var chromaticColors: IntArray = intArrayOf()
    override var chromaticAngle: Float = 0f
    override var chromaticBlur: Float = 8f
    override var fieryColor: Int = Color.TRANSPARENT
    override var fieryIntensity: Float = 0f
    override var wavyIntensity: Float = 0f
    override var wavyFrequency: Float = 0f
    override var particleSize: Float = 0f
    override var particleSpread: Float = 0f
    override var particleDissolveAngle: Float = 0f
    override var multiGradientColors: IntArray = intArrayOf()
    override var multiGradientAngle: Float = 0f
    override var multiGradientPositions: FloatArray? = null
    override var radialBlurInnerRadius: Float = 0f
    override var radialBlurMotionStrength: Float = 0f
    override var radialBlurCenterX: Float = 0.5f
    override var radialBlurCenterY: Float = 0.5f
    override var decayIntensity: Float = 0f
    override var decayFadingLevel: Float = 0f
    override var woodScratchIntensity: Float = 0.5f
    override var woodScratchColor: Int = Color.TRANSPARENT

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

    // Erase support
    override var eraseMask: Bitmap? = null
    override val erasePaths: MutableList<ErasePathData> = mutableListOf()
    override var activeErasePath: Path? = null
    override var activeEraseSize: Float = 20f
    override var activeEraseOpacity: Int = 255
    override var activeEraseHardness: Float = 0.5f
    override var eraseDragRevision: Int = 0

    override fun addErasePath(path: Path, size: Float, opacity: Int, hardness: Float, points: List<ErasePoint>) {
        if (eraseMask == null) {
            eraseMask = Bitmap.createBitmap(canvasWidth.coerceAtLeast(1), canvasHeight.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        }
        erasePaths.add(ErasePathData(path, size, opacity, hardness, points))
        rebuildEraseMask(eraseMask)
        invalidateContentBounds()
    }

    override fun undoLastErasePath(baseMask: Bitmap?) {
        if (erasePaths.isNotEmpty()) {
            erasePaths.removeAt(erasePaths.size - 1)
            rebuildEraseMask(baseMask)
            invalidateContentBounds()
        }
    }

    override fun rebuildEraseMask(baseMask: Bitmap?) {
        val mask = eraseMask ?: return
        val tempBase = if (baseMask != null && baseMask === mask) {
            baseMask.copy(baseMask.config, true)
        } else {
            baseMask
        }
        mask.eraseColor(Color.TRANSPARENT)
        val c = Canvas(mask)
        if (tempBase != null) {
            c.drawBitmap(tempBase, 0f, 0f, null)
            if (tempBase !== baseMask) {
                tempBase.recycle()
            }
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        for (ep in erasePaths) {
            p.strokeWidth = ep.size
            p.alpha = ep.opacity
            // Use blur for hardness
            if (ep.hardness < 1f) {
                val radius = ep.size * (1f - ep.hardness) * 0.5f
                if (radius > 0.1f) {
                    p.maskFilter = android.graphics.BlurMaskFilter(radius, android.graphics.BlurMaskFilter.Blur.NORMAL)
                } else {
                    p.maskFilter = null
                }
            } else {
                p.maskFilter = null
            }
            c.drawPath(ep.path, p)
        }
    }

    override fun calculatePadding(): Float = 0f

    // Layer Overrides
    override fun getWidth(): Float = canvasWidth.toFloat()
    override fun getHeight(): Float = canvasHeight.toFloat()

    override fun contains(px: Float, py: Float): Boolean {
        // Standard tap-selection is bypassed by returning false
        return false
    }

    override fun clone(): Layer {
        val copy = BrushLayer(canvasWidth, canvasHeight).apply {
            x = this@BrushLayer.x
            y = this@BrushLayer.y
            rotation = this@BrushLayer.rotation
            scaleX = this@BrushLayer.scaleX
            scaleY = this@BrushLayer.scaleY
            isSelected = this@BrushLayer.isSelected
            isVisible = this@BrushLayer.isVisible
            isLocked = this@BrushLayer.isLocked
            isClipped = this@BrushLayer.isClipped
            groupId = this@BrushLayer.groupId
            groupName = this@BrushLayer.groupName
            name = this@BrushLayer.name
            opacity = this@BrushLayer.opacity
            blendMode = this@BrushLayer.blendMode

            brushName = this@BrushLayer.brushName
            brushColor = this@BrushLayer.brushColor
            brushSize = this@BrushLayer.brushSize
            brushHardness = this@BrushLayer.brushHardness
            brushOpacity = this@BrushLayer.brushOpacity
            activePreset = this@BrushLayer.activePreset

            brushDabsPerActualRadius = this@BrushLayer.brushDabsPerActualRadius
            brushDabsPerBasicRadius = this@BrushLayer.brushDabsPerBasicRadius
            brushDabsPerSecond = this@BrushLayer.brushDabsPerSecond
            brushOffsetByRandom = this@BrushLayer.brushOffsetByRandom
            brushRadiusByRandom = this@BrushLayer.brushRadiusByRandom
            brushEllipticalDabRatio = this@BrushLayer.brushEllipticalDabRatio
            brushEllipticalDabAngle = this@BrushLayer.brushEllipticalDabAngle
            brushSmudge = this@BrushLayer.brushSmudge
            brushSmudgeLength = this@BrushLayer.brushSmudgeLength
            brushSlowTracking = this@BrushLayer.brushSlowTracking
            brushCorrection = this@BrushLayer.brushCorrection
            // Gradient properties
            isGradient = this@BrushLayer.isGradient
            gradientStartColor = this@BrushLayer.gradientStartColor
            gradientEndColor = this@BrushLayer.gradientEndColor
            gradientAngle = this@BrushLayer.gradientAngle
            hasMiddleColor = this@BrushLayer.hasMiddleColor
            gradientMiddleColor = this@BrushLayer.gradientMiddleColor
            gradientStartPos = this@BrushLayer.gradientStartPos
            gradientMiddlePos = this@BrushLayer.gradientMiddlePos
            gradientEndPos = this@BrushLayer.gradientEndPos
            gradientStrength = this@BrushLayer.gradientStrength
            isGradientText = this@BrushLayer.isGradientText
            isGradientStroke1 = this@BrushLayer.isGradientStroke1
            isGradientStroke2 = this@BrushLayer.isGradientStroke2
            isGradientStroke3 = this@BrushLayer.isGradientStroke3
            isGradientShadow = this@BrushLayer.isGradientShadow

            // Stroke properties
            strokeColor = this@BrushLayer.strokeColor
            strokeWidth = this@BrushLayer.strokeWidth
            doubleStrokeColor = this@BrushLayer.doubleStrokeColor
            doubleStrokeWidth = this@BrushLayer.doubleStrokeWidth
            tripleStrokeColor = this@BrushLayer.tripleStrokeColor
            tripleStrokeWidth = this@BrushLayer.tripleStrokeWidth
            isRoughStroke = this@BrushLayer.isRoughStroke
            roughStrokeRoughness = this@BrushLayer.roughStrokeRoughness

            // Shadow properties
            shadowColor = this@BrushLayer.shadowColor
            shadowRadius = this@BrushLayer.shadowRadius
            shadowDx = this@BrushLayer.shadowDx
            shadowDy = this@BrushLayer.shadowDy
            isDropShadowIncludeStroke = this@BrushLayer.isDropShadowIncludeStroke
            isMotionShadow = this@BrushLayer.isMotionShadow
            isMotionShadowIncludeStroke = this@BrushLayer.isMotionShadowIncludeStroke
            isMotionShadowTwoWay = this@BrushLayer.isMotionShadowTwoWay
            motionShadowAngle = this@BrushLayer.motionShadowAngle
            motionShadowDistance = this@BrushLayer.motionShadowDistance
            motionShadowDx = this@BrushLayer.motionShadowDx
            motionShadowDy = this@BrushLayer.motionShadowDy
            motionShadowThickness = this@BrushLayer.motionShadowThickness
            motionShadowSmoothness = this@BrushLayer.motionShadowSmoothness
            motionShadowKernelSize = this@BrushLayer.motionShadowKernelSize
            shadowThickness = this@BrushLayer.shadowThickness

            // Speed Line
            speedLineType = this@BrushLayer.speedLineType
            speedLineWidth = this@BrushLayer.speedLineWidth
            speedLineHeight = this@BrushLayer.speedLineHeight
            speedLineCount = this@BrushLayer.speedLineCount
            speedLineThickness = this@BrushLayer.speedLineThickness
            speedLineLength = this@BrushLayer.speedLineLength
            speedLineAdditional = this@BrushLayer.speedLineAdditional
            speedLineColor = this@BrushLayer.speedLineColor
            speedLineAngle = this@BrushLayer.speedLineAngle

            // Noise
            noiseType = this@BrushLayer.noiseType
            noiseSeed = this@BrushLayer.noiseSeed
            noiseFrequency = this@BrushLayer.noiseFrequency
            noiseColor = this@BrushLayer.noiseColor
            noiseOpacity = this@BrushLayer.noiseOpacity
            noiseThreshold = this@BrushLayer.noiseThreshold
            noiseDensity = this@BrushLayer.noiseDensity
            noiseFractalType = this@BrushLayer.noiseFractalType
            noiseFractalOctaves = this@BrushLayer.noiseFractalOctaves
            noiseFractalLacunarity = this@BrushLayer.noiseFractalLacunarity
            noiseFractalGain = this@BrushLayer.noiseFractalGain
            noiseFractalWeightedStrength = this@BrushLayer.noiseFractalWeightedStrength
            noiseFractalPingPongStrength = this@BrushLayer.noiseFractalPingPongStrength
            noiseCellularDistanceFunction = this@BrushLayer.noiseCellularDistanceFunction
            noiseCellularReturnType = this@BrushLayer.noiseCellularReturnType
            noiseCellularJitter = this@BrushLayer.noiseCellularJitter
            noiseDomainWarpType = this@BrushLayer.noiseDomainWarpType
            noiseDomainWarpAmp = this@BrushLayer.noiseDomainWarpAmp

            // Text Tail
            tailLength = this@BrushLayer.tailLength
            tailWavyIntensity = this@BrushLayer.tailWavyIntensity
            tailAngle = this@BrushLayer.tailAngle
            tailArrowPoint = this@BrushLayer.tailArrowPoint
            tailOffsetX = this@BrushLayer.tailOffsetX
            tailOffsetY = this@BrushLayer.tailOffsetY
            tailSeed = this@BrushLayer.tailSeed
            tailThickness = this@BrushLayer.tailThickness
        }
        // Deep copy drawing tiles
        for ((key, tile) in this.tiles) {
            if (!tile.bitmap.isRecycled) {
                val tileCopyBmp = tile.bitmap.copy(tile.bitmap.config, true)
                val tileCopyCanvas = Canvas(tileCopyBmp)
                copy.tiles[key] = BrushTile(tile.tileX, tile.tileY, tileCopyBmp, tileCopyCanvas)
            }
        }

        // Deep copy erase mask
        if (this.eraseMask != null) {
            copy.eraseMask = this.eraseMask!!.copy(this.eraseMask!!.config, true)
        }
        // Copy erase paths
        for (p in this.erasePaths) {
            copy.erasePaths.add(ErasePathData(Path(p.path), p.size, p.opacity, p.hardness, p.points.toList()))
        }
        return copy
    }

    override fun draw(canvas: Canvas) {
        draw(canvas, false, 1.0f)
    }

    override fun draw(canvas: Canvas, skipEffects: Boolean, viewScale: Float) {
        if (!isVisible) return

        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(rotation)
        canvas.scale(scaleX, scaleY)

        val w = getWidth()
        val h = getHeight()
        val dx = -w / 2f
        val dy = -h / 2f

        // Draw with blending and opacity
        val layerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { alpha = opacity }
        if (blendMode != "NORMAL") {
            BlendUtils.applyBlendMode(layerPaint, blendMode)
        }

        val pad = calculatePadding()
        val bounds = RectF(dx - pad, dy - pad, dx + w + pad, dy + h + pad)

        val hasShadow = (isMotionShadow && motionShadowDistance > 0f) || (!isMotionShadow && shadowRadius > 0f)
        val hasStrokes = strokeWidth > 0f || doubleStrokeWidth > 0f || tripleStrokeWidth > 0f

        if ((hasStrokes || (hasShadow && !isDrawingStroke)) && !skipEffects) {
            val activeTiles = tiles.filter { !it.value.bitmap.isRecycled }
            if (activeTiles.isEmpty()) {
                canvas.restore()
                return
            }

            val clipBounds = android.graphics.Rect()
            val hasClip = canvas.getClipBounds(clipBounds)
            val clipRectF = RectF(clipBounds)

            val strokePad = strokeWidth + doubleStrokeWidth * 2f + tripleStrokeWidth * 2f
            val shadowPad = if (isMotionShadow && motionShadowDistance > 0f) {
                motionShadowDistance + motionShadowThickness + kotlin.math.max(kotlin.math.abs(motionShadowDx), kotlin.math.abs(motionShadowDy))
            } else if (shadowRadius > 0f) {
                shadowRadius + kotlin.math.max(kotlin.math.abs(shadowDx), kotlin.math.abs(shadowDy))
            } else 0f
            val erasePad = if (activeErasePath != null) activeEraseSize else 0f
            val maxPad = kotlin.math.max(strokePad, kotlin.math.max(shadowPad, erasePad)) + 20f

            val visibleTiles = if (hasClip && !clipRectF.isEmpty) {
                val expandedClip = RectF(clipRectF)
                expandedClip.inset(-maxPad, -maxPad)
                val filtered = activeTiles.filter { (key, _) ->
                    val tL = dx + (key.first * TILE_SIZE).toFloat()
                    val tT = dy + (key.second * TILE_SIZE).toFloat()
                    val tR = dx + ((key.first + 1) * TILE_SIZE).toFloat().coerceAtMost(w)
                    val tB = dy + ((key.second + 1) * TILE_SIZE).toFloat().coerceAtMost(h)
                    RectF.intersects(expandedClip, RectF(tL, tT, tR, tB))
                }
                if (filtered.isNotEmpty()) filtered else activeTiles
            } else {
                activeTiles
            }

            var minTx = Int.MAX_VALUE
            var maxTx = Int.MIN_VALUE
            var minTy = Int.MAX_VALUE
            var maxTy = Int.MIN_VALUE

            for ((key, _) in visibleTiles) {
                if (key.first < minTx) minTx = key.first
                if (key.first > maxTx) maxTx = key.first
                if (key.second < minTy) minTy = key.second
                if (key.second > maxTy) maxTy = key.second
            }

            val tileLeft = (minTx * TILE_SIZE).toFloat()
            val tileTop = (minTy * TILE_SIZE).toFloat()
            val tileRight = ((maxTx + 1) * TILE_SIZE).toFloat().coerceAtMost(w)
            val tileBottom = ((maxTy + 1) * TILE_SIZE).toFloat().coerceAtMost(h)

            val cropLeft = (tileLeft - maxPad).coerceAtLeast(0f)
            val cropTop = (tileTop - maxPad).coerceAtLeast(0f)
            val cropRight = (tileRight + maxPad).coerceAtMost(w)
            val cropBottom = (tileBottom + maxPad).coerceAtMost(h)

            val cropW = (cropRight - cropLeft).coerceAtLeast(1f)
            val cropH = (cropBottom - cropTop).coerceAtLeast(1f)

            // Build the stroke/shadow buffer at the resolution it is actually shown at. Zoomed out,
            // a full-resolution buffer of a huge brush layer costs ~100x the pixels it contributes,
            // and the blur passes over it run every frame.
            val scale = RenderQuality.effectQualityScale(
                Math.max(Math.abs(scaleX), Math.abs(scaleY)),
                viewScale,
                maxScale = 1f,
                contentWidth = cropW,
                contentHeight = cropH
            )

            val bmpW = Math.ceil((cropW * scale).toDouble()).toInt().coerceAtLeast(1)
            val bmpH = Math.ceil((cropH * scale).toDouble()).toInt().coerceAtLeast(1)

            val contentBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            val tempCanvas = Canvas(contentBmp)
            tempCanvas.scale(scale, scale)
            tempCanvas.translate(-cropLeft, -cropTop)

            drawTiles(tempCanvas, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG))

            if (eraseMask != null || activeErasePath != null) {
                val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                }
                if (eraseMask != null) {
                    tempCanvas.drawBitmap(eraseMask!!, 0f, 0f, maskPaint)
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
                        if (activeEraseHardness < 1f) {
                            val radius = activeEraseSize * (1f - activeEraseHardness) * 0.5f
                            if (radius > 0.1f) {
                                maskFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL)
                            }
                        }
                    }
                    tempCanvas.drawPath(activeErasePath!!, p)
                }
            }

            val baseAlpha = contentBmp.extractAlpha()

            // 1. Motion Shadow
            if (isMotionShadow && motionShadowDistance > 0f && !isDrawingStroke) {
                val iterations = kotlin.math.max(1, motionShadowKernelSize)
                val angleRad = Math.toRadians(motionShadowAngle.toDouble())
                val cos = Math.cos(angleRad).toFloat()
                val sin = Math.sin(angleRad).toFloat()
                val blurFactor = (motionShadowSmoothness / 100f).coerceIn(0f, 1f)
                val maxBlur = motionShadowThickness * blurFactor * scale
                val normThickness = (motionShadowThickness / 20f).coerceIn(0f, 1f)
                val thicknessScale = 0.7f + 0.6f * normThickness
                val baseShadowAlpha = if (Color.alpha(shadowColor) > 0) Color.alpha(shadowColor).toFloat() else 255f
                val initialAlpha = (baseShadowAlpha * thicknessScale / kotlin.math.sqrt(iterations.toDouble()).toFloat()).coerceIn(1f, 255f)

                for (i in 1..iterations) {
                    val t = i / iterations.toFloat()
                    val fade = 1f - (i - 1) / iterations.toFloat()
                    val d = t * motionShadowDistance
                    val shadowAlpha = (initialAlpha * fade).toInt().coerceIn(0, 255)
                    val blur = t * maxBlur

                    val mDx = d * cos + motionShadowDx
                    val mDy = d * sin + motionShadowDy

                    val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        if (blur > 0.5f) {
                            maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
                        }
                    }
                    val offset = IntArray(2)
                    val alphaBmp = if (baseAlpha != null && !baseAlpha.isRecycled) baseAlpha.extractAlpha(blurPaint, offset) else contentBmp.extractAlpha(blurPaint, offset)
                    if (alphaBmp != null && !alphaBmp.isRecycled) {
                        val sPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            isFilterBitmap = true
                            color = (shadowColor and 0x00FFFFFF) or (shadowAlpha shl 24)
                        }
                        canvas.save()
                        canvas.translate(dx + cropLeft + mDx + offset[0] / scale, dy + cropTop + mDy + offset[1] / scale)
                        canvas.scale(1f / scale, 1f / scale)
                        canvas.drawBitmap(alphaBmp, 0f, 0f, sPaint)
                        canvas.restore()

                        if (isMotionShadowTwoWay) {
                            canvas.save()
                            canvas.translate(dx + cropLeft - mDx + 2f * motionShadowDx + offset[0] / scale, dy + cropTop - mDy + 2f * motionShadowDy + offset[1] / scale)
                            canvas.scale(1f / scale, 1f / scale)
                            canvas.drawBitmap(alphaBmp, 0f, 0f, sPaint)
                            canvas.restore()
                        }
                        alphaBmp.recycle()
                    }
                }
            }

            // 2. Drop Shadow
            if (!isMotionShadow && shadowRadius > 0f && !isDrawingStroke) {
                val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    maskFilter = BlurMaskFilter(shadowRadius * scale, BlurMaskFilter.Blur.NORMAL)
                }
                val offset = IntArray(2)
                val alphaBmp = if (baseAlpha != null && !baseAlpha.isRecycled) baseAlpha.extractAlpha(blurPaint, offset) else contentBmp.extractAlpha(blurPaint, offset)
                if (alphaBmp != null && !alphaBmp.isRecycled) {
                    val sPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        isFilterBitmap = true
                        if (isGradient && isGradientShadow) {
                            color = Color.WHITE
                            val sh = getGradientShader(w, h)
                            sh?.let {
                                val mat = Matrix()
                                mat.setTranslate(-(dx + cropLeft + shadowDx + offset[0] / scale), -(dy + cropTop + shadowDy + offset[1] / scale))
                                it.setLocalMatrix(mat)
                            }
                            shader = sh
                        } else {
                            color = shadowColor
                        }
                    }
                    canvas.save()
                    canvas.translate(dx + cropLeft + shadowDx + offset[0] / scale, dy + cropTop + shadowDy + offset[1] / scale)
                    canvas.scale(1f / scale, 1f / scale)
                    canvas.drawBitmap(alphaBmp, 0f, 0f, sPaint)
                    canvas.restore()
                    alphaBmp.recycle()
                }
            }

            // 3. Strokes
            if (hasStrokes) {
                val holeLayerId = canvas.saveLayer(bounds, layerPaint)

                val cmFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix(floatArrayOf(
                    1f, 0f, 0f, 0f, 0f,
                    0f, 1f, 0f, 0f, 0f,
                    0f, 0f, 1f, 0f, 0f,
                    0f, 0f, 0f, 18f, -45f
                )))

                // 3rd stroke
                if (tripleStrokeWidth > 0f && doubleStrokeWidth > 0f) {
                    val strokeRadius = (strokeWidth + doubleStrokeWidth * 2f + tripleStrokeWidth * 2f) * scale
                    val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        maskFilter = BlurMaskFilter(strokeRadius, BlurMaskFilter.Blur.NORMAL)
                    }
                    val offset = IntArray(2)
                    val alphaBmp = if (baseAlpha != null && !baseAlpha.isRecycled) baseAlpha.extractAlpha(blurPaint, offset) else contentBmp.extractAlpha(blurPaint, offset)
                    if (alphaBmp != null && !alphaBmp.isRecycled) {
                        val sPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            isFilterBitmap = true
                            if (isGradient && isGradientStroke3) {
                                color = Color.WHITE
                                val sh = getGradientShader(w, h)
                                sh?.let {
                                    val mat = Matrix()
                                    mat.setTranslate(-(dx + cropLeft + offset[0] / scale), -(dy + cropTop + offset[1] / scale))
                                    it.setLocalMatrix(mat)
                                }
                                shader = sh
                            } else {
                                color = tripleStrokeColor
                            }
                            colorFilter = cmFilter
                        }
                        canvas.save()
                        canvas.translate(dx + cropLeft + offset[0] / scale, dy + cropTop + offset[1] / scale)
                        canvas.scale(1f / scale, 1f / scale)
                        canvas.drawBitmap(alphaBmp, 0f, 0f, sPaint)
                        canvas.restore()
                        alphaBmp.recycle()
                    }
                }

                // 2nd stroke
                if (doubleStrokeWidth > 0f) {
                    val strokeRadius = (strokeWidth + doubleStrokeWidth * 2f) * scale
                    val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        maskFilter = BlurMaskFilter(strokeRadius, BlurMaskFilter.Blur.NORMAL)
                    }
                    val offset = IntArray(2)
                    val alphaBmp = if (baseAlpha != null && !baseAlpha.isRecycled) baseAlpha.extractAlpha(blurPaint, offset) else contentBmp.extractAlpha(blurPaint, offset)
                    if (alphaBmp != null && !alphaBmp.isRecycled) {
                        val sPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            isFilterBitmap = true
                            if (isGradient && isGradientStroke2) {
                                color = Color.WHITE
                                val sh = getGradientShader(w, h)
                                sh?.let {
                                    val mat = Matrix()
                                    mat.setTranslate(-(dx + cropLeft + offset[0] / scale), -(dy + cropTop + offset[1] / scale))
                                    it.setLocalMatrix(mat)
                                }
                                shader = sh
                            } else {
                                color = doubleStrokeColor
                            }
                            colorFilter = cmFilter
                        }
                        canvas.save()
                        canvas.translate(dx + cropLeft + offset[0] / scale, dy + cropTop + offset[1] / scale)
                        canvas.scale(1f / scale, 1f / scale)
                        canvas.drawBitmap(alphaBmp, 0f, 0f, sPaint)
                        canvas.restore()
                        alphaBmp.recycle()
                    }
                }

                // 1st stroke
                if (strokeWidth > 0f) {
                    val strokeRadius = strokeWidth * scale
                    val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        maskFilter = BlurMaskFilter(strokeRadius, BlurMaskFilter.Blur.NORMAL)
                    }
                    val offset = IntArray(2)
                    val alphaBmp = if (baseAlpha != null && !baseAlpha.isRecycled) baseAlpha.extractAlpha(blurPaint, offset) else contentBmp.extractAlpha(blurPaint, offset)
                    if (alphaBmp != null && !alphaBmp.isRecycled) {
                        val sPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            isFilterBitmap = true
                            if (isGradient && isGradientStroke1) {
                                color = Color.WHITE
                                val sh = getGradientShader(w, h)
                                sh?.let {
                                    val mat = Matrix()
                                    mat.setTranslate(-(dx + cropLeft + offset[0] / scale), -(dy + cropTop + offset[1] / scale))
                                    it.setLocalMatrix(mat)
                                }
                                shader = sh
                            } else {
                                color = strokeColor
                            }
                            colorFilter = cmFilter
                        }
                        canvas.save()
                        canvas.translate(dx + cropLeft + offset[0] / scale, dy + cropTop + offset[1] / scale)
                        canvas.scale(1f / scale, 1f / scale)
                        canvas.drawBitmap(alphaBmp, 0f, 0f, sPaint)
                        canvas.restore()
                        alphaBmp.recycle()
                    }
                }

                // Punch hole
                val erasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    isFilterBitmap = true
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                }
                canvas.save()
                canvas.translate(dx + cropLeft, dy + cropTop)
                canvas.scale(1f / scale, 1f / scale)
                canvas.drawBitmap(contentBmp, 0f, 0f, erasePaint)
                canvas.restore()
                canvas.restoreToCount(holeLayerId)
            }

            if (baseAlpha != null && !baseAlpha.isRecycled) {
                baseAlpha.recycle()
            }

            // Draw base content
            canvas.save()
            canvas.translate(dx + cropLeft, dy + cropTop)
            canvas.scale(1f / scale, 1f / scale)
            if (isGradient && isGradientText) {
                val gradShader = getGradientShader(w, h)
                if (gradShader != null) {
                    val mat = Matrix()
                    mat.setTranslate(-(dx + cropLeft), -(dy + cropTop))
                    gradShader.setLocalMatrix(mat)
                    val saveCount = canvas.saveLayer(0f, 0f, contentBmp.width.toFloat(), contentBmp.height.toFloat(), layerPaint)
                    canvas.drawBitmap(contentBmp, 0f, 0f, null)
                    val gPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = gradShader
                        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
                    }
                    canvas.drawRect(0f, 0f, contentBmp.width.toFloat(), contentBmp.height.toFloat(), gPaint)
                    canvas.restoreToCount(saveCount)
                } else {
                    canvas.drawBitmap(contentBmp, 0f, 0f, layerPaint)
                }
            } else {
                canvas.drawBitmap(contentBmp, 0f, 0f, layerPaint)
            }
            canvas.restore()

            contentBmp.recycle()
        } else if (eraseMask != null || activeErasePath != null) {
            // Draw to a temp layer to apply non-destructive erase masking
            val saveCount = canvas.saveLayer(dx, dy, dx + w, dy + h, layerPaint)
            drawBaseContentWithGradient(canvas, dx, dy, Paint(Paint.ANTI_ALIAS_FLAG), w, h)

            val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            }
            if (eraseMask != null) {
                canvas.drawBitmap(eraseMask!!, dx, dy, maskPaint)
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
                    if (activeEraseHardness < 1f) {
                        val radius = activeEraseSize * (1f - activeEraseHardness) * 0.5f
                        if (radius > 0.1f) {
                            maskFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL)
                        }
                    }
                }
                canvas.drawPath(activeErasePath!!, p)
            }
            canvas.restoreToCount(saveCount)
        } else {
            drawBaseContentWithGradient(canvas, dx, dy, layerPaint, w, h)
        }

        canvas.restore()
    }

    private fun drawBaseContentWithGradient(canvas: Canvas, dx: Float, dy: Float, layerPaint: Paint, w: Float, h: Float) {
        if (isGradient && isGradientText) {
            val gradShader = getGradientShader(w, h)
            if (gradShader != null) {
                val saveCount = canvas.saveLayer(dx, dy, dx + w, dy + h, layerPaint)
                drawTiles(canvas, dx, dy, Paint(Paint.ANTI_ALIAS_FLAG))
                val gPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = gradShader
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
                }
                canvas.drawRect(dx, dy, dx + w, dy + h, gPaint)
                canvas.restoreToCount(saveCount)
                return
            }
        }
        drawTiles(canvas, dx, dy, layerPaint)
    }

    fun getGradientShader(w: Float, h: Float): Shader? {
        if (!isGradient) return null
        val avgColor = com.astral.typer.utils.GradationHelper.getAverageColor(hasMiddleColor, gradientStartColor, gradientMiddleColor, gradientEndColor)
        val adjustedStartColor = com.astral.typer.utils.GradationHelper.applyStrength(gradientStartColor, gradientStrength, avgColor)
        val adjustedMidColor = if (hasMiddleColor) com.astral.typer.utils.GradationHelper.applyStrength(gradientMiddleColor, gradientStrength, avgColor) else gradientMiddleColor
        val adjustedEndColor = com.astral.typer.utils.GradationHelper.applyStrength(gradientEndColor, gradientStrength, avgColor)
        val bounds = getContentBounds()
        return createGradient(w, h, gradientAngle, adjustedStartColor, adjustedEndColor, hasMiddleColor, adjustedMidColor, gradientStartPos, gradientMiddlePos, gradientEndPos, bounds)
    }

    private fun createGradient(
        w: Float, h: Float, angle: Int, startColor: Int, endColor: Int, hasMid: Boolean = false, midColor: Int = 0,
        startPos: Float = 0f, midPos: Float = 0.5f, endPos: Float = 1f, bounds: RectF? = null
    ): Shader {
        val dx = -w / 2f
        val dy = -h / 2f

        val (cx, cy, halfW, halfH) = if (bounds != null) {
            val left = dx + bounds.left
            val top = dy + bounds.top
            val right = dx + bounds.right
            val bottom = dy + bounds.bottom
            val cX = (left + right) / 2f
            val cY = (top + bottom) / 2f
            val hW = ((right - left) / 2f).coerceAtLeast(1f)
            val hH = ((bottom - top) / 2f).coerceAtLeast(1f)
            listOf(cX, cY, hW, hH)
        } else {
            listOf(0f, 0f, w / 2f, h / 2f)
        }

        val angleRad = Math.toRadians(angle.toDouble())
        val cos = Math.cos(angleRad).toFloat()
        val sin = Math.sin(angleRad).toFloat()
        val corners = listOf(Pair(-halfW, -halfH), Pair(halfW, -halfH), Pair(-halfW, halfH), Pair(halfW, halfH))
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

    private fun drawTiles(canvas: Canvas, offsetX: Float, offsetY: Float, paint: Paint) {
        for ((key, tile) in tiles) {
            if (!tile.bitmap.isRecycled) {
                val tileLeft = offsetX + key.first * TILE_SIZE
                val tileTop = offsetY + key.second * TILE_SIZE
                canvas.drawBitmap(tile.bitmap, tileLeft, tileTop, paint)
            }
        }
    }

    // Touch Stroke Processing
    var strokeHasMoved = false
    var isDrawingStroke = false

    fun startStroke(x: Float, y: Float, pressure: Float = 0.5f) {
        isDrawingStroke = true
        lastX = x
        lastY = y
        strokeHasMoved = false
        lastEventTime = System.currentTimeMillis()

        if (!isReapplying) {
            clearLastStrokeSnapshots()
            lastStrokePoints.add(StrokePoint(x, y, pressure.coerceIn(0f, 1f)))
        }

        // Reset state variables
        skip = 0f
        skipLastX = 0f
        skipLastY = 0f
        skippedDtime = 0f
        randomInput = (Math.random()).toFloat()

        for (i in 0 until STATES_COUNT) {
            states[i] = 0f
        }
        states[STATE_FLIP] = -1f

        // Reset smudge buckets
        smudgeBuckets.fill(0f)

        states[STATE_X] = x
        states[STATE_Y] = y
        states[STATE_PRESSURE] = pressure.coerceIn(0.1f, 1f)

        states[STATE_ACTUAL_X] = x
        states[STATE_ACTUAL_Y] = y
        states[STATE_STROKE] = 1.0f
        states[STATE_VIEWZOOM] = 1.0f

        val context = try { com.astral.typer.TyperApplication.instance } catch (e: Throwable) { null }
        val preset = activePreset ?: (context?.let { getPreset(it) }) ?: return
        calculateSpeedMappings(preset)

        // Evaluate default base values for spacing
        states[STATE_DABS_PER_BASIC_RADIUS] = getBaseValue(preset, "dabs_per_basic_radius")
        states[STATE_DABS_PER_ACTUAL_RADIUS] = getBaseValue(preset, "dabs_per_actual_radius")
        states[STATE_DABS_PER_SECOND] = getBaseValue(preset, "dabs_per_second")

        settingsValue.clear()
        // Initialize settingsValue with base values so first state updates have previous values
        val allSettingNames = listOf(
            "opaque", "opaque_multiply", "opaque_linearize", "radius_logarithmic", "hardness", "softness",
            "anti_aliasing", "dabs_per_basic_radius", "dabs_per_actual_radius", "dabs_per_second",
            "gridmap_scale", "gridmap_scale_x", "gridmap_scale_y", "radius_by_random", "speed1_slowness",
            "speed2_slowness", "speed1_gamma", "speed2_gamma", "offset_by_random", "offset_y", "offset_x",
            "offset_angle", "offset_angle_asc", "offset_angle_view", "offset_angle_2", "offset_angle_2_asc",
            "offset_angle_2_view", "offset_angle_adj", "offset_multiplier", "offset_by_speed",
            "offset_by_speed_slowness", "slow_tracking", "slow_tracking_per_dab", "tracking_noise",
            "color_h", "color_s", "color_v", "restore_color", "change_color_h", "change_color_l",
            "change_color_hsl_s", "change_color_v", "change_color_hsv_s", "smudge", "paint_mode",
            "smudge_transparency", "smudge_length", "smudge_length_log", "smudge_bucket", "smudge_radius_log",
            "eraser", "stroke_threshold", "stroke_duration_logarithmic", "stroke_holdtime", "custom_input",
            "custom_input_slowness", "elliptical_dab_ratio", "elliptical_dab_angle", "direction_filter",
            "lock_alpha", "colorize", "posterize", "posterize_num", "snap_to_pixel", "pressure_gain_log"
        )
        for (name in allSettingNames) {
            settingsValue[name] = getBaseValue(preset, name)
        }
    }

    private fun getBrushScale(preset: com.astral.typer.utils.MyPaintBrushHelper.BrushPreset): Float {
        return (brushSize / 20.0f).coerceAtLeast(0.05f)
    }

    private fun calculateSpeedMappings(preset: com.astral.typer.utils.MyPaintBrushHelper.BrushPreset) {
        for (i in 0 until 2) {
            val gammaLog = if (i == 0) getBaseValue(preset, "speed1_gamma") else getBaseValue(preset, "speed2_gamma")
            val gamma = Math.exp(gammaLog.toDouble()).toFloat()
            val fix1_x = 45f
            val fix1_y = 0.5f
            val fix2_x = 45f
            val fix2_dy = 0.015f

            val c1 = Math.log((fix1_x + gamma).toDouble()).toFloat()
            val m = fix2_dy * (fix2_x + gamma)
            val q = fix1_y - m * c1

            speedMappingGamma[i] = gamma
            speedMappingM[i] = m
            speedMappingQ[i] = q
        }
    }

    private fun countDabsTo(x: Float, y: Float, dt: Float, preset: com.astral.typer.utils.MyPaintBrushHelper.BrushPreset): Float {
        val baseRadiusLog = getBaseValue(preset, "radius_logarithmic")
        val baseRadius = (Math.exp(baseRadiusLog.toDouble()).toFloat() * getBrushScale(preset)).coerceIn(0.2f, 1000f)

        if (states[STATE_ACTUAL_RADIUS] == 0f) {
            states[STATE_ACTUAL_RADIUS] = baseRadius
        }

        val dx = x - states[STATE_X]
        val dy = y - states[STATE_Y]

        val dist = if (states[STATE_ACTUAL_ELLIPTICAL_DAB_RATIO] > 1f) {
            val angleRad = Math.toRadians(states[STATE_ACTUAL_ELLIPTICAL_DAB_ANGLE].toDouble()).toFloat()
            val cs = Math.cos(angleRad.toDouble()).toFloat()
            val sn = Math.sin(angleRad.toDouble()).toFloat()
            val yyr = (dy * cs - dx * sn) * states[STATE_ACTUAL_ELLIPTICAL_DAB_RATIO]
            val xxr = dy * sn + dx * cs
            Math.hypot(yyr.toDouble(), xxr.toDouble()).toFloat()
        } else {
            Math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
        }

        val res1 = dist / states[STATE_ACTUAL_RADIUS] * states[STATE_DABS_PER_ACTUAL_RADIUS]
        val res2 = dist / baseRadius * states[STATE_DABS_PER_BASIC_RADIUS]
        val res3 = dt * states[STATE_DABS_PER_SECOND]
        var res4 = res1 + res2 + res3
        if (res4.isNaN() || res4 < 0f) {
            res4 = 0f
        }
        val minDabs = if (dist > 0.5f) (dist / (states[STATE_ACTUAL_RADIUS] * 0.4f).coerceAtLeast(1.0f)) else 0f
        return kotlin.math.max(res4, minDabs)
    }

    fun continueStroke(x: Float, y: Float, pressure: Float = 1.0f) {
        val now = System.currentTimeMillis()
        val dtime = if (lastEventTime == 0L) 0.016f else ((now - lastEventTime) / 1000f).coerceIn(0.001f, 1.0f)
        lastEventTime = now

        val press = pressure.coerceIn(0f, 1f)
        if (!isReapplying) {
            lastStrokePoints.add(StrokePoint(x, y, press))
        }

        val context = TyperApplication.instance ?: return
        val preset = getPreset(context)

        // Calculate slow tracking factor
        val slowTracking = getBaseValue(preset, "slow_tracking")
        val trackingFactor = if (slowTracking > 0f) {
            (1f - Math.exp((-100f * dtime / slowTracking).toDouble()).toFloat()).coerceIn(0.1f, 1f)
        } else {
            1f
        }

        val targetX = lastX + (x - lastX) * trackingFactor
        val targetY = lastY + (y - lastY) * trackingFactor

        val dx = targetX - lastX
        val dy = targetY - lastY
        val distance = Math.hypot(dx.toDouble(), dy.toDouble()).toFloat()

        if (distance > 2f) {
            strokeHasMoved = true
        }

        // Skip input length if requested (for stable tracking noise)
        var actualX = targetX
        var actualY = targetY
        var actualDtime = dtime

        val trackingNoise = getBaseValue(preset, "tracking_noise")
        if (trackingNoise != 0f) {
            val baseRadiusLog = getBaseValue(preset, "radius_logarithmic")
            val baseRadius = Math.exp(baseRadiusLog.toDouble()).toFloat()
            val noise = baseRadius * trackingNoise

            if (noise > 0.001f) {
                if (skip > 0.001f) {
                    val dist = Math.hypot((skipLastX - actualX).toDouble(), (skipLastY - actualY).toDouble()).toFloat()
                    skipLastX = actualX
                    skipLastY = actualY
                    skippedDtime += actualDtime
                    skip -= dist
                    actualDtime = skippedDtime

                    if (skip > 0.001f && !(actualDtime > 5f)) {
                        lastX = actualX
                        lastY = actualY
                        return
                    }

                    skip = 0f
                    skipLastX = 0f
                    skipLastY = 0f
                    skippedDtime = 0f
                }

                // we need to skip some length of input to make tracking noise independent from input frequency
                skip = 0.5f * noise
                skipLastX = actualX
                skipLastY = actualY

                // add noise
                actualX += noise * randGauss()
                actualY += noise * randGauss()
            }
        }

        var dtimeLeft = actualDtime
        var dabsTodo = countDabsTo(actualX, actualY, dtimeLeft, preset)
        var dabsMoved = states[STATE_PARTIAL_DABS]

        var totalDabsTodo = dabsTodo

        val currPressure = press

        var iterations = 0
        while (dabsMoved + totalDabsTodo >= 1.0f) {
            iterations++
            if (iterations > 500) {
                android.util.Log.w("BrushLayer", "Safeguard: broke from loop to prevent excessive rendering dabs ($iterations dabs)")
                break
            }
            val stepDdab: Float
            val frac: Float
            if (dabsMoved > 0f) {
                stepDdab = 1.0f - dabsMoved
                dabsMoved = 0f
            } else {
                stepDdab = 1.0f
            }
            frac = if (totalDabsTodo > 0f) stepDdab / totalDabsTodo else 1.0f

            val stepDx = frac * (actualX - states[STATE_X])
            val stepDy = frac * (actualY - states[STATE_Y])
            val stepDpressure = frac * (currPressure - states[STATE_PRESSURE])
            val stepDtime = frac * dtimeLeft

            updateStatesAndSettingValues(
                preset = preset,
                stepDdab = stepDdab,
                stepDx = stepDx,
                stepDy = stepDy,
                stepDpressure = stepDpressure,
                stepDeclination = 0f,
                stepAscension = 0f,
                stepDtime = stepDtime,
                stepViewzoom = 1f,
                stepViewrotation = 0f,
                stepDeclinationx = 0f,
                stepDeclinationy = 0f,
                stepBarrelRotation = 0f
            )

            states[STATE_FLIP] *= -1f
            prepareAndDrawDab(preset)

            randomInput = Math.random().toFloat()

            lastX = states[STATE_X]
            lastY = states[STATE_Y]
            dtimeLeft -= stepDtime

            totalDabsTodo = countDabsTo(actualX, actualY, dtimeLeft, preset)
        }

        val stepDdab = totalDabsTodo
        val stepDx = actualX - states[STATE_X]
        val stepDy = actualY - states[STATE_Y]
        val stepDpressure = currPressure - states[STATE_PRESSURE]
        val stepDtime = dtimeLeft

        updateStatesAndSettingValues(
            preset = preset,
            stepDdab = stepDdab,
            stepDx = stepDx,
            stepDy = stepDy,
            stepDpressure = stepDpressure,
            stepDeclination = 0f,
            stepAscension = 0f,
            stepDtime = stepDtime,
            stepViewzoom = 1f,
            stepViewrotation = 0f,
            stepDeclinationx = 0f,
            stepDeclinationy = 0f,
            stepBarrelRotation = 0f
        )

        lastX = actualX
        lastY = actualY

        states[STATE_PARTIAL_DABS] = dabsMoved + totalDabsTodo
    }

    fun endStroke() {
        try {
            if (isDrawingStroke) {
                val context = try { com.astral.typer.TyperApplication.instance } catch (e: Throwable) { null }
                val preset = activePreset ?: (context?.let { getPreset(it) })
                if (preset != null) {
                    val remainingDist = Math.hypot((lastX - states[STATE_ACTUAL_X]).toDouble(), (lastY - states[STATE_ACTUAL_Y]).toDouble()).toFloat()
                    if (remainingDist > 0.5f) {
                        continueStroke(lastX, lastY, states[STATE_PRESSURE])
                    }
                    if (!strokeHasMoved) {
                        val stepDpress = (1f - states[STATE_PRESSURE]).coerceAtLeast(0f)
                        updateStatesAndSettingValues(
                            preset = preset,
                            stepDdab = 0f,
                            stepDx = 0f,
                            stepDy = 0f,
                            stepDpressure = stepDpress,
                            stepDeclination = 0f,
                            stepAscension = 0f,
                            stepDtime = 0.016f,
                            stepViewzoom = 1f,
                            stepViewrotation = 0f,
                            stepDeclinationx = 0f,
                            stepDeclinationy = 0f,
                            stepBarrelRotation = 0f
                        )
                        prepareAndDrawDab(preset)
                    }
                }
            }

            if (!isReapplying && brushCorrection > 0 && lastStrokePoints.size > 2) {
                reapplyLastStrokeWithCorrection(brushCorrection)
            }
        } finally {
            isDrawingStroke = false
        }
    }

    fun reapplyLastStrokeWithCorrection(level: Int) {
        if (isReapplying || lastStrokePoints.size < 2 || preStrokeTileSnapshots.isEmpty()) return
        isReapplying = true
        val strokePointsCopy = lastStrokePoints.toList()
        val snapshotsCopy = HashMap(preStrokeTileSnapshots)

        try {
            // Restore pre-stroke tile state
            for ((key, snapshot) in snapshotsCopy) {
                val tile = tiles[key]
                if (tile != null && !tile.bitmap.isRecycled) {
                    val c = tile.canvas
                    try {
                        tile.bitmap.eraseColor(Color.TRANSPARENT)
                        if (!(snapshot.width == 1 && snapshot.height == 1 && snapshot.getPixel(0, 0) == 0)) {
                            c.drawBitmap(snapshot, 0f, 0f, null)
                        }
                    } catch (e: Throwable) {
                        // Ignore JVM mock bitmap drawing errors in unit tests
                    }
                }
            }
            invalidateContentBounds()

            val pointsToRender = if (level <= 0) {
                strokePointsCopy
            } else {
                smoothStrokePoints(strokePointsCopy, level)
            }
            renderStrokeFromPoints(pointsToRender)

            lastStrokePoints.clear()
            lastStrokePoints.addAll(strokePointsCopy)
            preStrokeTileSnapshots.clear()
            preStrokeTileSnapshots.putAll(snapshotsCopy)
        } finally {
            isReapplying = false
        }
    }

    private fun smoothStrokePoints(pts: List<StrokePoint>, passes: Int): List<StrokePoint> {
        if (pts.size <= 2) return pts
        var current = pts.toList()
        val numPasses = (passes * 2).coerceIn(1, 20)
        for (pass in 0 until numPasses) {
            val next = ArrayList<StrokePoint>(current.size)
            next.add(current.first())
            for (i in 1 until current.size - 1) {
                val pPrev = current[i - 1]
                val pCurr = current[i]
                val pNext = current[i + 1]

                val sx = 0.25f * pPrev.x + 0.5f * pCurr.x + 0.25f * pNext.x
                val sy = 0.25f * pPrev.y + 0.5f * pCurr.y + 0.25f * pNext.y
                val sp = 0.25f * pPrev.pressure + 0.5f * pCurr.pressure + 0.25f * pNext.pressure

                next.add(StrokePoint(sx, sy, sp))
            }
            next.add(current.last())
            current = next
        }
        return current
    }

    private fun renderStrokeFromPoints(pts: List<StrokePoint>) {
        if (pts.isEmpty()) return
        val wasDrawing = isDrawingStroke
        isDrawingStroke = true
        try {
            val p0 = pts.first()
            startStroke(p0.x, p0.y, p0.pressure)
            for (i in 1 until pts.size) {
                val pt = pts[i]
                continueStroke(pt.x, pt.y, pt.pressure)
            }
        } finally {
            isDrawingStroke = wasDrawing
        }
    }

    fun cancelStroke() {
        isDrawingStroke = false
        strokeHasMoved = false
    }

    private fun updateStatesAndSettingValues(
        preset: com.astral.typer.utils.MyPaintBrushHelper.BrushPreset,
        stepDdab: Float,
        stepDx: Float,
        stepDy: Float,
        stepDpressure: Float,
        stepDeclination: Float,
        stepAscension: Float,
        stepDtime: Float,
        stepViewzoom: Float,
        stepViewrotation: Float,
        stepDeclinationx: Float,
        stepDeclinationy: Float,
        stepBarrelRotation: Float
    ) {
        var safeStepDtime = stepDtime
        if (safeStepDtime < 0f) {
            safeStepDtime = 0.001f
        } else if (safeStepDtime == 0f) {
            safeStepDtime = 0.001f
        }

        states[STATE_X] += stepDx
        states[STATE_Y] += stepDy
        states[STATE_PRESSURE] = (states[STATE_PRESSURE] + stepDpressure).coerceIn(0f, 1f)

        states[STATE_DECLINATION] += stepDeclination
        states[STATE_ASCENSION] += stepAscension
        states[STATE_DECLINATIONX] += stepDeclinationx
        states[STATE_DECLINATIONY] += stepDeclinationy

        states[STATE_VIEWZOOM] = stepViewzoom
        val viewrotation = modArith(Math.toDegrees(stepViewrotation.toDouble()).toFloat() + 180f, 360f) - 180f
        states[STATE_VIEWROTATION] = viewrotation

        // Gridmap state update
        val xVal = states[STATE_ACTUAL_X]
        val yVal = states[STATE_ACTUAL_Y]
        val scale = Math.exp((settingsValue["gridmap_scale"] ?: 0f).toDouble()).toFloat()
        val scaleX = settingsValue["gridmap_scale_x"] ?: 1f
        val scaleY = settingsValue["gridmap_scale_y"] ?: 1f
        val scaledSize = scale * 256f
        states[STATE_GRIDMAP_X] = modArith(Math.abs(xVal * scaleX), scaledSize) / scaledSize * 256f
        states[STATE_GRIDMAP_Y] = modArith(Math.abs(yVal * scaleY), scaledSize) / scaledSize * 256f
        if (xVal < 0f) {
            states[STATE_GRIDMAP_X] = 256f - states[STATE_GRIDMAP_X]
        }
        if (yVal < 0f) {
            states[STATE_GRIDMAP_Y] = 256f - states[STATE_GRIDMAP_Y]
        }

        val baseRadiusLog = getBaseValue(preset, "radius_logarithmic")
        val baseRadius = Math.exp(baseRadiusLog.toDouble()).toFloat().coerceIn(0.2f, 1000f)
        states[STATE_BARREL_ROTATION] += stepBarrelRotation

        val pressure = states[STATE_PRESSURE]

        val lim = 0.0001f
        val threshold = getBaseValue(preset, "stroke_threshold")
        val started = states[STATE_STROKE_STARTED]
        if (started == 0f && pressure > threshold + lim) {
            states[STATE_STROKE_STARTED] = 1f
            states[STATE_STROKE] = 0f
        } else if (started != 0f && pressure <= threshold * 0.9f + lim) {
            states[STATE_STROKE_STARTED] = 0f
        }

        val normDx = stepDx / safeStepDtime * states[STATE_VIEWZOOM]
        val normDy = stepDy / safeStepDtime * states[STATE_VIEWZOOM]
        val normSpeed = Math.hypot(normDx.toDouble(), normDy.toDouble()).toFloat()
        val normDist = Math.hypot(
            (stepDx / safeStepDtime / baseRadius).toDouble(),
            (stepDy / safeStepDtime / baseRadius).toDouble()
        ).toFloat() * safeStepDtime

        val speed1Val = (Math.log((speedMappingGamma[0] + states[STATE_NORM_SPEED1_SLOW]).toDouble()).toFloat() * speedMappingM[0] + speedMappingQ[0])
        val speed2Val = (Math.log((speedMappingGamma[1] + states[STATE_NORM_SPEED2_SLOW]).toDouble()).toFloat() * speedMappingM[1] + speedMappingQ[1])

        val dirAngle = Math.atan2(states[STATE_DIRECTION_DY].toDouble(), states[STATE_DIRECTION_DX].toDouble()).toFloat()
        val directionInput = modArith(Math.toDegrees(dirAngle.toDouble()).toFloat() + viewrotation + 180f, 180f)

        val dirAngle360 = Math.atan2(states[STATE_DIRECTION_ANGLE_DY].toDouble(), states[STATE_DIRECTION_ANGLE_DX].toDouble()).toFloat()
        val directionAngleInput = (Math.toDegrees(dirAngle360.toDouble()).toFloat() + viewrotation + 360f) % 360f

        val ascensionInput = modArith(states[STATE_ASCENSION] + viewrotation + 180f, 360f) - 180f

        val viewzoomInput = baseRadiusLog - Math.log((baseRadius / states[STATE_VIEWZOOM]).toDouble()).toFloat()
        val attackAngleInput = smallestAngularDifference(states[STATE_ASCENSION], modArith(Math.toDegrees(dirAngle360.toDouble()).toFloat() + 90f, 360f))

        val currentInputs = mapOf(
            "pressure" to pressure * Math.exp(getBaseValue(preset, "pressure_gain_log").toDouble()).toFloat(),
            "random" to randomInput,
            "stroke" to Math.min(states[STATE_STROKE], 1.0f),
            "direction" to directionInput,
            "tilt_declination" to states[STATE_DECLINATION],
            "tilt_ascension" to ascensionInput,
            "speed1" to speed1Val,
            "speed2" to speed2Val,
            "custom" to states[STATE_CUSTOM_INPUT],
            "direction_angle" to directionAngleInput,
            "attack_angle" to attackAngleInput,
            "tilt_declinationx" to states[STATE_DECLINATIONX],
            "tilt_declinationy" to states[STATE_DECLINATIONY],
            "gridmap_x" to states[STATE_GRIDMAP_X].coerceIn(0f, 256.0f),
            "gridmap_y" to states[STATE_GRIDMAP_Y].coerceIn(0f, 256.0f),
            "viewzoom" to viewzoomInput,
            "brush_radius" to baseRadiusLog,
            "barrel_rotation" to modArith(states[STATE_BARREL_ROTATION], 360f)
        )

        for (key in preset.settings.keys) {
            settingsValue[key] = preset.getSettingValue(key, currentInputs)
        }
        val allSettingNames = listOf(
            "opaque", "opaque_multiply", "opaque_linearize", "radius_logarithmic", "hardness", "softness",
            "anti_aliasing", "dabs_per_basic_radius", "dabs_per_actual_radius", "dabs_per_second",
            "gridmap_scale", "gridmap_scale_x", "gridmap_scale_y", "radius_by_random", "speed1_slowness",
            "speed2_slowness", "speed1_gamma", "speed2_gamma", "offset_by_random", "offset_y", "offset_x",
            "offset_angle", "offset_angle_asc", "offset_angle_view", "offset_angle_2", "offset_angle_2_asc",
            "offset_angle_2_view", "offset_angle_adj", "offset_multiplier", "offset_by_speed",
            "offset_by_speed_slowness", "slow_tracking", "slow_tracking_per_dab", "tracking_noise",
            "color_h", "color_s", "color_v", "restore_color", "change_color_h", "change_color_l",
            "change_color_hsl_s", "change_color_v", "change_color_hsv_s", "smudge", "paint_mode",
            "smudge_transparency", "smudge_length", "smudge_length_log", "smudge_bucket", "smudge_radius_log",
            "eraser", "stroke_threshold", "stroke_duration_logarithmic", "stroke_holdtime", "custom_input",
            "custom_input_slowness", "elliptical_dab_ratio", "elliptical_dab_angle", "direction_filter",
            "lock_alpha", "colorize", "posterize", "posterize_num", "snap_to_pixel", "pressure_gain_log"
        )
        for (name in allSettingNames) {
            if (!settingsValue.containsKey(name)) {
                settingsValue[name] = getBaseValue(preset, name)
            }
        }

        states[STATE_DABS_PER_BASIC_RADIUS] = settingsValue["dabs_per_basic_radius"] ?: 0f
        states[STATE_DABS_PER_ACTUAL_RADIUS] = settingsValue["dabs_per_actual_radius"] ?: 4f
        states[STATE_DABS_PER_SECOND] = settingsValue["dabs_per_second"] ?: 0f

        val facX = 1f - expDecay(settingsValue["slow_tracking_per_dab"] ?: 0f, stepDdab)
        states[STATE_ACTUAL_X] += (states[STATE_X] - states[STATE_ACTUAL_X]) * facX
        states[STATE_ACTUAL_Y] += (states[STATE_Y] - states[STATE_ACTUAL_Y]) * facX

        val fac1 = 1f - expDecay(settingsValue["speed1_slowness"] ?: 0.04f, safeStepDtime)
        states[STATE_NORM_SPEED1_SLOW] += (normSpeed - states[STATE_NORM_SPEED1_SLOW]) * fac1
        val fac2 = 1f - expDecay(settingsValue["speed2_slowness"] ?: 0.8f, safeStepDtime)
        states[STATE_NORM_SPEED2_SLOW] += (normSpeed - states[STATE_NORM_SPEED2_SLOW]) * fac2

        var timeConstant = Math.exp(((settingsValue["offset_by_speed_slowness"] ?: 1f) * 0.01f).toDouble()).toFloat() - 1f
        if (timeConstant < 0.002f) {
            timeConstant = 0.002f
        }
        val facSpeedSlow = 1f - expDecay(timeConstant, safeStepDtime)
        states[STATE_NORM_DX_SLOW] += (normDx - states[STATE_NORM_DX_SLOW]) * facSpeedSlow
        states[STATE_NORM_DY_SLOW] += (normDy - states[STATE_NORM_DY_SLOW]) * facSpeedSlow

        // orientation
        var dxOrient = stepDx * states[STATE_VIEWZOOM]
        var dyOrient = stepDy * states[STATE_VIEWZOOM]
        val stepInDabtime = Math.hypot(dxOrient.toDouble(), dyOrient.toDouble()).toFloat()
        val directionFilterVal = settingsValue["direction_filter"] ?: 2f
        val facDir = 1f - expDecay(Math.exp(directionFilterVal * 0.5).toFloat() - 1f, stepInDabtime)

        val dxOld = states[STATE_DIRECTION_DX]
        val dyOld = states[STATE_DIRECTION_DY]

        states[STATE_DIRECTION_ANGLE_DX] += (dxOrient - states[STATE_DIRECTION_ANGLE_DX]) * facDir
        states[STATE_DIRECTION_ANGLE_DY] += (dyOrient - states[STATE_DIRECTION_ANGLE_DY]) * facDir

        if ((dxOld - dxOrient) * (dxOld - dxOrient) + (dyOld - dyOrient) * (dyOld - dyOrient) >
            (dxOld + dxOrient) * (dxOld + dxOrient) + (dyOld + dyOrient) * (dyOld + dyOrient)
        ) {
            dxOrient = -dxOrient
            dyOrient = -dyOrient
        }
        states[STATE_DIRECTION_DX] += (dxOrient - states[STATE_DIRECTION_DX]) * facDir
        states[STATE_DIRECTION_DY] += (dyOrient - states[STATE_DIRECTION_DY]) * facDir

        val facCustom = 1f - expDecay(settingsValue["custom_input_slowness"] ?: 0f, 0.1f)
        states[STATE_CUSTOM_INPUT] += ((settingsValue["custom_input"] ?: 0f) - states[STATE_CUSTOM_INPUT]) * facCustom

        val frequency = Math.exp(-(settingsValue["stroke_duration_logarithmic"] ?: 4f).toDouble()).toFloat()
        val stroke = (states[STATE_STROKE] + normDist * frequency).coerceAtLeast(0f)
        val wrap = 1f + (settingsValue["stroke_holdtime"] ?: 0f).coerceAtLeast(0f)
        if (stroke >= wrap && wrap > 10.9f) {
            states[STATE_STROKE] = 1.0f
        } else if (stroke >= wrap) {
            states[STATE_STROKE] = stroke % wrap
        } else {
            states[STATE_STROKE] = stroke
        }

        val radiusLog = settingsValue["radius_logarithmic"] ?: 0.5f
        states[STATE_ACTUAL_RADIUS] = (Math.exp(radiusLog.toDouble()).toFloat() * getBrushScale(preset)).coerceIn(0.2f, 1000f)

        states[STATE_ACTUAL_ELLIPTICAL_DAB_RATIO] = settingsValue["elliptical_dab_ratio"] ?: 1f
        states[STATE_ACTUAL_ELLIPTICAL_DAB_ANGLE] = modArith((settingsValue["elliptical_dab_angle"] ?: 90f) - viewrotation + 180f, 180f) - 180f
    }

    private fun getSmudgeBucketOffset(preset: com.astral.typer.utils.MyPaintBrushHelper.BrushPreset, inputValues: Map<String, Float>): Int {
        if (!preset.settings.containsKey("smudge_bucket")) {
            return -1
        }
        val smudgeBucketValue = preset.getSettingValue("smudge_bucket", inputValues)
        val bucketIndex = Math.round(smudgeBucketValue).coerceIn(0, 255)
        return bucketIndex * 9
    }

    private fun getBucketVal(offset: Int, field: Int): Float {
        return if (offset < 0) {
            states[STATE_SMUDGE_RA + field]
        } else {
            smudgeBuckets[offset + field]
        }
    }

    private fun setBucketVal(offset: Int, field: Int, value: Float) {
        if (offset < 0) {
            states[STATE_SMUDGE_RA + field] = value
        } else {
            smudgeBuckets[offset + field] = value
        }
    }

    private fun prepareAndDrawDab(preset: com.astral.typer.utils.MyPaintBrushHelper.BrushPreset): Boolean {
        val opaqueFac = settingsValue["opaque_multiply"] ?: 0.0f
        var opaque = (settingsValue["opaque"] ?: 1.0f).coerceAtLeast(0.0f)
        if (opaqueFac > 0f) {
            opaque = (opaque + (1.0f - opaque) * opaqueFac).coerceIn(0.0f, 1.0f)
        } else if (opaqueFac < 0f) {
            opaque = (opaque * (1.0f + opaqueFac)).coerceIn(0.0f, 1.0f)
        }

        val opaqueLinearize = getBaseValue(preset, "opaque_linearize")
        if (opaqueLinearize != 0f) {
            var dabsPerPixel = (states[STATE_DABS_PER_ACTUAL_RADIUS] + states[STATE_DABS_PER_BASIC_RADIUS]) * 2.0f
            if (dabsPerPixel < 1.0f) dabsPerPixel = 1.0f
            dabsPerPixel = 1.0f + opaqueLinearize * (dabsPerPixel - 1.0f)

            val beta = 1.0f - opaque
            val betaDab = Math.pow(beta.toDouble(), (1.0f / dabsPerPixel).toDouble()).toFloat()
            opaque = 1.0f - betaDab
        }

        var x = states[STATE_ACTUAL_X]
        var y = states[STATE_ACTUAL_Y]

        val baseRadiusLog = getBaseValue(preset, "radius_logarithmic")
        val baseRadius = Math.exp(baseRadiusLog.toDouble()).toFloat() * getBrushScale(preset)

        // Directional offsets
        val offs = directionalOffsets(baseRadius, states[STATE_FLIP], settingsValue)
        x += offs.first
        y += offs.second

        val viewZoom = states[STATE_VIEWZOOM]
        val offsetBySpeed = settingsValue["offset_by_speed"] ?: 0f
        if (offsetBySpeed != 0f) {
            x += states[STATE_NORM_DX_SLOW] * offsetBySpeed * 0.1f / viewZoom
            y += states[STATE_NORM_DY_SLOW] * offsetBySpeed * 0.1f / viewZoom
        }

        val offsetByRandom = settingsValue["offset_by_random"] ?: 0f
        if (offsetByRandom != 0f) {
            val amp = offsetByRandom.coerceAtLeast(0f)
            x += randGauss() * amp * baseRadius
            y += randGauss() * amp * baseRadius
        }

        var radius = states[STATE_ACTUAL_RADIUS]
        val radiusByRandom = settingsValue["radius_by_random"] ?: 0f
        if (radiusByRandom != 0f) {
            val noise = randGauss() * radiusByRandom
            val radiusLog = (settingsValue["radius_logarithmic"] ?: baseRadiusLog) + noise
            radius = (Math.exp(radiusLog.toDouble()).toFloat() * getBrushScale(preset)).coerceIn(0.2f, 1000f)
            val alphaCorrection = (states[STATE_ACTUAL_RADIUS] / radius) * (states[STATE_ACTUAL_RADIUS] / radius)
            if (alphaCorrection <= 1f) {
                opaque *= alphaCorrection
            }
        }

        val paintFactor = settingsValue["paint_mode"] ?: 1.0f
        val paintSettingConstant = preset.settings["paint_mode"] == null
        val legacySmudge = paintFactor <= 0f && paintSettingConstant

        // Color calculations
        var rFloat = Color.red(brushColor) / 255f
        var gFloat = Color.green(brushColor) / 255f
        var bFloat = Color.blue(brushColor) / 255f

        if (rFloat == 0f && gFloat == 0f && bFloat == 0f) {
            val presetH = settingsValue["color_h"] ?: getBaseValue(preset, "color_h")
            val presetS = settingsValue["color_s"] ?: getBaseValue(preset, "color_s")
            val presetV = settingsValue["color_v"] ?: getBaseValue(preset, "color_v")
            if (presetS > 0f || presetV > 0f) {
                val rgb = FloatArray(3)
                hsvToRgb(presetH.coerceIn(0f, 1f), presetS.coerceIn(0f, 1f), presetV.coerceIn(0f, 1f), rgb)
                rFloat = rgb[0]
                gFloat = rgb[1]
                bFloat = rgb[2]
            }
        }

        // Smudge
        val smudgeLength = settingsValue["smudge_length"] ?: 0.5f
        val smudgeValue = settingsValue["smudge"] ?: 0f
        val restoreColor = settingsValue["restore_color"] ?: 0f

        val smudgeOffset = getSmudgeBucketOffset(preset, settingsValue)

        if (restoreColor > 0f && smudgeOffset >= 0) {
            val stepDdab = 1.0f
            val restFac = (restoreColor * 0.1f * stepDdab).coerceIn(0f, 1f)
            val curR = getBucketVal(smudgeOffset, BUCKET_SMUDGE_R)
            val curG = getBucketVal(smudgeOffset, BUCKET_SMUDGE_G)
            val curB = getBucketVal(smudgeOffset, BUCKET_SMUDGE_B)
            val curA = getBucketVal(smudgeOffset, BUCKET_SMUDGE_A)

            setBucketVal(smudgeOffset, BUCKET_SMUDGE_R, curR + (rFloat - curR) * restFac)
            setBucketVal(smudgeOffset, BUCKET_SMUDGE_G, curG + (gFloat - curG) * restFac)
            setBucketVal(smudgeOffset, BUCKET_SMUDGE_B, curB + (bFloat - curB) * restFac)
            setBucketVal(smudgeOffset, BUCKET_SMUDGE_A, (curA + (1.0f - curA) * restFac).coerceIn(0f, 1f))
        }

        if (smudgeLength < 1.0f && (smudgeValue != 0f || preset.settings["smudge"] != null)) {
            val px = Math.round(x)
            val py = Math.round(y)

            var sampledR = rFloat
            var sampledG = gFloat
            var sampledB = bFloat
            var sampledA = 0f

            if (px >= 0 && px < canvasWidth && py >= 0 && py < canvasHeight) {
                val sampledColor = getPixel(px, py)
                sampledR = Color.red(sampledColor) / 255f
                sampledG = Color.green(sampledColor) / 255f
                sampledB = Color.blue(sampledColor) / 255f
                sampledA = Color.alpha(sampledColor) / 255f
            }

            var updateFactor = smudgeLength.coerceAtLeast(0.01f)
            val recentness = getBucketVal(smudgeOffset, BUCKET_PREV_COL_RECENTNESS) * updateFactor
            setBucketVal(smudgeOffset, BUCKET_PREV_COL_RECENTNESS, recentness)

            val smudgeLengthLog = settingsValue["smudge_length_log"] ?: 0f
            val margin = 1e-16f
            if (recentness < (Math.min(1.0, Math.pow((0.5f * updateFactor).toDouble(), smudgeLengthLog.toDouble()) + margin)).toFloat()) {
                if (recentness == 0f) {
                    updateFactor = 0f
                }
                setBucketVal(smudgeOffset, BUCKET_PREV_COL_RECENTNESS, 1.0f)

                val smudgeOpLim = settingsValue["smudge_transparency"] ?: 0f
                if ((smudgeOpLim > 0f && sampledA < smudgeOpLim) || (smudgeOpLim < 0f && sampledA > -smudgeOpLim)) {
                    return false
                }

                setBucketVal(smudgeOffset, BUCKET_PREV_COL_R, sampledR)
                setBucketVal(smudgeOffset, BUCKET_PREV_COL_G, sampledG)
                setBucketVal(smudgeOffset, BUCKET_PREV_COL_B, sampledB)
                setBucketVal(smudgeOffset, BUCKET_PREV_COL_A, sampledA)
            } else {
                sampledR = getBucketVal(smudgeOffset, BUCKET_PREV_COL_R)
                sampledG = getBucketVal(smudgeOffset, BUCKET_PREV_COL_G)
                sampledB = getBucketVal(smudgeOffset, BUCKET_PREV_COL_B)
                sampledA = getBucketVal(smudgeOffset, BUCKET_PREV_COL_A)
            }

            if (legacySmudge) {
                val facOld = updateFactor
                val facNew = (1.0f - updateFactor) * sampledA
                val newR = facOld * getBucketVal(smudgeOffset, BUCKET_SMUDGE_R) + facNew * sampledR
                val newG = facOld * getBucketVal(smudgeOffset, BUCKET_SMUDGE_G) + facNew * sampledG
                val newB = facOld * getBucketVal(smudgeOffset, BUCKET_SMUDGE_B) + facNew * sampledB
                val newA = (facOld * getBucketVal(smudgeOffset, BUCKET_SMUDGE_A) + facNew).coerceIn(0f, 1f)

                setBucketVal(smudgeOffset, BUCKET_SMUDGE_R, newR)
                setBucketVal(smudgeOffset, BUCKET_SMUDGE_G, newG)
                setBucketVal(smudgeOffset, BUCKET_SMUDGE_B, newB)
                setBucketVal(smudgeOffset, BUCKET_SMUDGE_A, newA)
            } else {
                val facOld = updateFactor
                val facNew = (1.0f - updateFactor) * sampledA
                val newR = facOld * getBucketVal(smudgeOffset, BUCKET_SMUDGE_R) + facNew * sampledR
                val newG = facOld * getBucketVal(smudgeOffset, BUCKET_SMUDGE_G) + facNew * sampledG
                val newB = facOld * getBucketVal(smudgeOffset, BUCKET_SMUDGE_B) + facNew * sampledB
                val newA = (facOld * getBucketVal(smudgeOffset, BUCKET_SMUDGE_A) + facNew).coerceIn(0f, 1f)

                setBucketVal(smudgeOffset, BUCKET_SMUDGE_R, newR)
                setBucketVal(smudgeOffset, BUCKET_SMUDGE_G, newG)
                setBucketVal(smudgeOffset, BUCKET_SMUDGE_B, newB)
                setBucketVal(smudgeOffset, BUCKET_SMUDGE_A, newA)
            }
        }

        var eraserTargetAlpha = 1.0f
        if (smudgeValue > 0f) {
            val smudgeFactor = Math.min(1.0f, smudgeValue)
            eraserTargetAlpha = (1.0f - smudgeFactor) + smudgeFactor * getBucketVal(smudgeOffset, BUCKET_SMUDGE_A)
            eraserTargetAlpha = eraserTargetAlpha.coerceIn(0f, 1f)

            if (eraserTargetAlpha > 0f) {
                val colFactor = 1.0f - smudgeFactor
                rFloat = (smudgeFactor * getBucketVal(smudgeOffset, BUCKET_SMUDGE_R) + colFactor * rFloat) / eraserTargetAlpha
                gFloat = (smudgeFactor * getBucketVal(smudgeOffset, BUCKET_SMUDGE_G) + colFactor * gFloat) / eraserTargetAlpha
                bFloat = (smudgeFactor * getBucketVal(smudgeOffset, BUCKET_SMUDGE_B) + colFactor * bFloat) / eraserTargetAlpha
            }
        }

        val eraser = settingsValue["eraser"] ?: 0f
        if (eraser != 0f) {
            eraserTargetAlpha *= (1.0f - eraser)
        }

        val changeColorH = settingsValue["change_color_h"] ?: 0f
        val changeColorHsvS = settingsValue["change_color_hsv_s"] ?: 0f
        val changeColorV = settingsValue["change_color_v"] ?: 0f
        val changeColorL = settingsValue["change_color_l"] ?: 0f
        val changeColorHslS = settingsValue["change_color_hsl_s"] ?: 0f

        val usingHsvDynamics = changeColorH != 0f || changeColorHsvS != 0f || changeColorV != 0f
        val usingHslDynamics = changeColorL != 0f || changeColorHslS != 0f

        if (usingHsvDynamics) {
            val hsv = FloatArray(3)
            rgbToHsv(rFloat, gFloat, bFloat, hsv)
            hsv[0] = (hsv[0] + changeColorH + 10f) % 1.0f
            hsv[1] = (hsv[1] + hsv[1] * hsv[2] * changeColorHsvS).coerceIn(0f, 1f)
            hsv[2] = (hsv[2] + changeColorV).coerceIn(0f, 1f)
            val rgb = FloatArray(3)
            hsvToRgb(hsv[0], hsv[1], hsv[2], rgb)
            rFloat = rgb[0]; gFloat = rgb[1]; bFloat = rgb[2]
        }

        if (usingHslDynamics) {
            val hsl = FloatArray(3)
            rgbToHsl(rFloat, gFloat, bFloat, hsl)
            hsl[2] = (hsl[2] + changeColorL).coerceIn(0f, 1f)
            val factor = Math.min(Math.abs(1f - hsl[2]), Math.abs(hsl[2])) * 2f
            hsl[1] = (hsl[1] + hsl[1] * factor * changeColorHslS).coerceIn(0f, 1f)
            val rgb = FloatArray(3)
            hslToRgb(hsl[0], hsl[1], hsl[2], rgb)
            rFloat = rgb[0]; gFloat = rgb[1]; bFloat = rgb[2]
        }

        var finalColor = Color.argb(
            255,
            (rFloat * 255f).toInt().coerceIn(0, 255),
            (gFloat * 255f).toInt().coerceIn(0, 255),
            (bFloat * 255f).toInt().coerceIn(0, 255)
        )

        var hardness = (settingsValue["hardness"] ?: 0.5f).coerceIn(0f, 1f)
        val baseHardness = getBaseValue(preset, "hardness")
        val hardnessScale = if (baseHardness > 0f) brushHardness / baseHardness else 1.0f
        hardness = (hardness * hardnessScale).coerceIn(0f, 1f)

        val currentFadeoutInPixels = radius * (1.0f - hardness)
        val minFadeoutInPixels = settingsValue["anti_aliasing"] ?: 0f
        if (currentFadeoutInPixels < minFadeoutInPixels) {
            val currentOpticalRadius = radius - (1.0f - hardness) * radius / 2.0f
            val hardnessNew = (currentOpticalRadius - (minFadeoutInPixels / 2.0f)) / (currentOpticalRadius + (minFadeoutInPixels / 2.0f))
            val radiusNew = minFadeoutInPixels / (1.0f - hardnessNew)

            hardness = hardnessNew.coerceIn(0f, 1f)
            radius = radiusNew
        }

        val snapToPixel = settingsValue["snap_to_pixel"] ?: 0f
        if (snapToPixel > 0.0f) {
            val snappedX = Math.floor(x.toDouble()).toFloat() + 0.5f
            val snappedY = Math.floor(y.toDouble()).toFloat() + 0.5f
            x = x + (snappedX - x) * snapToPixel
            y = y + (snappedY - y) * snapToPixel

            var snappedRadius = Math.round(radius * 2.0f).toFloat() / 2.0f
            if (snappedRadius < 0.5f) {
                snappedRadius = 0.5f
            }
            if (snapToPixel > 0.9999f) {
                snappedRadius -= 0.0001f
            }
            radius = radius + (snappedRadius - radius) * snapToPixel
        }

        val dabOpacity = (opaque * brushOpacity).toInt().coerceIn(0, 255)

        val isPureEraser = eraser > 0f
        val ellipticalDabRatio = states[STATE_ACTUAL_ELLIPTICAL_DAB_RATIO]
        val ellipticalDabAngle = states[STATE_ACTUAL_ELLIPTICAL_DAB_ANGLE]
        val scaleY = if (ellipticalDabRatio <= 0.01f) 1f else (1f / ellipticalDabRatio)

        if (isPureEraser) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                alpha = dabOpacity
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            }
            if (hardness < 1f) {
                val colors = intArrayOf(Color.BLACK, Color.BLACK, Color.TRANSPARENT)
                val stops = floatArrayOf(0f, hardness.coerceIn(0f, 0.99f), 1f)
                paint.shader = RadialGradient(0f, 0f, radius, colors, stops, Shader.TileMode.CLAMP)
            } else {
                paint.color = Color.BLACK
            }

            drawDabCircle(x, y, radius, scaleY, ellipticalDabAngle, paint)
        } else if (eraserTargetAlpha < 1.0f && smudgeValue > 0f) {
            // Blending / smudge brush with transparency - 2-pass drawing
            // Pass 1: Erase pass (DST_OUT) with the base dab alpha profile
            val paintErase = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                alpha = dabOpacity
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            }
            if (hardness < 1f) {
                val colors = intArrayOf(Color.BLACK, Color.BLACK, Color.TRANSPARENT)
                val stops = floatArrayOf(0f, hardness.coerceIn(0f, 0.99f), 1f)
                paintErase.shader = RadialGradient(0f, 0f, radius, colors, stops, Shader.TileMode.CLAMP)
            } else {
                paintErase.color = Color.BLACK
            }

            drawDabCircle(x, y, radius, scaleY, ellipticalDabAngle, paintErase)

            // Pass 2: Add pass (ADD) with finalColor and scaled alpha
            val paintAdd = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                alpha = (dabOpacity * eraserTargetAlpha).toInt().coerceIn(0, 255)
                xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
            }
            if (hardness < 1f) {
                val colors = intArrayOf(finalColor, finalColor, Color.TRANSPARENT)
                val stops = floatArrayOf(0f, hardness.coerceIn(0f, 0.99f), 1f)
                paintAdd.shader = RadialGradient(0f, 0f, radius, colors, stops, Shader.TileMode.CLAMP)
            } else {
                paintAdd.color = finalColor
            }

            drawDabCircle(x, y, radius, scaleY, ellipticalDabAngle, paintAdd)
        } else {
            // Standard paint brush - 1-pass drawing
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                alpha = dabOpacity
            }
            if (hardness < 1f) {
                val colors = intArrayOf(finalColor, finalColor, Color.TRANSPARENT)
                val stops = floatArrayOf(0f, hardness.coerceIn(0f, 0.99f), 1f)
                paint.shader = RadialGradient(0f, 0f, radius, colors, stops, Shader.TileMode.CLAMP)
            } else {
                paint.color = finalColor
            }

            drawDabCircle(x, y, radius, scaleY, ellipticalDabAngle, paint)
        }

        return true
    }

    private fun directionalOffsets(baseRadius: Float, brushFlip: Float, settings: Map<String, Float>): Pair<Float, Float> {
        val offsetMult = Math.exp((settings["offset_multiplier"] ?: 0f).toDouble()).toFloat()
        if (offsetMult.isInfinite() || offsetMult.isNaN()) {
            return Pair(0f, 0f)
        }

        var dx = settings["offset_x"] ?: 0f
        var dy = settings["offset_y"] ?: 0f

        val offsetAngleAdj = settings["offset_angle_adj"] ?: 0f
        val dirAngleDy = states[STATE_DIRECTION_ANGLE_DY]
        val dirAngleDx = states[STATE_DIRECTION_ANGLE_DX]
        val angleDeg = ((Math.toDegrees(Math.atan2(dirAngleDy.toDouble(), dirAngleDx.toDouble()).toDouble()) - 90.0) % 360.0).toFloat()

        // offset to one side of direction
        val offsetAngle = settings["offset_angle"] ?: 0f
        if (offsetAngle != 0f) {
            val dirAngle = Math.toRadians((angleDeg + offsetAngleAdj).toDouble())
            dx += (Math.cos(dirAngle) * offsetAngle).toFloat()
            dy += (Math.sin(dirAngle) * offsetAngle).toFloat()
        }

        // offset to one side of ascension angle
        val viewRotation = states[STATE_VIEWROTATION]
        val offsetAngleAsc = settings["offset_angle_asc"] ?: 0f
        if (offsetAngleAsc != 0f) {
            val ascension = states[STATE_ASCENSION]
            val ascAngle = Math.toRadians((ascension - viewRotation + offsetAngleAdj).toDouble())
            dx += (Math.cos(ascAngle) * offsetAngleAsc).toFloat()
            dy += (Math.sin(ascAngle) * offsetAngleAsc).toFloat()
        }

        // offset to one side of view orientation
        val viewOffset = settings["offset_angle_view"] ?: 0f
        if (viewOffset != 0f) {
            val viewAngle = Math.toRadians((viewRotation + offsetAngleAdj).toDouble())
            dx += (Math.cos(-viewAngle) * viewOffset).toFloat()
            dy += (Math.sin(-viewAngle) * viewOffset).toFloat()
        }

        // offset mirrored to sides of direction
        val offsetDirMirror = (settings["offset_angle_2"] ?: 0f).coerceAtLeast(0f)
        if (offsetDirMirror != 0f) {
            val dirMirrorAngle = Math.toRadians((angleDeg + offsetAngleAdj * brushFlip).toDouble())
            val offsetFactor = offsetDirMirror * brushFlip
            dx += (Math.cos(dirMirrorAngle) * offsetFactor).toFloat()
            dy += (Math.sin(dirMirrorAngle) * offsetFactor).toFloat()
        }

        // offset mirrored to sides of ascension angle
        val offsetAscMirror = (settings["offset_angle_2_asc"] ?: 0f).coerceAtLeast(0f)
        if (offsetAscMirror != 0f) {
            val ascension = states[STATE_ASCENSION]
            val ascAngle = Math.toRadians((ascension - viewRotation + offsetAngleAdj * brushFlip).toDouble())
            val offsetFactor = brushFlip * offsetAscMirror
            dx += (Math.cos(ascAngle) * offsetFactor).toFloat()
            dy += (Math.sin(ascAngle) * offsetFactor).toFloat()
        }

        // offset mirrored to sides of view orientation
        val offsetViewMirror = (settings["offset_angle_2_view"] ?: 0f).coerceAtLeast(0f)
        if (offsetViewMirror != 0f) {
            val offsetFactor = brushFlip * offsetViewMirror
            val offsetAngleRad = Math.toRadians((viewRotation + offsetAngleAdj).toDouble())
            dx += (Math.cos(-offsetAngleRad) * offsetFactor).toFloat()
            dy += (Math.sin(-offsetAngleRad) * offsetFactor).toFloat()
        }

        val lim = 3240f
        val baseMul = baseRadius * offsetMult
        return Pair(
            (dx * baseMul).coerceIn(-lim, lim),
            (dy * baseMul).coerceIn(-lim, lim)
        )
    }

    private fun getBaseValue(preset: com.astral.typer.utils.MyPaintBrushHelper.BrushPreset, settingName: String): Float {
        if (settingName == "slow_tracking") {
            return brushSlowTracking
        }
        return preset.settings[settingName]?.baseValue ?: when (settingName) {
            "opaque" -> preset.opaque
            "hardness" -> preset.hardness
            "radius_logarithmic" -> preset.radiusLog
            "eraser" -> if (preset.isEraser) 1.0f else 0.0f
            "dabs_per_actual_radius" -> preset.dabsPerActualRadius
            "dabs_per_basic_radius" -> preset.dabsPerBasicRadius
            "dabs_per_second" -> preset.dabsPerSecond
            "offset_by_random" -> preset.offsetByRandom
            "radius_by_random" -> preset.radiusByRandom
            "elliptical_dab_ratio" -> preset.ellipticalDabRatio
            "elliptical_dab_angle" -> preset.ellipticalDabAngle
            "smudge" -> preset.smudge
            "smudge_length" -> preset.smudgeLength
            "slow_tracking" -> preset.slowTracking
            "speed1_gamma" -> preset.settings["speed1_gamma"]?.baseValue ?: 4.0f
            "speed2_gamma" -> preset.settings["speed2_gamma"]?.baseValue ?: 4.0f
            "speed1_slowness" -> preset.settings["speed1_slowness"]?.baseValue ?: 0.04f
            "speed2_slowness" -> preset.settings["speed2_slowness"]?.baseValue ?: 0.8f
            "stroke_duration_logarithmic" -> preset.settings["stroke_duration_logarithmic"]?.baseValue ?: 4.0f
            "stroke_holdtime" -> preset.settings["stroke_holdtime"]?.baseValue ?: 0.0f
            "stroke_threshold" -> preset.settings["stroke_threshold"]?.baseValue ?: 0.0f
            "direction_filter" -> preset.settings["direction_filter"]?.baseValue ?: 2.0f
            "custom_input_slowness" -> preset.settings["custom_input_slowness"]?.baseValue ?: 0f
            "offset_by_speed_slowness" -> preset.settings["offset_by_speed_slowness"]?.baseValue ?: 1.0f
            else -> 0f
        }
    }

    private fun modArith(a: Float, n: Float): Float {
        return (a - n * Math.floor((a / n).toDouble())).toFloat()
    }

    private fun smallestAngularDifference(angleA: Float, angleB: Float): Float {
        var a = angleB - angleA
        a = modArith(a + 180f, 360f) - 180f
        a += if (a > 180f) -360f else if (a < -180f) 360f else 0f
        return a
    }

    private fun randGauss(): Float {
        var sum = 0.0
        sum += Math.random()
        sum += Math.random()
        sum += Math.random()
        sum += Math.random()
        return (sum * 1.73205080757 - 3.46410161514).toFloat()
    }

    private fun expDecay(tConst: Float, t: Float): Float {
        if (tConst <= 0.001f) return 0f
        return Math.exp((-t / tConst).toDouble()).toFloat()
    }

    private fun rgbToHsv(r: Float, g: Float, b: Float, out: FloatArray) {
        val max = maxOf(r, maxOf(g, b))
        val min = minOf(r, minOf(g, b))
        val delta = max - min
        var h = 0f
        if (delta > 0f) {
            h = when (max) {
                r -> (g - b) / delta + (if (g < b) 6f else 0f)
                g -> (b - r) / delta + 2f
                else -> (r - g) / delta + 4f
            }
            h /= 6f
        }
        val s = if (max > 0f) delta / max else 0f
        val v = max
        out[0] = h
        out[1] = s
        out[2] = v
    }

    private fun hsvToRgb(h: Float, s: Float, v: Float, out: FloatArray) {
        val h6 = (h - Math.floor(h.toDouble()).toFloat()) * 6f
        val i = h6.toInt()
        val f = h6 - i
        val p = v * (1f - s)
        val q = v * (1f - s * f)
        val t = v * (1f - s * (1f - f))
        when (i % 6) {
            0 -> { out[0] = v; out[1] = t; out[2] = p }
            1 -> { out[0] = q; out[1] = v; out[2] = p }
            2 -> { out[0] = p; out[1] = v; out[2] = t }
            3 -> { out[0] = p; out[1] = q; out[2] = v }
            4 -> { out[0] = t; out[1] = p; out[2] = v }
            else -> { out[0] = v; out[1] = p; out[2] = q }
        }
    }

    private fun rgbToHsl(r: Float, g: Float, b: Float, out: FloatArray) {
        val max = maxOf(r, maxOf(g, b))
        val min = minOf(r, minOf(g, b))
        val l = (max + min) / 2f
        var s = 0f
        var h = 0f
        if (max != min) {
            val d = max - min
            s = if (l > 0.5f) d / (2f - max - min) else d / (max + min)
            h = when (max) {
                r -> (g - b) / d + (if (g < b) 6f else 0f)
                g -> (b - r) / d + 2f
                else -> (r - g) / d + 4f
            }
            h /= 6f
        }
        out[0] = h
        out[1] = s
        out[2] = l
    }

    private fun hslToRgb(h: Float, s: Float, l: Float, out: FloatArray) {
        val q = if (l < 0.5f) l * (1f + s) else l + s - l * s
        val p = 2f * l - q
        fun hue2rgb(t: Float): Float {
            var tNorm = t
            if (tNorm < 0f) tNorm += 1f
            if (tNorm > 1f) tNorm -= 1f
            if (tNorm < 1f/6f) return p + (q - p) * 6f * tNorm
            if (tNorm < 1f/2f) return q
            if (tNorm < 2f/3f) return p + (q - p) * (2f/3f - tNorm) * 6f
            return p
        }
        out[0] = hue2rgb(h + 1f/3f)
        out[1] = hue2rgb(h)
        out[2] = hue2rgb(h - 1f/3f)
    }

    override fun doubleResolution() {
        canvasWidth *= 2
        canvasHeight *= 2
        invalidateContentBounds()

        val oldTiles = HashMap(tiles)
        tiles.clear()
        for ((key, tile) in oldTiles) {
            if (!tile.bitmap.isRecycled) {
                val w = tile.bitmap.width
                val h = tile.bitmap.height
                val scaled = Bitmap.createScaledBitmap(tile.bitmap, w * 2, h * 2, true)
                val newKey = Pair(key.first * 2, key.second * 2)
                val newCanvas = Canvas(scaled)
                tiles[newKey] = BrushTile(newKey.first, newKey.second, scaled, newCanvas)
                tile.bitmap.recycle()
            }
        }

        brushSize *= 2f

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
}
