package com.astral.typer.views

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.VectorDrawable
import android.util.AttributeSet
import android.view.GestureDetector
import androidx.core.content.ContextCompat
import com.astral.typer.R
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import com.astral.typer.models.Layer
import com.astral.typer.models.TextLayer
import com.astral.typer.models.ImageLayer
import com.astral.typer.models.ShapeLayer
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class AstralCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    // Tiled Rendering Configuration
    data class ImageTile(val bitmap: android.graphics.Bitmap, val rect: RectF)
    private val backgroundTiles = mutableListOf<ImageTile>()
    private val TILE_SIZE = 1024
    private var backgroundOverviewBitmap: android.graphics.Bitmap? = null
    private var backgroundOverviewScale: Float = 1f
    private val OVERVIEW_MIN_TILES = 6
    private val OVERVIEW_MAX_DIM = 2048

    var isBackgroundModified: Boolean = false

    // Canvas Configuration
    var canvasWidth = 1080
        private set
    var canvasHeight = 1080
        private set
    var canvasColor = Color.WHITE
    // private var canvasBitmap: android.graphics.Bitmap? = null // Removed

    // Drawing Tools
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tileDrawPaint = Paint().apply { isAntiAlias = false }
    private val tileFilteredDrawPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { isAntiAlias = false; isDither = true }
    private val filteredBitmapDrawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rawPanelDrawPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clippingMaskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_ATOP)
    }
    private val reusableInverseMatrix = Matrix()
    private val reusableVisibleViewport = RectF()
    private val reusableRawViewport = RectF()
    private val viewMatrixValues = FloatArray(9)
    private var cachedDisableFastInteraction: Boolean = false
    private var cachedDisableLOD: Boolean = false
    private val backgroundRect = RectF()
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.WHITE
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        color = Color.WHITE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    // Layers
    private val layers = mutableListOf<Layer>()
    private var selectedLayer: Layer? = null
    private val multiSelectedLayers = linkedSetOf<Layer>()

    // Modes
    private var isPerspectiveMode = false
    var isPerspectiveSkewMode = false
        private set
    private var isInpaintMode = false
    private var previewOriginalInpaint = false
    private var preInpaintOriginalBitmap: Bitmap? = null
    private var isWarpToolActive = false
    var isTyperActive = false
    var preventDeselection = false

    // Grid Snap
    private var showVerticalCenterLine = false
    private var showHorizontalCenterLine = false
    private val snapPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.RED
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    // Cut Mode
    private var cutPoints: FloatArray? = null

    // RAW Panel
    enum class RawPanelMode { ON_TOP, BESIDE }
    private val rawPanelTiles = mutableListOf<ImageTile>()
    private var rawPanelWidth = 0
    private var rawPanelHeight = 0
    var rawPanelOpacity: Int = 255
    var rawPanelMode: RawPanelMode = RawPanelMode.BESIDE

    // Layer Erase Settings
    var layerEraseSize = 50f
    var showEraseSizePreview = false
    var layerEraseOpacity = 255
    var layerEraseHardness = 0f

    // Temp path for layer erase
    // Folder (layer group) state. Expansion is session-only; folder membership is on the layers.
    private val groupExpanded = mutableMapOf<String, Boolean>()
    private val multiErasePaths = HashMap<Layer, Path>()
    private val multiErasePoints = HashMap<Layer, MutableList<com.astral.typer.models.ErasePoint>>()

    // Saved brush state variables for BrushLayer erase toggle
    private var savedBrushName: String = "pencil"
    private var savedBrushSize: Float = 20f
    private var savedBrushHardness: Float = 0.5f
    private var savedBrushOpacity: Int = 255
    private var savedBrushPreset: com.astral.typer.utils.MyPaintBrushHelper.BrushPreset? = null

    // Inpaint Tools
    enum class InpaintTool {
        BRUSH, ERASER, LASSO, LASSO_ERASER, MAGIC_WAND, MAGIC_WAND_ERASER, SMART_SELECT_TEXT
    }

    enum class TyperTool {
        HAND, RECT, CIRCLE, LASSO, MAGIC_WAND, ERASER, MERGE, MOVE
    }

    data class TyperBubble(val rect: RectF, val isOval: Boolean)

    data class InpaintOp(val path: Path, val tool: InpaintTool, val strokeWidth: Float = 0f)

    var currentInpaintTool = InpaintTool.BRUSH
    var currentTyperTool = TyperTool.HAND
    var onSmartSelectTextListener: ((Path) -> Unit)? = null
    private val inpaintOps = mutableListOf<InpaintOp>()
    private val redoOps = mutableListOf<InpaintOp>()
    private val inpaintMaskHistory = java.util.Stack<List<InpaintOp>>()
    private var currentInpaintPath = Path()
    private val currentTyperPath = Path()

    // Cloud inpainting overlay: a pulsing highlight over the painted areas while the request runs,
    // then a top-down wipe that clears the mask over the freshly inpainted pixels.
    private var highlightMaskBitmap: Bitmap? = null
    private var highlightRect: RectF? = null
    private var highlightAnimator: ValueAnimator? = null
    private var highlightPhase = 0f
    private var highlightPulse = 0f
    private var revealAnimator: ValueAnimator? = null
    private var revealProgress = -1f
    private val highlightFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        colorFilter = android.graphics.PorterDuffColorFilter(
            Color.parseColor("#FF3FD5FF"),
            android.graphics.PorterDuff.Mode.SRC_IN
        )
    }
    private val highlightSweepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_ATOP)
    }
    private val revealLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }
    private val revealGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    // Display cache for the expanded Inpaint mask.
    //
    // The expanded overlay used to be rebuilt inside onDraw: a full-resolution bitmap was rasterized,
    // run through OpenCV dilate/erode and blended, then recycled - once per frame. Panning only moves
    // the view matrix, so that work was repeated for a mask that had not changed at all. The cache is
    // rebuilt only when an op or the expand value actually changes.
    private var expandedMaskCache: android.graphics.Bitmap? = null
    private var expandedMaskCacheKey: Int = Int.MIN_VALUE
    private val displayMaskMaxDim = 2048
    private val expandedMaskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        colorFilter = android.graphics.PorterDuffColorFilter(
            Color.RED,
            android.graphics.PorterDuff.Mode.SRC_IN
        )
        alpha = 128
    }

    // Mode Flags
    private var isGradationMode = false
    private var isEraseLayerMode = false
    private var isEraseCursorVisible = false
    private var eraseCursorScreenX = 0f
    private var eraseCursorScreenY = 0f
    private var isEraseCursorEnabledPref = true
    private var eraseCursorShapePref = "CIRCLE"
    private val eraseCursorShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        color = Color.BLACK
    }
    private val eraseCursorStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = Color.WHITE
    }

    private fun refreshEraseCursorPrefs() {
        val prefs = context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)
        isEraseCursorEnabledPref = prefs.getBoolean("enable_erase_cursor", true)
        eraseCursorShapePref = prefs.getString("erase_cursor_shape", "CIRCLE") ?: "CIRCLE"
    }
    var pendingGradientStart: Int = Color.RED
    var pendingGradientEnd: Int = Color.BLUE
    var pendingHasMiddleColor: Boolean = false
    var pendingGradientMiddleColor: Int = Color.GREEN
    var pendingGradientStartPos: Float = 0.0f
    var pendingGradientMiddlePos: Float = 0.5f
    var pendingGradientEndPos: Float = 1.0f
    var targetGradientText: Boolean = true
    var targetGradientStroke1: Boolean = false
    var targetGradientStroke2: Boolean = false
    var targetGradientStroke3: Boolean = false
    var targetGradientShadow: Boolean = false

    var magicWandSensitivity: Int = 30
    var magicWandExpand: Int = 0
    var inpaintMaskExpand: Int = 0
        set(value) {
            field = value.coerceIn(-40, 40)
            invalidate()
        }

    var brushSize = 50f
        set(value) {
            field = value
            inpaintPaint.strokeWidth = value
            eraserPaint.strokeWidth = value
            invalidate()
        }

    fun removeInpaintMaskAt(x: Float, y: Float): Boolean {
        if (inpaintOps.isEmpty()) return false
        val region = android.graphics.Region()
        val clipRegion = android.graphics.Region(0, 0, canvasWidth, canvasHeight)

        for (i in inpaintOps.indices.reversed()) {
            val op = inpaintOps[i]
            val path = op.path
            val tool = op.tool
            // We consider mask ops that draw filled shapes (LASSO, MAGIC_WAND, etc.) or strokes
            region.setPath(path, clipRegion)
            var isHit = false
            if (region.contains(x.toInt(), y.toInt())) {
                isHit = true
            } else if (tool == InpaintTool.BRUSH || tool == InpaintTool.ERASER) {
                // Check if near stroke path
                val bounds = RectF()
                path.computeBounds(bounds, true)
                val sw = if (op.strokeWidth > 0f) op.strokeWidth else brushSize
                bounds.inset(-sw / 2f, -sw / 2f)
                if (bounds.contains(x, y)) {
                    isHit = true
                }
            }
            if (isHit) {
                val removed = inpaintOps.removeAt(i)
                redoOps.add(removed)
                invalidate()
                return true
            }
        }
        return false
    }

    fun performMagicWand(startX: Int, startY: Int) {
        if (currentInpaintTool == InpaintTool.MAGIC_WAND_ERASER) {
            if (removeInpaintMaskAt(startX.toFloat(), startY.toFloat())) {
                return
            }
        }

        if (backgroundTiles.isEmpty()) return

        val originalW = canvasWidth
        val originalH = canvasHeight
        val sX = startX.coerceIn(0, originalW - 1)
        val sY = startY.coerceIn(0, originalH - 1)

        val pixelCache = TiledPixelCache(backgroundTiles, TILE_SIZE)
        val targetColor = pixelCache.getPixel(sX, sY)

        // Map sensitivity 0..100 to Manhattan color distance threshold in 0..300
        val maxDiff = (magicWandSensitivity / 100f * 300f).toInt()

        val r1 = (targetColor shr 16) and 0xFF
        val g1 = (targetColor shr 8) and 0xFF
        val b1 = targetColor and 0xFF

        val visited = TiledVisitedTracker(TILE_SIZE)
        val queue = IntQueue()

        queue.enqueue((sX shl 16) or (sY and 0xFFFF))
        visited.visit(sX, sY)

        var minX = sX
        var maxX = sX
        var minY = sY
        var maxY = sY

        var pixelCount = 0
        val maxPixels = 5000000

        while (!queue.isEmpty() && pixelCount < maxPixels) {
            val encoded = queue.dequeue()
            val cx = encoded ushr 16
            val cy = encoded and 0xFFFF
            pixelCount++

            if (cx < minX) minX = cx
            if (cx > maxX) maxX = cx
            if (cy < minY) minY = cy
            if (cy > maxY) maxY = cy

            // Check Left neighbor
            if (cx > 0) {
                val nx = cx - 1
                val ny = cy
                val c2 = pixelCache.getPixel(nx, ny)
                val r2 = (c2 shr 16) and 0xFF
                val g2 = (c2 shr 8) and 0xFF
                val b2 = c2 and 0xFF
                val diff = abs(r1 - r2) + abs(g1 - g2) + abs(b1 - b2)
                if (diff <= maxDiff) {
                    if (visited.visit(nx, ny)) {
                        queue.enqueue((nx shl 16) or (ny and 0xFFFF))
                    }
                }
            }
            // Check Right neighbor
            if (cx < originalW - 1) {
                val nx = cx + 1
                val ny = cy
                val c2 = pixelCache.getPixel(nx, ny)
                val r2 = (c2 shr 16) and 0xFF
                val g2 = (c2 shr 8) and 0xFF
                val b2 = c2 and 0xFF
                val diff = abs(r1 - r2) + abs(g1 - g2) + abs(b1 - b2)
                if (diff <= maxDiff) {
                    if (visited.visit(nx, ny)) {
                        queue.enqueue((nx shl 16) or (ny and 0xFFFF))
                    }
                }
            }
            // Check Top neighbor
            if (cy > 0) {
                val nx = cx
                val ny = cy - 1
                val c2 = pixelCache.getPixel(nx, ny)
                val r2 = (c2 shr 16) and 0xFF
                val g2 = (c2 shr 8) and 0xFF
                val b2 = c2 and 0xFF
                val diff = abs(r1 - r2) + abs(g1 - g2) + abs(b1 - b2)
                if (diff <= maxDiff) {
                    if (visited.visit(nx, ny)) {
                        queue.enqueue((nx shl 16) or (ny and 0xFFFF))
                    }
                }
            }
            // Check Bottom neighbor
            if (cy < originalH - 1) {
                val nx = cx
                val ny = cy + 1
                val c2 = pixelCache.getPixel(nx, ny)
                val r2 = (c2 shr 16) and 0xFF
                val g2 = (c2 shr 8) and 0xFF
                val b2 = c2 and 0xFF
                val diff = abs(r1 - r2) + abs(g1 - g2) + abs(b1 - b2)
                if (diff <= maxDiff) {
                    if (visited.visit(nx, ny)) {
                        queue.enqueue((nx shl 16) or (ny and 0xFFFF))
                    }
                }
            }
        }

        // Bounding box with expand/reduce margins
        val pad = abs(magicWandExpand) + 2
        val maskMinX = (minX - pad).coerceAtLeast(0)
        val maskMinY = (minY - pad).coerceAtLeast(0)
        val maskMaxX = (maxX + pad).coerceAtMost(originalW - 1)
        val maskMaxY = (maxY + pad).coerceAtMost(originalH - 1)

        val maskW = maskMaxX - maskMinX + 1
        val maskH = maskMaxY - maskMinY + 1

        var localVisited = java.util.BitSet(maskW * maskH)
        for (y in minY..maxY) {
            val ly = y - maskMinY
            for (x in minX..maxX) {
                if (visited.isVisited(x, y)) {
                    localVisited.set(ly * maskW + (x - maskMinX))
                }
            }
        }

        val expandAmount = magicWandExpand

        if (expandAmount > 0) {
            // Dilate (Expand selection)
            for (step in 0 until expandAmount) {
                val nextVisited = java.util.BitSet(maskW * maskH)
                for (y in 0 until maskH) {
                    for (x in 0 until maskW) {
                        val idx = y * maskW + x
                        if (localVisited.get(idx)) {
                            nextVisited.set(idx)
                            if (x > 0) nextVisited.set(idx - 1)
                            if (x < maskW - 1) nextVisited.set(idx + 1)
                            if (y > 0) nextVisited.set(idx - maskW)
                            if (y < maskH - 1) nextVisited.set(idx + maskW)
                        }
                    }
                }
                localVisited = nextVisited
            }
        } else if (expandAmount < 0) {
            // Erode (Reduce selection)
            val shrinkAmount = -expandAmount
            for (step in 0 until shrinkAmount) {
                val nextVisited = java.util.BitSet(maskW * maskH)
                for (y in 0 until maskH) {
                    for (x in 0 until maskW) {
                        val idx = y * maskW + x
                        if (localVisited.get(idx)) {
                            val left = x > 0 && localVisited.get(idx - 1)
                            val right = x < maskW - 1 && localVisited.get(idx + 1)
                            val top = y > 0 && localVisited.get(idx - maskW)
                            val bottom = y < maskH - 1 && localVisited.get(idx + maskW)
                            if (left && right && top && bottom) {
                                nextVisited.set(idx)
                            }
                        }
                    }
                }
                localVisited = nextVisited
            }
        }

        val path = Path()
        // Group into horizontal segments to build path efficiently
        for (y in 0 until maskH) {
            var x = 0
            while (x < maskW) {
                if (localVisited.get(y * maskW + x)) {
                    var xEnd = x
                    while (xEnd < maskW && localVisited.get(y * maskW + xEnd)) {
                        xEnd++
                    }
                    val left = (maskMinX + x).toFloat()
                    val top = (maskMinY + y).toFloat()
                    val right = (maskMinX + xEnd).toFloat()
                    val bottom = (maskMinY + y + 1f).toFloat()
                    path.addRect(left, top, right, bottom, Path.Direction.CW)
                    x = xEnd
                } else {
                    x++
                }
            }
        }

        if (!path.isEmpty) {
            inpaintOps.add(InpaintOp(path, currentInpaintTool, 0f))
            redoOps.clear()
            invalidate()
        }
    }

    fun mergeDetectedBubbleAt(cx: Float, cy: Float): Boolean {
        val current = detectedBubbles ?: return false
        val initialBubble = current.find { it.rect.contains(cx, cy) } ?: return false

        fun bubblesTouchOrOverlap(a: RectF, b: RectF): Boolean {
            return a.left <= b.right && a.right >= b.left && a.top <= b.bottom && a.bottom >= b.top
        }

        // Find connected component transitively
        val toMerge = mutableSetOf(initialBubble)
        var added = true
        while (added) {
            added = false
            for (bubble in current) {
                if (bubble !in toMerge) {
                    val touchesAny = toMerge.any { bubblesTouchOrOverlap(it.rect, bubble.rect) }
                    if (touchesAny) {
                        toMerge.add(bubble)
                        added = true
                    }
                }
            }
        }

        if (toMerge.size <= 1) {
            // Nothing to merge with
            return false
        }

        // Smart merge: detect if one or more bubbles are tail-like fragments
        // A tail has significantly smaller area compared to the main dialogue body,
        // or extends far out horizontally/vertically with a narrow cross-section.
        val mainBubble = toMerge.maxByOrNull { it.rect.width() * it.rect.height() } ?: initialBubble
        val mainArea = mainBubble.rect.width() * mainBubble.rect.height()

        var left = mainBubble.rect.left
        var top = mainBubble.rect.top
        var right = mainBubble.rect.right
        var bottom = mainBubble.rect.bottom
        var allOval = mainBubble.isOval

        for (b in toMerge) {
            if (b == mainBubble) continue
            if (!b.isOval) allOval = false

            val bArea = b.rect.width() * b.rect.height()
            val isSmallFragment = bArea < (mainArea * 0.28f)
            val isNarrowTail = (b.rect.width() < mainBubble.rect.width() * 0.35f) || (b.rect.height() < mainBubble.rect.height() * 0.35f)

            if (isSmallFragment && isNarrowTail) {
                // If it protrudes horizontally (left or right) beyond the main body as a tail pointer,
                // do not allow it to drastically inflate the dialogue text width (limit width inflation to 10% of main width).
                val maxAllowableHInflation = mainBubble.rect.width() * 0.10f
                if (b.rect.left < left) {
                    left = max(b.rect.left, left - maxAllowableHInflation)
                }
                if (b.rect.right > right) {
                    right = min(b.rect.right, right + maxAllowableHInflation)
                }

                // If it protrudes vertically (e.g. downward tail pointing to mouth), limit vertical inflation to 12%
                val maxAllowableVInflation = mainBubble.rect.height() * 0.12f
                if (b.rect.top < top) {
                    top = max(b.rect.top, top - maxAllowableVInflation)
                }
                if (b.rect.bottom > bottom) {
                    bottom = min(b.rect.bottom, bottom + maxAllowableVInflation)
                }
            } else {
                // Regular bubble merge (e.g. multi-bubble dialogue or connected lobes)
                left = min(left, b.rect.left)
                top = min(top, b.rect.top)
                right = max(right, b.rect.right)
                bottom = max(bottom, b.rect.bottom)
            }
        }

        val unionRect = RectF(left, top, right, bottom)
        val remainingBubbles = current.filter { it !in toMerge }
        val mergedBubble = TyperBubble(unionRect, isOval = allOval)
        setDetectedBubbles(remainingBubbles + mergedBubble)
        return true
    }

    fun performTyperMagicWand(startX: Int, startY: Int, autoMerge: Boolean = false) {
        if (backgroundTiles.isEmpty()) return

        val tilesSnapshot = backgroundTiles.toList()
        val originalW = canvasWidth
        val originalH = canvasHeight
        val sensitivity = magicWandSensitivity

        // Jalankan flood fill dan segmentasi di background thread untuk menghindari ANR di UI thread
        Thread {
            val sX = startX.coerceIn(0, originalW - 1)
            val sY = startY.coerceIn(0, originalH - 1)

            val pixelCache = TiledPixelCache(tilesSnapshot, TILE_SIZE)
            val targetColor = pixelCache.getPixel(sX, sY)

            val maxDiff = (sensitivity / 100f * 300f).toInt().coerceAtLeast(30)

            val r1 = (targetColor shr 16) and 0xFF
            val g1 = (targetColor shr 8) and 0xFF
            val b1 = targetColor and 0xFF

            val visited = TiledVisitedTracker(TILE_SIZE)
            val queue = IntQueue()

            queue.enqueue((sX shl 16) or (sY and 0xFFFF))
            visited.visit(sX, sY)

            var minX = sX
            var maxX = sX
            var minY = sY
            var maxY = sY

            var pixelCount = 0
            val maxPixels = 2000000

            while (!queue.isEmpty() && pixelCount < maxPixels) {
                val encoded = queue.dequeue()
                val cx = encoded ushr 16
                val cy = encoded and 0xFFFF
                pixelCount++

                if (cx < minX) minX = cx
                if (cx > maxX) maxX = cx
                if (cy < minY) minY = cy
                if (cy > maxY) maxY = cy

                // Left
                if (cx > 0) {
                    val nx = cx - 1
                    val ny = cy
                    val c2 = pixelCache.getPixel(nx, ny)
                    val diff = abs(r1 - ((c2 shr 16) and 0xFF)) + abs(g1 - ((c2 shr 8) and 0xFF)) + abs(b1 - (c2 and 0xFF))
                    if (diff <= maxDiff && visited.visit(nx, ny)) {
                        queue.enqueue((nx shl 16) or (ny and 0xFFFF))
                    }
                }
                // Right
                if (cx < originalW - 1) {
                    val nx = cx + 1
                    val ny = cy
                    val c2 = pixelCache.getPixel(nx, ny)
                    val diff = abs(r1 - ((c2 shr 16) and 0xFF)) + abs(g1 - ((c2 shr 8) and 0xFF)) + abs(b1 - (c2 and 0xFF))
                    if (diff <= maxDiff && visited.visit(nx, ny)) {
                        queue.enqueue((nx shl 16) or (ny and 0xFFFF))
                    }
                }
                // Top
                if (cy > 0) {
                    val nx = cx
                    val ny = cy - 1
                    val c2 = pixelCache.getPixel(nx, ny)
                    val diff = abs(r1 - ((c2 shr 16) and 0xFF)) + abs(g1 - ((c2 shr 8) and 0xFF)) + abs(b1 - (c2 and 0xFF))
                    if (diff <= maxDiff && visited.visit(nx, ny)) {
                        queue.enqueue((nx shl 16) or (ny and 0xFFFF))
                    }
                }
                // Bottom
                if (cy < originalH - 1) {
                    val nx = cx
                    val ny = cy + 1
                    val c2 = pixelCache.getPixel(nx, ny)
                    val diff = abs(r1 - ((c2 shr 16) and 0xFF)) + abs(g1 - ((c2 shr 8) and 0xFF)) + abs(b1 - (c2 and 0xFF))
                    if (diff <= maxDiff && visited.visit(nx, ny)) {
                        queue.enqueue((nx shl 16) or (ny and 0xFFFF))
                    }
                }
            }

            var finalBoundsMinX = minX
            var finalBoundsMaxX = maxX
            var finalBoundsMinY = minY
            var finalBoundsMaxY = maxY
            var bubbleResults: List<com.astral.typer.utils.TyperBubbleSegmentationHelper.BubbleResult>? = null

            val boxW = maxX - minX
            val boxH = maxY - minY
            val isLeakedOrExcessive = boxW > (originalW * 0.90f) || boxH > (originalH * 0.90f) || pixelCount >= maxPixels

            // Always test if the tap point is enclosed by a dashed border (e.g. Panel 5)
            val closedFill = com.astral.typer.utils.TyperBubbleSegmentationHelper.performClosedFloodFill(
                sX, sY, originalW, originalH,
                { px, py -> pixelCache.getPixel(px, py) },
                maxDiff
            )

            var useClosedFill = false
            if (closedFill != null) {
                val (cBounds, cMask) = closedFill
                val cW = cBounds[2] - cBounds[0] + 1
                val cH = cBounds[3] - cBounds[1] + 1
                val cArea = cW.toLong() * cH.toLong()
                val stdArea = boxW.toLong() * boxH.toLong()

                // If standard fill leaked beyond the closed dashed boundary or was excessive
                if (isLeakedOrExcessive || stdArea > (cArea * 1.35) || (boxW > cW + 40 && boxH > cH + 40)) {
                    useClosedFill = true
                    finalBoundsMinX = cBounds[0]
                    finalBoundsMinY = cBounds[1]
                    finalBoundsMaxX = cBounds[2]
                    finalBoundsMaxY = cBounds[3]
                    if (!autoMerge) {
                        bubbleResults = com.astral.typer.utils.TyperBubbleSegmentationHelper.segmentConnectedMask(
                            cW, cH, cMask,
                            finalBoundsMinX.toFloat(), finalBoundsMinY.toFloat(),
                            sX.toFloat(), sY.toFloat()
                        )
                    } else {
                        val isOval = com.astral.typer.utils.TyperBubbleSegmentationHelper.detectIsOval(cW, cH, cMask)
                        bubbleResults = listOf(
                            com.astral.typer.utils.TyperBubbleSegmentationHelper.BubbleResult(
                                finalBoundsMinX.toFloat(), finalBoundsMinY.toFloat(),
                                finalBoundsMaxX.toFloat(), finalBoundsMaxY.toFloat(),
                                isOval = isOval
                            )
                        )
                    }
                }
            }

            if (!useClosedFill) {
                if (boxW in 15..((originalW * 0.95f).toInt()) && boxH in 15..((originalH * 0.95f).toInt())) {
                    val bW = boxW + 1
                    val bH = boxH + 1
                    if (bW * bH in 1..2500000) {
                        val localMask = BooleanArray(bW * bH)
                        for (ly in 0 until bH) {
                            val gy = minY + ly
                            for (lx in 0 until bW) {
                                val gx = minX + lx
                                if (visited.isVisited(gx, gy)) {
                                    localMask[ly * bW + lx] = true
                                }
                            }
                        }
                        if (!autoMerge) {
                            bubbleResults = com.astral.typer.utils.TyperBubbleSegmentationHelper.segmentConnectedMask(
                                bW, bH, localMask,
                                minX.toFloat(), minY.toFloat(),
                                sX.toFloat(), sY.toFloat()
                            )
                        } else {
                            val isOval = com.astral.typer.utils.TyperBubbleSegmentationHelper.detectIsOval(bW, bH, localMask)
                            bubbleResults = listOf(
                                com.astral.typer.utils.TyperBubbleSegmentationHelper.BubbleResult(
                                    minX.toFloat(), minY.toFloat(),
                                    maxX.toFloat(), maxY.toFloat(),
                                    isOval = isOval
                                )
                            )
                        }
                    }
                }
            }

            post {
                if (!bubbleResults.isNullOrEmpty()) {
                    val newBubbles = bubbleResults.map { TyperBubble(it.rect, isOval = it.isOval) }
                    val currentList = detectedBubbles ?: emptyList()
                    setDetectedBubbles(currentList + newBubbles)
                    invalidate()
                } else {
                    val finalW = finalBoundsMaxX - finalBoundsMinX
                    val finalH = finalBoundsMaxY - finalBoundsMinY
                    if (finalW in 15..((originalW * 0.95f).toInt()) && finalH in 15..((originalH * 0.95f).toInt())) {
                        val rect = RectF(finalBoundsMinX.toFloat(), finalBoundsMinY.toFloat(), finalBoundsMaxX.toFloat(), finalBoundsMaxY.toFloat())
                        val newList = (detectedBubbles ?: emptyList()) + TyperBubble(rect, isOval = true)
                        setDetectedBubbles(newList)
                        invalidate()
                    }
                }
            }
        }.start()
    }

    fun addCustomInpaintPath(path: Path) {
        if (!path.isEmpty) {
            inpaintOps.add(InpaintOp(path, InpaintTool.LASSO, 0f))
            redoOps.clear()
            invalidate()
        }
    }

    private val inpaintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.RED
        style = Paint.Style.STROKE
        strokeWidth = brushSize
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        alpha = 128
    }

    private val eraserPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
        style = Paint.Style.STROKE
        strokeWidth = brushSize
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val smartSelectStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.CYAN
        style = Paint.Style.STROKE
        strokeWidth = 5f
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(15f, 10f), 0f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val lassoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.RED
        style = Paint.Style.FILL
        alpha = 128
    }

    private val lassoErasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
        style = Paint.Style.FILL
    }

    private val lassoStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.RED
        style = Paint.Style.STROKE
        strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /**
     * Computes the tight bounding box around all active inpaint operations.
     */
    fun getInpaintMaskBounds(): android.graphics.Rect {
        val bounds = android.graphics.RectF()
        if (inpaintOps.isEmpty()) {
            return android.graphics.Rect(0, 0, canvasWidth, canvasHeight)
        }
        for (op in inpaintOps) {
            val temp = android.graphics.RectF()
            op.path.computeBounds(temp, true)
            if (op.tool == InpaintTool.BRUSH || op.tool == InpaintTool.ERASER) {
                val sw = if (op.strokeWidth > 0f) op.strokeWidth else brushSize
                temp.inset(-sw / 2f - 2f, -sw / 2f - 2f)
            }
            bounds.union(temp)
        }
        val rect = android.graphics.Rect()
        bounds.roundOut(rect)
        if (inpaintMaskExpand != 0) {
            val pad = abs(inpaintMaskExpand) + 2
            rect.inset(-pad, -pad)
        }
        rect.left = rect.left.coerceIn(0, canvasWidth)
        rect.right = rect.right.coerceIn(0, canvasWidth)
        rect.top = rect.top.coerceIn(0, canvasHeight)
        rect.bottom = rect.bottom.coerceIn(0, canvasHeight)

        if (rect.isEmpty) {
            rect.set(0, 0, canvasWidth, canvasHeight)
        }
        return rect
    }

    /**
     * Splits the active inpaint mask into tight work regions.
     *
     * Marks that are close together are merged into a single cluster, so an ordinary edit stays
     * a single region. Clusters are additionally capped to 1024 px per side, which keeps every
     * bitmap allocated for inpainting bounded even on a 27,000 px canvas. Marks that are far
     * apart (for example one at the top and one at the bottom of a tall canvas) therefore become
     * separate regions instead of one canvas-sized union rectangle.
     */
    fun getInpaintMaskRegions(): List<android.graphics.Rect> {
        val fullCanvas = android.graphics.Rect(0, 0, canvasWidth, canvasHeight)
        if (inpaintOps.isEmpty()) return listOf(fullCanvas)

        val expandPad = if (inpaintMaskExpand != 0) abs(inpaintMaskExpand) + 2 else 0
        val opRects = ArrayList<android.graphics.Rect>(inpaintOps.size)
        for (op in inpaintOps) {
            val temp = android.graphics.RectF()
            op.path.computeBounds(temp, true)
            if (op.tool == InpaintTool.BRUSH || op.tool == InpaintTool.ERASER) {
                val sw = if (op.strokeWidth > 0f) op.strokeWidth else brushSize
                temp.inset(-sw / 2f - 2f, -sw / 2f - 2f)
            }
            if (expandPad > 0) {
                temp.inset(-expandPad.toFloat(), -expandPad.toFloat())
            }
            val rect = android.graphics.Rect()
            temp.roundOut(rect)
            rect.left = rect.left.coerceIn(0, canvasWidth)
            rect.top = rect.top.coerceIn(0, canvasHeight)
            rect.right = rect.right.coerceIn(0, canvasWidth)
            rect.bottom = rect.bottom.coerceIn(0, canvasHeight)
            if (!rect.isEmpty) opRects.add(rect)
        }
        if (opRects.isEmpty()) return listOf(fullCanvas)

        // Cluster nearby marks (union-find over a small proximity window).
        val parent = IntArray(opRects.size) { it }
        fun root(index: Int): Int {
            var current = index
            while (parent[current] != current) current = parent[current]
            return current
        }
        val proximity = 32
        for (i in opRects.indices) {
            for (j in i + 1 until opRects.size) {
                if (root(i) == root(j)) continue
                val a = opRects[i]
                val b = opRects[j]
                val near = a.left - proximity <= b.right && b.left - proximity <= a.right &&
                    a.top - proximity <= b.bottom && b.top - proximity <= a.bottom
                if (near) {
                    parent[root(i)] = root(j)
                }
            }
        }

        val clusterBounds = LinkedHashMap<Int, android.graphics.Rect>()
        val clusterMembers = LinkedHashMap<Int, MutableList<android.graphics.Rect>>()
        for (i in opRects.indices) {
            val key = root(i)
            val bounds = clusterBounds[key]
            if (bounds == null) {
                clusterBounds[key] = android.graphics.Rect(opRects[i])
                clusterMembers[key] = mutableListOf(opRects[i])
            } else {
                bounds.union(opRects[i])
                clusterMembers[key]?.add(opRects[i])
            }
        }

        // Cap every cluster and drop tiles that contain no mark.
        val maxRegion = 1024
        val overlap = 64
        val step = maxRegion - overlap
        val regions = ArrayList<android.graphics.Rect>()
        for ((key, bounds) in clusterBounds) {
            val members = clusterMembers[key] ?: emptyList()
            if (bounds.width() <= maxRegion && bounds.height() <= maxRegion) {
                regions.add(bounds)
                continue
            }
            var y = bounds.top
            while (y < bounds.bottom) {
                val bottom = minOf(bounds.bottom, y + maxRegion)
                var x = bounds.left
                while (x < bounds.right) {
                    val right = minOf(bounds.right, x + maxRegion)
                    val tile = android.graphics.Rect(x, y, right, bottom)
                    if (members.any { android.graphics.Rect.intersects(it, tile) }) {
                        regions.add(tile)
                    }
                    if (right >= bounds.right) break
                    x += step
                }
                if (bottom >= bounds.bottom) break
                y += step
            }
        }
        return if (regions.isEmpty()) listOf(fullCanvas) else regions
    }

    /**
     * Dilates (expand > 0) or erodes (expand < 0) a binary mask bitmap.
     * Uses OpenCV if available, or a fast fallback algorithm.
     */
    fun applyMaskMorphology(maskBitmap: android.graphics.Bitmap, expand: Int): android.graphics.Bitmap {
        if (expand == 0) return maskBitmap

        try {
            if (org.opencv.android.OpenCVLoader.initDebug()) {
                val srcMat = org.opencv.core.Mat()
                val alphaMat = org.opencv.core.Mat()
                val dstMat = org.opencv.core.Mat()

                org.opencv.android.Utils.bitmapToMat(maskBitmap, srcMat)
                // Extract Alpha channel (channel index 3 in RGBA Mat) so only actual mask ink is dilated/eroded
                org.opencv.core.Core.extractChannel(srcMat, alphaMat, 3)

                val radius = abs(expand)
                val kernelSize = radius * 2 + 1
                val kernel = org.opencv.imgproc.Imgproc.getStructuringElement(
                    org.opencv.imgproc.Imgproc.MORPH_ELLIPSE,
                    org.opencv.core.Size(kernelSize.toDouble(), kernelSize.toDouble())
                )

                if (expand > 0) {
                    org.opencv.imgproc.Imgproc.dilate(alphaMat, dstMat, kernel)
                } else {
                    org.opencv.imgproc.Imgproc.erode(alphaMat, dstMat, kernel)
                }

                // Construct RGBA output Mat where R=dstMat, G=dstMat, B=dstMat, and A=dstMat
                // (White 0xFFFFFFFF where mask ink is present, and fully transparent black 0x00000000 where A=0)
                // This ensures grayscale conversion in inpainting engines (e.g. COLOR_RGBA2GRAY) does not treat transparent pixels as white mask ink.
                val channels = java.util.ArrayList<org.opencv.core.Mat>(4)
                channels.add(dstMat)
                channels.add(dstMat)
                channels.add(dstMat)
                channels.add(dstMat)

                val outMat = org.opencv.core.Mat()
                org.opencv.core.Core.merge(channels, outMat)

                val outputBmp = android.graphics.Bitmap.createBitmap(maskBitmap.width, maskBitmap.height, android.graphics.Bitmap.Config.ARGB_8888)
                org.opencv.android.Utils.matToBitmap(outMat, outputBmp)

                srcMat.release()
                alphaMat.release()
                dstMat.release()
                outMat.release()
                kernel.release()

                maskBitmap.recycle()
                return outputBmp
            }
        } catch (e: Throwable) {
            android.util.Log.w("AstralCanvasView", "OpenCV morphology failed, using fallback", e)
        }

        // Fallback morphology using BitSet with Euclidean/circular disk structuring element
        val w = maskBitmap.width
        val h = maskBitmap.height
        val pixels = IntArray(w * h)
        maskBitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        var currentBitSet = java.util.BitSet(w * h)
        for (i in pixels.indices) {
            if ((pixels[i] ushr 24) > 128) {
                currentBitSet.set(i)
            }
        }

        val radius = abs(expand)
        val offsets = mutableListOf<Pair<Int, Int>>()
        for (dy in -radius..radius) {
            for (dx in -radius..radius) {
                if (dx * dx + dy * dy <= radius * radius) {
                    offsets.add(Pair(dx, dy))
                }
            }
        }

        val nextBitSet = java.util.BitSet(w * h)
        if (expand > 0) {
            for (y in 0 until h) {
                val yOff = y * w
                for (x in 0 until w) {
                    if (currentBitSet.get(yOff + x)) {
                        for (offset in offsets) {
                            val nx = x + offset.first
                            val ny = y + offset.second
                            if (nx in 0 until w && ny in 0 until h) {
                                nextBitSet.set(ny * w + nx)
                            }
                        }
                    }
                }
            }
            currentBitSet = nextBitSet
        } else {
            // Erosion: pixel remains set only if all disk neighbors are set
            for (y in 0 until h) {
                val yOff = y * w
                for (x in 0 until w) {
                    if (currentBitSet.get(yOff + x)) {
                        var allSet = true
                        for (offset in offsets) {
                            val nx = x + offset.first
                            val ny = y + offset.second
                            if (nx !in 0 until w || ny !in 0 until h || !currentBitSet.get(ny * w + nx)) {
                                allSet = false
                                break
                            }
                        }
                        if (allSet) {
                            nextBitSet.set(yOff + x)
                        }
                    }
                }
            }
            currentBitSet = nextBitSet
        }

        val outPixels = IntArray(w * h)
        for (i in 0 until w * h) {
            if (currentBitSet.get(i)) {
                outPixels[i] = Color.WHITE
            } else {
                outPixels[i] = Color.TRANSPARENT
            }
        }

        val outBmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        outBmp.setPixels(outPixels, 0, w, 0, 0, w, h)
        maskBitmap.recycle()
        return outBmp
    }

    /**
     * Changes whenever anything the expanded overlay depends on changes: an op is added, removed or
     * replaced (undo/redo restore new objects), the expand value or fallback stroke width changes, or
     * the crop rect moves.
     */
    private fun computeExpandedMaskCacheKey(rect: android.graphics.Rect): Int {
        var key = inpaintMaskExpand
        key = key * 31 + brushSize.toBits()
        key = key * 31 + inpaintOps.size
        key = key * 31 + rect.left
        key = key * 31 + rect.top
        key = key * 31 + rect.right
        key = key * 31 + rect.bottom
        for (op in inpaintOps) key = key * 31 + System.identityHashCode(op)
        return key
    }

    /**
     * Returns the expanded mask used for on-screen drawing, rebuilding it only when the mask changed.
     *
     * The cached bitmap is capped to [displayMaskMaxDim] px per side and drawn scaled into [rect], so a
     * mark spanning a very large canvas cannot allocate an unbounded buffer.
     */
    private fun getExpandedMaskForDisplay(rect: android.graphics.Rect): android.graphics.Bitmap? {
        val key = computeExpandedMaskCacheKey(rect)
        if (expandedMaskCacheKey == key) {
            val cached = expandedMaskCache
            return if (cached != null && !cached.isRecycled) cached else null
        }

        val longestSide = max(rect.width(), rect.height()).coerceAtLeast(1)
        val scale = if (longestSide > displayMaskMaxDim) {
            displayMaskMaxDim.toFloat() / longestSide
        } else {
            1f
        }

        val rebuilt = try {
            getInpaintMask(rect, scale)
        } catch (e: OutOfMemoryError) {
            android.util.Log.e("AstralCanvasView", "OOM building expanded mask for display", e)
            null
        }

        expandedMaskCache?.let { if (!it.isRecycled) it.recycle() }
        expandedMaskCache = rebuilt
        expandedMaskCacheKey = key
        return rebuilt
    }

    private fun recycleExpandedMaskCache() {
        expandedMaskCache?.let { if (!it.isRecycled) it.recycle() }
        expandedMaskCache = null
        expandedMaskCacheKey = Int.MIN_VALUE
    }

    /**
     * Generates the Inpaint mask on demand.
     * Note: This allocates a full bitmap. Use with care on large canvases.
     * Use getRegionAsBitmap for tiled access if possible.
     */
    fun getInpaintMask(): android.graphics.Bitmap {
        return getInpaintMask(android.graphics.Rect(0, 0, canvasWidth, canvasHeight))
    }

    /**
     * Overloaded version of getInpaintMask that generates a cropped mask within specific bounds.
     */
    fun getInpaintMask(bounds: android.graphics.Rect, scale: Float = 1f): android.graphics.Bitmap {
        val w = (bounds.width() * scale).roundToInt().coerceAtLeast(1)
        val h = (bounds.height() * scale).roundToInt().coerceAtLeast(1)
        val bmp = try {
            android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            android.util.Log.e("AstralCanvasView", "OOM generating inpaint mask")
            return android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
        }

        val canvas = Canvas(bmp)
        canvas.drawColor(Color.TRANSPARENT)

        // A display-only downscale keeps large canvases cheap; engine callers keep the default 1f.
        // Applied before the translate: canvas transforms affect points in reverse order, so the
        // translate has to come last for the crop offset to be scaled as well. Doing it the other
        // way maps a canvas point p to (scale * p - left) instead of (scale * (p - left)), which
        // shifts the whole mask by left * (1 - scale) and clips it once scale drops below 1.
        if (scale != 1f) canvas.scale(scale, scale)
        // Translate coordinates so they are drawn relative to the crop region
        canvas.translate(-bounds.left.toFloat(), -bounds.top.toFloat())

        val brushP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val eraseP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val lassoP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val lassoEraseP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
            style = Paint.Style.FILL
        }

        for (op in inpaintOps) {
            val path = op.path
            val sw = if (op.strokeWidth > 0f) op.strokeWidth else brushSize
            when(op.tool) {
                InpaintTool.BRUSH -> {
                    brushP.strokeWidth = sw
                    canvas.drawPath(path, brushP)
                }
                InpaintTool.ERASER -> {
                    eraseP.strokeWidth = sw
                    canvas.drawPath(path, eraseP)
                }
                InpaintTool.LASSO -> canvas.drawPath(path, lassoP)
                InpaintTool.LASSO_ERASER -> canvas.drawPath(path, lassoEraseP)
                InpaintTool.MAGIC_WAND -> canvas.drawPath(path, lassoP)
                InpaintTool.MAGIC_WAND_ERASER -> canvas.drawPath(path, lassoEraseP)
                InpaintTool.SMART_SELECT_TEXT -> canvas.drawPath(path, lassoP)
            }
        }

        if (inpaintMaskExpand != 0) {
            // The morphology radius lives in mask pixels, so it has to follow the display scale.
            val radius = if (scale == 1f) inpaintMaskExpand else {
                val scaled = (inpaintMaskExpand * scale).roundToInt()
                if (scaled == 0) (if (inpaintMaskExpand > 0) 1 else -1) else scaled
            }
            return applyMaskMorphology(bmp, radius)
        }

        return bmp
    }

    fun saveInpaintMaskState() {
        if (inpaintOps.isNotEmpty()) {
            val snapshot = inpaintOps.map { InpaintOp(Path(it.path), it.tool, it.strokeWidth) }
            inpaintMaskHistory.push(snapshot)
            if (inpaintMaskHistory.size > 10) {
                inpaintMaskHistory.removeAt(0)
            }
        }
    }

    fun restorePreviousInpaintMask(): Boolean {
        if (inpaintMaskHistory.isNotEmpty()) {
            val restored = inpaintMaskHistory.pop()
            inpaintOps.clear()
            inpaintOps.addAll(restored.map { InpaintOp(Path(it.path), it.tool, it.strokeWidth) })
            redoOps.clear()
            currentInpaintPath.reset()
            invalidate()
            return true
        }
        return false
    }

    fun clearInpaintMaskHistory() {
        inpaintMaskHistory.clear()
    }

    fun clearInpaintMask() {
        stopInpaintProcessingHighlight()
        inpaintOps.clear()
        redoOps.clear()
        currentInpaintPath.reset()
        invalidate()
    }

    /**
     * Highlights the selected inpaint areas while a cloud request is running: the mask tints to
     * the accent color, pulses, and a sheen keeps sweeping down it.
     */
    fun startInpaintProcessingHighlight() {
        if (inpaintOps.isEmpty()) return
        val bounds = getInpaintMaskBounds()
        if (bounds.width() <= 1 || bounds.height() <= 1) return
        val mask = getInpaintMask(bounds)
        highlightMaskBitmap?.let { if (!it.isRecycled) it.recycle() }
        highlightMaskBitmap = mask
        highlightRect = RectF(bounds)
        highlightAnimator?.cancel()
        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1600L
            repeatCount = ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener {
                val phase = it.animatedValue as Float
                highlightPhase = phase
                highlightPulse = (0.5f + 0.5f * Math.cos(phase * 2.0 * Math.PI).toFloat())
                invalidate()
            }
        }
        highlightAnimator = animator
        animator.start()
    }

    fun stopInpaintProcessingHighlight() {
        highlightAnimator?.cancel()
        highlightAnimator = null
        highlightPhase = 0f
        highlightPulse = 0f
        highlightMaskBitmap?.let { if (!it.isRecycled) it.recycle() }
        highlightMaskBitmap = null
        highlightRect = null
        invalidate()
    }

    /**
     * Wipes the inpaint mask away from top to bottom, revealing the freshly inpainted pixels under
     * it. Callers apply the new layer state first and clear the mask only in [onFinished].
     */
    fun playInpaintReveal(durationMs: Long = 900L, onFinished: () -> Unit = {}) {
        revealAnimator?.cancel()
        if (inpaintOps.isEmpty()) {
            onFinished()
            return
        }
        revealProgress = 0f
        invalidate()
        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = android.view.animation.AccelerateDecelerateInterpolator()
            addUpdateListener {
                revealProgress = it.animatedValue as Float
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: android.animation.Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: android.animation.Animator) {
                    revealAnimator = null
                    revealProgress = -1f
                    invalidate()
                    if (!cancelled) onFinished()
                }
            })
        }
        revealAnimator = animator
        animator.start()
    }

    private fun drawInpaintMaskEffect(canvas: Canvas, bounds: RectF) {
        val mask = highlightMaskBitmap
        val maskRect = highlightRect
        if (mask != null && !mask.isRecycled && maskRect != null && maskRect.width() > 0f) {
            val saveCount = canvas.saveLayer(maskRect, null)
            highlightFillPaint.alpha = (180 + 60 * highlightPulse).toInt().coerceIn(0, 255)
            canvas.drawBitmap(mask, null, maskRect, highlightFillPaint)
            val bandHeight = (maskRect.height() * 0.25f)
                .coerceAtLeast(24f * resources.displayMetrics.density)
            val bandTop = maskRect.top + maskRect.height() * highlightPhase - bandHeight / 2f
            highlightSweepPaint.shader = LinearGradient(
                0f, bandTop, 0f, bandTop + bandHeight,
                intArrayOf(Color.TRANSPARENT, 0x99FFFFFF.toInt(), Color.TRANSPARENT),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawRect(maskRect, highlightSweepPaint)
            highlightSweepPaint.shader = null
            canvas.restoreToCount(saveCount)
        }
        if (revealProgress >= 0f) {
            val y = canvasHeight * revealProgress
            val left = bounds.left.coerceIn(0f, canvasWidth.toFloat())
            val right = bounds.right.coerceIn(0f, canvasWidth.toFloat())
            val glowHeight = 28f * resources.displayMetrics.density
            revealGlowPaint.shader = LinearGradient(
                0f, y - glowHeight, 0f, y + glowHeight,
                intArrayOf(Color.TRANSPARENT, 0x66FFFFFF, Color.TRANSPARENT),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawRect(left, y - glowHeight, right, y + glowHeight, revealGlowPaint)
            revealGlowPaint.shader = null
            revealLinePaint.alpha = 235
            canvas.drawRect(left, y - 1.5f * resources.displayMetrics.density, right, y + 1.5f * resources.displayMetrics.density, revealLinePaint)
        }
    }

    fun undoInpaintMask(): Boolean {
        if (inpaintOps.isNotEmpty()) {
            val last = inpaintOps.removeAt(inpaintOps.size - 1)
            redoOps.add(last)
            invalidate()
            return true
        }
        return false
    }

    fun redoInpaintMask(): Boolean {
        if (redoOps.isNotEmpty()) {
            val last = redoOps.removeAt(redoOps.size - 1)
            inpaintOps.add(last)
            invalidate()
            return true
        }
        return false
    }

    fun addInpaintMask(rects: List<RectF>) {
        if (!isInpaintMode) return

        val prefs = context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)
        val padding = prefs.getInt("inpaint_text_padding", 2).toFloat()

        var addedAny = false
        for (rect in rects) {
            val paddedRect = RectF(rect)
            if (padding != 0f) {
                paddedRect.inset(-padding, -padding)
            }

            val path = Path()
            path.addRect(paddedRect, Path.Direction.CW)
            if (!path.isEmpty) {
                inpaintOps.add(InpaintOp(path, InpaintTool.LASSO, 0f))
                addedAny = true
            }
        }
        if (addedAny) {
            redoOps.clear()
            invalidate()
        }
    }

    fun setInpaintMode(enabled: Boolean) {
        isInpaintMode = enabled
        if (enabled) {
            // Re-enabled Hardware Acceleration thanks to Tiled Rendering
            setLayerType(LAYER_TYPE_HARDWARE, null)
            selectLayer(null)
            currentMode = Mode.INPAINT
        } else {
            setLayerType(LAYER_TYPE_HARDWARE, null)
            currentMode = Mode.NONE
        }
        invalidate()
    }

    fun isRawPanelLoaded(): Boolean {
        return rawPanelTiles.isNotEmpty()
    }


    fun enterCutMode() {
        if (selectedLayer is ImageLayer) {
            val layer = selectedLayer as ImageLayer
            val w = layer.getWidth()
            val h = layer.getHeight()
            // Init points relative to layer center (Local Space)
            cutPoints = floatArrayOf(
                -w/2f, -h/2f, // TL
                w/2f, -h/2f,  // TR
                w/2f, h/2f,   // BR
                -w/2f, h/2f   // BL
            )
            invalidate()
        }
    }

    fun exitCutMode() {
        cutPoints = null
        currentMode = Mode.NONE
        invalidate()
    }

    fun isCutModeActive(): Boolean = cutPoints != null

    fun applyCut() {
        val layer = selectedLayer as? ImageLayer ?: return
        val pts = cutPoints ?: return

        // pts are in local layer space relative to (0,0) center.
        // We need to map them to Bitmap coordinates.
        // Bitmap (0,0) corresponds to local (-w/2, -h/2).
        val w = layer.getWidth()
        val h = layer.getHeight()
        val offsetX = w / 2f
        val offsetY = h / 2f

        val path = Path()
        path.moveTo(pts[0] + offsetX, pts[1] + offsetY)
        path.lineTo(pts[2] + offsetX, pts[3] + offsetY)
        path.lineTo(pts[4] + offsetX, pts[5] + offsetY)
        path.lineTo(pts[6] + offsetX, pts[7] + offsetY)
        path.close()

        // Calculate bounding box of the cut path
        val bounds = RectF()
        path.computeBounds(bounds, true)

        if (bounds.width() <= 0 || bounds.height() <= 0) return

        // Create new bitmap
        try {
            val newBitmap = android.graphics.Bitmap.createBitmap(
                bounds.width().toInt(),
                bounds.height().toInt(),
                android.graphics.Bitmap.Config.ARGB_8888
            )
            val canvas = Canvas(newBitmap)

            // Translate so that the top-left of the bounds is at (0,0)
            canvas.translate(-bounds.left, -bounds.top)

            val paint = Paint(Paint.ANTI_ALIAS_FLAG)

            // Draw path as mask
            canvas.drawPath(path, paint)

            // Draw original bitmap with SRC_IN to keep only intersection
            paint.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN)
            canvas.drawBitmap(layer.bitmap, 0f, 0f, paint)

            // Update Layer
            com.astral.typer.utils.UndoManager.saveState(layers) // Save before modifying
            layer.bitmap = newBitmap

            // We need to adjust layer position because the center has changed!
            val localCenterShiftX = bounds.centerX() - offsetX
            val localCenterShiftY = bounds.centerY() - offsetY

            // Transform shift to global
            val rad = Math.toRadians(layer.rotation.toDouble())
            val cos = Math.cos(rad)
            val sin = Math.sin(rad)

            val globalShiftX = (localCenterShiftX * layer.scaleX * cos - localCenterShiftY * layer.scaleY * sin).toFloat()
            val globalShiftY = (localCenterShiftX * layer.scaleX * sin + localCenterShiftY * layer.scaleY * cos).toFloat()

            layer.x += globalShiftX
            layer.y += globalShiftY

            // Reset state
            exitCutMode()

        } catch (e: Exception) {
            android.util.Log.e("AstralCanvasView", "Cut Failed", e)
        }
    }

    // ==================== CUT CANVAS MODE ====================
    enum class CutCanvasHandle {
        NONE, TL, TR, BR, BL, LEFT, TOP, RIGHT, BOTTOM, MOVE
    }

    var isCutCanvasMode: Boolean = false
        private set

    private var cutCanvasQuarterTurns: Int = 0
    private var cutCanvasMirrorH: Boolean = false
    private var cutCanvasMirrorV: Boolean = false
    private var cutCanvasFineAngle: Float = 0f

    private val cutCanvasCropRect = RectF()
    private val cutCanvasBaseCropRect = RectF()
    private var cutCanvasAspectLocked: Boolean = false
    private var cutCanvasLockedRatio: Float = 0f // width / height

    private var cutCanvasDragHandle = CutCanvasHandle.NONE
    private val cutCanvasDragStartRect = RectF()
    private var cutCanvasDragStartX = 0f
    private var cutCanvasDragStartY = 0f

    private var cutCanvasGridAlpha: Float = 0f
    private var cutCanvasGridAnimator: android.animation.ValueAnimator? = null
    private val hideCutCanvasGridRunnable = Runnable { animateCutCanvasGrid(0f, 240L) }

    var onCutCanvasBoundsChanged: ((Int, Int) -> Unit)? = null
    var onCutCanvasAngleSynced: ((Float) -> Unit)? = null

    private val cutCanvasScrimPaint = Paint().apply {
        color = Color.argb(175, 0, 0, 0)
        style = Paint.Style.FILL
    }
    private val cutCanvasBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
    }
    private val cutCanvasBorderShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(140, 0, 0, 0)
        style = Paint.Style.STROKE
    }
    private val cutCanvasGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
    }
    private val cutCanvasHandlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.SQUARE
    }
    private val cutCanvasHandleShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(150, 0, 0, 0)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.SQUARE
    }

    private fun getCutCanvasBaseWidth(): Float {
        return if (cutCanvasQuarterTurns % 2 == 0) canvasWidth.toFloat() else canvasHeight.toFloat()
    }

    private fun getCutCanvasBaseHeight(): Float {
        return if (cutCanvasQuarterTurns % 2 == 0) canvasHeight.toFloat() else canvasWidth.toFloat()
    }

    fun getCutCanvasOriginalRatio(): Float {
        val bw = getCutCanvasBaseWidth()
        val bh = getCutCanvasBaseHeight()
        return if (bh > 0f) bw / bh else 1f
    }

    fun getCutCanvasFineAngle(): Float = cutCanvasFineAngle
    fun isCutCanvasAspectLocked(): Boolean = cutCanvasAspectLocked
    fun isCutCanvasMirrorH(): Boolean = cutCanvasMirrorH
    fun isCutCanvasMirrorV(): Boolean = cutCanvasMirrorV

    fun getCutCanvasOutputSize(): Pair<Int, Int> {
        val w = cutCanvasCropRect.width().roundToInt().coerceAtLeast(1)
        val h = cutCanvasCropRect.height().roundToInt().coerceAtLeast(1)
        return Pair(w, h)
    }

    fun enterCutCanvasMode() {
        isCutCanvasMode = true
        selectLayer(null)
        cutCanvasQuarterTurns = 0
        cutCanvasMirrorH = false
        cutCanvasMirrorV = false
        cutCanvasFineAngle = 0f
        cutCanvasAspectLocked = false
        cutCanvasLockedRatio = if (canvasHeight > 0) canvasWidth.toFloat() / canvasHeight.toFloat() else 1f
        cutCanvasDragHandle = CutCanvasHandle.NONE
        cutCanvasGridAlpha = 0f
        cutCanvasCropRect.set(0f, 0f, canvasWidth.toFloat(), canvasHeight.toFloat())
        cutCanvasBaseCropRect.set(cutCanvasCropRect)
        currentMode = Mode.NONE
        post {
            centerCutCanvasInViewport()
            notifyCutCanvasBounds()
        }
        invalidate()
    }

    fun exitCutCanvasMode() {
        isCutCanvasMode = false
        cutCanvasDragHandle = CutCanvasHandle.NONE
        removeCallbacks(hideCutCanvasGridRunnable)
        cutCanvasGridAnimator?.cancel()
        cutCanvasGridAlpha = 0f
        currentMode = Mode.NONE
        post { centerCanvas() }
        invalidate()
    }

    fun centerCutCanvasInViewport() {
        val bw = getCutCanvasBaseWidth()
        val bh = getCutCanvasBaseHeight()
        if (width <= 0 || height <= 0 || bw <= 0f || bh <= 0f) return
        val padding = 0.86f
        val scaleX = (width * padding) / bw
        val scaleY = (height * padding) / bh
        val scale = min(scaleX, scaleY)
        val dx = (width - bw * scale) / 2f
        val dy = (height - bh * scale) / 2f
        viewMatrix.reset()
        viewMatrix.postScale(scale, scale)
        viewMatrix.postTranslate(dx, dy)
        invalidate()
    }

    fun setCutCanvasInteracting(interacting: Boolean) {
        if (!isCutCanvasMode) return
        removeCallbacks(hideCutCanvasGridRunnable)
        if (interacting) {
            animateCutCanvasGrid(1f, 100L)
        } else {
            postDelayed(hideCutCanvasGridRunnable, 350L)
        }
    }

    private fun animateCutCanvasGrid(target: Float, durationMs: Long) {
        cutCanvasGridAnimator?.cancel()
        if (abs(cutCanvasGridAlpha - target) < 0.01f) {
            cutCanvasGridAlpha = target
            invalidate()
            return
        }
        cutCanvasGridAnimator = android.animation.ValueAnimator.ofFloat(cutCanvasGridAlpha, target).apply {
            duration = durationMs
            addUpdateListener {
                cutCanvasGridAlpha = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    fun setCutCanvasFineAngle(deg: Float) {
        if (!isCutCanvasMode) return
        val clamped = deg.coerceIn(-45f, 45f)
        if (clamped == cutCanvasFineAngle) return
        cutCanvasFineAngle = clamped
        recomputeCropForFineAngle()
        notifyCutCanvasBounds()
        invalidate()
    }

    fun rotateCutCanvas90() {
        if (!isCutCanvasMode) return
        val oldBaseH = getCutCanvasBaseHeight()
        cutCanvasQuarterTurns = (cutCanvasQuarterTurns + 1) % 4

        // Rotate crop rects 90° clockwise into the new base space
        fun rotateRectCW(r: RectF) {
            val nl = oldBaseH - r.bottom
            val nt = r.left
            val nr = oldBaseH - r.top
            val nb = r.right
            r.set(nl, nt, nr, nb)
        }
        rotateRectCW(cutCanvasCropRect)
        rotateRectCW(cutCanvasBaseCropRect)

        if (cutCanvasAspectLocked && cutCanvasLockedRatio > 0f) {
            cutCanvasLockedRatio = 1f / cutCanvasLockedRatio
        }

        recomputeCropForFineAngle()
        centerCutCanvasInViewport()
        notifyCutCanvasBounds()
        invalidate()
    }

    fun toggleCutCanvasMirrorH() {
        if (!isCutCanvasMode) return
        val bw = getCutCanvasBaseWidth()
        cutCanvasMirrorH = !cutCanvasMirrorH
        cutCanvasCropRect.set(bw - cutCanvasCropRect.right, cutCanvasCropRect.top, bw - cutCanvasCropRect.left, cutCanvasCropRect.bottom)
        cutCanvasBaseCropRect.set(bw - cutCanvasBaseCropRect.right, cutCanvasBaseCropRect.top, bw - cutCanvasBaseCropRect.left, cutCanvasBaseCropRect.bottom)
        if (cutCanvasFineAngle != 0f) {
            cutCanvasFineAngle = -cutCanvasFineAngle
            onCutCanvasAngleSynced?.invoke(cutCanvasFineAngle)
        }
        recomputeCropForFineAngle()
        notifyCutCanvasBounds()
        invalidate()
    }

    fun toggleCutCanvasMirrorV() {
        if (!isCutCanvasMode) return
        val bh = getCutCanvasBaseHeight()
        cutCanvasMirrorV = !cutCanvasMirrorV
        cutCanvasCropRect.set(cutCanvasCropRect.left, bh - cutCanvasCropRect.bottom, cutCanvasCropRect.right, bh - cutCanvasCropRect.top)
        cutCanvasBaseCropRect.set(cutCanvasBaseCropRect.left, bh - cutCanvasBaseCropRect.bottom, cutCanvasBaseCropRect.right, bh - cutCanvasBaseCropRect.top)
        if (cutCanvasFineAngle != 0f) {
            cutCanvasFineAngle = -cutCanvasFineAngle
            onCutCanvasAngleSynced?.invoke(cutCanvasFineAngle)
        }
        recomputeCropForFineAngle()
        notifyCutCanvasBounds()
        invalidate()
    }

    fun setCutCanvasAspectLocked(locked: Boolean) {
        if (!isCutCanvasMode) return
        cutCanvasAspectLocked = locked
        if (locked && cutCanvasCropRect.height() > 0f) {
            cutCanvasLockedRatio = cutCanvasCropRect.width() / cutCanvasCropRect.height()
        }
    }

    fun setCutCanvasAspectRatio(ratio: Float?, locked: Boolean) {
        if (!isCutCanvasMode) return
        cutCanvasAspectLocked = locked
        if (ratio == null || ratio <= 0f) {
            return
        }
        cutCanvasLockedRatio = ratio
        val bw = getCutCanvasBaseWidth()
        val bh = getCutCanvasBaseHeight()
        val rad = Math.toRadians(cutCanvasFineAngle.toDouble())
        val cosA = abs(kotlin.math.cos(rad)).toFloat()
        val sinA = abs(kotlin.math.sin(rad)).toFloat()

        // Largest rectangle of aspect ratio `ratio` that fits inside the rotated image
        val rxUnit = ratio * cosA + 1f * sinA
        val ryUnit = ratio * sinA + 1f * cosA
        val maxHalfH = minOf(
            if (rxUnit > 0f) (bw * 0.5f) / rxUnit else bh * 0.5f,
            if (ryUnit > 0f) (bh * 0.5f) / ryUnit else bh * 0.5f
        )
        val halfW = maxHalfH * ratio
        val halfH = maxHalfH
        val cx = bw * 0.5f
        val cy = bh * 0.5f
        cutCanvasCropRect.set(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
        cutCanvasBaseCropRect.set(cutCanvasCropRect)
        notifyCutCanvasBounds()
        invalidate()
    }

    private fun notifyCutCanvasBounds() {
        val (w, h) = getCutCanvasOutputSize()
        onCutCanvasBoundsChanged?.invoke(w, h)
    }

    /**
     * Recomputes cutCanvasCropRect from cutCanvasBaseCropRect for the current fineAngle,
     * seamlessly shrinking when hitting the rotated image boundary and expanding back
     * as the angle returns toward 0°.
     */
    private fun recomputeCropForFineAngle() {
        val bw = getCutCanvasBaseWidth()
        val bh = getCutCanvasBaseHeight()
        if (bw <= 0f || bh <= 0f) return

        val hw = (cutCanvasBaseCropRect.width() * 0.5f).coerceAtLeast(1f)
        val hh = (cutCanvasBaseCropRect.height() * 0.5f).coerceAtLeast(1f)
        val cx = cutCanvasBaseCropRect.centerX()
        val cy = cutCanvasBaseCropRect.centerY()

        val rad = Math.toRadians(cutCanvasFineAngle.toDouble())
        val cosT = kotlin.math.cos(rad).toFloat()
        val sinT = kotlin.math.sin(rad).toFloat()
        val absCos = abs(cosT)
        val absSin = abs(sinT)

        val rx = hw * absCos + hh * absSin
        val ry = hw * absSin + hh * absCos

        val maxScaleW = if (rx > 0f) (bw * 0.5f) / rx else 1f
        val maxScaleH = if (ry > 0f) (bh * 0.5f) / ry else 1f
        val fitScale = minOf(1f, maxScaleW, maxScaleH)

        val hwEff = hw * fitScale
        val hhEff = hh * fitScale
        val rxEff = rx * fitScale
        val ryEff = ry * fitScale

        val imgCx = bw * 0.5f
        val imgCy = bh * 0.5f
        val dx = cx - imgCx
        val dy = cy - imgCy

        // Rotate center by -theta into unrotated image space
        val icx = (imgCx + dx * cosT + dy * sinT).coerceIn(rxEff, bw - rxEff)
        val icy = (imgCy - dx * sinT + dy * cosT).coerceIn(ryEff, bh - ryEff)

        // Rotate clamped center back by +theta into upright crop space
        val cdx = icx - imgCx
        val cdy = icy - imgCy
        val cxEff = imgCx + cdx * cosT - cdy * sinT
        val cyEff = imgCy + cdx * sinT + cdy * cosT

        cutCanvasCropRect.set(cxEff - hwEff, cyEff - hhEff, cxEff + hwEff, cyEff + hhEff)
    }

    private fun isRectInsideRotatedImage(r: RectF): Boolean {
        val bw = getCutCanvasBaseWidth()
        val bh = getCutCanvasBaseHeight()
        if (r.width() <= 0f || r.height() <= 0f) return false
        val hw = r.width() * 0.5f
        val hh = r.height() * 0.5f
        val rad = Math.toRadians(cutCanvasFineAngle.toDouble())
        val cosT = kotlin.math.cos(rad).toFloat()
        val sinT = kotlin.math.sin(rad).toFloat()
        val absCos = abs(cosT)
        val absSin = abs(sinT)

        val rx = hw * absCos + hh * absSin
        val ry = hw * absSin + hh * absCos
        if (rx > bw * 0.5f + 0.01f || ry > bh * 0.5f + 0.01f) return false

        val imgCx = bw * 0.5f
        val imgCy = bh * 0.5f
        val dx = r.centerX() - imgCx
        val dy = r.centerY() - imgCy
        val icx = imgCx + dx * cosT + dy * sinT
        val icy = imgCy - dx * sinT + dy * cosT

        return icx >= rx - 0.01f && icx <= bw - rx + 0.01f &&
               icy >= ry - 0.01f && icy <= bh - ry + 0.01f
    }

    private fun clampMovingRectToRotatedImage(r: RectF) {
        val bw = getCutCanvasBaseWidth()
        val bh = getCutCanvasBaseHeight()
        val hw = r.width() * 0.5f
        val hh = r.height() * 0.5f
        val rad = Math.toRadians(cutCanvasFineAngle.toDouble())
        val cosT = kotlin.math.cos(rad).toFloat()
        val sinT = kotlin.math.sin(rad).toFloat()
        val rx = hw * abs(cosT) + hh * abs(sinT)
        val ry = hw * abs(sinT) + hh * abs(cosT)

        val imgCx = bw * 0.5f
        val imgCy = bh * 0.5f
        val dx = r.centerX() - imgCx
        val dy = r.centerY() - imgCy
        val icx = (imgCx + dx * cosT + dy * sinT).coerceIn(rx.coerceAtMost(bw * 0.5f), (bw - rx).coerceAtLeast(bw * 0.5f))
        val icy = (imgCy - dx * sinT + dy * cosT).coerceIn(ry.coerceAtMost(bh * 0.5f), (bh - ry).coerceAtLeast(bh * 0.5f))

        val cdx = icx - imgCx
        val cdy = icy - imgCy
        val cxEff = imgCx + cdx * cosT - cdy * sinT
        val cyEff = imgCy + cdx * sinT + cdy * cosT
        r.set(cxEff - hw, cyEff - hh, cxEff + hw, cyEff + hh)
    }

    private fun binarySearchValidRect(validPrev: RectF, target: RectF): RectF {
        if (isRectInsideRotatedImage(target)) return target
        var lo = 0f
        var hi = 1f
        val test = RectF()
        for (i in 0 until 14) {
            val mid = (lo + hi) * 0.5f
            test.set(
                validPrev.left + (target.left - validPrev.left) * mid,
                validPrev.top + (target.top - validPrev.top) * mid,
                validPrev.right + (target.right - validPrev.right) * mid,
                validPrev.bottom + (target.bottom - validPrev.bottom) * mid
            )
            if (isRectInsideRotatedImage(test)) {
                lo = mid
            } else {
                hi = mid
            }
        }
        return RectF(
            validPrev.left + (target.left - validPrev.left) * lo,
            validPrev.top + (target.top - validPrev.top) * lo,
            validPrev.right + (target.right - validPrev.right) * lo,
            validPrev.bottom + (target.bottom - validPrev.bottom) * lo
        )
    }

    private fun handleCutCanvasTouch(event: MotionEvent, cx: Float, cy: Float, pointerCount: Int): Boolean {
        if (pointerCount >= 2 || currentMode == Mode.PAN_ZOOM) {
            cutCanvasDragHandle = CutCanvasHandle.NONE
            currentMode = Mode.PAN_ZOOM
            scaleDetector.onTouchEvent(event)
            gestureDetector.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                currentMode = Mode.NONE
                setCutCanvasInteracting(false)
                invalidate()
            }
            return true
        }

        val viewScale = getCurrentViewScale().coerceAtLeast(0.01f)
        val cornerHitRadius = (34f * resources.displayMetrics.density) / viewScale
        val edgeHitBand = (26f * resources.displayMetrics.density) / viewScale

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cutCanvasDragStartX = cx
                cutCanvasDragStartY = cy
                cutCanvasDragStartRect.set(cutCanvasCropRect)

                val r = cutCanvasCropRect
                cutCanvasDragHandle = when {
                    getDistance(cx, cy, r.left, r.top) <= cornerHitRadius -> CutCanvasHandle.TL
                    getDistance(cx, cy, r.right, r.top) <= cornerHitRadius -> CutCanvasHandle.TR
                    getDistance(cx, cy, r.right, r.bottom) <= cornerHitRadius -> CutCanvasHandle.BR
                    getDistance(cx, cy, r.left, r.bottom) <= cornerHitRadius -> CutCanvasHandle.BL
                    abs(cx - r.left) <= edgeHitBand && cy in (r.top - edgeHitBand)..(r.bottom + edgeHitBand) -> CutCanvasHandle.LEFT
                    abs(cx - r.right) <= edgeHitBand && cy in (r.top - edgeHitBand)..(r.bottom + edgeHitBand) -> CutCanvasHandle.RIGHT
                    abs(cy - r.top) <= edgeHitBand && cx in (r.left - edgeHitBand)..(r.right + edgeHitBand) -> CutCanvasHandle.TOP
                    abs(cy - r.bottom) <= edgeHitBand && cx in (r.left - edgeHitBand)..(r.right + edgeHitBand) -> CutCanvasHandle.BOTTOM
                    r.contains(cx, cy) -> CutCanvasHandle.MOVE
                    else -> CutCanvasHandle.NONE
                }

                if (cutCanvasDragHandle != CutCanvasHandle.NONE) {
                    setCutCanvasInteracting(true)
                } else {
                    // Single-finger drag outside crop box pans the viewport smoothly
                    currentMode = Mode.PAN_ZOOM
                    gestureDetector.onTouchEvent(event)
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (cutCanvasDragHandle == CutCanvasHandle.NONE) {
                    return true
                }
                val dx = cx - cutCanvasDragStartX
                val dy = cy - cutCanvasDragStartY
                val bw = getCutCanvasBaseWidth()
                val bh = getCutCanvasBaseHeight()
                val minDim = minOf(32f, bw * 0.1f, bh * 0.1f).coerceAtLeast(8f)

                if (cutCanvasDragHandle == CutCanvasHandle.MOVE) {
                    val moved = RectF(
                        cutCanvasDragStartRect.left + dx,
                        cutCanvasDragStartRect.top + dy,
                        cutCanvasDragStartRect.right + dx,
                        cutCanvasDragStartRect.bottom + dy
                    )
                    clampMovingRectToRotatedImage(moved)
                    cutCanvasCropRect.set(moved)
                    cutCanvasBaseCropRect.set(moved)
                    notifyCutCanvasBounds()
                    invalidate()
                    return true
                }

                val prevValid = RectF(cutCanvasCropRect)
                val start = cutCanvasDragStartRect
                val candidate = RectF(start)

                val locked = cutCanvasAspectLocked && cutCanvasLockedRatio > 0f
                val ratio = cutCanvasLockedRatio

                when (cutCanvasDragHandle) {
                    CutCanvasHandle.TL -> {
                        val ax = start.right
                        val ay = start.bottom
                        var w = (ax - (start.left + dx)).coerceAtLeast(minDim)
                        var h = (ay - (start.top + dy)).coerceAtLeast(minDim)
                        if (locked) {
                            val projW = ((w + h * ratio) * 0.5f).coerceAtLeast(minDim)
                            val projH = (projW / ratio).coerceAtLeast(minDim)
                            w = projH * ratio
                            h = projH
                        }
                        candidate.set(ax - w, ay - h, ax, ay)
                    }
                    CutCanvasHandle.TR -> {
                        val ax = start.left
                        val ay = start.bottom
                        var w = ((start.right + dx) - ax).coerceAtLeast(minDim)
                        var h = (ay - (start.top + dy)).coerceAtLeast(minDim)
                        if (locked) {
                            val projW = ((w + h * ratio) * 0.5f).coerceAtLeast(minDim)
                            val projH = (projW / ratio).coerceAtLeast(minDim)
                            w = projH * ratio
                            h = projH
                        }
                        candidate.set(ax, ay - h, ax + w, ay)
                    }
                    CutCanvasHandle.BR -> {
                        val ax = start.left
                        val ay = start.top
                        var w = ((start.right + dx) - ax).coerceAtLeast(minDim)
                        var h = ((start.bottom + dy) - ay).coerceAtLeast(minDim)
                        if (locked) {
                            val projW = ((w + h * ratio) * 0.5f).coerceAtLeast(minDim)
                            val projH = (projW / ratio).coerceAtLeast(minDim)
                            w = projH * ratio
                            h = projH
                        }
                        candidate.set(ax, ay, ax + w, ay + h)
                    }
                    CutCanvasHandle.BL -> {
                        val ax = start.right
                        val ay = start.top
                        var w = (ax - (start.left + dx)).coerceAtLeast(minDim)
                        var h = ((start.bottom + dy) - ay).coerceAtLeast(minDim)
                        if (locked) {
                            val projW = ((w + h * ratio) * 0.5f).coerceAtLeast(minDim)
                            val projH = (projW / ratio).coerceAtLeast(minDim)
                            w = projH * ratio
                            h = projH
                        }
                        candidate.set(ax - w, ay, ax, ay + h)
                    }
                    CutCanvasHandle.LEFT -> {
                        val w = (start.right - (start.left + dx)).coerceAtLeast(minDim)
                        if (locked) {
                            val h = (w / ratio).coerceAtLeast(minDim)
                            val effW = h * ratio
                            val midY = start.centerY()
                            candidate.set(start.right - effW, midY - h * 0.5f, start.right, midY + h * 0.5f)
                        } else {
                            candidate.set(start.right - w, start.top, start.right, start.bottom)
                        }
                    }
                    CutCanvasHandle.RIGHT -> {
                        val w = ((start.right + dx) - start.left).coerceAtLeast(minDim)
                        if (locked) {
                            val h = (w / ratio).coerceAtLeast(minDim)
                            val effW = h * ratio
                            val midY = start.centerY()
                            candidate.set(start.left, midY - h * 0.5f, start.left + effW, midY + h * 0.5f)
                        } else {
                            candidate.set(start.left, start.top, start.left + w, start.bottom)
                        }
                    }
                    CutCanvasHandle.TOP -> {
                        val h = (start.bottom - (start.top + dy)).coerceAtLeast(minDim)
                        if (locked) {
                            val w = (h * ratio).coerceAtLeast(minDim)
                            val effH = w / ratio
                            val midX = start.centerX()
                            candidate.set(midX - w * 0.5f, start.bottom - effH, midX + w * 0.5f, start.bottom)
                        } else {
                            candidate.set(start.left, start.bottom - h, start.right, start.bottom)
                        }
                    }
                    CutCanvasHandle.BOTTOM -> {
                        val h = ((start.bottom + dy) - start.top).coerceAtLeast(minDim)
                        if (locked) {
                            val w = (h * ratio).coerceAtLeast(minDim)
                            val effH = w / ratio
                            val midX = start.centerX()
                            candidate.set(midX - w * 0.5f, start.top, midX + w * 0.5f, start.top + effH)
                        } else {
                            candidate.set(start.left, start.top, start.right, start.top + h)
                        }
                    }
                    else -> {}
                }

                val resolved = if (isRectInsideRotatedImage(candidate)) {
                    candidate
                } else if (!locked && cutCanvasDragHandle in setOf(CutCanvasHandle.TL, CutCanvasHandle.TR, CutCanvasHandle.BR, CutCanvasHandle.BL)) {
                    // Allow sliding smoothly along one axis when the other hits the rotated boundary
                    val tryYOnly = RectF(prevValid.left, candidate.top, prevValid.right, candidate.bottom)
                    val tryXOnly = RectF(candidate.left, prevValid.top, candidate.right, prevValid.bottom)
                    when {
                        isRectInsideRotatedImage(tryYOnly) -> binarySearchValidRect(tryYOnly, candidate)
                        isRectInsideRotatedImage(tryXOnly) -> binarySearchValidRect(tryXOnly, candidate)
                        else -> binarySearchValidRect(prevValid, candidate)
                    }
                } else {
                    binarySearchValidRect(prevValid, candidate)
                }

                cutCanvasCropRect.set(resolved)
                cutCanvasBaseCropRect.set(resolved)
                notifyCutCanvasBounds()
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                cutCanvasDragHandle = CutCanvasHandle.NONE
                setCutCanvasInteracting(false)
                invalidate()
                return true
            }
        }
        return true
    }

    /**
     * Draws the Cut Canvas overlay (dimmed scrim, crop border, L-handles, edge bars,
     * and adaptive 3x3 / 6x6 / 9x9 grid that fades out when idle) in screen space.
     */
    private fun drawCutCanvasOverlayScreenSpace(canvas: Canvas) {
        val screenRect = RectF(cutCanvasCropRect)
        viewMatrix.mapRect(screenRect)

        val vw = width.toFloat()
        val vh = height.toFloat()
        val d = resources.displayMetrics.density

        // 1. Dark dimmed scrim outside the crop box
        canvas.drawRect(0f, 0f, vw, screenRect.top.coerceAtLeast(0f), cutCanvasScrimPaint)
        canvas.drawRect(0f, screenRect.bottom.coerceAtMost(vh), vw, vh, cutCanvasScrimPaint)
        canvas.drawRect(0f, screenRect.top.coerceAtLeast(0f), screenRect.left.coerceAtLeast(0f), screenRect.bottom.coerceAtMost(vh), cutCanvasScrimPaint)
        canvas.drawRect(screenRect.right.coerceAtMost(vw), screenRect.top.coerceAtLeast(0f), vw, screenRect.bottom.coerceAtMost(vh), cutCanvasScrimPaint)

        // 2. Adaptive Grid (3x3 base, multiplies to 6x6 or 9x9 on large canvases; fades out when idle)
        if (cutCanvasGridAlpha > 0.01f) {
            val cropW = cutCanvasCropRect.width()
            val cropH = cutCanvasCropRect.height()
            val cols = when {
                cropW >= 4000f -> 9
                cropW >= 2000f -> 6
                else -> 3
            }
            val rows = when {
                cropH >= 4000f -> 9
                cropH >= 2000f -> 6
                else -> 3
            }
            cutCanvasGridPaint.strokeWidth = 1f * d
            cutCanvasGridPaint.alpha = (cutCanvasGridAlpha * 165f).roundToInt().coerceIn(0, 255)

            for (c in 1 until cols) {
                val x = screenRect.left + screenRect.width() * (c.toFloat() / cols)
                canvas.drawLine(x, screenRect.top, x, screenRect.bottom, cutCanvasGridPaint)
            }
            for (r in 1 until rows) {
                val y = screenRect.top + screenRect.height() * (r.toFloat() / rows)
                canvas.drawLine(screenRect.left, y, screenRect.right, y, cutCanvasGridPaint)
            }
        }

        // 3. Crop border (shadow + crisp white line)
        cutCanvasBorderShadowPaint.strokeWidth = 3f * d
        canvas.drawRect(screenRect, cutCanvasBorderShadowPaint)
        cutCanvasBorderPaint.strokeWidth = 1.5f * d
        canvas.drawRect(screenRect, cutCanvasBorderPaint)

        // 4. Corner L-brackets & edge midpoint bars
        val cornerLen = minOf(22f * d, screenRect.width() * 0.28f, screenRect.height() * 0.28f).coerceAtLeast(6f * d)
        val edgeBarHalf = minOf(14f * d, screenRect.width() * 0.16f, screenRect.height() * 0.16f).coerceAtLeast(4f * d)

        fun drawHandlesWithPaint(p: Paint) {
            val l = screenRect.left
            val t = screenRect.top
            val r = screenRect.right
            val b = screenRect.bottom
            val mx = screenRect.centerX()
            val my = screenRect.centerY()

            // TL
            canvas.drawLine(l, t, l + cornerLen, t, p)
            canvas.drawLine(l, t, l, t + cornerLen, p)
            // TR
            canvas.drawLine(r, t, r - cornerLen, t, p)
            canvas.drawLine(r, t, r, t + cornerLen, p)
            // BR
            canvas.drawLine(r, b, r - cornerLen, b, p)
            canvas.drawLine(r, b, r, b - cornerLen, p)
            // BL
            canvas.drawLine(l, b, l + cornerLen, b, p)
            canvas.drawLine(l, b, l, b - cornerLen, p)

            // Edge midpoint handles
            canvas.drawLine(mx - edgeBarHalf, t, mx + edgeBarHalf, t, p)
            canvas.drawLine(mx - edgeBarHalf, b, mx + edgeBarHalf, b, p)
            canvas.drawLine(l, my - edgeBarHalf, l, my + edgeBarHalf, p)
            canvas.drawLine(r, my - edgeBarHalf, r, my + edgeBarHalf, p)
        }

        cutCanvasHandleShadowPaint.strokeWidth = 5.5f * d
        drawHandlesWithPaint(cutCanvasHandleShadowPaint)
        cutCanvasHandlePaint.strokeWidth = 3.2f * d
        drawHandlesWithPaint(cutCanvasHandlePaint)
    }

    /**
     * Renders the cropped, rotated, and mirrored background image into a new Bitmap.
     * Safe to run on a background thread (reads tiles & immutable cut parameters).
     */
    fun createCutCanvasBackgroundBitmap(): Triple<android.graphics.Bitmap?, Int, Int> {
        val outW = cutCanvasCropRect.width().roundToInt().coerceAtLeast(1)
        val outH = cutCanvasCropRect.height().roundToInt().coerceAtLeast(1)
        if (backgroundTiles.isEmpty()) {
            return Triple(null, outW, outH)
        }

        val srcW = canvasWidth.toFloat()
        val srcH = canvasHeight.toFloat()
        val baseW = getCutCanvasBaseWidth()
        val baseH = getCutCanvasBaseHeight()
        val fineAngle = cutCanvasFineAngle
        val cropLeft = if (fineAngle == 0f) cutCanvasCropRect.left.roundToInt().toFloat() else cutCanvasCropRect.left
        val cropTop = if (fineAngle == 0f) cutCanvasCropRect.top.roundToInt().toFloat() else cutCanvasCropRect.top
        val mirrorH = cutCanvasMirrorH
        val mirrorV = cutCanvasMirrorV
        val quarterTurns = cutCanvasQuarterTurns
        val tilesSnapshot = backgroundTiles.toList()

        val bitmap = try {
            android.graphics.Bitmap.createBitmap(outW, outH, android.graphics.Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            System.gc()
            try {
                android.graphics.Bitmap.createBitmap(outW, outH, android.graphics.Bitmap.Config.RGB_565)
            } catch (_: OutOfMemoryError) {
                return Triple(null, outW, outH)
            }
        }

        val c = Canvas(bitmap)
        val bgPaint = Paint().apply {
            color = canvasColor
            style = Paint.Style.FILL
        }
        c.drawRect(0f, 0f, outW.toFloat(), outH.toFloat(), bgPaint)

        c.save()
        c.translate(-cropLeft, -cropTop)
        c.translate(baseW * 0.5f, baseH * 0.5f)
        c.rotate(fineAngle)
        c.scale(if (mirrorH) -1f else 1f, if (mirrorV) -1f else 1f)
        c.rotate(quarterTurns * 90f)
        c.translate(-srcW * 0.5f, -srcH * 0.5f)

        var drewStitched = false
        if (fineAngle != 0f && tilesSnapshot.size > 1 && canvasWidth.toLong() * canvasHeight.toLong() <= 16_000_000L) {
            var fullSrc: android.graphics.Bitmap? = null
            try {
                fullSrc = android.graphics.Bitmap.createBitmap(canvasWidth, canvasHeight, android.graphics.Bitmap.Config.ARGB_8888)
                val srcCanvas = Canvas(fullSrc)
                val copyPaint = Paint().apply { isAntiAlias = false; isFilterBitmap = false }
                for (tile in tilesSnapshot) {
                    if (!tile.bitmap.isRecycled) {
                        srcCanvas.drawBitmap(tile.bitmap, tile.rect.left, tile.rect.top, copyPaint)
                    }
                }
                val rotatedPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { isDither = true }
                c.drawBitmap(fullSrc, 0f, 0f, rotatedPaint)
                drewStitched = true
            } catch (_: OutOfMemoryError) {
                drewStitched = false
            } finally {
                fullSrc?.recycle()
            }
        }

        if (!drewStitched) {
            val drawPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
                isAntiAlias = false
                isDither = true
            }
            for (tile in tilesSnapshot) {
                if (!tile.bitmap.isRecycled) {
                    c.drawBitmap(tile.bitmap, tile.rect.left, tile.rect.top, drawPaint)
                }
            }
        }
        c.restore()

        return Triple(bitmap, outW, outH)
    }

    /**
     * Commits the Cut Canvas result on the main thread: updates background tiles,
     * canvasWidth/canvasHeight, backgroundRect, and transforms existing layers to stay aligned.
     */
    fun commitCutCanvas(croppedBitmap: android.graphics.Bitmap?, outW: Int, outH: Int) {
        val srcW = canvasWidth.toFloat()
        val srcH = canvasHeight.toFloat()
        val baseW = getCutCanvasBaseWidth()
        val baseH = getCutCanvasBaseHeight()
        val cropLeft = if (cutCanvasFineAngle == 0f) cutCanvasCropRect.left.roundToInt().toFloat() else cutCanvasCropRect.left
        val cropTop = if (cutCanvasFineAngle == 0f) cutCanvasCropRect.top.roundToInt().toFloat() else cutCanvasCropRect.top

        // Transform existing layers so they remain aligned with the cropped/rotated/mirrored canvas
        if (layers.isNotEmpty()) {
            com.astral.typer.utils.UndoManager.saveState(layers)
            val m = Matrix()
            m.postTranslate(-srcW * 0.5f, -srcH * 0.5f)
            m.postRotate(cutCanvasQuarterTurns * 90f)
            m.postScale(if (cutCanvasMirrorH) -1f else 1f, if (cutCanvasMirrorV) -1f else 1f)
            m.postRotate(cutCanvasFineAngle)
            m.postTranslate(baseW * 0.5f - cropLeft, baseH * 0.5f - cropTop)

            val totalRotation = cutCanvasQuarterTurns * 90f + cutCanvasFineAngle
            val pt = FloatArray(2)
            for (layer in layers) {
                pt[0] = layer.x
                pt[1] = layer.y
                m.mapPoints(pt)
                layer.x = pt[0]
                layer.y = pt[1]
                layer.rotation += totalRotation
                if (cutCanvasMirrorH) layer.scaleX *= -1f
                if (cutCanvasMirrorV) layer.scaleY *= -1f
            }
        }

        if (croppedBitmap != null) {
            setBackgroundImage(croppedBitmap, resizeCanvas = true)
            croppedBitmap.recycle()
        } else {
            canvasWidth = outW
            canvasHeight = outH
            backgroundRect.set(0f, 0f, outW.toFloat(), outH.toFloat())
            isBackgroundModified = true
        }

        exitCutCanvasMode()
    }

    fun getViewportCenter(): FloatArray {
        val inverse = Matrix()
        viewMatrix.invert(inverse)
        val center = floatArrayOf(width / 2f, height / 2f)
        inverse.mapPoints(center)
        return center
    }

    /**
     * Scrolls the canvas so that [layer] is centered in the viewport without changing the zoom level.
     */
    fun scrollToLayer(layer: Layer) {
        if (width == 0 || height == 0) return
        val layerCenter = floatArrayOf(layer.x, layer.y)
        viewMatrix.mapPoints(layerCenter)
        viewMatrix.postTranslate(width / 2f - layerCenter[0], height / 2f - layerCenter[1])
        invalidate()
    }

    fun getBackgroundImage(): android.graphics.Bitmap? {
        // Reconstruct full bitmap from tiles for compatibility (e.g. Saving)
        // Warning: This may OOM on huge images.
        if (backgroundTiles.isEmpty()) return null

        try {
            val bitmap = android.graphics.Bitmap.createBitmap(canvasWidth, canvasHeight, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            for (tile in backgroundTiles) {
                canvas.drawBitmap(tile.bitmap, tile.rect.left, tile.rect.top, null)
            }
            return bitmap
        } catch (e: OutOfMemoryError) {
            android.util.Log.e("AstralCanvasView", "OOM in getBackgroundImage (ARGB_8888), trying RGB_565 fallback")
            System.gc()
            try {
                val bitmap = android.graphics.Bitmap.createBitmap(canvasWidth, canvasHeight, android.graphics.Bitmap.Config.RGB_565)
                val canvas = Canvas(bitmap)
                for (tile in backgroundTiles) {
                    canvas.drawBitmap(tile.bitmap, tile.rect.left, tile.rect.top, null)
                }
                return bitmap
            } catch (e2: OutOfMemoryError) {
                android.util.Log.e("AstralCanvasView", "OOM in getBackgroundImage (RGB_565) fallback as well")
                return null
            }
        }
    }

    fun getDownsampledBackgroundImage(maxDim: Int): android.graphics.Bitmap? {
        if (backgroundTiles.isEmpty()) return null
        val originalW = canvasWidth
        val originalH = canvasHeight
        if (originalW <= maxDim && originalH <= maxDim) {
            return getBackgroundImage()
        }
        val scale = maxDim.toFloat() / max(originalW, originalH)
        val dstW = (originalW * scale).toInt().coerceAtLeast(1)
        val dstH = (originalH * scale).toInt().coerceAtLeast(1)
        try {
            val bitmap = android.graphics.Bitmap.createBitmap(dstW, dstH, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.scale(scale, scale)
            val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG)
            for (tile in backgroundTiles) {
                canvas.drawBitmap(tile.bitmap, tile.rect.left, tile.rect.top, tilePaint)
            }
            return bitmap
        } catch (e: Throwable) {
            android.util.Log.e("AstralCanvasView", "Error in getDownsampledBackgroundImage", e)
            return null
        }
    }


    /**
     * Extracts a specific region of the background image as a single Bitmap.
     * Efficiently stitches relevant tiles.
     */
    fun getRegionAsBitmap(rect: RectF): android.graphics.Bitmap {
        val width = rect.width().toInt().coerceAtLeast(1)
        val height = rect.height().toInt().coerceAtLeast(1)

        val output = try {
            android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            android.util.Log.e("AstralCanvasView", "OOM in getRegionAsBitmap")
            return android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
        }

        val canvas = Canvas(output)
        // Shift canvas so that rect.left, rect.top aligns with 0,0
        canvas.translate(-rect.left, -rect.top)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        for (tile in backgroundTiles) {
            if (RectF.intersects(tile.rect, rect)) {
                canvas.drawBitmap(tile.bitmap, tile.rect.left, tile.rect.top, paint)
            }
        }
        return output
    }

    /**
     * Pastes a source bitmap (e.g. Inpaint result) back onto the background tiles.
     * Updates the specific tiles that intersect with the position.
     */
    fun pasteBitmapToTiles(source: android.graphics.Bitmap, position: PointF) {
        val srcRect = RectF(
            position.x,
            position.y,
            position.x + source.width,
            position.y + source.height
        )

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        // Xfermode SRC to replace content
        paint.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC)

        for (tile in backgroundTiles) {
            if (RectF.intersects(tile.rect, srcRect)) {
                // We need to draw the relevant part of 'source' onto 'tile.bitmap'

                // 1. Create a canvas for the tile
                val tileCanvas = Canvas(tile.bitmap)

                // 2. We want to draw 'source' at 'position'
                // But we are drawing into 'tile' which is at 'tile.rect.left, tile.rect.top'
                // So the source should be drawn at (position.x - tile.left, position.y - tile.top)
                val drawX = position.x - tile.rect.left
                val drawY = position.y - tile.rect.top

                tileCanvas.drawBitmap(source, drawX, drawY, paint)
            }
        }
        // Keep low-res overview bitmap synchronized with tile edits (e.g. inpainting)
        val ov = backgroundOverviewBitmap
        if (ov != null && !ov.isRecycled && backgroundOverviewScale > 0f) {
            val ovCanvas = Canvas(ov)
            val ovPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC)
            }
            val dstRect = RectF(
                position.x * backgroundOverviewScale,
                position.y * backgroundOverviewScale,
                (position.x + source.width) * backgroundOverviewScale,
                (position.y + source.height) * backgroundOverviewScale
            )
            ovCanvas.drawBitmap(source, null, dstRect, ovPaint)
        }
        isBackgroundModified = true
        invalidate()
    }

    fun getLayers(): MutableList<Layer> {
        return layers
    }

    fun setLayers(newLayers: List<Layer>) {
        layers.clear()
        layers.addAll(newLayers)
        multiSelectedLayers.clear()
        multiSelectedLayers.addAll(layers.filter { it.isSelected })
        selectedLayer = multiSelectedLayers.lastOrNull() ?: layers.find { it.isSelected }
        if (multiSelectedLayers.isEmpty() && selectedLayer != null) {
            multiSelectedLayers.add(selectedLayer!!)
        }
        adoptInpaintMasksIntoGroup()
        com.astral.typer.utils.MultiSelectPropertySync.resetSnapshot(selectedLayer)
        onLayerSelectedListener?.onLayerSelected(selectedLayer)
        invalidate()
    }

    /** Inpaint masks saved before folders existed still belong in the inpaint folder. */
    private fun adoptInpaintMasksIntoGroup() {
        for (layer in layers) {
            if (layer.groupId == null && layer is ImageLayer && layer.name == "Inpaint Mask") {
                layer.groupId = Layer.INPAINT_GROUP_ID
                layer.groupName = Layer.INPAINT_GROUP_NAME
            }
        }
        normalizeInpaintGroupBlock()
    }

    /**
     * The inpaint folder is the bottom-most block of the stack, so it is always kept together at
     * the start of the list. Masks added elsewhere (older projects, batch inpaint) would otherwise
     * split the folder into several headers.
     */
    fun normalizeInpaintGroupBlock() {
        val groupLayers = layers.filter { it.groupId == Layer.INPAINT_GROUP_ID }
        if (groupLayers.isEmpty()) return
        val alreadyAtBottom = layers.indices.take(groupLayers.size)
            .all { index -> layers[index] === groupLayers[index] }
        if (alreadyAtBottom) return
        layers.removeAll { it.groupId == Layer.INPAINT_GROUP_ID }
        layers.addAll(0, groupLayers)
    }

    fun getSelectedLayer(): Layer? {
        return selectedLayer
    }

    fun getSelectedLayers(): List<Layer> {
        return if (multiSelectedLayers.isNotEmpty()) multiSelectedLayers.toList() else listOfNotNull(selectedLayer)
    }

    fun isMultiSelectActive(): Boolean = multiSelectedLayers.size > 1

    fun setPreviewOriginalInpaint(preview: Boolean) {
        if (previewOriginalInpaint != preview) {
            previewOriginalInpaint = preview
            invalidate()
        }
    }

    fun setPreInpaintOriginalBitmap(bmp: Bitmap?) {
        preInpaintOriginalBitmap = bmp
    }

    fun getPreInpaintOriginalBitmap(): Bitmap? = preInpaintOriginalBitmap

    fun setPerspectiveMode(enabled: Boolean) {
        isPerspectiveMode = enabled
        if (!enabled) {
            isPerspectiveSkewMode = false
            if (currentMode == Mode.PERSPECTIVE_DRAG_TL || currentMode == Mode.PERSPECTIVE_DRAG_TR ||
                currentMode == Mode.PERSPECTIVE_DRAG_BR || currentMode == Mode.PERSPECTIVE_DRAG_BL) {
                currentMode = Mode.NONE
            }
        }
        invalidate()
    }

    fun setPerspectiveSkewMode(enabled: Boolean) {
        isPerspectiveSkewMode = enabled
        invalidate()
    }

    fun setWarpToolActive(enabled: Boolean) {
        isWarpToolActive = enabled
        if (!enabled && currentMode == Mode.WARP_DRAG) {
            currentMode = Mode.NONE
        }
        invalidate()
    }

    fun setEraseLayerMode(enabled: Boolean) {
        (selectedLayer as? com.astral.typer.models.BrushLayer)?.let {
            if (it.isDrawingStroke) {
                val hadMoved = it.strokeHasMoved
                it.cancelStroke()
                if (!hadMoved) {
                    com.astral.typer.utils.UndoManager.discardLastState()
                }
            }
        }
        isEraseLayerMode = enabled
        if (enabled) {
            refreshEraseCursorPrefs()
            currentMode = Mode.ERASE_LAYER
            val brushLayer = selectedLayer as? com.astral.typer.models.BrushLayer
            if (brushLayer != null) {
                savedBrushName = brushLayer.brushName
                savedBrushSize = brushLayer.brushSize
                savedBrushHardness = brushLayer.brushHardness
                savedBrushOpacity = brushLayer.brushOpacity
                savedBrushPreset = brushLayer.activePreset
            }
        } else {
            isEraseCursorVisible = false
            if (currentMode == Mode.ERASE_LAYER) {
                currentMode = Mode.NONE
            }
            val brushLayer = selectedLayer as? com.astral.typer.models.BrushLayer
            if (brushLayer != null) {
                brushLayer.brushName = savedBrushName
                brushLayer.brushSize = savedBrushSize
                brushLayer.brushHardness = savedBrushHardness
                brushLayer.brushOpacity = savedBrushOpacity
                brushLayer.activePreset = savedBrushPreset
            }
        }
        invalidate()
    }

    fun undoLayerErase() {
        (selectedLayer as? com.astral.typer.models.StylableLayer)?.let {
            it.undoLastErasePath(null)
            invalidate()
        }
    }

    // Handles Constants
    private val HANDLE_RADIUS = 30f

    // Geometry Helper
    private data class HandleGeometry(val radius: Float, val offset: Float, val scale: Float)

    private fun getHandleGeometry(layer: Layer): HandleGeometry {
        val viewScale = getCurrentViewScale()
        val avgLayerScale = (abs(layer.scaleX) + abs(layer.scaleY)) / 2f
        val totalScale = avgLayerScale * viewScale

        // Screen dimensions of the layer
        val screenW = layer.getWidth() * totalScale
        val screenH = layer.getHeight() * totalScale
        val minScreenDim = min(screenW, screenH)

        // Calculate a base radius that shrinks for very small layers, but has a minimum for usability
        val adaptiveRadius = if (minScreenDim < 150f) {
            max(15f, minScreenDim / 5f) // Increased min from 10 to 15
        } else {
            HANDLE_RADIUS
        }

        // Ensure the handle is always large enough to be seen and tapped regardless of zoom
        val minScreenRadius = 24f
        val targetScreenRadius = max(adaptiveRadius, minScreenRadius)

        val localRadius = targetScreenRadius / totalScale
        val localIconScale = localRadius / 15f
        val handleOffset = localRadius * 1.5f

        return HandleGeometry(localRadius, handleOffset, localIconScale)
    }

    // Paths for Icons
    private val pathRotate = Path()
    private val pathResize = Path()
    private val pathStretchH = Path()
    private val pathStretchV = Path()
    private val pathBoxWidth = Path()
    private val pathDelete = Path()
    private val pathDuplicate = Path()
    private val pathCopyStyle = Path()

    fun refreshPerformancePreferences() {
        val prefs = context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)
        cachedDisableFastInteraction = prefs.getBoolean("disable_fast_interaction", false)
        cachedDisableLOD = prefs.getBoolean("disable_lod_scaling", false)
    }

    init {
        refreshPerformancePreferences()
        // Rotate: Curved Arrow
        pathRotate.moveTo(10f, 0f)
        pathRotate.arcTo(RectF(-10f, -10f, 10f, 10f), 0f, 270f, false)
        pathRotate.lineTo(0f, -15f)
        pathRotate.moveTo(0f, -10f)
        pathRotate.lineTo(0f, -5f)

        // Delete: X
        pathDelete.moveTo(-8f, -8f)
        pathDelete.lineTo(8f, 8f)
        pathDelete.moveTo(8f, -8f)
        pathDelete.lineTo(-8f, 8f)

        // Resize: Diagonal Arrows
        pathResize.moveTo(-8f, -8f)
        pathResize.lineTo(8f, 8f)
        pathResize.moveTo(8f, 8f)
        pathResize.lineTo(8f, 2f)
        pathResize.moveTo(8f, 8f)
        pathResize.lineTo(2f, 8f)
        pathResize.moveTo(-8f, -8f)
        pathResize.lineTo(-8f, -2f)
        pathResize.moveTo(-8f, -8f)
        pathResize.lineTo(-2f, -8f)

        // Stretch H
        pathStretchH.moveTo(-10f, 0f)
        pathStretchH.lineTo(10f, 0f)
        pathStretchH.moveTo(-10f, 0f)
        pathStretchH.lineTo(-5f, -5f)
        pathStretchH.moveTo(-10f, 0f)
        pathStretchH.lineTo(-5f, 5f)
        pathStretchH.moveTo(10f, 0f)
        pathStretchH.lineTo(5f, -5f)
        pathStretchH.moveTo(10f, 0f)
        pathStretchH.lineTo(5f, 5f)

        // Stretch V
        pathStretchV.moveTo(0f, -10f)
        pathStretchV.lineTo(0f, 10f)
        pathStretchV.moveTo(0f, -10f)
        pathStretchV.lineTo(-5f, -5f)
        pathStretchV.moveTo(0f, -10f)
        pathStretchV.lineTo(5f, -5f)
        pathStretchV.moveTo(0f, 10f)
        pathStretchV.lineTo(-5f, 5f)
        pathStretchV.moveTo(0f, 10f)
        pathStretchV.lineTo(5f, 5f)

        // Box Width: |<->|
        pathBoxWidth.moveTo(-8f, -8f); pathBoxWidth.lineTo(-8f, 8f)
        pathBoxWidth.moveTo(8f, -8f); pathBoxWidth.lineTo(8f, 8f)
        pathBoxWidth.moveTo(-8f, 0f); pathBoxWidth.lineTo(8f, 0f)
        pathBoxWidth.moveTo(-8f, 0f); pathBoxWidth.lineTo(-4f, -4f)
        pathBoxWidth.moveTo(-8f, 0f); pathBoxWidth.lineTo(-4f, 4f)
        pathBoxWidth.moveTo(8f, 0f); pathBoxWidth.lineTo(4f, -4f)
        pathBoxWidth.moveTo(8f, 0f); pathBoxWidth.lineTo(4f, 4f)
    }

    // Interaction Modes
    private enum class Mode {
        NONE,
        DRAG_LAYER,
        ROTATE_LAYER,
        RESIZE_LAYER,
        STRETCH_H,
        STRETCH_V,
        BOX_WIDTH,
        PAN_ZOOM,
        EYEDROPPER,
        EDIT_LAYER,
        PERSPECTIVE_DRAG_TL,
        PERSPECTIVE_DRAG_TR,
        PERSPECTIVE_DRAG_BR,
        PERSPECTIVE_DRAG_BL,
        INPAINT,
        WARP_DRAG,
        ERASE_LAYER,
        CUT_DRAG_TL,
        CUT_DRAG_TR,
        CUT_DRAG_BR,
        CUT_DRAG_BL,
        TYPER,
        GRADATION
    }

    private var currentMode = Mode.NONE
    private var previousMode = Mode.NONE

    private var gradationStart: PointF? = null
    private var gradationEnd: PointF? = null
    private val gradationLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.CYAN
        style = Paint.Style.STROKE
        strokeWidth = 5f
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(20f, 10f), 0f)
    }
    private var detectedBubbles: List<TyperBubble>? = null
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.GREEN
        style = Paint.Style.FILL
        alpha = 80 // Semi-transparent
    }
    private val bubbleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.GREEN
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }

    fun setTyperMode(enabled: Boolean) {
        isTyperActive = enabled
        if (enabled) {
            currentMode = Mode.TYPER
            selectLayer(null)
        } else {
            if (currentMode == Mode.TYPER) currentMode = Mode.NONE
        }
        invalidate()
    }

    fun currentModeName(): String {
        return currentMode.name
    }

    fun setGradationMode(enabled: Boolean) {
        isGradationMode = enabled
        if (enabled) {
            currentMode = Mode.GRADATION
            gradationStart = null
            gradationEnd = null
        } else {
            if (currentMode == Mode.GRADATION) {
                currentMode = Mode.NONE
                gradationStart = null
                gradationEnd = null
            }
        }
        invalidate()
    }

    fun setDetectedBubbles(bubbles: List<TyperBubble>) {
        detectedBubbles = bubbles
        invalidate()
    }

    fun getDetectedBubbles(): List<TyperBubble> {
        return detectedBubbles ?: emptyList()
    }

    fun removeDetectedBubble(bubble: TyperBubble) {
        if (detectedBubbles != null) {
            detectedBubbles = detectedBubbles!!.filter { it != bubble }
            invalidate()
        }
    }
    private var warpPointIndex = -1

    var onColorPickedListener: ((Int) -> Unit)? = null

    var isSliderInteracting: Boolean = false

    private var eyedropperSnapshot: Bitmap? = null
    private var eyedropperSnapshotScale: Float = 1f
    private val eyedropperSnapshotPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val eyedropperMagPaint = Paint().apply { isFilterBitmap = false }
    private val eyedropperMagSrcRect = android.graphics.Rect()
    private val eyedropperMagDstRect = RectF()
    private val eyedropperScreenDstRect = RectF()

    private fun releaseEyedropperSnapshot() {
        eyedropperSnapshot?.let {
            if (!it.isRecycled) it.recycle()
        }
        eyedropperSnapshot = null
        eyedropperSnapshotScale = 1f
    }

    private fun captureEyedropperSnapshot() {
        releaseEyedropperSnapshot()
        if (width <= 0 || height <= 0) return
        try {
            val maxDim = 1920f
            val scale = Math.min(1f, Math.min(maxDim / width.toFloat(), maxDim / height.toFloat()))
            val bmpW = (width * scale).toInt().coerceAtLeast(1)
            val bmpH = (height * scale).toInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            val snapCanvas = Canvas(bmp)
            snapCanvas.scale(scale, scale)

            // Draw the static scene once into the snapshot (without selection/eyedropper overlays)
            snapCanvas.save()
            snapCanvas.concat(viewMatrix)

            paint.color = canvasColor
            paint.style = Paint.Style.FILL
            snapCanvas.drawRect(backgroundRect, paint)

            val visibleViewport = RectF(0f, 0f, width.toFloat(), height.toFloat())
            val inverse = Matrix()
            viewMatrix.invert(inverse)
            inverse.mapRect(visibleViewport)

            if (previewOriginalInpaint && preInpaintOriginalBitmap != null && !preInpaintOriginalBitmap!!.isRecycled) {
                snapCanvas.drawBitmap(preInpaintOriginalBitmap!!, null, backgroundRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            } else if (backgroundTiles.isNotEmpty()) {
                val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG)
                for (tile in backgroundTiles) {
                    if (RectF.intersects(tile.rect, visibleViewport)) {
                        snapCanvas.drawBitmap(tile.bitmap, tile.rect.left, tile.rect.top, tilePaint)
                    }
                }
            }

            if (rawPanelTiles.isNotEmpty() && rawPanelMode == RawPanelMode.ON_TOP) {
                val rawPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                rawPaint.alpha = rawPanelOpacity
                for (tile in rawPanelTiles) {
                    if (RectF.intersects(tile.rect, visibleViewport)) {
                        snapCanvas.drawBitmap(tile.bitmap, tile.rect.left, tile.rect.top, rawPaint)
                    }
                }
            }

            paint.color = Color.LTGRAY
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            snapCanvas.drawRect(backgroundRect, paint)

            val prefs = context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)
            val disableLOD = prefs.getBoolean("disable_lod_scaling", false)
            val viewScale = if (disableLOD) 1.0f else getCurrentViewScale()
            drawLayers(snapCanvas, layers, visibleViewport, skipEffects = false, viewScale = viewScale)

            if (rawPanelTiles.isNotEmpty() && rawPanelMode == RawPanelMode.BESIDE) {
                val rawPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                rawPaint.alpha = rawPanelOpacity
                val rawViewport = RectF(visibleViewport)
                snapCanvas.save()
                snapCanvas.translate(canvasWidth.toFloat(), 0f)
                rawViewport.offset(-canvasWidth.toFloat(), 0f)
                for (tile in rawPanelTiles) {
                    if (RectF.intersects(tile.rect, rawViewport)) {
                        snapCanvas.drawBitmap(tile.bitmap, tile.rect.left, tile.rect.top, rawPaint)
                    }
                }
                snapCanvas.restore()
            }

            snapCanvas.restore()
            eyedropperSnapshot = bmp
            eyedropperSnapshotScale = scale
        } catch (_: OutOfMemoryError) {
            releaseEyedropperSnapshot()
        } catch (_: Throwable) {
            releaseEyedropperSnapshot()
        }
    }

    fun setEyedropperMode(enabled: Boolean) {
        if (enabled) {
            if (currentMode != Mode.EYEDROPPER) {
                previousMode = currentMode
            }
            currentMode = Mode.EYEDROPPER
            if (eyedropperScreenX == 0f && eyedropperScreenY == 0f && width > 0 && height > 0) {
                eyedropperScreenX = width / 2f
                eyedropperScreenY = height / 2f
                val pts = floatArrayOf(eyedropperScreenX, eyedropperScreenY)
                val inv = Matrix()
                viewMatrix.invert(inv)
                inv.mapPoints(pts)
                eyedropperX = pts[0]
                eyedropperY = pts[1]
            }
            captureEyedropperSnapshot()
        } else {
            currentMode = previousMode
            previousMode = Mode.NONE
            releaseEyedropperSnapshot()
        }
        invalidate()
    }

    private fun getPixelColor(x: Float, y: Float): Int {
        // Fast O(1) sampling from the captured screen snapshot when available
        val snap = eyedropperSnapshot
        if (snap != null && !snap.isRecycled) {
            val sx = (eyedropperScreenX * eyedropperSnapshotScale).toInt()
            val sy = (eyedropperScreenY * eyedropperSnapshotScale).toInt()
            if (sx in 0 until snap.width && sy in 0 until snap.height) {
                return snap.getPixel(sx, sy)
            }
        }

        if (rawPanelTiles.isNotEmpty() && rawPanelMode == RawPanelMode.BESIDE) {
            val rx = x - canvasWidth
            val ry = y

            if (rx >= 0 && rx < rawPanelWidth && ry >= 0 && ry < rawPanelHeight) {
                for (tile in rawPanelTiles) {
                    if (tile.rect.contains(rx, ry)) {
                        val tx = (rx - tile.rect.left).toInt()
                        val ty = (ry - tile.rect.top).toInt()
                        return tile.bitmap.getPixel(tx, ty)
                    }
                }
            }
        }

        if (x < 0 || x >= canvasWidth || y < 0 || y >= canvasHeight) return Color.WHITE

        val px = x.toInt()
        val py = y.toInt()

        try {
            val pixelBmp = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = Canvas(pixelBmp)

            canvas.translate(-px.toFloat(), -py.toFloat())

            // Draw Background Color
            val bgPaint = Paint().apply {
                color = canvasColor
                style = Paint.Style.FILL
            }
            canvas.drawRect(px.toFloat(), py.toFloat(), px + 1f, py + 1f, bgPaint)

            val sampleViewport = RectF(px.toFloat(), py.toFloat(), px + 1f, py + 1f)

            // Draw Background Tiles with Frustum Culling
            val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG)
            for (tile in backgroundTiles) {
                if (RectF.intersects(tile.rect, sampleViewport)) {
                    canvas.drawBitmap(tile.bitmap, tile.rect.left, tile.rect.top, tilePaint)
                }
            }

            // Draw Layers with Frustum Culling
            drawLayers(canvas, layers, sampleViewport, skipEffects = false, viewScale = 1.0f)

            val pixel = pixelBmp.getPixel(0, 0)
            pixelBmp.recycle()
            return pixel
        } catch (e: Throwable) {
            return Color.WHITE
        }
    }

    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var lastLocalX = 0f
    private var lastLocalY = 0f

    private fun getLocalPoint(cx: Float, cy: Float, layer: Layer): FloatArray {
        val localPoint = floatArrayOf(cx, cy)
        val globalToLocal = Matrix()
        globalToLocal.postTranslate(-layer.x, -layer.y)
        globalToLocal.postRotate(-layer.rotation)
        globalToLocal.postScale(1/layer.scaleX, 1/layer.scaleY)
        globalToLocal.mapPoints(localPoint)
        return localPoint
    }
    private var startTouchX = 0f
    private var startTouchY = 0f
    private var hasMoved = false
    private var wasSelectedInitially = false
    private var lastImageTapTime = 0L
    private var lastImageTapLayer: ImageLayer? = null
    private var initialRotation = 0f
    private var initialScaleX = 1f
    private var initialScaleY = 1f
    private var initialBoxWidth = 0f
    private var initialFixedHeight = 0f // New property for fixed height resize
    private var movingTyperBubble: TyperBubble? = null
    private var movingTyperBubbleInitialRect: RectF? = null
    private var magicWandDownTime = 0L
    private var isMagicWandHoldTriggered = false
    private val magicWandHoldRunnable = Runnable {
        if (!hasMoved) {
            isMagicWandHoldTriggered = true
            performTyperMagicWand(startTouchX.toInt(), startTouchY.toInt(), autoMerge = true)
        }
    }

    private var centerX = 0f
    private var centerY = 0f
    private var startAngle = 0f
    private var startDist = 0f
    private var startX = 0f
    private var startY = 0f

    private var eyedropperX = 0f
    private var eyedropperY = 0f
    private var eyedropperScreenX = 0f
    private var eyedropperScreenY = 0f

    private val viewMatrix = Matrix()
    private val invertedMatrix = Matrix()

    // Zoom percentage overlay
    private var zoomIndicatorText = "100%"
    private var zoomIndicatorAlpha = 0f
    private var zoomIndicatorAnimator: ValueAnimator? = null
    private val zoomIndicatorBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CC000000")
        style = Paint.Style.FILL
    }
    private val zoomIndicatorTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 14f * resources.displayMetrics.scaledDensity
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.LEFT
    }
    private val zoomIndicatorHideRunnable = Runnable { fadeOutZoomIndicator() }

    private fun getCurrentViewScale(): Float {
        viewMatrix.getValues(viewMatrixValues)
        val scaleX = viewMatrixValues[Matrix.MSCALE_X]
        val skewY = viewMatrixValues[Matrix.MSKEW_Y]
        return kotlin.math.sqrt(scaleX * scaleX + skewY * skewY)
    }

    private val scaleDetector = ScaleGestureDetector(context, ScaleListener())
    private val gestureDetector = GestureDetector(context, GestureListener())

    interface OnLayerSelectedListener {
        fun onLayerSelected(layer: Layer?)
    }

    interface OnLayerEditListener {
        fun onLayerDoubleTap(layer: Layer)
    }

    interface OnLayerUpdateListener {
        fun onLayerUpdate(layer: Layer)
    }

    var onLayerSelectedListener: OnLayerSelectedListener? = null
    var onLayerEditListener: OnLayerEditListener? = null
    var onLayerUpdateListener: OnLayerUpdateListener? = null
    var onBubbleClickListener: ((TyperBubble) -> Unit)? = null

    fun addTextLayer(text: String) {
        val center = getViewportCenter()
        val layer = TextLayer(text).apply {
            x = center[0]
            y = center[1]
            color = Color.BLACK
        }
        layers.add(layer)
        selectLayer(layer)
    }

    fun addBrushLayer() {
        val layer = com.astral.typer.models.BrushLayer(canvasWidth, canvasHeight).apply {
            name = "Brush ${layers.count { it is com.astral.typer.models.BrushLayer } + 1}"
        }
        layers.add(layer)
        selectLayer(layer)
    }

    fun addShapeLayer(shapeName: String) {
        val center = getViewportCenter()
        val layer = com.astral.typer.models.ShapeLayer(shapeName).apply {
            x = center[0]
            y = center[1]
            color = Color.BLACK

            // Calculate initial scale for reasonable size
            val w = getWidth(); val h = getHeight()
            val targetDim = 300f
            val scale = if (w > h) targetDim / w else targetDim / h
            scaleX = scale; scaleY = scale
        }
        layers.add(layer)
        selectLayer(layer)
    }

    fun addImageLayer(bitmap: android.graphics.Bitmap, path: String? = null) {
        var scale = 1f
        if (bitmap.width > canvasWidth * 0.8f) {
            scale = (canvasWidth * 0.8f) / bitmap.width
        }

        val center = getViewportCenter()
        val layer = ImageLayer(bitmap, path).apply {
            x = center[0]
            y = center[1]
            this.scaleX = scale
            this.scaleY = scale
        }
        layers.add(layer)
        selectLayer(layer)
    }

    fun setRawPanelImage(bitmap: android.graphics.Bitmap?) {
        for (tile in rawPanelTiles) {
            tile.bitmap.recycle()
        }
        rawPanelTiles.clear()

        if (bitmap != null) {
            rawPanelWidth = bitmap.width
            rawPanelHeight = bitmap.height
            rawPanelTiles.addAll(createTilesFromBitmap(bitmap))
        } else {
            rawPanelWidth = 0
            rawPanelHeight = 0
        }
        invalidate()
    }

    fun selectLayer(layer: Layer?) {
        (selectedLayer as? com.astral.typer.models.BrushLayer)?.let {
            if (it.isDrawingStroke) {
                val hadMoved = it.strokeHasMoved
                it.cancelStroke()
                if (!hadMoved) {
                    com.astral.typer.utils.UndoManager.discardLastState()
                }
            }
        }
        multiSelectedLayers.clear()
        if (layer != null) {
            multiSelectedLayers.add(layer)
        }
        if (selectedLayer != layer) {
            selectedLayer = layer
            layers.forEach { it.isSelected = (it == layer) }
            com.astral.typer.utils.MultiSelectPropertySync.resetSnapshot(selectedLayer)
            onLayerSelectedListener?.onLayerSelected(layer)
            isPerspectiveMode = false
            isPerspectiveSkewMode = false
            exitCutMode()
            invalidate()
        } else {
            layers.forEach { it.isSelected = (it == layer) }
            com.astral.typer.utils.MultiSelectPropertySync.resetSnapshot(selectedLayer)
            invalidate()
        }
    }

    fun toggleMultiSelectLayer(layer: Layer) {
        if (multiSelectedLayers.contains(layer)) {
            multiSelectedLayers.remove(layer)
            layer.isSelected = false
        } else {
            multiSelectedLayers.add(layer)
            layer.isSelected = true
        }
        val newPrimary = multiSelectedLayers.lastOrNull()
        if (selectedLayer != newPrimary) {
            selectedLayer = newPrimary
            onLayerSelectedListener?.onLayerSelected(newPrimary)
        }
        com.astral.typer.utils.MultiSelectPropertySync.resetSnapshot(selectedLayer)
        isPerspectiveMode = false
        isPerspectiveSkewMode = false
        exitCutMode()
        invalidate()
    }

    fun clearMultiSelection() {
        val primary = selectedLayer
        multiSelectedLayers.clear()
        if (primary != null) {
            multiSelectedLayers.add(primary)
        }
        layers.forEach { it.isSelected = (it == primary) }
        com.astral.typer.utils.MultiSelectPropertySync.resetSnapshot(selectedLayer)
        invalidate()
    }

    fun selectAllLayers() {
        multiSelectedLayers.clear()
        layers.forEach {
            it.isSelected = true
            multiSelectedLayers.add(it)
        }
        val newPrimary = multiSelectedLayers.lastOrNull()
        if (selectedLayer != newPrimary) {
            selectedLayer = newPrimary
            onLayerSelectedListener?.onLayerSelected(newPrimary)
        }
        com.astral.typer.utils.MultiSelectPropertySync.resetSnapshot(selectedLayer)
        invalidate()
    }

    fun unselectAllLayers() {
        multiSelectedLayers.clear()
        layers.forEach { it.isSelected = false }
        selectedLayer = null
        com.astral.typer.utils.MultiSelectPropertySync.resetSnapshot(null)
        onLayerSelectedListener?.onLayerSelected(null)
        invalidate()
    }

    // --- LAYER FOLDERS ---

    fun isGroupExpanded(groupId: String): Boolean {
        return groupExpanded[groupId] ?: (groupId != Layer.INPAINT_GROUP_ID)
    }

    fun toggleGroupExpanded(groupId: String) {
        groupExpanded[groupId] = !isGroupExpanded(groupId)
        invalidate()
    }

    fun getGroupLayers(groupId: String): List<Layer> = layers.filter { it.groupId == groupId }

    /**
     * Builds the layer panel rows, top-most first. A folder is one header row plus its children,
     * which are only listed while the folder is expanded.
     */
    fun buildLayerRows(): List<com.astral.typer.models.LayerRow> {
        val rows = ArrayList<com.astral.typer.models.LayerRow>()
        var i = layers.size - 1
        while (i >= 0) {
            val layer = layers[i]
            val group = layer.groupId
            if (group == null) {
                rows.add(com.astral.typer.models.LayerRow(layer = layer))
                i--
                continue
            }
            var start = i
            while (start - 1 >= 0 && layers[start - 1].groupId == group) start--
            val members = layers.subList(start, i + 1)
            val expanded = isGroupExpanded(group)
            rows.add(
                com.astral.typer.models.LayerRow(
                    groupId = group,
                    groupName = layer.groupName ?: "Folder",
                    isGroupHeader = true,
                    isExpanded = expanded,
                    isGroupVisibleAll = members.all { it.isVisible },
                    isGroupLockedAll = members.all { it.isLocked },
                    isGroupSelected = members.all { it.isSelected }
                )
            )
            if (expanded) {
                for (j in i downTo start) {
                    rows.add(
                        com.astral.typer.models.LayerRow(
                            layer = layers[j],
                            groupId = group,
                            groupName = layer.groupName,
                            depth = 1
                        )
                    )
                }
            }
            i = start - 1
        }
        return rows
    }

    /** Clicking a folder selects every child, exactly like a multi-selection of its layers. */
    fun selectLayerGroup(groupId: String) {
        val members = getGroupLayers(groupId)
        if (members.isEmpty()) return
        (selectedLayer as? com.astral.typer.models.BrushLayer)?.let {
            if (it.isDrawingStroke) it.cancelStroke()
        }
        multiSelectedLayers.clear()
        layers.forEach { it.isSelected = false }
        members.forEach {
            it.isSelected = true
            multiSelectedLayers.add(it)
        }
        selectedLayer = members.lastOrNull()
        com.astral.typer.utils.MultiSelectPropertySync.resetSnapshot(selectedLayer)
        onLayerSelectedListener?.onLayerSelected(selectedLayer)
        isPerspectiveMode = false
        isPerspectiveSkewMode = false
        exitCutMode()
        invalidate()
    }

    /** Merged bounds of the selection; a folder is treated as one region for its operations. */
    fun getSelectedLayersBounds(): RectF? {
        var bounds: RectF? = null
        for (layer in getSelectedLayers()) {
            val layerBounds = layer.getCanvasBounds()
            if (bounds == null) bounds = RectF(layerBounds) else bounds.union(layerBounds)
        }
        return bounds
    }

    fun setLayerGroupVisibility(groupId: String, visible: Boolean) {
        getGroupLayers(groupId).forEach { it.isVisible = visible }
        invalidate()
    }

    fun setLayerGroupLocked(groupId: String, locked: Boolean) {
        getGroupLayers(groupId).forEach { it.isLocked = locked }
        invalidate()
    }

    fun deleteSelectedLayers() {
        val targets = getSelectedLayers()
        if (targets.isEmpty()) return
        com.astral.typer.utils.UndoManager.saveState(layers)
        targets.forEach { target ->
            if (layers.contains(target)) {
                removeLayerAndClipped(target)
            }
        }
        multiSelectedLayers.clear()
        selectedLayer = null
        onLayerSelectedListener?.onLayerSelected(null)
        invalidate()
    }

    fun setSelectedLayersVisibility(visible: Boolean) {
        val targets = getSelectedLayers()
        if (targets.isEmpty()) return
        com.astral.typer.utils.UndoManager.saveState(layers)
        targets.forEach { it.isVisible = visible }
        invalidate()
    }

    fun setSelectedLayersLocked(locked: Boolean) {
        val targets = getSelectedLayers()
        if (targets.isEmpty()) return
        com.astral.typer.utils.UndoManager.saveState(layers)
        targets.forEach { it.isLocked = locked }
        invalidate()
    }

    fun deleteSelectedLayer() {
        selectedLayer?.let {
            com.astral.typer.utils.UndoManager.saveState(layers)
            removeLayerAndClipped(it)
        }
    }

    fun removeLayer(layer: Layer) {
        com.astral.typer.utils.UndoManager.saveState(layers)
        removeLayerAndClipped(layer)
    }

    private fun removeLayerAndClipped(layer: Layer) {
        val index = layers.indexOf(layer)
        if (index != -1) {
            var countToDelete = 1
            while (index + countToDelete < layers.size && layers[index + countToDelete].isClipped) {
                countToDelete++
            }

            // Check if selectedLayer is one of the layers to be deleted
            var shouldDeselect = false
            for (i in 0 until countToDelete) {
                if (selectedLayer == layers[index + i]) {
                    shouldDeselect = true
                    break
                }
            }

            // Delete them
            for (i in 0 until countToDelete) {
                layers.removeAt(index)
            }

            if (shouldDeselect) {
                selectLayer(null)
            } else {
                invalidate()
            }
        }
    }

    /** Groups the flat layer list into move units: one folder, or one clipping chain. */
    private fun buildLayerBlocks(): MutableList<MutableList<Layer>> {
        val blocks = mutableListOf<MutableList<Layer>>()
        var current: MutableList<Layer>? = null
        for (layer in layers) {
            val currentGroup = current?.firstOrNull()?.groupId
            val sameFolder = current != null && layer.groupId != null && layer.groupId == currentGroup
            // A clipped layer attaches to the unit below it, including a whole folder.
            val clippedToUnitBelow = current != null && layer.isClipped && layer.groupId == null
            if (sameFolder || clippedToUnitBelow) {
                current!!.add(layer)
            } else {
                current = mutableListOf(layer)
                blocks.add(current)
            }
        }
        return blocks
    }

    private fun getGroupStartLayer(groupId: String?): Layer? {
        if (groupId == null) return null
        return layers.firstOrNull { it.groupId == groupId }
    }

    private fun moveLayerInsideGroup(groupId: String, fromLayer: Layer, toLayer: Layer): Boolean {
        val members = layers.filter { it.groupId == groupId }
        val fromIdx = members.indexOfFirst { it === fromLayer }
        val toIdx = members.indexOfFirst { it === toLayer }
        if (fromIdx == -1 || toIdx == -1 || fromIdx == toIdx) return false
        val reordered = members.toMutableList()
        val moved = reordered.removeAt(fromIdx)
        reordered.add(toIdx.coerceIn(0, reordered.size), moved)
        var insertAt = layers.indexOfFirst { it.groupId == groupId }
        if (insertAt == -1) return false
        layers.removeAll { it.groupId == groupId }
        if (insertAt > layers.size) insertAt = layers.size
        layers.addAll(insertAt, reordered)
        invalidate()
        return true
    }

    fun moveLayerBlock(fromRow: Int, toRow: Int): Boolean {
        val rows = buildLayerRows()
        if (fromRow !in rows.indices || toRow !in rows.indices || fromRow == toRow) return false
        val fromRowData = rows[fromRow]
        val toRowData = rows[toRow]
        val fromLayer = fromRowData.layer ?: getGroupStartLayer(fromRowData.groupId) ?: return false
        val toLayer = toRowData.layer ?: getGroupStartLayer(toRowData.groupId) ?: return false
        if (fromLayer === toLayer) return false
        if (fromLayer.groupId != null && fromLayer.groupId == toLayer.groupId) {
            return moveLayerInsideGroup(fromLayer.groupId!!, fromLayer, toLayer)
        }

        // In multi-select mode the whole selection is dragged as one unit. Folders keep their
        // existing block behaviour, so this only applies to plain layers outside folders.
        val selectedLayers = layers.filter { it.isSelected }
        if (selectedLayers.size > 1 && fromLayer.isSelected && !toLayer.isSelected &&
            selectedLayers.none { it.groupId != null } && toLayer.groupId == null
        ) {
            return moveSelectedLayerBlock(fromRow, toRow, selectedLayers, toLayer)
        }

        val blocks = buildLayerBlocks()
        val fromBlockIdx = blocks.indexOfFirst { block -> block.any { it === fromLayer } }
        val toBlockIdx = blocks.indexOfFirst { block -> block.any { it === toLayer } }
        if (fromBlockIdx == -1 || toBlockIdx == -1) return false

        if (fromBlockIdx == toBlockIdx) {
            // Internal rearrangement within the same unit
            val block = blocks[fromBlockIdx]
            val fromInBlock = block.indexOfFirst { it === fromLayer }
            val toInBlock = block.indexOfFirst { it === toLayer }
            if (fromInBlock == -1 || toInBlock == -1) return false
            val moved = block.removeAt(fromInBlock)
            block.add(toInBlock.coerceIn(0, block.size), moved)
            // Clipping is a property of the layer itself, not of its position: dragging a layer
            // keeps its isClipped flag, so the clip travels with the layer wherever it lands.
        } else {
            // Move the whole unit, so a folder always keeps its children and their order
            val blockToMove = blocks.removeAt(fromBlockIdx)
            blocks.add(toBlockIdx.coerceIn(0, blocks.size), blockToMove)
        }

        layers.clear()
        blocks.forEach { layers.addAll(it) }
        // The bottom-most layer has nothing below it to clip to, so it cannot stay clipped.
        layers.firstOrNull()?.let { if (it.isClipped) it.isClipped = false }
        // The inpaint folder stays the bottom-most block no matter where it was dragged to.
        normalizeInpaintGroupBlock()
        invalidate()
        return true
    }

    /**
     * Moves every selected layer together, keeping their relative order, so the dropped layer
     * lands at the row it was dropped on.
     */
    private fun moveSelectedLayerBlock(
        fromRow: Int,
        toRow: Int,
        selected: List<Layer>,
        toLayer: Layer
    ): Boolean {
        val remaining = layers.filterNot { layer -> selected.any { it === layer } }.toMutableList()
        val targetIndex = remaining.indexOfFirst { it === toLayer }
        if (targetIndex == -1) return false
        // Rows are listed top-most first, so dropping above the target inserts after it in the list.
        val insertAt = if (toRow < fromRow) targetIndex + 1 else targetIndex
        remaining.addAll(insertAt.coerceIn(0, remaining.size), selected)

        layers.clear()
        layers.addAll(remaining)
        // The bottom-most layer has nothing below it to clip to, so it cannot stay clipped.
        layers.firstOrNull()?.let { if (it.isClipped) it.isClipped = false }
        invalidate()
        return true
    }

    fun initCanvas(width: Int, height: Int, color: Int) {
        canvasWidth = width
        canvasHeight = height
        canvasColor = color

        backgroundRect.set(0f, 0f, width.toFloat(), height.toFloat())

        for (tile in backgroundTiles) {
            tile.bitmap.recycle()
        }
        backgroundTiles.clear()
        rebuildBackgroundOverview(null)
        isBackgroundModified = false

        for (tile in rawPanelTiles) {
            tile.bitmap.recycle()
        }
        rawPanelTiles.clear()
        rawPanelWidth = 0
        rawPanelHeight = 0

        post {
             centerCanvas()
        }
    }

    private fun rebuildBackgroundOverview(source: android.graphics.Bitmap?) {
        backgroundOverviewBitmap?.let {
            if (!it.isRecycled) it.recycle()
        }
        backgroundOverviewBitmap = null
        backgroundOverviewScale = 1f

        if (source == null || source.isRecycled || backgroundTiles.size < OVERVIEW_MIN_TILES) return
        val maxDim = max(source.width, source.height)
        if (maxDim <= 0) return

        val scale = min(0.25f, OVERVIEW_MAX_DIM.toFloat() / maxDim.toFloat())
        val ovW = (source.width * scale).roundToInt().coerceAtLeast(1)
        val ovH = (source.height * scale).roundToInt().coerceAtLeast(1)
        try {
            backgroundOverviewBitmap = android.graphics.Bitmap.createScaledBitmap(source, ovW, ovH, true)
            backgroundOverviewScale = ovW.toFloat() / source.width.toFloat()
        } catch (_: OutOfMemoryError) {
            backgroundOverviewBitmap = null
            backgroundOverviewScale = 1f
        }
    }

    private fun createTilesFromBitmap(bitmap: android.graphics.Bitmap): List<ImageTile> {
        val tiles = mutableListOf<ImageTile>()
        val w = bitmap.width
        val h = bitmap.height

        for (y in 0 until h step TILE_SIZE) {
            for (x in 0 until w step TILE_SIZE) {
                val tileW = min(TILE_SIZE, w - x)
                val tileH = min(TILE_SIZE, h - y)

                val tileBitmap = android.graphics.Bitmap.createBitmap(bitmap, x, y, tileW, tileH)
                val tileRect = RectF(x.toFloat(), y.toFloat(), (x + tileW).toFloat(), (y + tileH).toFloat())

                tiles.add(ImageTile(tileBitmap, tileRect))
            }
        }
        return tiles
    }

    fun setBackgroundImage(bitmap: android.graphics.Bitmap, resizeCanvas: Boolean = false) {
        for (tile in backgroundTiles) {
            tile.bitmap.recycle()
        }
        backgroundTiles.clear()
        backgroundTiles.addAll(createTilesFromBitmap(bitmap))
        rebuildBackgroundOverview(bitmap)

        // A replacement base image can have a different resolution than the current canvas.
        // Follow its size so the canvas (and with it saving and exporting) matches the new image.
        if (resizeCanvas && (bitmap.width != canvasWidth || bitmap.height != canvasHeight)) {
            canvasWidth = bitmap.width
            canvasHeight = bitmap.height
            backgroundRect.set(0f, 0f, canvasWidth.toFloat(), canvasHeight.toFloat())
            post { centerCanvas() }
        }

        isBackgroundModified = true
        invalidate()
    }

    /**
     * Scales the current background tiles directly into a new tiled list of size [newWidth] x [newHeight],
     * avoiding a single giant bitmap allocation so arbitrarily large canvases resize cleanly without OOM.
     * Returns null if there are no background tiles (solid/transparent canvas).
     * Safe to run on a background thread.
     */
    fun createResizedBackgroundTiles(newWidth: Int, newHeight: Int): Pair<List<ImageTile>, android.graphics.Bitmap?>? {
        if (backgroundTiles.isEmpty() || newWidth <= 0 || newHeight <= 0 || canvasWidth <= 0 || canvasHeight <= 0) {
            return null
        }
        val oldW = canvasWidth.toFloat()
        val oldH = canvasHeight.toFloat()
        val scaleX = newWidth.toFloat() / oldW
        val scaleY = newHeight.toFloat() / oldH
        val tilesSnapshot = backgroundTiles.toList()

        val bgPaint = Paint().apply {
            color = canvasColor
            style = Paint.Style.FILL
        }
        val drawPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            isAntiAlias = false
            isDither = true
        }
        val copyPaint = Paint().apply {
            isAntiAlias = false
            isFilterBitmap = false
        }

        val newTiles = mutableListOf<ImageTile>()
        val srcQueryRect = RectF()
        for (y in 0 until newHeight step TILE_SIZE) {
            for (x in 0 until newWidth step TILE_SIZE) {
                val tileW = min(TILE_SIZE, newWidth - x)
                val tileH = min(TILE_SIZE, newHeight - y)
                val tileBmp = try {
                    android.graphics.Bitmap.createBitmap(tileW, tileH, android.graphics.Bitmap.Config.ARGB_8888)
                } catch (_: OutOfMemoryError) {
                    System.gc()
                    android.graphics.Bitmap.createBitmap(tileW, tileH, android.graphics.Bitmap.Config.RGB_565)
                }

                val c = Canvas(tileBmp)
                c.drawRect(0f, 0f, tileW.toFloat(), tileH.toFloat(), bgPaint)

                // Map tile bounds back to source coordinates (with 2px margin for bilinear filtering)
                srcQueryRect.set(
                    (x - 2f) / scaleX,
                    (y - 2f) / scaleY,
                    (x + tileW + 2f) / scaleX,
                    (y + tileH + 2f) / scaleY
                )

                val srcL = kotlin.math.floor(srcQueryRect.left.toDouble()).toInt().coerceIn(0, canvasWidth)
                val srcT = kotlin.math.floor(srcQueryRect.top.toDouble()).toInt().coerceIn(0, canvasHeight)
                val srcR = kotlin.math.ceil(srcQueryRect.right.toDouble()).toInt().coerceIn(0, canvasWidth)
                val srcB = kotlin.math.ceil(srcQueryRect.bottom.toDouble()).toInt().coerceIn(0, canvasHeight)
                val patchW = srcR - srcL
                val patchH = srcB - srcT

                var drewViaPatch = false
                if (tilesSnapshot.size > 1 && patchW > 0 && patchH > 0 && patchW.toLong() * patchH.toLong() <= 4_000_000L) {
                    var srcPatch: android.graphics.Bitmap? = null
                    try {
                        srcPatch = android.graphics.Bitmap.createBitmap(patchW, patchH, android.graphics.Bitmap.Config.ARGB_8888)
                        val patchCanvas = Canvas(srcPatch)
                        patchCanvas.drawRect(0f, 0f, patchW.toFloat(), patchH.toFloat(), bgPaint)
                        for (srcTile in tilesSnapshot) {
                            if (!srcTile.bitmap.isRecycled && RectF.intersects(srcTile.rect, srcQueryRect)) {
                                patchCanvas.drawBitmap(
                                    srcTile.bitmap,
                                    srcTile.rect.left - srcL.toFloat(),
                                    srcTile.rect.top - srcT.toFloat(),
                                    copyPaint
                                )
                            }
                        }
                        c.save()
                        c.translate(-x.toFloat(), -y.toFloat())
                        c.scale(scaleX, scaleY)
                        c.drawBitmap(srcPatch, srcL.toFloat(), srcT.toFloat(), drawPaint)
                        c.restore()
                        drewViaPatch = true
                    } catch (_: OutOfMemoryError) {
                        drewViaPatch = false
                    } finally {
                        srcPatch?.recycle()
                    }
                }

                if (!drewViaPatch) {
                    c.save()
                    c.translate(-x.toFloat(), -y.toFloat())
                    c.scale(scaleX, scaleY)
                    for (srcTile in tilesSnapshot) {
                        if (!srcTile.bitmap.isRecycled && RectF.intersects(srcTile.rect, srcQueryRect)) {
                            c.drawBitmap(srcTile.bitmap, srcTile.rect.left, srcTile.rect.top, drawPaint)
                        }
                    }
                    c.restore()
                }

                newTiles.add(ImageTile(tileBmp, RectF(x.toFloat(), y.toFloat(), (x + tileW).toFloat(), (y + tileH).toFloat())))
            }
        }

        // Build low-res overview bitmap directly from newTiles when tile count is large
        var overviewBmp: android.graphics.Bitmap? = null
        if (newTiles.size >= OVERVIEW_MIN_TILES) {
            val maxDim = max(newWidth, newHeight)
            if (maxDim > 0) {
                val ovScale = min(0.25f, OVERVIEW_MAX_DIM.toFloat() / maxDim.toFloat())
                val ovW = (newWidth * ovScale).roundToInt().coerceAtLeast(1)
                val ovH = (newHeight * ovScale).roundToInt().coerceAtLeast(1)
                try {
                    val ov = android.graphics.Bitmap.createBitmap(ovW, ovH, android.graphics.Bitmap.Config.ARGB_8888)
                    val ovCanvas = Canvas(ov)
                    ovCanvas.drawRect(0f, 0f, ovW.toFloat(), ovH.toFloat(), bgPaint)
                    ovCanvas.scale(ovW.toFloat() / newWidth.toFloat(), ovH.toFloat() / newHeight.toFloat())
                    for (t in newTiles) {
                        ovCanvas.drawBitmap(t.bitmap, t.rect.left, t.rect.top, drawPaint)
                    }
                    overviewBmp = ov
                } catch (_: OutOfMemoryError) {
                    overviewBmp = null
                }
            }
        }

        return Pair(newTiles, overviewBmp)
    }

    /**
     * Applies a canvas resize on the main thread, updating background tiles, overview, and canvas dimensions.
     */
    fun applyResizedCanvasTiles(resized: Pair<List<ImageTile>, android.graphics.Bitmap?>?, newWidth: Int, newHeight: Int) {
        if (resized != null) {
            for (tile in backgroundTiles) {
                tile.bitmap.recycle()
            }
            backgroundTiles.clear()
            backgroundTiles.addAll(resized.first)

            backgroundOverviewBitmap?.let {
                if (!it.isRecycled) it.recycle()
            }
            backgroundOverviewBitmap = resized.second
            backgroundOverviewScale = if (resized.second != null && newWidth > 0) {
                resized.second!!.width.toFloat() / newWidth.toFloat()
            } else {
                1f
            }
        }

        canvasWidth = newWidth
        canvasHeight = newHeight
        backgroundRect.set(0f, 0f, newWidth.toFloat(), newHeight.toFloat())
        isBackgroundModified = true
        post { centerCanvas() }
        invalidate()
    }

    private fun renderToBitmapHardware(scale: Float = 1f): android.graphics.Bitmap? {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) return null
        val limit = com.astral.typer.utils.ProjectManager.getMaxTextureSize()
        val maxDim = minOf(2048, limit)
        val scaledWidth = (canvasWidth * scale).toInt()
        val scaledHeight = (canvasHeight * scale).toInt()
        if (scaledWidth <= maxDim && scaledHeight <= maxDim) {
            try {
                val reader = android.media.ImageReader.newInstance(
                    scaledWidth, scaledHeight,
                    android.graphics.PixelFormat.RGBA_8888, 1,
                    android.hardware.HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or android.hardware.HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE
                )
                val surface = reader.surface

                val rootNode = android.graphics.RenderNode("RootNode")
                rootNode.setPosition(0, 0, scaledWidth, scaledHeight)
                val canvas = rootNode.beginRecording()

                canvas.scale(scale, scale)

                // Draw Background
                val bgPaint = Paint()
                bgPaint.color = canvasColor
                bgPaint.style = Paint.Style.FILL
                canvas.drawRect(0f, 0f, canvasWidth.toFloat(), canvasHeight.toFloat(), bgPaint)

                // Draw Background Tiles
                val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG)
                for (tile in backgroundTiles) {
                    canvas.drawBitmap(tile.bitmap, tile.rect.left, tile.rect.top, tilePaint)
                }

                // Draw Layers
                drawLayers(canvas, layers)
                rootNode.endRecording()

                val renderer = android.graphics.HardwareRenderer()
                renderer.setContentRoot(rootNode)
                renderer.setSurface(surface)
                renderer.setLightSourceAlpha(0f, 0f)
                renderer.setLightSourceGeometry(0f, 0f, 0f, 1f)

                val request = renderer.createRenderRequest()
                request.setWaitForPresent(true)
                request.syncAndDraw()

                val image = reader.acquireNextImage()
                if (image != null) {
                    val hardwareBuffer = image.hardwareBuffer
                    if (hardwareBuffer != null) {
                        val bmp = android.graphics.Bitmap.wrapHardwareBuffer(hardwareBuffer, null)
                        val softwareBmp = bmp?.copy(android.graphics.Bitmap.Config.ARGB_8888, true)
                        hardwareBuffer.close()
                        image.close()
                        renderer.destroy()
                        reader.close()
                        return softwareBmp
                    }
                    image.close()
                }
                renderer.destroy()
                reader.close()
            } catch (e: Throwable) {
                e.printStackTrace()
            }
            return null
        } else {
            try {
                val finalBitmap = android.graphics.Bitmap.createBitmap(scaledWidth, scaledHeight, android.graphics.Bitmap.Config.ARGB_8888)
                val finalCanvas = Canvas(finalBitmap)
                for (y in 0 until scaledHeight step maxDim) {
                    val sliceH = min(maxDim, scaledHeight - y)
                    for (x in 0 until scaledWidth step maxDim) {
                        val sliceW = min(maxDim, scaledWidth - x)
                        val sliceBmp = renderSliceHardware(x, y, sliceW, sliceH, scale)
                        if (sliceBmp != null) {
                            finalCanvas.drawBitmap(sliceBmp, x.toFloat(), y.toFloat(), null)
                            sliceBmp.recycle()
                        } else {
                            finalBitmap.recycle()
                            return null
                        }
                    }
                }
                return finalBitmap
            } catch (e: Throwable) {
                e.printStackTrace()
            }
            return null
        }
    }

    private fun renderSliceHardware(startX: Int, startY: Int, sliceW: Int, sliceH: Int, scale: Float = 1f): android.graphics.Bitmap? {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) return null
        try {
            val reader = android.media.ImageReader.newInstance(
                sliceW, sliceH,
                android.graphics.PixelFormat.RGBA_8888, 1,
                android.hardware.HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or android.hardware.HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE
            )
            val surface = reader.surface

            val rootNode = android.graphics.RenderNode("SliceNode")
            rootNode.setPosition(0, 0, sliceW, sliceH)
            val canvas = rootNode.beginRecording()

            canvas.translate(-startX.toFloat(), -startY.toFloat())
            canvas.scale(scale, scale)

            // Draw Background
            val bgPaint = Paint()
            bgPaint.color = canvasColor
            bgPaint.style = Paint.Style.FILL
            canvas.drawRect(0f, 0f, canvasWidth.toFloat(), canvasHeight.toFloat(), bgPaint)

            // Draw Background Tiles
            val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG)
            for (tile in backgroundTiles) {
                canvas.drawBitmap(tile.bitmap, tile.rect.left, tile.rect.top, tilePaint)
            }

            // Draw Layers
            drawLayers(canvas, layers)
            rootNode.endRecording()

            val renderer = android.graphics.HardwareRenderer()
            renderer.setContentRoot(rootNode)
            renderer.setSurface(surface)
            renderer.setLightSourceAlpha(0f, 0f)
            renderer.setLightSourceGeometry(0f, 0f, 0f, 1f)

            val request = renderer.createRenderRequest()
            request.setWaitForPresent(true)
            request.syncAndDraw()

            val image = reader.acquireNextImage()
            if (image != null) {
                val hardwareBuffer = image.hardwareBuffer
                if (hardwareBuffer != null) {
                    val bmp = android.graphics.Bitmap.wrapHardwareBuffer(hardwareBuffer, null)
                    val softwareBmp = bmp?.copy(android.graphics.Bitmap.Config.ARGB_8888, true)
                    hardwareBuffer.close()
                    image.close()
                    renderer.destroy()
                    reader.close()
                    return softwareBmp
                }
                image.close()
            }
            renderer.destroy()
            reader.close()
        } catch (e: Throwable) {
            e.printStackTrace()
        }
        return null
    }

    private fun isBitmapBlankOrBlack(bitmap: android.graphics.Bitmap): Boolean {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return true

        val readableBitmap = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
            bitmap.config == android.graphics.Bitmap.Config.HARDWARE) {
            bitmap.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
        } else {
            bitmap
        }

        if (readableBitmap == null) return true

        val firstPixel = readableBitmap.getPixel(0, 0)
        if (firstPixel != 0 && firstPixel != Color.BLACK) {
            if (readableBitmap !== bitmap) {
                readableBitmap.recycle()
            }
            return false
        }

        val stepX = (width / 20).coerceAtLeast(1)
        val stepY = (height / 20).coerceAtLeast(1)

        for (y in 0 until height step stepY) {
            for (x in 0 until width step stepX) {
                val pixel = readableBitmap.getPixel(x, y)
                if (pixel != firstPixel) {
                    if (readableBitmap !== bitmap) {
                        readableBitmap.recycle()
                    }
                    return false
                }
            }
        }

        val checkPoints = arrayOf(
            0 to 0,
            width - 1 to 0,
            0 to height - 1,
            width - 1 to height - 1,
            width / 2 to height / 2
        )
        for ((cx, cy) in checkPoints) {
            if (cx in 0 until width && cy in 0 until height) {
                if (readableBitmap.getPixel(cx, cy) != firstPixel) {
                    if (readableBitmap !== bitmap) {
                        readableBitmap.recycle()
                    }
                    return false
                }
            }
        }

        if (readableBitmap !== bitmap) {
            readableBitmap.recycle()
        }
        return true
    }

    private fun isBitmapCropped(bitmap: android.graphics.Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 10 || h <= 10) return false

        val hasBackground = backgroundTiles.isNotEmpty() || canvasColor != android.graphics.Color.TRANSPARENT
        if (hasBackground) {
            var rightColumnIsZero = true
            for (y in 0 until h step (h / 10).coerceAtLeast(1)) {
                if (bitmap.getPixel(w - 1, y) != 0) {
                    rightColumnIsZero = false
                    break
                }
            }
            if (rightColumnIsZero) return true

            var bottomRowIsZero = true
            for (x in 0 until w step (w / 10).coerceAtLeast(1)) {
                if (bitmap.getPixel(x, h - 1) != 0) {
                    bottomRowIsZero = false
                    break
                }
            }
            if (bottomRowIsZero) return true
        }
        return false
    }

    fun renderToBitmap(scale: Float = 1f): android.graphics.Bitmap {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            val hwBmp = renderToBitmapHardware(scale)
            if (hwBmp != null && !isBitmapBlankOrBlack(hwBmp) && !isBitmapCropped(hwBmp)) {
                return hwBmp
            }
        }

        val scaledWidth = (canvasWidth * scale).toInt()
        val scaledHeight = (canvasHeight * scale).toInt()
        val bitmap = android.graphics.Bitmap.createBitmap(scaledWidth, scaledHeight, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        canvas.scale(scale, scale)

        // Draw Background
        val bgPaint = Paint()
        bgPaint.color = canvasColor
        bgPaint.style = Paint.Style.FILL
        canvas.drawRect(0f, 0f, canvasWidth.toFloat(), canvasHeight.toFloat(), bgPaint)

        // Draw Background Tiles
        val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (tile in backgroundTiles) {
            canvas.drawBitmap(tile.bitmap, tile.rect.left, tile.rect.top, tilePaint)
        }

        // Draw Layers
        drawLayers(canvas, layers)

        return bitmap
    }

    private fun centerCanvas() {
        if (width == 0 || height == 0) return

        val scaleX = width.toFloat() / canvasWidth
        val scaleY = height.toFloat() / canvasHeight

        val scale = minOf(scaleX, scaleY) * 0.8f

        val dx = (width - canvasWidth * scale) / 2f
        val dy = (height - canvasHeight * scale) / 2f

        viewMatrix.reset()
        viewMatrix.postScale(scale, scale)
        viewMatrix.postTranslate(dx, dy)
        invalidate()
    }

    private fun showZoomIndicator() {
        zoomIndicatorText = "${(getCurrentViewScale() * 100f).roundToInt()}%"
        removeCallbacks(zoomIndicatorHideRunnable)
        zoomIndicatorAnimator?.cancel()
        if (zoomIndicatorAlpha < 0.99f) {
            zoomIndicatorAnimator = ValueAnimator.ofFloat(zoomIndicatorAlpha, 1f).apply {
                duration = 120L
                addUpdateListener {
                    zoomIndicatorAlpha = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
        postDelayed(zoomIndicatorHideRunnable, 1000L)
    }

    private fun fadeOutZoomIndicator() {
        zoomIndicatorAnimator?.cancel()
        zoomIndicatorAnimator = ValueAnimator.ofFloat(zoomIndicatorAlpha, 0f).apply {
            duration = 250L
            addUpdateListener {
                zoomIndicatorAlpha = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun drawZoomIndicator(canvas: Canvas) {
        if (zoomIndicatorAlpha <= 0.01f) return

        val alpha = (255 * zoomIndicatorAlpha).toInt().coerceIn(0, 255)
        zoomIndicatorBgPaint.alpha = alpha
        zoomIndicatorTextPaint.alpha = alpha

        val density = resources.displayMetrics.density
        val paddingH = 10f * density
        val paddingV = 5f * density
        val left = 12f * density
        val top = 12f * density

        val fontMetrics = zoomIndicatorTextPaint.fontMetrics
        val textWidth = zoomIndicatorTextPaint.measureText(zoomIndicatorText)
        val textHeight = fontMetrics.descent - fontMetrics.ascent
        val right = left + textWidth + paddingH * 2f
        val bottom = top + textHeight + paddingV * 2f

        val rect = RectF(left, top, right, bottom)
        val corner = 8f * density
        canvas.drawRoundRect(rect, corner, corner, zoomIndicatorBgPaint)
        canvas.drawText(
            zoomIndicatorText,
            left + paddingH,
            top + paddingV - fontMetrics.ascent,
            zoomIndicatorTextPaint
        )
    }

    override fun onDetachedFromWindow() {
        highlightAnimator?.cancel()
        highlightAnimator = null
        revealAnimator?.cancel()
        revealAnimator = null
        highlightMaskBitmap?.let { if (!it.isRecycled) it.recycle() }
        highlightMaskBitmap = null
        recycleExpandedMaskCache()
        releaseEyedropperSnapshot()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        // Fast path for Eyedropper mode: blit pre-captured static screen snapshot
        // instead of re-rendering tiles, layers, and heavy effects on every pointer move.
        val eyeSnap = if (currentMode == Mode.EYEDROPPER) eyedropperSnapshot else null
        if (eyeSnap != null && !eyeSnap.isRecycled) {
            eyedropperScreenDstRect.set(0f, 0f, width.toFloat(), height.toFloat())
            canvas.drawBitmap(eyeSnap, null, eyedropperScreenDstRect, eyedropperSnapshotPaint)

            paint.style = Paint.Style.STROKE
            paint.color = Color.BLACK
            paint.strokeWidth = 2f
            val size = 30f
            canvas.drawLine(eyedropperScreenX - size, eyedropperScreenY, eyedropperScreenX + size, eyedropperScreenY, paint)
            canvas.drawLine(eyedropperScreenX, eyedropperScreenY - size, eyedropperScreenX, eyedropperScreenY + size, paint)
            paint.color = Color.WHITE
            paint.strokeWidth = 1f
            canvas.drawLine(eyedropperScreenX - size, eyedropperScreenY - 1f, eyedropperScreenX + size, eyedropperScreenY - 1f, paint)

            val boxSize = 200f
            val boxMargin = 30f
            eyedropperMagDstRect.set(width - boxSize - boxMargin, boxMargin, width - boxMargin, boxMargin + boxSize)

            paint.style = Paint.Style.FILL
            paint.color = Color.BLACK
            canvas.drawRect(eyedropperMagDstRect, paint)

            canvas.save()
            canvas.clipRect(eyedropperMagDstRect)
            canvas.translate(eyedropperMagDstRect.centerX(), eyedropperMagDstRect.centerY())
            val zoomLevel = 4f
            val invSnapScale = if (eyedropperSnapshotScale > 0f) 1f / eyedropperSnapshotScale else 1f
            canvas.scale(zoomLevel * invSnapScale, zoomLevel * invSnapScale)
            canvas.translate(-eyedropperScreenX * eyedropperSnapshotScale, -eyedropperScreenY * eyedropperSnapshotScale)
            canvas.drawBitmap(eyeSnap, 0f, 0f, eyedropperMagPaint)
            canvas.restore()

            paint.style = Paint.Style.STROKE
            paint.color = Color.WHITE
            paint.strokeWidth = 4f
            canvas.drawRect(eyedropperMagDstRect, paint)

            paint.color = Color.RED
            paint.strokeWidth = 2f
            canvas.drawLine(eyedropperMagDstRect.centerX() - 10, eyedropperMagDstRect.centerY(), eyedropperMagDstRect.centerX() + 10, eyedropperMagDstRect.centerY(), paint)
            canvas.drawLine(eyedropperMagDstRect.centerX(), eyedropperMagDstRect.centerY() - 10, eyedropperMagDstRect.centerX(), eyedropperMagDstRect.centerY() + 10, paint)

            return
        }

        canvas.save()
        canvas.concat(viewMatrix)

        if (isCutCanvasMode) {
            val baseW = getCutCanvasBaseWidth()
            val baseH = getCutCanvasBaseHeight()
            val currentViewScale = getCurrentViewScale()

            canvas.save()
            canvas.translate(baseW * 0.5f, baseH * 0.5f)
            canvas.rotate(cutCanvasFineAngle)
            canvas.scale(if (cutCanvasMirrorH) -1f else 1f, if (cutCanvasMirrorV) -1f else 1f)
            canvas.rotate(cutCanvasQuarterTurns * 90f)
            canvas.translate(-canvasWidth * 0.5f, -canvasHeight * 0.5f)

            paint.color = canvasColor
            paint.style = Paint.Style.FILL
            canvas.drawRect(backgroundRect, paint)

            if (backgroundTiles.isNotEmpty()) {
                val ov = backgroundOverviewBitmap
                if (ov != null && !ov.isRecycled && currentViewScale <= backgroundOverviewScale * 1.25f) {
                    canvas.drawBitmap(ov, null, backgroundRect, filteredBitmapDrawPaint)
                } else {
                    for (tile in backgroundTiles) {
                        if (!tile.bitmap.isRecycled) {
                            canvas.drawBitmap(tile.bitmap, tile.rect.left, tile.rect.top, tileFilteredDrawPaint)
                        }
                    }
                }
            }

            drawScene(canvas, backgroundRect, currentViewScale)
            canvas.restore()
            canvas.restore()

            drawCutCanvasOverlayScreenSpace(canvas)
            return
        }

        // Draw Canvas Background
        paint.color = canvasColor
        paint.style = Paint.Style.FILL
        canvas.drawRect(backgroundRect, paint)

        // Compute visible viewport and view scale once per frame using reusable buffers
        reusableVisibleViewport.set(0f, 0f, width.toFloat(), height.toFloat())
        viewMatrix.invert(reusableInverseMatrix)
        reusableInverseMatrix.mapRect(reusableVisibleViewport)
        val currentViewScale = getCurrentViewScale()

        // Draw Background Tiles with Frustum Culling (or low-res overview when zoomed out / pre-inpaint original when comparing)
        if (previewOriginalInpaint && preInpaintOriginalBitmap != null && !preInpaintOriginalBitmap!!.isRecycled) {
            canvas.drawBitmap(preInpaintOriginalBitmap!!, null, backgroundRect, filteredBitmapDrawPaint)
        } else if (backgroundTiles.isNotEmpty()) {
            val ov = backgroundOverviewBitmap
            if (ov != null && !ov.isRecycled && currentViewScale <= backgroundOverviewScale * 1.25f) {
                canvas.drawBitmap(ov, null, backgroundRect, filteredBitmapDrawPaint)
            } else {
                for (tile in backgroundTiles) {
                    if (RectF.intersects(tile.rect, reusableVisibleViewport)) {
                        canvas.drawBitmap(tile.bitmap, tile.rect.left, tile.rect.top, tileDrawPaint)
                    }
                }
            }
        }

        // Draw RAW Panel (ON_TOP) above background image only, underneath all layers
        if (rawPanelTiles.isNotEmpty() && rawPanelMode == RawPanelMode.ON_TOP) {
            rawPanelDrawPaint.alpha = rawPanelOpacity
            for (tile in rawPanelTiles) {
                if (RectF.intersects(tile.rect, reusableVisibleViewport)) {
                    canvas.drawBitmap(tile.bitmap, tile.rect.left, tile.rect.top, rawPanelDrawPaint)
                }
            }
        }

        // Draw Border
        paint.color = Color.LTGRAY
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        canvas.drawRect(backgroundRect, paint)

        // Sync multi-selected layer properties before drawing
        com.astral.typer.utils.MultiSelectPropertySync.syncIfNeeded(selectedLayer, multiSelectedLayers)

        // Draw Layers
        drawScene(canvas, reusableVisibleViewport, currentViewScale)

        // Draw RAW Panel (BESIDE) with Frustum Culling
        if (rawPanelTiles.isNotEmpty() && rawPanelMode == RawPanelMode.BESIDE) {
            reusableRawViewport.set(reusableVisibleViewport)
            rawPanelDrawPaint.alpha = rawPanelOpacity

            canvas.save()
            canvas.translate(canvasWidth.toFloat(), 0f)
            reusableRawViewport.offset(-canvasWidth.toFloat(), 0f)

            for (tile in rawPanelTiles) {
                if (RectF.intersects(tile.rect, reusableRawViewport)) {
                    canvas.drawBitmap(tile.bitmap, tile.rect.left, tile.rect.top, rawPanelDrawPaint)
                }
            }
            canvas.restore()
        }

        // Draw Detected Bubbles (Bottom Layer overlay)
        if (isTyperActive && detectedBubbles != null) {
            for (bubble in detectedBubbles!!) {
                if (bubble.isOval) {
                    canvas.drawOval(bubble.rect, bubblePaint)
                    canvas.drawOval(bubble.rect, bubbleStrokePaint)
                } else {
                    canvas.drawRect(bubble.rect, bubblePaint)
                    canvas.drawRect(bubble.rect, bubbleStrokePaint)
                }
            }

            // Draw Typer Current Path
            if (!currentTyperPath.isEmpty) {
                 if (currentTyperTool == TyperTool.LASSO) {
                     canvas.drawPath(currentTyperPath, lassoStrokePaint)
                 } else if (currentTyperTool == TyperTool.RECT) {
                     canvas.drawPath(currentTyperPath, bubbleStrokePaint)
                 } else if (currentTyperTool == TyperTool.CIRCLE) {
                     canvas.drawPath(currentTyperPath, bubbleStrokePaint)
                 }
            }
        }

        // Draw Inpaint Path (Vector optimized, no cache bitmap)
        if (isInpaintMode && !previewOriginalInpaint) {
            val inpaintBounds = RectF()
            for (op in inpaintOps) {
                val tempBounds = RectF()
                op.path.computeBounds(tempBounds, true)
                val sw = if (op.strokeWidth > 0f) op.strokeWidth else brushSize
                tempBounds.inset(-sw, -sw)
                inpaintBounds.union(tempBounds)
            }
            if (!currentInpaintPath.isEmpty) {
                val tempBounds = RectF()
                currentInpaintPath.computeBounds(tempBounds, true)
                tempBounds.inset(-brushSize, -brushSize)
                inpaintBounds.union(tempBounds)
            }

            if (inpaintMaskExpand != 0) {
                val pad = abs(inpaintMaskExpand).toFloat() + 2f
                inpaintBounds.inset(-pad, -pad)
            }

            // The expanded overlay is a plain bitmap blit (it contains no CLEAR ops), so it needs no
            // offscreen layer - a clip/matrix save is enough to undo the reveal clip below.
            val usesExpandMask = inpaintMaskExpand != 0 && inpaintOps.isNotEmpty()
            val saveCount = if (usesExpandMask) canvas.save() else canvas.saveLayer(inpaintBounds, null)

            // The reveal wipe clears the mask from the top down over the new pixels: the mask is
            // kept only below the sweeping line, so the top edge disappears first.
            if (revealProgress >= 0f) {
                canvas.clipRect(
                    0f,
                    canvasHeight * revealProgress,
                    canvasWidth.toFloat(),
                    canvasHeight.toFloat()
                )
            }

            if (usesExpandMask) {
                val rect = android.graphics.Rect()
                inpaintBounds.roundOut(rect)
                rect.left = rect.left.coerceIn(0, canvasWidth)
                rect.right = rect.right.coerceIn(0, canvasWidth)
                rect.top = rect.top.coerceIn(0, canvasHeight)
                rect.bottom = rect.bottom.coerceIn(0, canvasHeight)

                if (rect.width() > 0 && rect.height() > 0) {
                    val maskBmp = getExpandedMaskForDisplay(rect)
                    if (maskBmp != null && !maskBmp.isRecycled) {
                        // Drawn into the rect rather than at 1:1, since the cache may be downscaled.
                        canvas.drawBitmap(maskBmp, null, RectF(rect), expandedMaskPaint)
                    }
                }
            } else {
                // Draw Paths directly
                val brushP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.RED
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    alpha = 128
                }

                val eraseP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
                val lassoP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.RED
                    style = Paint.Style.FILL
                    alpha = 128
                }
                val lassoEraseP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
                    style = Paint.Style.FILL
                }

                // Draw History
                for (op in inpaintOps) {
                    val path = op.path
                    val sw = if (op.strokeWidth > 0f) op.strokeWidth else brushSize
                    when(op.tool) {
                        InpaintTool.BRUSH -> {
                            brushP.strokeWidth = sw
                            canvas.drawPath(path, brushP)
                        }
                        InpaintTool.ERASER -> {
                            eraseP.strokeWidth = sw
                            canvas.drawPath(path, eraseP)
                        }
                        InpaintTool.LASSO -> canvas.drawPath(path, lassoP)
                        InpaintTool.LASSO_ERASER -> canvas.drawPath(path, lassoEraseP)
                        InpaintTool.MAGIC_WAND -> canvas.drawPath(path, lassoP)
                        InpaintTool.MAGIC_WAND_ERASER -> canvas.drawPath(path, lassoEraseP)
                        InpaintTool.SMART_SELECT_TEXT -> canvas.drawPath(path, lassoP)
                    }
                }
            }

            // Draw Current Path
            if (!currentInpaintPath.isEmpty) {
                 when(currentInpaintTool) {
                    InpaintTool.BRUSH -> canvas.drawPath(currentInpaintPath, inpaintPaint)
                    InpaintTool.ERASER -> canvas.drawPath(currentInpaintPath, eraserPaint)
                    InpaintTool.LASSO -> canvas.drawPath(currentInpaintPath, lassoStrokePaint)
                    InpaintTool.LASSO_ERASER -> canvas.drawPath(currentInpaintPath, lassoStrokePaint)
                    InpaintTool.SMART_SELECT_TEXT -> canvas.drawPath(currentInpaintPath, smartSelectStrokePaint)
                    InpaintTool.MAGIC_WAND -> {}
                    InpaintTool.MAGIC_WAND_ERASER -> {}
                }
            }
            canvas.restoreToCount(saveCount)
            drawInpaintMaskEffect(canvas, inpaintBounds)
        }

        // Draw Selection Overlay
        if (currentMode != Mode.EYEDROPPER && !isInpaintMode && currentMode != Mode.GRADATION) {
             if (multiSelectedLayers.size > 1) {
                 multiSelectedLayers.forEach { drawSelectionOverlay(canvas, it) }
                 drawSelectedGroupBounds(canvas)
             } else {
                 selectedLayer?.let { drawSelectionOverlay(canvas, it) }
             }
        }

        // Draw Gradation Line
        if (currentMode == Mode.GRADATION) {
            val p1 = gradationStart
            val p2 = gradationEnd
            if (p1 != null && p2 != null) {
                canvas.drawLine(p1.x, p1.y, p2.x, p2.y, gradationLinePaint)
            }
        }

        canvas.restore()

        // Draw Eraser Size Preview in Screen Space (Viewport-centric)
        if (isEraseLayerMode && showEraseSizePreview) {
            val cx = width / 2f
            val cy = height / 2f
            val values = FloatArray(9)
            viewMatrix.getValues(values)
            val scale = values[android.graphics.Matrix.MSCALE_X]
            val radius = (layerEraseSize / 2f) * if (scale != 0f) scale else 1.0f

            val pShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 4f
                color = Color.BLACK
            }
            val pCircle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f
                color = Color.WHITE
            }
            canvas.drawCircle(cx, cy, radius, pShadow)
            canvas.drawCircle(cx, cy, radius, pCircle)
        }

        // Draw Erase Visual Tap Cursor in Screen Space (follows finger, scales dynamically with zoom & erase size)
        if (isEraseLayerMode && isEraseCursorVisible && isEraseCursorEnabledPref) {
            val viewScale = getCurrentViewScale().coerceAtLeast(0.01f)
            val layerScale = selectedLayer?.let { l ->
                if (l is com.astral.typer.models.BrushLayer) 1f
                else ((kotlin.math.abs(l.scaleX) + kotlin.math.abs(l.scaleY)) / 2f).coerceAtLeast(0.01f)
            } ?: 1f
            val radius = ((layerEraseSize / 2f) * layerScale * viewScale).coerceAtLeast(3f)
            val tx = eraseCursorScreenX
            val ty = eraseCursorScreenY

            if (eraseCursorShapePref == "CROSSHAIR") {
                val armLen = radius.coerceAtLeast(10f * resources.displayMetrics.density)
                val gap = (radius * 0.25f).coerceIn(3f, 10f * resources.displayMetrics.density)
                // Horizontal left & right arms
                canvas.drawLine(tx - armLen, ty, tx - gap, ty, eraseCursorShadowPaint)
                canvas.drawLine(tx + gap, ty, tx + armLen, ty, eraseCursorShadowPaint)
                // Vertical top & bottom arms
                canvas.drawLine(tx, ty - armLen, tx, ty - gap, eraseCursorShadowPaint)
                canvas.drawLine(tx, ty + gap, tx, ty + armLen, eraseCursorShadowPaint)

                canvas.drawLine(tx - armLen, ty, tx - gap, ty, eraseCursorStrokePaint)
                canvas.drawLine(tx + gap, ty, tx + armLen, ty, eraseCursorStrokePaint)
                canvas.drawLine(tx, ty - armLen, tx, ty - gap, eraseCursorStrokePaint)
                canvas.drawLine(tx, ty + gap, tx, ty + armLen, eraseCursorStrokePaint)
            } else {
                // Default: Hollow circle (lingkaran bolong di tengah)
                canvas.drawCircle(tx, ty, radius, eraseCursorShadowPaint)
                canvas.drawCircle(tx, ty, radius, eraseCursorStrokePaint)
            }
        }

        // Draw Grid Lines (Screen Space)
        if (showVerticalCenterLine) {
            val pts = floatArrayOf(canvasWidth / 2f, 0f, canvasWidth / 2f, canvasHeight.toFloat())
            viewMatrix.mapPoints(pts)
            canvas.drawLine(pts[0], pts[1], pts[2], pts[3], snapPaint)
        }
        if (showHorizontalCenterLine) {
            val pts = floatArrayOf(0f, canvasHeight / 2f, canvasWidth.toFloat(), canvasHeight / 2f)
            viewMatrix.mapPoints(pts)
            canvas.drawLine(pts[0], pts[1], pts[2], pts[3], snapPaint)
        }

        // Draw Eyedropper UI
        if (currentMode == Mode.EYEDROPPER) {
             paint.style = Paint.Style.STROKE
             paint.color = Color.BLACK
             paint.strokeWidth = 2f
             val size = 30f
             canvas.drawLine(eyedropperScreenX - size, eyedropperScreenY, eyedropperScreenX + size, eyedropperScreenY, paint)
             canvas.drawLine(eyedropperScreenX, eyedropperScreenY - size, eyedropperScreenX, eyedropperScreenY + size, paint)
             paint.color = Color.WHITE
             paint.strokeWidth = 1f
             canvas.drawLine(eyedropperScreenX - size, eyedropperScreenY - 1f, eyedropperScreenX + size, eyedropperScreenY - 1f, paint)

             canvas.save()
             val boxSize = 200f
             val boxMargin = 30f
             val boxRect = RectF(width - boxSize - boxMargin, boxMargin, width - boxMargin, boxMargin + boxSize)

             paint.style = Paint.Style.FILL
             paint.color = Color.BLACK
             canvas.drawRect(boxRect, paint)

             canvas.save()
             canvas.clipRect(boxRect)
             canvas.translate(boxRect.centerX(), boxRect.centerY())
             val zoomLevel = 4f
             canvas.scale(zoomLevel, zoomLevel)
             canvas.translate(-eyedropperX, -eyedropperY)

             paint.color = canvasColor
             paint.style = Paint.Style.FILL
             canvas.drawRect(0f, 0f, canvasWidth.toFloat(), canvasHeight.toFloat(), paint)

             // Compute canvas space viewport for magnifying box (boxSize / zoomLevel = 50 canvas units around eyedropper point)
             val magHalfSize = (boxSize / 2f) / zoomLevel
             val magViewport = RectF(
                 eyedropperX - magHalfSize,
                 eyedropperY - magHalfSize,
                 eyedropperX + magHalfSize,
                 eyedropperY + magHalfSize
             )

             // Draw Tiles in Eyedropper with Frustum Culling
             val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG)
             for (tile in backgroundTiles) {
                 if (RectF.intersects(tile.rect, magViewport)) {
                     canvas.drawBitmap(tile.bitmap, tile.rect.left, tile.rect.top, tilePaint)
                 }
             }

             // Draw RAW Panel (ON_TOP) above background image only, underneath layers
             if (rawPanelTiles.isNotEmpty() && rawPanelMode == RawPanelMode.ON_TOP) {
                 val rawPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                 rawPaint.alpha = rawPanelOpacity
                 for (tile in rawPanelTiles) {
                     if (RectF.intersects(tile.rect, magViewport)) {
                         canvas.drawBitmap(tile.bitmap, tile.rect.left, tile.rect.top, rawPaint)
                     }
                 }
             }

             // Draw Layers in Eyedropper with Frustum Culling and Fast Interaction Mode (skipEffects = true)
             drawLayers(canvas, layers, magViewport, skipEffects = true)

             // Draw RAW Panel (BESIDE) in Magnifying Glass
             if (rawPanelTiles.isNotEmpty() && rawPanelMode == RawPanelMode.BESIDE) {
                 val rawPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                 rawPaint.alpha = rawPanelOpacity

                 val rawViewport = RectF(magViewport)

                 canvas.save()
                 canvas.translate(canvasWidth.toFloat(), 0f)
                 rawViewport.offset(-canvasWidth.toFloat(), 0f)

                 for (tile in rawPanelTiles) {
                     if (RectF.intersects(tile.rect, rawViewport)) {
                         canvas.drawBitmap(tile.bitmap, tile.rect.left, tile.rect.top, rawPaint)
                     }
                 }
                 canvas.restore()
             }

             canvas.restore()

             paint.style = Paint.Style.STROKE
             paint.color = Color.WHITE
             paint.strokeWidth = 4f
             canvas.drawRect(boxRect, paint)

             paint.color = Color.RED
             paint.strokeWidth = 2f
             canvas.drawLine(boxRect.centerX() - 10, boxRect.centerY(), boxRect.centerX() + 10, boxRect.centerY(), paint)
             canvas.drawLine(boxRect.centerX(), boxRect.centerY() - 10, boxRect.centerX(), boxRect.centerY() + 10, paint)

             canvas.restore()
        }

        // Zoom percentage overlay in screen space (sticky under the top bar)
        drawZoomIndicator(canvas)
    }

    private fun drawChain(canvas: Canvas, layersList: List<Layer>, index: Int, viewport: RectF? = null, skipEffects: Boolean = false, viewScale: Float = 1.0f): Int {
        val layer = layersList[index]
        // A folder draws as one unit, so a layer clipped to the folder is masked by every child.
        var groupEnd = index
        val group = layer.groupId
        if (group != null) {
            while (groupEnd + 1 < layersList.size && layersList[groupEnd + 1].groupId == group) groupEnd++
        }
        val nextIndex = groupEnd + 1
        val hasClippedChildren = nextIndex < layersList.size && layersList[nextIndex].isClipped && layersList[nextIndex].isVisible

        fun drawMember(memberIndex: Int, asMask: Boolean) {
            val member = layersList[memberIndex]
            if (!member.isVisible) return
            if (previewOriginalInpaint && member is ImageLayer && member.name == "Inpaint Mask") return
            member.isDrawingClippingMask = asMask
            val effectiveViewScale = if (member.hasEraseEffect()) 1.0f else viewScale
            member.draw(canvas, skipEffects, effectiveViewScale)
            member.isDrawingClippingMask = false
        }

        val isVisibleInViewport = viewport == null || (index..groupEnd).any {
            layersList[it].isVisible && RectF.intersects(layersList[it].getCanvasBounds(), viewport)
        }

        if (hasClippedChildren) {
            if (!isVisibleInViewport) {
                // If the base is outside the viewport, check whether any clipped child is visible
                var scan = nextIndex
                var hasVisibleChild = false
                while (scan < layersList.size && layersList[scan].isClipped) {
                    if (layersList[scan].isVisible && (viewport == null || RectF.intersects(layersList[scan].getCanvasBounds(), viewport))) {
                        hasVisibleChild = true
                        break
                    }
                    scan++
                }
                if (!hasVisibleChild) {
                    var endScan = nextIndex
                    while (endScan < layersList.size && layersList[endScan].isClipped) {
                        endScan++
                    }
                    return endScan
                }
            }

            // First, draw the base (a single layer or every layer of a folder) normally
            for (i in index..groupEnd) drawMember(i, false)

            // Compute a warp-safe bounding box for the clipping mask saveLayer.
            // Because SRC_ATOP only outputs pixels where the base layer(s) have alpha,
            // the union of the base layer bounds (which already include warpMesh & padding)
            // plus a small safety margin cannot clip warped content.
            var clipBounds: RectF? = null
            for (i in index..groupEnd) {
                val baseMember = layersList[i]
                if (!baseMember.isVisible) continue
                val memberBounds = baseMember.getCanvasBounds()
                if (clipBounds == null) {
                    clipBounds = RectF(memberBounds)
                } else {
                    clipBounds.union(memberBounds)
                }
            }
            if (clipBounds != null) {
                clipBounds.inset(-64f, -64f)
                if (viewport != null) {
                    if (!clipBounds.intersect(viewport.left - 16f, viewport.top - 16f, viewport.right + 16f, viewport.bottom + 16f)) {
                        // Base mask does not intersect the visible viewport, so SRC_ATOP produces no visible pixels.
                        var endScan = nextIndex
                        while (endScan < layersList.size && layersList[endScan].isClipped) {
                            endScan++
                        }
                        return endScan
                    }
                }
            }

            // Now draw the clipping mask and the clipped layers on top of it
            val saveCount = canvas.saveLayer(clipBounds, null)
            for (i in index..groupEnd) drawMember(i, true)

            canvas.saveLayer(clipBounds, clippingMaskPaint)
            val finalIndex = drawChain(canvas, layersList, nextIndex, viewport, skipEffects, viewScale)
            canvas.restore()
            canvas.restoreToCount(saveCount)
            return finalIndex
        } else {
            if (isVisibleInViewport) {
                for (i in index..groupEnd) drawMember(i, false)
            }

            if (nextIndex < layersList.size && layersList[nextIndex].isClipped) {
                var scan = nextIndex
                while (scan < layersList.size && layersList[scan].isClipped) {
                    scan++
                }
                return scan
            }
            return nextIndex
        }
    }

    private fun drawLayers(canvas: Canvas, layersList: List<Layer>, viewport: RectF? = null, skipEffects: Boolean = false, viewScale: Float = 1.0f) {
        var i = 0
        while (i < layersList.size) {
            val layer = layersList[i]
            // Children of a folder are consumed together with their folder by one drawChain call.
            if (layer.groupId != null && i > 0 && layersList[i - 1].groupId == layer.groupId) {
                i++
                continue
            }
            i = drawChain(canvas, layersList, i, viewport, skipEffects, viewScale)
        }
    }

    private fun drawScene(canvas: Canvas, visibleViewport: RectF, currentViewScale: Float) {
        // Dragging a size handle re-renders the layer every frame just like pan/zoom, so the
        // same effect skipping applies while the box scale/stretch is being changed.
        // Moving a layer, and especially dragging a warp/perspective point, also re-renders every
        // frame, so the same effect skipping applies. Warped layers are the most expensive case.
        val isFastInteraction = !cachedDisableFastInteraction && (
                isSliderInteracting ||
                        currentMode == Mode.PAN_ZOOM ||
                        currentMode == Mode.RESIZE_LAYER ||
                        currentMode == Mode.STRETCH_H ||
                        currentMode == Mode.STRETCH_V ||
                        currentMode == Mode.BOX_WIDTH ||
                        currentMode == Mode.DRAG_LAYER ||
                        currentMode == Mode.ROTATE_LAYER ||
                        currentMode == Mode.WARP_DRAG ||
                        currentMode == Mode.PERSPECTIVE_DRAG_TL ||
                        currentMode == Mode.PERSPECTIVE_DRAG_TR ||
                        currentMode == Mode.PERSPECTIVE_DRAG_BR ||
                        currentMode == Mode.PERSPECTIVE_DRAG_BL
                )

        val viewScale = if (cachedDisableLOD) 1.0f else currentViewScale

        drawLayers(canvas, layers, visibleViewport, isFastInteraction, viewScale)
    }

    /** One box around the merged bounds of a selected folder, so it reads as a single region. */
    private fun drawSelectedGroupBounds(canvas: Canvas) {
        val group = selectedLayer?.groupId ?: return
        val bounds = getSelectedLayersBounds() ?: return
        if (getGroupLayers(group).size < 2) return
        paint.style = Paint.Style.STROKE
        paint.color = Color.CYAN
        paint.strokeWidth = 2f / getCurrentViewScale().coerceAtLeast(0.01f)
        canvas.drawRect(bounds, paint)
        paint.style = Paint.Style.FILL
    }

    private fun drawSelectionOverlay(canvas: Canvas, layer: Layer) {
        if (layer is com.astral.typer.models.BrushLayer) {
            return
        }
        canvas.save()
        canvas.translate(layer.x, layer.y)
        canvas.rotate(layer.rotation)
        canvas.scale(layer.scaleX, layer.scaleY)

        if (cutPoints != null && layer is ImageLayer) {
             val pts = cutPoints!!
             val viewScale = getCurrentViewScale()
             paint.style = Paint.Style.STROKE
             paint.color = Color.MAGENTA
             paint.strokeWidth = 2f / (((abs(layer.scaleX) + abs(layer.scaleY))/2f) * viewScale)
             val path = Path()
             path.moveTo(pts[0], pts[1])
             path.lineTo(pts[2], pts[3])
             path.lineTo(pts[4], pts[5])
             path.lineTo(pts[6], pts[7])
             path.close()
             canvas.drawPath(path, paint)

             val handleRadius = 20f / (((abs(layer.scaleX) + abs(layer.scaleY))/2f) * viewScale)
             handlePaint.color = Color.MAGENTA

             canvas.drawCircle(pts[0], pts[1], handleRadius, handlePaint)
             canvas.drawCircle(pts[2], pts[3], handleRadius, handlePaint)
             canvas.drawCircle(pts[4], pts[5], handleRadius, handlePaint)
             canvas.drawCircle(pts[6], pts[7], handleRadius, handlePaint)

             canvas.restore()
             return
        }

        val stylableLayer = layer as? com.astral.typer.models.StylableLayer
        val isWarpActive = stylableLayer?.isWarp ?: false

        if (isWarpActive && (isWarpToolActive || isPerspectiveMode) && stylableLayer != null) {
            val mesh = stylableLayer.warpMesh
            val rows = stylableLayer.warpRows
            val cols = stylableLayer.warpCols
            val viewScale = getCurrentViewScale()
            if (mesh != null) {
                paint.style = Paint.Style.STROKE
                paint.color = Color.CYAN
                paint.strokeWidth = 2f / viewScale

                val denseSteps = 16
                val outPoint = FloatArray(2)
                val gridPath = Path()

                for (r in 0..rows) {
                    val v = r.toFloat() / rows
                    layer.evaluateBezierSurface(0f, v, outPoint)
                    gridPath.moveTo(outPoint[0], outPoint[1])
                    for (step in 1..denseSteps) {
                        layer.evaluateBezierSurface(step.toFloat() / denseSteps, v, outPoint)
                        gridPath.lineTo(outPoint[0], outPoint[1])
                    }
                }
                for (c in 0..cols) {
                    val u = c.toFloat() / cols
                    layer.evaluateBezierSurface(u, 0f, outPoint)
                    gridPath.moveTo(outPoint[0], outPoint[1])
                    for (step in 1..denseSteps) {
                        layer.evaluateBezierSurface(u, step.toFloat() / denseSteps, outPoint)
                        gridPath.lineTo(outPoint[0], outPoint[1])
                    }
                }
                canvas.drawPath(gridPath, paint)
                val handleRadius = 15f / (((abs(layer.scaleX) + abs(layer.scaleY))/2f) * viewScale)
                handlePaint.color = Color.YELLOW
                for (r in 0..rows) {
                    val v = r.toFloat() / rows
                    for (c in 0..cols) {
                        val u = c.toFloat() / cols
                        layer.evaluateBezierSurface(u, v, outPoint)
                        canvas.drawCircle(outPoint[0], outPoint[1], handleRadius, handlePaint)
                    }
                }
            }
            canvas.restore()
            return
        }

        val halfW = layer.getWidth() / 2f
        val halfH = layer.getHeight() / 2f

        val geometry = getHandleGeometry(layer)
        val handleOffset = geometry.offset
        val localIconScale = geometry.scale
        val avgScale = (abs(layer.scaleX) + abs(layer.scaleY)) / 2f

        val isSpecialMode = (stylableLayer != null && (stylableLayer.isWarp && (isWarpToolActive || isPerspectiveMode)))

        if (!isSpecialMode) {
            paint.style = Paint.Style.STROKE
            paint.color = Color.BLUE
            val viewScale = getCurrentViewScale()
            paint.strokeWidth = 3f / (avgScale * viewScale)
            val box = RectF(-halfW - 10, -halfH - 10, halfW + 10, halfH + 10)

            if ((layer is TextLayer && layer.isOval)) {
                canvas.drawOval(box, paint)
            } else {
                canvas.drawRect(box, paint)
            }
        }

        if (isEraseLayerMode || isMultiSelectActive()) {
            canvas.restore()
            return
        }

        fun drawIconHandle(x: Float, y: Float, path: Path, iconColor: Int, useStroke: Boolean = true) {
            canvas.save()
            canvas.translate(x, y)
            canvas.scale(localIconScale, localIconScale)

            iconPaint.color = iconColor
            iconPaint.strokeWidth = 3f
            iconPaint.style = Paint.Style.STROKE

            val shadowPaint = Paint(iconPaint).apply {
                this.color = Color.BLACK
                this.strokeWidth = 5f
            }
            if (useStroke) canvas.drawPath(path, shadowPaint)
            canvas.drawPath(path, iconPaint)

            canvas.restore()
        }

        val isTyperHand = isTyperActive && currentTyperTool == TyperTool.HAND

        if (!isSpecialMode) {
            drawIconHandle(-halfW - handleOffset, -halfH - handleOffset, pathDelete, Color.RED)
            drawIconHandle(halfW + handleOffset, -halfH - handleOffset, pathRotate, Color.GREEN)
            drawIconHandle(halfW + handleOffset, halfH + handleOffset, pathResize, Color.BLUE)
            if (!isTyperHand) {
                drawIconHandle(-halfW - handleOffset, 0f, pathStretchH, Color.DKGRAY)
                drawIconHandle(0f, halfH + handleOffset, pathStretchV, Color.DKGRAY)
            }

            if (layer is TextLayer) {
                drawIconHandle(halfW + handleOffset, 0f, pathBoxWidth, Color.MAGENTA)
            }
        }

        if (currentMode == Mode.RESIZE_LAYER && (layer is TextLayer || layer is ShapeLayer || layer is ImageLayer) && this.selectedLayer == layer) {
             canvas.save()
             // Move to top-right handle position
             canvas.translate(halfW + handleOffset, -halfH - handleOffset)
             // We want the text to be right-side up, so we undo the layer's rotation and scale
             canvas.scale(1 / layer.scaleX, 1 / layer.scaleY)
             canvas.rotate(-layer.rotation)

             val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                 color = Color.WHITE
                 textSize = 40f // Fixed screen size
                 setShadowLayer(5f, 0f, 0f, Color.BLACK)
                 textAlign = Paint.Align.LEFT
             }
             val scaleText = "${(layer.scale * 100).toInt()}%"

             // Draw text slightly offset to top-right to avoid overlapping the handle
             canvas.drawText(scaleText, 30f, -10f, textPaint)
             canvas.restore()
        }

        if (currentMode == Mode.ROTATE_LAYER && this.selectedLayer == layer) {
             canvas.save()
             // Move to top-right handle position (Rotate Handle)
             canvas.translate(halfW + handleOffset, -halfH - handleOffset)
             canvas.scale(1 / layer.scaleX, 1 / layer.scaleY)
             canvas.rotate(-layer.rotation)

             val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                 color = Color.WHITE
                 textSize = 40f
                 setShadowLayer(5f, 0f, 0f, Color.BLACK)
                 textAlign = Paint.Align.LEFT
             }
             // Normalize rotation to 0-359 for display
             var displayRot = layer.rotation % 360
             if (displayRot < 0) displayRot += 360
             val rotateText = "${displayRot.toInt()}°"

             canvas.drawText(rotateText, 30f, -10f, textPaint)
             canvas.restore()
        }

        if (!isTyperHand) {
            val topY = -halfH - handleOffset * 2.5f
            val iconSpacing = geometry.radius * 2.5f

            val dupX = -iconSpacing / 1.5f

            canvas.save()
            canvas.translate(dupX, topY)
            canvas.scale(localIconScale, localIconScale)

            val dupP = Paint(iconPaint).apply { color = Color.LTGRAY; style = Paint.Style.STROKE }
            val dupShadow = Paint(dupP).apply { color = Color.BLACK; strokeWidth = 5f }

            val r1 = RectF(-8f, -8f, 2f, 2f)
            val r2 = RectF(-2f, -2f, 8f, 8f)

            canvas.drawRect(r1, dupShadow); canvas.drawRect(r2, dupShadow)
            canvas.drawRect(r1, dupP); canvas.drawRect(r2, dupP)

            canvas.restore()

            val copyX = iconSpacing / 1.5f
            canvas.save()
            canvas.translate(copyX, topY)
            canvas.scale(localIconScale, localIconScale)

            val copyP = Paint(iconPaint).apply { color = Color.YELLOW; style = Paint.Style.STROKE }
            val copyShadow = Paint(copyP).apply { color = Color.BLACK; strokeWidth = 5f }

            canvas.drawCircle(0f, 0f, 8f, copyShadow)
            canvas.drawCircle(0f, 0f, 8f, copyP)

            val fillP = Paint(copyP).apply { style = Paint.Style.FILL; alpha = 150 }
            canvas.drawCircle(0f, 0f, 5f, fillP)

            canvas.restore()
        }

        canvas.restore()
    }

    private fun lineIntersectsLayer(p1: PointF, p2: PointF, layer: Layer): Boolean {
        val inverse = Matrix()
        val matrix = Matrix()
        matrix.setTranslate(layer.x, layer.y)
        matrix.preRotate(layer.rotation)
        matrix.preScale(layer.scaleX, layer.scaleY)
        if (!matrix.invert(inverse)) return false

        val pts = floatArrayOf(p1.x, p1.y, p2.x, p2.y)
        inverse.mapPoints(pts)

        val lx1 = pts[0]
        val ly1 = pts[1]
        val lx2 = pts[2]
        val ly2 = pts[3]

        val halfW = layer.getWidth() / 2f
        val halfH = layer.getHeight() / 2f

        return lineIntersectsRect(lx1, ly1, lx2, ly2, -halfW, -halfH, halfW, halfH)
    }

    private fun lineIntersectsRect(x1: Float, y1: Float, x2: Float, y2: Float, left: Float, top: Float, right: Float, bottom: Float): Boolean {
        // Liang-Barsky algorithm or simpler Cohen-Sutherland approach
        // Even simpler: segment-rect intersection using min/max t
        var tmin = 0f
        var tmax = 1f
        val dx = x2 - x1
        val dy = y2 - y1

        val p = floatArrayOf(-dx, dx, -dy, dy)
        val q = floatArrayOf(x1 - left, right - x1, y1 - top, bottom - y1)

        for (i in 0..3) {
            if (p[i] == 0f) {
                if (q[i] < 0) return false
            } else {
                val t = q[i] / p[i]
                if (p[i] < 0) {
                    if (t > tmax) return false
                    if (t > tmin) tmin = t
                } else {
                    if (t < tmin) return false
                    if (t < tmax) tmax = t
                }
            }
        }
        return tmin <= tmax
    }

    private fun getDistance(x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val dx = x1 - x2
        val dy = y1 - y2
        return kotlin.math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
    }

    private fun getAngle(x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val dx = x2 - x1
        val dy = y2 - y1
        return Math.toDegrees(kotlin.math.atan2(dy.toDouble(), dx.toDouble())).toFloat()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val pointerCount = event.pointerCount

        if (pointerCount >= 2) {
            (selectedLayer as? com.astral.typer.models.BrushLayer)?.let { brushLayer ->
                if (brushLayer.isDrawingStroke) {
                    val hadMoved = brushLayer.strokeHasMoved
                    brushLayer.cancelStroke()
                    if (!hadMoved) {
                        com.astral.typer.utils.UndoManager.discardLastState()
                    }
                }
            }
            if (isCutCanvasMode) {
                cutCanvasDragHandle = CutCanvasHandle.NONE
            }
            if (currentMode != Mode.EYEDROPPER) {
                currentMode = Mode.PAN_ZOOM
            }
            scaleDetector.onTouchEvent(event)
            gestureDetector.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                currentMode = if (isTyperActive) Mode.TYPER else Mode.NONE
                invalidate()
            }
            return true
        }

        val touchPoint = floatArrayOf(event.x, event.y)
        viewMatrix.invert(invertedMatrix)
        invertedMatrix.mapPoints(touchPoint)
        val cx = touchPoint[0]
        val cy = touchPoint[1]

        if (isCutCanvasMode) {
            return handleCutCanvasTouch(event, cx, cy, pointerCount)
        }

        val brushLayer = selectedLayer as? com.astral.typer.models.BrushLayer
        if (brushLayer != null && !isEraseLayerMode && currentMode != Mode.EYEDROPPER && !isInpaintMode && !isGradationMode && !isTyperActive) {
            if (pointerCount >= 2 || currentMode == Mode.PAN_ZOOM) {
                if (brushLayer.isDrawingStroke) {
                    val hadMoved = brushLayer.strokeHasMoved
                    brushLayer.cancelStroke()
                    if (!hadMoved) {
                        com.astral.typer.utils.UndoManager.discardLastState()
                    }
                }
                currentMode = Mode.PAN_ZOOM
                scaleDetector.onTouchEvent(event)
                gestureDetector.onTouchEvent(event)
                if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    currentMode = Mode.NONE
                    invalidate()
                }
                return true
            }

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    currentMode = Mode.NONE
                    com.astral.typer.utils.UndoManager.saveState(layers)
                    brushLayer.startStroke(cx, cy, event.getPressure())
                    invalidate()
                }
                MotionEvent.ACTION_MOVE -> {
                    val historySize = event.historySize
                    for (h in 0 until historySize) {
                        val hpt = floatArrayOf(event.getHistoricalX(h), event.getHistoricalY(h))
                        invertedMatrix.mapPoints(hpt)
                        brushLayer.continueStroke(hpt[0], hpt[1], event.getHistoricalPressure(h))
                    }
                    brushLayer.continueStroke(cx, cy, event.getPressure())
                    invalidate()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    brushLayer.endStroke()
                    currentMode = Mode.NONE
                    invalidate()
                }
            }
            return true
        }

        if (currentMode == Mode.EYEDROPPER) {
             eyedropperX = cx
             eyedropperY = cy
             eyedropperScreenX = event.x
             eyedropperScreenY = event.y
             invalidate()

             if (event.actionMasked == MotionEvent.ACTION_UP) {
                 val color = getPixelColor(cx, cy)
                 setEyedropperMode(false)
                 onColorPickedListener?.invoke(color)
             }
             return true
        }

        if (isTyperActive && !isInpaintMode) {
            // Multi-touch or active PAN_ZOOM gesture in Typer mode for box drawing tools -> Pan and Zoom only, don't create bounding boxes
            if (pointerCount >= 2 || (currentTyperTool != TyperTool.HAND && currentMode == Mode.PAN_ZOOM)) {
                removeCallbacks(magicWandHoldRunnable)
                hasMoved = true
                isMagicWandHoldTriggered = false
                if (!currentTyperPath.isEmpty) {
                    currentTyperPath.reset()
                    invalidate()
                }
                currentMode = Mode.PAN_ZOOM
                scaleDetector.onTouchEvent(event)
                gestureDetector.onTouchEvent(event)

                if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    currentMode = Mode.TYPER
                    invalidate()
                }
                return true
            }

            if (currentTyperTool == TyperTool.HAND) {
                // Pass through for Layer Controls check.
                // If no layer is hit, we will handle Pan/Zoom in the fall-through logic.
            } else {
                when(currentTyperTool) {
                    TyperTool.RECT, TyperTool.CIRCLE -> {
                        when(event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> {
                                 startTouchX = cx
                                 startTouchY = cy
                                 currentTyperPath.reset()
                                 if (currentTyperTool == TyperTool.CIRCLE) {
                                     currentTyperPath.addOval(cx, cy, cx, cy, Path.Direction.CW)
                                 } else {
                                     currentTyperPath.addRect(cx, cy, cx, cy, Path.Direction.CW)
                                 }
                                 invalidate()
                            }
                            MotionEvent.ACTION_MOVE -> {
                                 if (event.pointerCount == 1) {
                                     currentTyperPath.reset()
                                     if (currentTyperTool == TyperTool.CIRCLE) {
                                         val rect = RectF(startTouchX, startTouchY, cx, cy)
                                         rect.sort()
                                         currentTyperPath.addOval(rect, Path.Direction.CW)
                                     } else {
                                         currentTyperPath.addRect(startTouchX, startTouchY, cx, cy, Path.Direction.CW)
                                     }
                                     invalidate()
                                 }
                            }
                            MotionEvent.ACTION_UP -> {
                                 val rect = RectF(startTouchX, startTouchY, cx, cy)
                                 rect.sort()
                                 if (rect.width() > 10 && rect.height() > 10) {
                                      val isOval = (currentTyperTool == TyperTool.CIRCLE)
                                      val newList = (detectedBubbles ?: emptyList()) + TyperBubble(rect, isOval)
                                      setDetectedBubbles(newList)
                                 }
                                 currentTyperPath.reset()
                                 invalidate()
                            }
                            MotionEvent.ACTION_CANCEL -> {
                                 currentTyperPath.reset()
                                 invalidate()
                            }
                        }
                    }
                    TyperTool.LASSO -> {
                         when(event.actionMasked) {
                             MotionEvent.ACTION_DOWN -> {
                                 currentTyperPath.reset()
                                 currentTyperPath.moveTo(cx, cy)
                                 invalidate()
                             }
                             MotionEvent.ACTION_MOVE -> {
                                 if (event.pointerCount == 1) {
                                     currentTyperPath.lineTo(cx, cy)
                                     invalidate()
                                 }
                             }
                             MotionEvent.ACTION_UP -> {
                                 val bounds = RectF()
                                 currentTyperPath.computeBounds(bounds, true)
                                 if (bounds.width() > 10 && bounds.height() > 10) {
                                      val newList = (detectedBubbles ?: emptyList()) + TyperBubble(bounds, true)
                                      setDetectedBubbles(newList)
                                 }
                                 currentTyperPath.reset()
                                 invalidate()
                             }
                             MotionEvent.ACTION_CANCEL -> {
                                 currentTyperPath.reset()
                                 invalidate()
                             }
                         }
                    }
                    TyperTool.MAGIC_WAND -> {
                         val touchSlop = try {
                             android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat()
                         } catch (e: Exception) {
                             10f
                         }
                         when(event.actionMasked) {
                             MotionEvent.ACTION_DOWN -> {
                                 startTouchX = cx
                                 startTouchY = cy
                                 hasMoved = false
                                 magicWandDownTime = System.currentTimeMillis()
                                 isMagicWandHoldTriggered = false
                                 removeCallbacks(magicWandHoldRunnable)
                                 postDelayed(magicWandHoldRunnable, android.view.ViewConfiguration.getLongPressTimeout().toLong())
                             }
                             MotionEvent.ACTION_MOVE -> {
                                 if (!hasMoved && (getDistance(cx, cy, startTouchX, startTouchY) > touchSlop || event.pointerCount > 1)) {
                                     hasMoved = true
                                     removeCallbacks(magicWandHoldRunnable)
                                 }
                             }
                             MotionEvent.ACTION_UP -> {
                                 removeCallbacks(magicWandHoldRunnable)
                                 if (!hasMoved && !isMagicWandHoldTriggered && currentMode != Mode.PAN_ZOOM && event.pointerCount == 1) {
                                     val pressDuration = System.currentTimeMillis() - magicWandDownTime
                                     if (pressDuration >= android.view.ViewConfiguration.getLongPressTimeout().toLong()) {
                                         performTyperMagicWand(cx.toInt(), cy.toInt(), autoMerge = true)
                                     } else {
                                         performTyperMagicWand(cx.toInt(), cy.toInt(), autoMerge = false)
                                     }
                                 }
                                 isMagicWandHoldTriggered = false
                             }
                             MotionEvent.ACTION_CANCEL -> {
                                 removeCallbacks(magicWandHoldRunnable)
                                 isMagicWandHoldTriggered = false
                                 hasMoved = true
                             }
                         }
                    }
                    TyperTool.ERASER -> {
                         if (event.actionMasked == MotionEvent.ACTION_UP) {
                             if (detectedBubbles != null) {
                                 // Find bubble to delete
                                 val toDelete = detectedBubbles!!.find { it.rect.contains(cx, cy) }
                                 if (toDelete != null) {
                                     removeDetectedBubble(toDelete)
                                 }
                             }
                         }
                    }
                    TyperTool.MERGE -> {
                         if (event.actionMasked == MotionEvent.ACTION_UP) {
                             mergeDetectedBubbleAt(cx, cy)
                         }
                    }
                    TyperTool.MOVE -> {
                         when(event.actionMasked) {
                             MotionEvent.ACTION_DOWN -> {
                                 startTouchX = cx
                                 startTouchY = cy
                                 movingTyperBubble = detectedBubbles?.findLast { it.rect.contains(cx, cy) }
                                 movingTyperBubbleInitialRect = movingTyperBubble?.let { RectF(it.rect) }
                             }
                             MotionEvent.ACTION_MOVE -> {
                                 val target = movingTyperBubble
                                 val initRect = movingTyperBubbleInitialRect
                                 if (target != null && initRect != null && event.pointerCount == 1) {
                                     val dx = cx - startTouchX
                                     val dy = cy - startTouchY
                                     val newRect = RectF(initRect.left + dx, initRect.top + dy, initRect.right + dx, initRect.bottom + dy)
                                     val updatedBubble = TyperBubble(newRect, target.isOval)
                                     val currentList = detectedBubbles ?: emptyList()
                                     val idx = currentList.indexOf(target)
                                     if (idx != -1) {
                                         val mutable = currentList.toMutableList()
                                         mutable[idx] = updatedBubble
                                         detectedBubbles = mutable
                                         movingTyperBubble = updatedBubble
                                         invalidate()
                                     }
                                 }
                             }
                             MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                 movingTyperBubble = null
                                 movingTyperBubbleInitialRect = null
                             }
                         }
                    }
                    else -> {}
                }
                return true
            }
        }


        if (isInpaintMode) {
            if (pointerCount >= 2 || currentMode == Mode.PAN_ZOOM) {
                if (!currentInpaintPath.isEmpty) {
                    currentInpaintPath.reset()
                    invalidate()
                }
                currentMode = Mode.PAN_ZOOM
                scaleDetector.onTouchEvent(event)
                gestureDetector.onTouchEvent(event)

                if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    currentMode = Mode.INPAINT
                    invalidate()
                }
                return true
            }

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (currentInpaintTool != InpaintTool.MAGIC_WAND && currentInpaintTool != InpaintTool.MAGIC_WAND_ERASER) {
                        currentInpaintPath.reset()
                        currentInpaintPath.moveTo(cx, cy)
                    }
                    invalidate()
                }
                MotionEvent.ACTION_MOVE -> {
                    if (event.pointerCount == 1 && currentInpaintTool != InpaintTool.MAGIC_WAND && currentInpaintTool != InpaintTool.MAGIC_WAND_ERASER) {
                        currentInpaintPath.lineTo(cx, cy)
                        invalidate()
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (currentInpaintTool == InpaintTool.MAGIC_WAND || currentInpaintTool == InpaintTool.MAGIC_WAND_ERASER) {
                        performMagicWand(cx.toInt(), cy.toInt())
                    } else if (currentInpaintTool == InpaintTool.SMART_SELECT_TEXT) {
                        if (!currentInpaintPath.isEmpty) {
                            currentInpaintPath.close()
                            val selectedPath = Path(currentInpaintPath)
                            currentInpaintPath.reset()
                            onSmartSelectTextListener?.invoke(selectedPath)
                        }
                    } else {
                        if (!currentInpaintPath.isEmpty) {
                             if (currentInpaintTool == InpaintTool.LASSO || currentInpaintTool == InpaintTool.LASSO_ERASER) {
                                 currentInpaintPath.close()
                             }
                             val sw = if (currentInpaintTool == InpaintTool.BRUSH || currentInpaintTool == InpaintTool.ERASER) brushSize else 0f
                             inpaintOps.add(InpaintOp(Path(currentInpaintPath), currentInpaintTool, sw))
                             redoOps.clear()
                             currentInpaintPath.reset()
                        }
                    }
                    invalidate()
                }
            }
            return true
        }

        if (isGradationMode) {
            if (pointerCount >= 2 || currentMode == Mode.PAN_ZOOM) {
                currentMode = Mode.PAN_ZOOM
                scaleDetector.onTouchEvent(event)
                gestureDetector.onTouchEvent(event)
                if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    currentMode = Mode.GRADATION
                    invalidate()
                }
                return true
            }

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    gradationStart = PointF(cx, cy); gradationEnd = PointF(cx, cy); invalidate()
                }
                MotionEvent.ACTION_MOVE -> {
                    gradationEnd?.set(cx, cy); invalidate()
                }
                MotionEvent.ACTION_UP -> {
                    val p1 = gradationStart; val p2 = gradationEnd
                    if (p1 != null && p2 != null && getDistance(p1.x, p1.y, p2.x, p2.y) > 10f) {
                        val angle = getAngle(p1.x, p1.y, p2.x, p2.y).toInt()
                        com.astral.typer.utils.UndoManager.saveState(layers)
                        for (layer in layers) {
                            if (lineIntersectsLayer(p1, p2, layer) && layer is com.astral.typer.models.StylableLayer) {
                                layer.gradientAngle = angle
                                layer.isGradient = true
                                layer.isGlobalGradient = true
                                layer.globalP1.set(p1.x, p1.y)
                                layer.globalP2.set(p2.x, p2.y)
                                layer.gradientStartColor = pendingGradientStart
                                layer.gradientEndColor = pendingGradientEnd
                                layer.hasMiddleColor = pendingHasMiddleColor
                                layer.gradientMiddleColor = pendingGradientMiddleColor
                                layer.gradientStartPos = pendingGradientStartPos
                                layer.gradientMiddlePos = pendingGradientMiddlePos
                                layer.gradientEndPos = pendingGradientEndPos
                                layer.isGradientText = targetGradientText
                                layer.isGradientStroke1 = targetGradientStroke1
                                layer.isGradientStroke2 = targetGradientStroke2
                                layer.isGradientStroke3 = targetGradientStroke3
                                layer.isGradientShadow = targetGradientShadow
                            }
                        }
                    }
                    gradationStart = null; gradationEnd = null; invalidate()
                }
            }
            return true
        }

        if (isEraseLayerMode && selectedLayer is com.astral.typer.models.BrushLayer) {
            val brushLayer = selectedLayer as com.astral.typer.models.BrushLayer
            if (pointerCount >= 2 || currentMode == Mode.PAN_ZOOM) {
                if (brushLayer.isDrawingStroke) {
                    val hadMoved = brushLayer.strokeHasMoved
                    brushLayer.cancelStroke()
                    if (!hadMoved) {
                        com.astral.typer.utils.UndoManager.discardLastState()
                    }
                }
                isEraseCursorVisible = false
                currentMode = Mode.PAN_ZOOM
                scaleDetector.onTouchEvent(event)
                gestureDetector.onTouchEvent(event)
                if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    currentMode = Mode.ERASE_LAYER
                    invalidate()
                }
                return true
            }

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    refreshEraseCursorPrefs()
                    isEraseCursorVisible = true
                    eraseCursorScreenX = event.x
                    eraseCursorScreenY = event.y
                    currentMode = Mode.NONE
                    com.astral.typer.utils.UndoManager.saveState(layers)

                    val eraserPreset = com.astral.typer.utils.MyPaintBrushHelper.loadPreset(context, "brushes/classic/ink_eraser.myb")
                    brushLayer.activePreset = eraserPreset
                    brushLayer.brushName = "ink_eraser"
                    brushLayer.brushSize = layerEraseSize
                    brushLayer.brushHardness = layerEraseHardness / 100f
                    brushLayer.brushOpacity = layerEraseOpacity

                    brushLayer.startStroke(cx, cy, event.getPressure())
                    invalidate()
                }
                MotionEvent.ACTION_MOVE -> {
                    isEraseCursorVisible = true
                    eraseCursorScreenX = event.x
                    eraseCursorScreenY = event.y
                    brushLayer.brushSize = layerEraseSize
                    brushLayer.brushHardness = layerEraseHardness / 100f
                    brushLayer.brushOpacity = layerEraseOpacity

                    val historySize = event.historySize
                    for (h in 0 until historySize) {
                        val hpt = floatArrayOf(event.getHistoricalX(h), event.getHistoricalY(h))
                        invertedMatrix.mapPoints(hpt)
                        brushLayer.continueStroke(hpt[0], hpt[1], event.getHistoricalPressure(h))
                    }
                    brushLayer.continueStroke(cx, cy, event.getPressure())
                    invalidate()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    isEraseCursorVisible = false
                    brushLayer.endStroke()
                    currentMode = Mode.ERASE_LAYER
                    invalidate()
                }
            }
            return true
        }

        if (isEraseLayerMode && selectedLayer !is com.astral.typer.models.BrushLayer) {
            // Erasing with a folder selected applies one stroke to every child, so the folder behaves
            // like one merged region while each child keeps its own bitmap and erase mask.
            val eraseTargets = getSelectedLayers().filter { it is com.astral.typer.models.StylableLayer }
            if (eraseTargets.isNotEmpty()) {
                if (pointerCount >= 2 || currentMode == Mode.PAN_ZOOM) {
                    isEraseCursorVisible = false
                    if (multiErasePaths.isNotEmpty()) {
                        val hadMoved = multiErasePoints.values.any { it.size > 1 }
                        for (target in eraseTargets) {
                            val stylable = target as com.astral.typer.models.StylableLayer
                            if (stylable.activeErasePath != null) {
                                stylable.activeErasePath = null
                                stylable.eraseDragRevision++
                            }
                        }
                        multiErasePaths.clear()
                        multiErasePoints.clear()
                        if (!hadMoved) {
                            com.astral.typer.utils.UndoManager.discardLastState()
                        }
                    }
                    currentMode = Mode.PAN_ZOOM; scaleDetector.onTouchEvent(event); gestureDetector.onTouchEvent(event)
                    if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                        currentMode = Mode.ERASE_LAYER
                        invalidate()
                    }
                    return true
                }

                fun eraseLocalMatrix(target: Layer): Matrix {
                    val m = Matrix()
                    m.postTranslate(-target.x, -target.y)
                    m.postRotate(-target.rotation)
                    m.postScale(1f / target.scaleX, 1f / target.scaleY)
                    return m
                }

                fun erasePaintFor(target: Layer) {
                    val stylable = target as com.astral.typer.models.StylableLayer
                    stylable.activeErasePath = multiErasePaths[target]
                    stylable.activeEraseSize = layerEraseSize
                    stylable.activeEraseOpacity = layerEraseOpacity
                    stylable.activeEraseHardness = layerEraseHardness
                }

                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        refreshEraseCursorPrefs()
                        isEraseCursorVisible = true
                        eraseCursorScreenX = event.x
                        eraseCursorScreenY = event.y
                        com.astral.typer.utils.UndoManager.saveState(layers)
                        multiErasePaths.clear()
                        multiErasePoints.clear()
                        for (target in eraseTargets) {
                            val stylable = target as com.astral.typer.models.StylableLayer
                            val start = floatArrayOf(cx, cy)
                            eraseLocalMatrix(target).mapPoints(start)
                            val path = Path()
                            path.moveTo(start[0], start[1])
                            path.lineTo(start[0] + 0.01f, start[1])
                            val points = mutableListOf(com.astral.typer.models.ErasePoint(start[0], start[1]))
                            multiErasePaths[target] = path
                            multiErasePoints[target] = points
                            if (stylable.eraseMask == null) {
                                val pad = stylable.calculatePadding()
                                val maskW = (target.getWidth().toInt().coerceAtLeast(1) + pad * 2).toInt().coerceAtLeast(1)
                                val maskH = (target.getHeight().toInt().coerceAtLeast(1) + pad * 2).toInt().coerceAtLeast(1)
                                stylable.eraseMask = android.graphics.Bitmap.createBitmap(maskW, maskH, android.graphics.Bitmap.Config.ARGB_8888)
                            }
                            stylable.eraseDragRevision++
                            erasePaintFor(target)
                        }
                        invalidate()
                    }
                    MotionEvent.ACTION_MOVE -> {
                        isEraseCursorVisible = true
                        eraseCursorScreenX = event.x
                        eraseCursorScreenY = event.y
                        val historySize = event.historySize
                        for (target in eraseTargets) {
                            val path = multiErasePaths[target] ?: continue
                            val points = multiErasePoints[target] ?: continue
                            for (h in 0 until historySize) {
                                val hpt = floatArrayOf(event.getHistoricalX(h), event.getHistoricalY(h))
                                invertedMatrix.mapPoints(hpt)
                                val local = floatArrayOf(hpt[0], hpt[1])
                                eraseLocalMatrix(target).mapPoints(local)
                                path.lineTo(local[0], local[1])
                                points.add(com.astral.typer.models.ErasePoint(local[0], local[1]))
                            }
                            val local = floatArrayOf(cx, cy)
                            eraseLocalMatrix(target).mapPoints(local)
                            path.lineTo(local[0], local[1])
                            points.add(com.astral.typer.models.ErasePoint(local[0], local[1]))
                            (target as com.astral.typer.models.StylableLayer).eraseDragRevision++
                            erasePaintFor(target)
                        }
                        invalidate()
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        isEraseCursorVisible = false
                        for (target in eraseTargets) {
                            val stylable = target as com.astral.typer.models.StylableLayer
                            val path = multiErasePaths[target]
                            val points = multiErasePoints[target]
                            stylable.eraseDragRevision++
                            stylable.activeErasePath = null
                            if (path != null && points != null && !path.isEmpty) {
                                stylable.addErasePath(Path(path), layerEraseSize, layerEraseOpacity, layerEraseHardness, points.toList())
                            }
                        }
                        multiErasePaths.clear()
                        multiErasePoints.clear()
                        invalidate()
                    }
                }
                return true
            }
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                currentMode = Mode.NONE
                hasMoved = false
                startTouchX = cx
                startTouchY = cy

                if (selectedLayer != null) {
                    val layer = selectedLayer!!

                    val localPoint = floatArrayOf(cx, cy)
                    val globalToLocal = Matrix()
                    globalToLocal.postTranslate(-layer.x, -layer.y)
                    globalToLocal.postRotate(-layer.rotation)
                    globalToLocal.postScale(1/layer.scaleX, 1/layer.scaleY)
                    globalToLocal.mapPoints(localPoint)

                    val lx = localPoint[0]
                    val ly = localPoint[1]

                    if (cutPoints != null && layer is ImageLayer) {
                        val pts = cutPoints!!
                        val hitRadius = 60f / ((abs(layer.scaleX) + abs(layer.scaleY))/2f)
                        if (getDistance(lx, ly, pts[0], pts[1]) < hitRadius) { currentMode = Mode.CUT_DRAG_TL; return true }
                        if (getDistance(lx, ly, pts[2], pts[3]) < hitRadius) { currentMode = Mode.CUT_DRAG_TR; return true }
                        if (getDistance(lx, ly, pts[4], pts[5]) < hitRadius) { currentMode = Mode.CUT_DRAG_BR; return true }
                        if (getDistance(lx, ly, pts[6], pts[7]) < hitRadius) { currentMode = Mode.CUT_DRAG_BL; return true }
                        return true
                    }

                    val stylableLayer = layer as? com.astral.typer.models.StylableLayer
                    val isWarpActive = stylableLayer?.isWarp ?: false

                    if (isWarpActive && (isWarpToolActive || isPerspectiveMode) && stylableLayer != null) {
                         val mesh = stylableLayer.warpMesh
                         if (mesh != null) {
                             val rows = stylableLayer.warpRows
                             val cols = stylableLayer.warpCols
                             val viewScale = getCurrentViewScale()
                             val avgScale = ((abs(layer.scaleX) + abs(layer.scaleY)) / 2f).coerceAtLeast(0.01f)
                             val hitRadius = 40f / (avgScale * viewScale)
                             val outPoint = FloatArray(2)
                             var bestIdx = -1; var minD = Float.MAX_VALUE
                             for (r in 0..rows) {
                                 val v = r.toFloat() / rows
                                 for (c in 0..cols) {
                                     val u = c.toFloat() / cols
                                     layer.evaluateBezierSurface(u, v, outPoint)
                                     val d = getDistance(lx, ly, outPoint[0], outPoint[1])
                                     if (d < hitRadius && d < minD) {
                                         minD = d
                                         bestIdx = r * (cols + 1) + c
                                     }
                                 }
                             }
                             if (bestIdx != -1) {
                                 com.astral.typer.utils.UndoManager.saveState(layers)
                                 warpPointIndex = bestIdx
                                 currentMode = Mode.WARP_DRAG
                                 return true
                             }

                             // In Puppet Warp per-character mode, dragging is bound to the selected
                             // character's own visual mesh bounding box rather than the whole layer's bounds.
                             if (isWarpToolActive && layer is TextLayer && layer.selectedWarpIndex != -1 && mesh.size >= 2) {
                                 var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
                                 var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
                                 val sampleSteps = 4
                                 for (sr in 0..sampleSteps) {
                                     val sv = sr.toFloat() / sampleSteps
                                     for (sc in 0..sampleSteps) {
                                         val su = sc.toFloat() / sampleSteps
                                         layer.evaluateBezierSurface(su, sv, outPoint)
                                         val mx = outPoint[0]
                                         val my = outPoint[1]
                                         if (mx < minX) minX = mx
                                         if (mx > maxX) maxX = mx
                                         if (my < minY) minY = my
                                         if (my > maxY) maxY = my
                                     }
                                 }
                                 val boxMargin = 24f / (avgScale * viewScale)
                                 if (lx >= minX - boxMargin && lx <= maxX + boxMargin &&
                                     ly >= minY - boxMargin && ly <= maxY + boxMargin) {
                                     com.astral.typer.utils.UndoManager.saveState(layers)
                                     currentMode = Mode.DRAG_LAYER
                                     lastTouchX = cx
                                     lastTouchY = cy
                                     lastLocalX = lx
                                     lastLocalY = ly
                                     invalidate()
                                     return true
                                 }
                                 // Touch inside the whole layer's bounding box but outside the selected
                                 // character's mesh box: do not drag the character or deselect the layer.
                                 if (layer.contains(cx, cy)) {
                                     currentMode = Mode.NONE
                                     hasMoved = true
                                     return true
                                 }
                             }
                         }
                    }

                    if (!isPerspectiveMode && !isWarpToolActive && !isMultiSelectActive()) {
                        val halfW = layer.getWidth() / 2f
                        val halfH = layer.getHeight() / 2f

                        val geometry = getHandleGeometry(layer)
                        val handleOffset = geometry.offset
                        val hitRadius = geometry.radius * 2.0f

                        val topY = -halfH - handleOffset * 2.5f
                        val iconSpacing = geometry.radius * 2.5f
                        val dupX = -iconSpacing / 1.5f
                        val copyX = iconSpacing / 1.5f

                        val isTyperHand = isTyperActive && currentTyperTool == TyperTool.HAND

                        if (!isTyperHand && getDistance(lx, ly, dupX, topY) <= hitRadius) {
                            com.astral.typer.utils.UndoManager.saveState(layers)
                            val newLayer = layer.clone()
                            newLayer.x += 20
                            newLayer.y += 20
                            layers.add(newLayer)
                            selectLayer(newLayer)
                            return true
                        }

                        if (!isTyperHand && getDistance(lx, ly, copyX, topY) <= hitRadius) {
                            if (layer is TextLayer) {
                                com.astral.typer.utils.StyleManager.copyStyle(layer)
                                com.astral.typer.utils.StyleManager.saveStyle(context, layer)
                                android.widget.Toast.makeText(context, "Style Copied to Menu", android.widget.Toast.LENGTH_SHORT).show()
                            }
                            return true
                        }

                        if (getDistance(lx, ly, -halfW - handleOffset, -halfH - handleOffset) <= hitRadius) {
                            com.astral.typer.utils.UndoManager.saveState(layers)
                            deleteSelectedLayer()
                            return true
                        }
                        if (getDistance(lx, ly, halfW + handleOffset, -halfH - handleOffset) <= hitRadius) {
                            com.astral.typer.utils.UndoManager.saveState(layers)
                            currentMode = Mode.ROTATE_LAYER
                            initialRotation = layer.rotation
                            centerX = layer.x
                            centerY = layer.y
                            startAngle = getAngle(centerX, centerY, cx, cy)
                            return true
                        }
                        if (getDistance(lx, ly, halfW + handleOffset, halfH + handleOffset) <= hitRadius) {
                            com.astral.typer.utils.UndoManager.saveState(layers)
                            currentMode = Mode.RESIZE_LAYER
                            initialScaleX = layer.scaleX
                            initialScaleY = layer.scaleY
                            centerX = layer.x
                            centerY = layer.y
                            startDist = getDistance(centerX, centerY, cx, cy)
                            return true
                        }
                        if (!isTyperHand && getDistance(lx, ly, -halfW - handleOffset, 0f) <= hitRadius) {
                            com.astral.typer.utils.UndoManager.saveState(layers)
                            currentMode = Mode.STRETCH_H
                            initialScaleX = layer.scaleX
                            centerX = layer.x
                            centerY = layer.y
                            startX = lx
                            return true
                        }
                        if (!isTyperHand && getDistance(lx, ly, 0f, halfH + handleOffset) <= hitRadius) {
                            com.astral.typer.utils.UndoManager.saveState(layers)
                            currentMode = Mode.STRETCH_V
                            if (layer is TextLayer) {
                                // For TextLayer, this is height resize
                                initialFixedHeight = layer.getHeight()
                            } else {
                                initialScaleY = layer.scaleY
                            }
                            centerX = layer.x
                            centerY = layer.y
                            startY = ly
                            return true
                        }
                        if ((layer is TextLayer || layer is com.astral.typer.models.ShapeLayer) && getDistance(lx, ly, halfW + handleOffset, 0f) <= hitRadius) {
                            com.astral.typer.utils.UndoManager.saveState(layers)
                            if (layer is TextLayer) {
                                currentMode = Mode.BOX_WIDTH; initialBoxWidth = layer.getWidth(); centerX = layer.x; centerY = layer.y; startDist = lx; return true
                            } else {
                                // ShapeLayer box width? User didn't ask but for consistency:
                                // return true
                            }
                        }
                    }
                }

                val hitLayer = layers.findLast { it.contains(cx, cy) }
                if (hitLayer != null) {
                    wasSelectedInitially = (selectedLayer == hitLayer)
                    if (multiSelectedLayers.size > 1 && multiSelectedLayers.contains(hitLayer)) {
                        selectedLayer = hitLayer
                        com.astral.typer.utils.MultiSelectPropertySync.resetSnapshot(hitLayer)
                        onLayerSelectedListener?.onLayerSelected(hitLayer)
                    } else {
                        selectLayer(hitLayer)
                    }
                    invalidate()

                    if (currentMode != Mode.NONE) {
                    } else {
                        com.astral.typer.utils.UndoManager.saveState(layers)
                        currentMode = Mode.DRAG_LAYER
                        lastTouchX = cx
                        lastTouchY = cy
                        val localPoint = getLocalPoint(cx, cy, hitLayer)
                        lastLocalX = localPoint[0]
                        lastLocalY = localPoint[1]
                        invalidate()
                    }
                } else {
                    // Empty space touch
                    if (isTyperActive && currentTyperTool == TyperTool.HAND) {
                        currentMode = Mode.PAN_ZOOM
                        scaleDetector.onTouchEvent(event)
                        gestureDetector.onTouchEvent(event)
                        startTouchX = cx
                        startTouchY = cy
                        hasMoved = false
                    } else {
                        // Standard mode empty space
                        // Do NOT deselect immediately to allow panning without closing menus (Task 6)
                        currentMode = Mode.NONE
                        // We do not call selectLayer(null) here anymore.
                        // We wait for ACTION_UP to confirm it was a tap, not a pan.
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (currentMode == Mode.PAN_ZOOM) {
                    if (event.pointerCount == 1 && isTyperActive && currentTyperTool == TyperTool.HAND) {
                        if (!hasMoved && getDistance(cx, cy, startTouchX, startTouchY) > 10f) {
                             hasMoved = true
                        }
                        scaleDetector.onTouchEvent(event)
                        gestureDetector.onTouchEvent(event)
                    }
                    return true
                }
                if (currentMode == Mode.NONE) return true

                if (!hasMoved && getDistance(cx, cy, startTouchX, startTouchY) > 5f) {
                    hasMoved = true
                    lastImageTapLayer = null
                }

                if (selectedLayer != null) {
                    val layer = selectedLayer!!

                    if (currentMode == Mode.WARP_DRAG && layer is com.astral.typer.models.StylableLayer) {
                         val localPoint = floatArrayOf(cx, cy); val globalToLocal = Matrix()
                         globalToLocal.postTranslate(-layer.x, -layer.y); globalToLocal.postRotate(-layer.rotation); globalToLocal.postScale(1/layer.scaleX, 1/layer.scaleY); globalToLocal.mapPoints(localPoint)
                         val mesh = layer.warpMesh
                         if (mesh != null && warpPointIndex != -1) {
                             if (isPerspectiveMode && isPerspectiveSkewMode && mesh.size == 8) {
                                 val oldX = mesh[warpPointIndex * 2]
                                 val oldY = mesh[warpPointIndex * 2 + 1]
                                 val dx = localPoint[0] - oldX
                                 val dy = localPoint[1] - oldY

                                 val isHorizontalZone = kotlin.math.abs(dx) >= kotlin.math.abs(dy)
                                 if (isHorizontalZone) {
                                     // Hanya bergerak di sumbu horizontal bersama neighbor point horizontal
                                     when (warpPointIndex) {
                                         0 -> { // TL -> TR
                                             mesh[0] += dx
                                             mesh[2] += dx
                                         }
                                         1 -> { // TR -> TL
                                             mesh[2] += dx
                                             mesh[0] += dx
                                         }
                                         2 -> { // BL -> BR
                                             mesh[4] += dx
                                             mesh[6] += dx
                                         }
                                         3 -> { // BR -> BL
                                             mesh[6] += dx
                                             mesh[4] += dx
                                         }
                                     }
                                 } else {
                                     // Hanya bergerak di sumbu vertikal bersama neighbor point vertikal
                                     when (warpPointIndex) {
                                         0 -> { // TL -> BL
                                             mesh[1] += dy
                                             mesh[5] += dy
                                         }
                                         1 -> { // TR -> BR
                                             mesh[3] += dy
                                             mesh[7] += dy
                                         }
                                         2 -> { // BL -> TL
                                             mesh[5] += dy
                                             mesh[1] += dy
                                         }
                                         3 -> { // BR -> TR
                                             mesh[7] += dy
                                             mesh[3] += dy
                                         }
                                     }
                                 }
                             } else {
                                 val rows = layer.warpRows
                                 val cols = layer.warpCols
                                 val pointCount = (rows + 1) * (cols + 1)
                                 if (rows >= 1 && cols >= 1 && warpPointIndex in 0 until pointCount && mesh.size >= pointCount * 2) {
                                     val r = warpPointIndex / (cols + 1)
                                     val c = warpPointIndex % (cols + 1)
                                     val u = c.toFloat() / cols
                                     val v = r.toFloat() / rows
                                     val currentPt = FloatArray(2)
                                     layer.evaluateBezierSurface(u, v, currentPt)
                                     var dx = localPoint[0] - currentPt[0]
                                     var dy = localPoint[1] - currentPt[1]
                                     if (layer is TextLayer && layer.selectedWarpIndex != -1) {
                                         val mapped = FloatArray(2)
                                         layer.mapLocalDeltaToCharWarpDelta(layer.selectedWarpIndex, u, v, dx, dy, mapped)
                                         dx = mapped[0]
                                         dy = mapped[1]
                                     }
                                     val weight = com.astral.typer.utils.BezierWarpHelper.controlPointWeightAtGridNode(rows, cols, r, c)
                                     if (weight > 1e-6f) {
                                         mesh[warpPointIndex * 2] += dx / weight
                                         mesh[warpPointIndex * 2 + 1] += dy / weight
                                     } else {
                                         mesh[warpPointIndex * 2] = localPoint[0]
                                         mesh[warpPointIndex * 2 + 1] = localPoint[1]
                                     }
                                 } else {
                                     mesh[warpPointIndex * 2] = localPoint[0]
                                     mesh[warpPointIndex * 2 + 1] = localPoint[1]
                                 }
                             }
                             layer.updateDenseWarpMesh()
                             invalidate()
                         }
                         return true
                    }

                    if (cutPoints != null && layer is ImageLayer) {
                        val localPoint = floatArrayOf(cx, cy)
                        val globalToLocal = Matrix()
                        globalToLocal.postTranslate(-layer.x, -layer.y)
                        globalToLocal.postRotate(-layer.rotation)
                        globalToLocal.postScale(1/layer.scaleX, 1/layer.scaleY)
                        globalToLocal.mapPoints(localPoint)

                        val lx = localPoint[0]
                        val ly = localPoint[1]
                        val pts = cutPoints!!

                        val w = layer.getWidth()
                        val h = layer.getHeight()
                        val boundLeft = -w / 2f
                        val boundRight = w / 2f
                        val boundTop = -h / 2f
                        val boundBottom = h / 2f

                        fun constrain(v: Float, min: Float, max: Float): Float {
                            return v.coerceIn(min, max)
                        }

                        when (currentMode) {
                            Mode.CUT_DRAG_TL -> {
                                val newX = constrain(lx, boundLeft, pts[2] - 10)
                                val newY = constrain(ly, boundTop, pts[7] - 10)
                                pts[0] = newX; pts[1] = newY
                                pts[6] = newX
                                pts[3] = newY
                            }
                            Mode.CUT_DRAG_TR -> {
                                val newX = constrain(lx, pts[0] + 10, boundRight)
                                val newY = constrain(ly, boundTop, pts[5] - 10)
                                pts[2] = newX; pts[3] = newY
                                pts[4] = newX
                                pts[1] = newY
                            }
                            Mode.CUT_DRAG_BR -> {
                                val newX = constrain(lx, pts[6] + 10, boundRight)
                                val newY = constrain(ly, pts[3] + 10, boundBottom)
                                pts[4] = newX; pts[5] = newY
                                pts[2] = newX
                                pts[7] = newY
                            }
                            Mode.CUT_DRAG_BL -> {
                                val newX = constrain(lx, boundLeft, pts[4] - 10)
                                val newY = constrain(ly, pts[1] + 10, boundBottom)
                                pts[6] = newX; pts[7] = newY
                                pts[0] = newX
                                pts[5] = newY
                            }
                            else -> {}
                        }
                        invalidate()
                        return true
                    }


                    when (currentMode) {
                        Mode.DRAG_LAYER -> {
                            if (layer is TextLayer && isWarpToolActive && layer.selectedWarpIndex != -1) {
                                val localPoint = getLocalPoint(cx, cy, layer)
                                val lx = localPoint[0]
                                val ly = localPoint[1]
                                val ldx = lx - lastLocalX
                                val ldy = ly - lastLocalY

                                val mesh = layer.warpMesh
                                if (mesh != null) {
                                    for (i in 0 until (mesh.size / 2)) {
                                        mesh[i * 2] = mesh[i * 2] + ldx
                                        mesh[i * 2 + 1] = mesh[i * 2 + 1] + ldy
                                    }
                                    layer.updateDenseWarpMesh()
                                }
                                lastLocalX = lx
                                lastLocalY = ly
                                lastTouchX = cx
                                lastTouchY = cy
                                invalidate()
                            } else {
                                var dx = cx - lastTouchX
                                var dy = cy - lastTouchY

                                val nextX = layer.x + dx
                                val nextY = layer.y + dy

                                val snapThreshold = 20f
                                var snappedX = false
                                var snappedY = false
                                val currentSnapThreshold = 6f

                                val sharedPrefs = context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)
                                val disableSnap = sharedPrefs.getBoolean("disable_snap_to_center", false)

                                if (!disableSnap && abs(nextX - canvasWidth / 2f) < currentSnapThreshold) {
                                    dx = (canvasWidth / 2f) - layer.x
                                    showVerticalCenterLine = true
                                    snappedX = true
                                } else {
                                    showVerticalCenterLine = false
                                }

                                if (!disableSnap && abs(nextY - canvasHeight / 2f) < currentSnapThreshold) {
                                    dy = (canvasHeight / 2f) - layer.y
                                    showHorizontalCenterLine = true
                                    snappedY = true
                                } else {
                                    showHorizontalCenterLine = false
                                }

                                if (multiSelectedLayers.size > 1 && multiSelectedLayers.contains(layer)) {
                                    multiSelectedLayers.forEach { target ->
                                        if (!target.isLocked) {
                                            target.x += dx
                                            target.y += dy
                                        }
                                    }
                                } else {
                                    layer.x += dx
                                    layer.y += dy
                                }
                                lastTouchX = cx
                                lastTouchY = cy
                                invalidate()
                                onLayerUpdateListener?.onLayerUpdate(layer)
                            }
                        }
                        Mode.ROTATE_LAYER -> {
                            val currentAngle = getAngle(centerX, centerY, cx, cy)
                            val angleDiff = currentAngle - startAngle
                            layer.rotation = initialRotation + angleDiff
                            invalidate()
                            onLayerUpdateListener?.onLayerUpdate(layer)
                        }
                        Mode.RESIZE_LAYER -> {
                            val currentDist = getDistance(centerX, centerY, cx, cy)
                            if (startDist > 0) {
                                val scaleFactor = currentDist / startDist
                                layer.scaleX = initialScaleX * scaleFactor
                                layer.scaleY = initialScaleY * scaleFactor
                                invalidate()
                                onLayerUpdateListener?.onLayerUpdate(layer)
                            }
                        }
                        Mode.STRETCH_H -> {
                            val rad = Math.toRadians(layer.rotation.toDouble())
                            val cos = Math.cos(rad)
                            val sin = Math.sin(rad)
                            val dx = cx - centerX
                            val dy = cy - centerY
                            val proj = -(dx * cos + dy * sin)
                            if (abs(proj) > 10) {
                                 val s = (proj / (layer.getWidth() / 2f)).toFloat()
                                 if (abs(s) >= 0.1f) {
                                     layer.scaleX = s
                                     invalidate()
                                     onLayerUpdateListener?.onLayerUpdate(layer)
                                 }
                            }
                        }
                        Mode.STRETCH_V -> {
                             val rad = Math.toRadians(layer.rotation.toDouble())
                             val cos = Math.cos(rad)
                             val sin = Math.sin(rad)
                             val dx = cx - centerX
                             val dy = cy - centerY
                             val proj = -dx * sin + dy * cos
                             if (abs(proj) > 10) {
                                 if (layer is TextLayer) {
                                     // Resize fixedHeight
                                     // proj is distance from center to handle (half height in screen space rotated/projected)
                                     // We want full height in local space.
                                     // fullHeight = (abs(proj) * 2) / scaleY
                                     val newH = (abs(proj) / layer.scaleY * 2f).toFloat().coerceAtLeast(20f)
                                     layer.fixedHeight = newH
                                     invalidate()
                                     onLayerUpdateListener?.onLayerUpdate(layer)
                                 } else {
                                     val s = (proj / (layer.getHeight() / 2f)).toFloat()
                                     if (abs(s) >= 0.1f) {
                                         layer.scaleY = s
                                         invalidate()
                                         onLayerUpdateListener?.onLayerUpdate(layer)
                                     }
                                 }
                             }
                        }
                        Mode.BOX_WIDTH -> {
                            if (layer is TextLayer) {
                                val rad = Math.toRadians(layer.rotation.toDouble())
                                val cos = Math.cos(rad)
                                val sin = Math.sin(rad)
                                val dx = cx - centerX
                                val dy = cy - centerY
                                val proj = dx * cos + dy * sin
                                val calculatedWidth = ((proj / layer.scaleX) * 2f).toFloat()
                                if (calculatedWidth > 20) {
                                    layer.boxWidth = calculatedWidth
                                    layer.cachedReshapeVariants = null
                                    invalidate()
                                    onLayerUpdateListener?.onLayerUpdate(layer)
                                }
                            }
                        }
                        else -> {}
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                if (cutPoints != null) {
                    currentMode = Mode.NONE
                    return true
                }
                if (currentMode == Mode.DRAG_LAYER) {
                    // Text layers open Quick Edit on a single tap. Image layers only fit to the
                    // canvas width on a double tap, so dragging an image never triggers the fit.
                    if (!hasMoved && wasSelectedInitially && selectedLayer != null) {
                        val tapped = selectedLayer!!
                        if (tapped is ImageLayer) {
                            val now = android.os.SystemClock.uptimeMillis()
                            if (lastImageTapLayer === tapped &&
                                now - lastImageTapTime <= android.view.ViewConfiguration.getDoubleTapTimeout()) {
                                lastImageTapLayer = null
                                lastImageTapTime = 0L
                                onLayerEditListener?.onLayerDoubleTap(tapped)
                            } else {
                                lastImageTapLayer = tapped
                                lastImageTapTime = now
                            }
                        } else {
                            onLayerEditListener?.onLayerDoubleTap(tapped)
                        }
                    }
                    showVerticalCenterLine = false
                    showHorizontalCenterLine = false
                    invalidate()
                }

                if (isTyperActive && currentTyperTool == TyperTool.HAND && currentMode == Mode.PAN_ZOOM) {
                     if (!hasMoved && detectedBubbles != null) {
                         val clickedBubble = detectedBubbles!!.find { it.rect.contains(cx, cy) }
                         if (clickedBubble != null) {
                             onBubbleClickListener?.invoke(clickedBubble)
                         }
                     }
                     currentMode = Mode.TYPER
                     invalidate()
                } else {
                     // Any mode that renders without effects needs a full redraw once it ends.
                     val wasFastInteraction = currentMode == Mode.PAN_ZOOM ||
                             currentMode == Mode.RESIZE_LAYER ||
                             currentMode == Mode.STRETCH_H ||
                             currentMode == Mode.STRETCH_V ||
                             currentMode == Mode.BOX_WIDTH ||
                             currentMode == Mode.DRAG_LAYER ||
                             currentMode == Mode.ROTATE_LAYER ||
                             currentMode == Mode.WARP_DRAG ||
                             currentMode == Mode.PERSPECTIVE_DRAG_TL ||
                             currentMode == Mode.PERSPECTIVE_DRAG_TR ||
                             currentMode == Mode.PERSPECTIVE_DRAG_BR ||
                             currentMode == Mode.PERSPECTIVE_DRAG_BL
                     // If we are in Mode.NONE and haven't moved, it was a tap on empty space.
                     if (currentMode == Mode.NONE && !hasMoved) {
                         if (!preventDeselection) {
                             selectLayer(null)
                         }
                     }
                     currentMode = Mode.NONE
                     if (wasFastInteraction) {
                         invalidate()
                     }
                }
            }
        }

        return true
    }

    private inner class ScaleListener : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            if (currentMode == Mode.PAN_ZOOM) {
                val scaleFactor = detector.scaleFactor
                val focusX = detector.focusX
                val focusY = detector.focusY
                viewMatrix.postScale(scaleFactor, scaleFactor, focusX, focusY)
                invalidate()
                showZoomIndicator()
            }
            return true
        }
    }

    private inner class GestureListener : GestureDetector.SimpleOnGestureListener() {
        override fun onScroll(
            e1: MotionEvent?,
            e2: MotionEvent,
            distanceX: Float,
            distanceY: Float
        ): Boolean {
            if (currentMode == Mode.PAN_ZOOM) {
                viewMatrix.postTranslate(-distanceX, -distanceY)
                invalidate()
            }
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
             val touchPoint = floatArrayOf(e.x, e.y)
             val inverse = Matrix()
             viewMatrix.invert(inverse)
             inverse.mapPoints(touchPoint)
             val cx = touchPoint[0]
             val cy = touchPoint[1]

             val hitLayer = layers.findLast { it.contains(cx, cy) }
             if (hitLayer != null) {
                 onLayerEditListener?.onLayerDoubleTap(hitLayer)
             } else {
                 centerCanvas()
             }
             return true
        }

    }
}

/* Helper classes for memory-efficient and high-precision tiled Magic Wand */
internal class IntQueue(initialCapacity: Int = 4096) {
    private var data = IntArray(initialCapacity)
    private var head = 0
    private var tail = 0
    var size = 0
        private set

    fun enqueue(value: Int) {
        if (size == data.size) {
            resize()
        }
        data[tail] = value
        tail = (tail + 1) % data.size
        size++
    }

    fun dequeue(): Int {
        if (size == 0) throw NoSuchElementException()
        val value = data[head]
        head = (head + 1) % data.size
        size--
        return value
    }

    fun isEmpty(): Boolean = size == 0

    private fun resize() {
        val newCapacity = data.size * 2
        val newData = IntArray(newCapacity)
        for (i in 0 until size) {
            newData[i] = data[(head + i) % data.size]
        }
        data = newData
        head = 0
        tail = size
    }
}

internal class TiledVisitedTracker(private val tileSize: Int) {
    private val tileBitSets = java.util.HashMap<Long, java.util.BitSet>()

    fun visit(x: Int, y: Int): Boolean {
        val tx = x / tileSize
        val ty = y / tileSize
        val key = (tx.toLong() shl 32) or (ty.toLong() and 0xFFFFFFFFL)
        var bitSet = tileBitSets[key]
        if (bitSet == null) {
            bitSet = java.util.BitSet(tileSize * tileSize)
            tileBitSets[key] = bitSet
        }
        val lx = x % tileSize
        val ly = y % tileSize
        val idx = ly * tileSize + lx
        if (bitSet.get(idx)) {
            return false
        }
        bitSet.set(idx)
        return true
    }

    fun isVisited(x: Int, y: Int): Boolean {
        val tx = x / tileSize
        val ty = y / tileSize
        val key = (tx.toLong() shl 32) or (ty.toLong() and 0xFFFFFFFFL)
        val bitSet = tileBitSets[key] ?: return false
        val lx = x % tileSize
        val ly = y % tileSize
        val idx = ly * tileSize + lx
        return bitSet.get(idx)
    }
}

internal class TiledPixelCache(tiles: List<AstralCanvasView.ImageTile>, private val tileSize: Int) {
    private val tileMap = java.util.HashMap<Long, AstralCanvasView.ImageTile>()
    private val pixelArrays = java.util.HashMap<Long, IntArray>()

    init {
        for (tile in tiles) {
            val tx = (tile.rect.left / tileSize).toInt()
            val ty = (tile.rect.top / tileSize).toInt()
            val key = (tx.toLong() shl 32) or (ty.toLong() and 0xFFFFFFFFL)
            tileMap[key] = tile
        }
    }

    fun getPixel(x: Int, y: Int): Int {
        val tx = x / tileSize
        val ty = y / tileSize
        val key = (tx.toLong() shl 32) or (ty.toLong() and 0xFFFFFFFFL)
        var pixels = pixelArrays[key]
        val tile = tileMap[key] ?: return 0

        val w = tile.bitmap.width
        val h = tile.bitmap.height

        if (pixels == null) {
            pixels = IntArray(w * h)
            tile.bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            pixelArrays[key] = pixels
        }

        val lx = x % tileSize
        val ly = y % tileSize
        if (lx >= w || ly >= h) return 0

        return pixels[ly * w + lx]
    }
}
