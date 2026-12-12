package com.astral.typer.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.TextPaint
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.util.Log
import com.astral.typer.models.TextLayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min

/**
 * Full end-to-end Automatic Translate workflow:
 * 1. Smart Webtoon Slicing (gutter-aware + overlap fallback)
 * 2. Text & Bubble Detection (Hybrid local ONNX detector OR Cloud-Only VLM grounding + lightweight OpenCV refinement)
 * 3. Context-Aware OpenAI-Compatible Translation (Visual Context + Rolling Story Context + Glossary)
 * 4. Tight Mask Generation & Non-Destructive Cleaning (Smart Solid / Hybrid / LaMa / OpenCV / Cloud Inpaint)
 * 5. Smart Typesetting into 100% Editable native `TextLayer`s using `TyperLayoutSolver`
 */
class AutoTranslateWorkflow(private val context: Context) {

    enum class DetectionMode(val displayName: String) {
        HYBRID("Hybrid (Local Detector + API)"),
        CLOUD_ONLY("Cloud-Only (No Local AI)")
    }

    data class Config(
        val detectionMode: DetectionMode = DetectionMode.HYBRID,
        val cleaningEngine: InpaintManager.Engine? = InpaintManager.Engine.HYBRID,
        val keepMaskLayer: Boolean = true,
        val includeOutsideText: Boolean = true,
        val includeSfx: Boolean = false,
        val useVisualContext: Boolean = true,
        val useStoryContext: Boolean = true,
        val smartReshape: Boolean = true,
        val maskPadding: Int = 3,
        val dialogueStyle: StyleManager.StyleModel? = null,
        val narrationStyle: StyleManager.StyleModel? = null,
        val shoutStyle: StyleManager.StyleModel? = null,
        val outsideStyle: StyleManager.StyleModel? = null
    )

    data class Progress(
        val phase: String,
        val detail: String,
        val percent: Int,
        val currentStrip: Int = 0,
        val totalStrips: Int = 1
    )

    data class InpaintPatch(
        val bitmap: Bitmap,
        val bounds: Rect
    )

    data class WorkflowResult(
        val textLayers: List<TextLayer>,
        val inpaintPatches: List<InpaintPatch>,
        val cleanedFullBitmap: Bitmap?,
        val dialogueCount: Int,
        val outsideCount: Int,
        val updatedStoryHistory: List<String>,
        val warningMessage: String? = null
    )

    companion object {
        private const val TAG = "AutoTranslateWorkflow"
    }

    suspend fun run(
        sourceBitmap: Bitmap,
        config: Config,
        initialStoryHistory: List<String> = emptyList(),
        bubbleProcessor: BubbleDetectorProcessor = BubbleDetectorProcessor(context),
        inpaintManager: InpaintManager = InpaintManager(context),
        apiClient: OpenAiTranslateClient = OpenAiTranslateClient(context),
        onProgress: (Progress) -> Unit = {}
    ): WorkflowResult = withContext(Dispatchers.Default) {
        if (!apiClient.isConfigured()) {
            throw OpenAiTranslateClient.ApiException(
                "OpenAI-Compatible API is not configured. Open Settings → Auto Translate API first."
            )
        }

        // Fall back gracefully to Cloud-Only if Hybrid is chosen but local detector model is not installed
        val effectiveDetectionMode = if (
            config.detectionMode == DetectionMode.HYBRID && !bubbleProcessor.isModelAvailable()
        ) {
            Log.i(TAG, "Local bubble detector not installed; automatically falling back to Cloud-Only mode.")
            DetectionMode.CLOUD_ONLY
        } else {
            config.detectionMode
        }

        onProgress(Progress("Slicing", "Analyzing canvas & webtoon panels...", 4))
        val slices = WebtoonSlicer.sliceBitmap(sourceBitmap)
        val totalStrips = slices.size
        val storyHistory = initialStoryHistory.toMutableList()
        val allGlobalRegions = mutableListOf<OpenAiTranslateClient.TranslatedRegion>()
        val allGlobalBubbles = mutableListOf<RectF>()
        var warningMsg: String? = null

        // Phase 1 & 2: Per-strip detection + translation (progress 5% -> 65%)
        for ((sIdx, slice) in slices.withIndex()) {
            coroutineContext.ensureActive()
            val stripNum = sIdx + 1
            val basePct = 5 + ((sIdx.toFloat() / totalStrips) * 60f).toInt()
            onProgress(
                Progress(
                    phase = "Detecting & Translating",
                    detail = "Strip $stripNum/$totalStrips: preparing image...",
                    percent = basePct,
                    currentStrip = stripNum,
                    totalStrips = totalStrips
                )
            )

            val stripBmp = if (slices.size == 1 && slice.rect.width() == sourceBitmap.width && slice.rect.height() == sourceBitmap.height) {
                sourceBitmap
            } else {
                Bitmap.createBitmap(
                    sourceBitmap,
                    slice.rect.left,
                    slice.rect.top,
                    slice.rect.width(),
                    slice.rect.height()
                )
            }

            try {
                val stripTranslated: List<OpenAiTranslateClient.TranslatedRegion> =
                    if (effectiveDetectionMode == DetectionMode.HYBRID) {
                        onProgress(
                            Progress(
                                phase = "Detecting",
                                detail = "Strip $stripNum/$totalStrips: detecting bubbles & text...",
                                percent = basePct + 2,
                                currentStrip = stripNum,
                                totalStrips = totalStrips
                            )
                        )
                        val allowedLabels = if (config.includeOutsideText) setOf(1L, 2L) else setOf(1L)
                        val textRects = bubbleProcessor.detect(stripBmp, allowedLabels, 1.0f)
                        val bubbleRects = bubbleProcessor.detect(stripBmp, setOf(0L), 1.0f)

                        // Save global bubble rects for accurate bubble-interior fitting & cleaning
                        for (b in bubbleRects) {
                            allGlobalBubbles.add(
                                RectF(
                                    b.left + slice.rect.left,
                                    b.top + slice.rect.top,
                                    b.right + slice.rect.left,
                                    b.bottom + slice.rect.top
                                )
                            )
                        }

                        // Classify each detected text rect as inside or outside bubble
                        val ordered = sortReadingOrder(textRects).map { tr ->
                            val isInside = bubbleRects.any { b -> b.contains(tr.centerX(), tr.centerY()) }
                            tr to !isInside
                        }

                        if (ordered.isEmpty()) {
                            emptyList()
                        } else {
                            onProgress(
                                Progress(
                                    phase = "Translating",
                                    detail = "Strip $stripNum/$totalStrips: translating ${ordered.size} regions...",
                                    percent = basePct + (30 / totalStrips).coerceAtLeast(3),
                                    currentStrip = stripNum,
                                    totalStrips = totalStrips
                                )
                            )
                            apiClient.translateDetectedRegions(
                                stripBitmap = stripBmp,
                                regions = ordered,
                                useVisualContext = config.useVisualContext,
                                storyHistory = if (config.useStoryContext) storyHistory else emptyList()
                            )
                        }
                    } else {
                        // Cloud-Only Mode (Zero Local AI): VLM grounding + translation
                        onProgress(
                            Progress(
                                phase = "Cloud Vision",
                                detail = "Strip $stripNum/$totalStrips: detecting & translating via API...",
                                percent = basePct + (25 / totalStrips).coerceAtLeast(3),
                                currentStrip = stripNum,
                                totalStrips = totalStrips
                            )
                        )
                        apiClient.detectAndTranslateStrip(
                            stripBitmap = stripBmp,
                            includeOutsideText = config.includeOutsideText,
                            includeSfx = config.includeSfx,
                            useVisualContext = config.useVisualContext,
                            storyHistory = if (config.useStoryContext) storyHistory else emptyList()
                        )
                    }

                // Shift strip-local rects to global canvas coordinates
                for (r in stripTranslated) {
                    if (!config.includeSfx && r.category == "sfx") continue
                    if (!config.includeOutsideText && r.isOutsideBubble) continue
                    val globalRect = RectF(
                        (r.rect.left + slice.rect.left).coerceIn(0f, sourceBitmap.width.toFloat()),
                        (r.rect.top + slice.rect.top).coerceIn(0f, sourceBitmap.height.toFloat()),
                        (r.rect.right + slice.rect.left).coerceIn(0f, sourceBitmap.width.toFloat()),
                        (r.rect.bottom + slice.rect.top).coerceIn(0f, sourceBitmap.height.toFloat())
                    )
                    if (globalRect.width() < 8f || globalRect.height() < 8f) continue
                    allGlobalRegions.add(r.copy(rect = globalRect))
                    if (config.useStoryContext && r.translatedText.isNotBlank()) {
                        storyHistory.add(r.translatedText)
                        if (storyHistory.size > 20) storyHistory.removeAt(0)
                    }
                }
            } finally {
                if (stripBmp != sourceBitmap) stripBmp.recycle()
            }
        }

        val dedupedRegions = WebtoonSlicer.deduplicateGlobalRegions(allGlobalRegions)
        if (dedupedRegions.isEmpty()) {
            onProgress(Progress("Done", "No translatable text found.", 100, totalStrips, totalStrips))
            return@withContext WorkflowResult(
                textLayers = emptyList(),
                inpaintPatches = emptyList(),
                cleanedFullBitmap = null,
                dialogueCount = 0,
                outsideCount = 0,
                updatedStoryHistory = storyHistory
            )
        }

        // Phase 3: Chunked Cleaning / Inpainting (progress 65% -> 88%)
        // Processes regions in memory-bounded vertical chunks (<= 2048px / <= 3M px) so tall webtoons never OOM.
        val inpaintPatches = mutableListOf<InpaintPatch>()
        var cleanedFullBitmap: Bitmap? = null

        if (config.cleaningEngine != null) {
            coroutineContext.ensureActive()
            onProgress(
                Progress(
                    phase = "Cleaning",
                    detail = "Building tight text masks for ${dedupedRegions.size} regions...",
                    percent = 68,
                    currentStrip = totalStrips,
                    totalStrips = totalStrips
                )
            )

            val textRectsForMask = dedupedRegions.map { it.rect }
            val tightPaths = bubbleProcessor.generateTightTextMasks(
                image = sourceBitmap,
                textRects = textRectsForMask,
                bubbleRects = allGlobalBubbles,
                extraPadding = config.maskPadding
            )

            if (tightPaths.isNotEmpty()) {
                // Compute bounds for each path and group into memory-safe vertical chunks
                data class PathWithBounds(val path: Path, val rect: Rect)
                val pathEntries = tightPaths.mapNotNull { p ->
                    val rf = RectF()
                    p.computeBounds(rf, true)
                    val r = Rect()
                    rf.roundOut(r)
                    r.left = r.left.coerceIn(0, sourceBitmap.width)
                    r.top = r.top.coerceIn(0, sourceBitmap.height)
                    r.right = r.right.coerceIn(0, sourceBitmap.width)
                    r.bottom = r.bottom.coerceIn(0, sourceBitmap.height)
                    if (r.isEmpty) null else PathWithBounds(p, r)
                }.sortedBy { it.rect.top }

                val chunks = mutableListOf<Pair<Rect, MutableList<Path>>>()
                val maxChunkHeight = 2000
                val maxChunkPixels = 3_000_000L

                for (entry in pathEntries) {
                    val last = chunks.lastOrNull()
                    if (last != null) {
                        val candidateUnion = Rect(last.first)
                        candidateUnion.union(entry.rect)
                        val pixels = candidateUnion.width().toLong() * candidateUnion.height().toLong()
                        if (candidateUnion.height() <= maxChunkHeight && pixels <= maxChunkPixels) {
                            last.first.set(candidateUnion)
                            last.second.add(entry.path)
                            continue
                        }
                    }
                    chunks.add(Pair(Rect(entry.rect), mutableListOf(entry.path)))
                }

                if (!config.keepMaskLayer && chunks.isNotEmpty()) {
                    cleanedFullBitmap = sourceBitmap.copy(Bitmap.Config.ARGB_8888, true)
                }
                val fullCanvas = cleanedFullBitmap?.let { Canvas(it) }

                inpaintManager.setEngine(config.cleaningEngine)
                val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    style = Paint.Style.FILL
                }
                val xferPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                }

                val padPx = 48
                for ((cIdx, chunk) in chunks.withIndex()) {
                    coroutineContext.ensureActive()
                    val (tightRect, chunkPaths) = chunk
                    val cropBounds = Rect(
                        (tightRect.left - padPx).coerceIn(0, sourceBitmap.width),
                        (tightRect.top - padPx).coerceIn(0, sourceBitmap.height),
                        (tightRect.right + padPx).coerceIn(0, sourceBitmap.width),
                        (tightRect.bottom + padPx).coerceIn(0, sourceBitmap.height)
                    )
                    if (cropBounds.isEmpty) continue

                    val chunkPct = 70 + ((cIdx.toFloat() / chunks.size.coerceAtLeast(1)) * 18f).toInt()
                    onProgress(
                        Progress(
                            phase = "Cleaning",
                            detail = "Inpainting chunk ${cIdx + 1}/${chunks.size} (${config.cleaningEngine.name})...",
                            percent = chunkPct.coerceIn(70, 88),
                            currentStrip = totalStrips,
                            totalStrips = totalStrips
                        )
                    )

                    val chunkOrig = Bitmap.createBitmap(
                        sourceBitmap,
                        cropBounds.left,
                        cropBounds.top,
                        cropBounds.width(),
                        cropBounds.height()
                    )
                    val chunkMask = Bitmap.createBitmap(
                        cropBounds.width(),
                        cropBounds.height(),
                        Bitmap.Config.ARGB_8888
                    )
                    val maskCanvas = Canvas(chunkMask)
                    maskCanvas.drawColor(Color.TRANSPARENT)
                    maskCanvas.translate(-cropBounds.left.toFloat(), -cropBounds.top.toFloat())
                    for (path in chunkPaths) {
                        maskCanvas.drawPath(path, maskPaint)
                    }

                    val chunkResult = try {
                        inpaintManager.inpaint(
                            originalBitmap = chunkOrig,
                            maskBitmap = chunkMask,
                            bounds = null
                        )
                    } catch (oom: OutOfMemoryError) {
                        Log.e(TAG, "OOM during chunk ${cIdx + 1} inpainting", oom)
                        warningMsg = "Cleaning skipped on large chunk due to low memory"
                        null
                    } finally {
                        chunkOrig.recycle()
                    }

                    if (chunkResult != null) {
                        if (config.keepMaskLayer) {
                            val patch = Bitmap.createBitmap(
                                cropBounds.width(),
                                cropBounds.height(),
                                Bitmap.Config.ARGB_8888
                            )
                            val patchCanvas = Canvas(patch)
                            patchCanvas.drawColor(Color.TRANSPARENT)
                            patchCanvas.drawBitmap(chunkResult, 0f, 0f, null)
                            patchCanvas.drawBitmap(chunkMask, 0f, 0f, xferPaint)
                            inpaintPatches.add(InpaintPatch(patch, cropBounds))
                        } else {
                            fullCanvas?.drawBitmap(
                                chunkResult,
                                cropBounds.left.toFloat(),
                                cropBounds.top.toFloat(),
                                null
                            )
                        }
                        if (chunkResult != chunkOrig) chunkResult.recycle()
                    } else if (warningMsg == null) {
                        warningMsg = inpaintManager.lastError ?: "Cleaning skipped (engine returned null)"
                    }
                    chunkMask.recycle()
                }
            }
        }

        // Phase 4: Smart Typesetting into Editable TextLayers (progress 88% -> 100%)
        onProgress(
            Progress(
                phase = "Typesetting",
                detail = "Fitting ${dedupedRegions.size} editable text layers...",
                percent = 90,
                currentStrip = totalStrips,
                totalStrips = totalStrips
            )
        )

        val textLayers = mutableListOf<TextLayer>()
        var dialogueCount = 0
        var outsideCount = 0

        for ((idx, region) in dedupedRegions.withIndex()) {
            coroutineContext.ensureActive()
            if (region.translatedText.isBlank()) continue

            // Find containing bubble rect if available so text is centered on the true bubble body
            val containingBubble = if (!region.isOutsideBubble) {
                allGlobalBubbles
                    .filter { it.contains(region.rect.centerX(), region.rect.centerY()) }
                    .minByOrNull { it.width() * it.height() }
            } else null

            val targetRect = if (containingBubble != null) {
                // Shrink slightly to inscribed interior box (0.82) for comfortable margin
                val cx = containingBubble.centerX()
                val cy = containingBubble.centerY()
                val nw = containingBubble.width() * 0.82f
                val nh = containingBubble.height() * 0.82f
                RectF(cx - nw / 2f, cy - nh / 2f, cx + nw / 2f, cy + nh / 2f)
            } else {
                // For Cloud-Only inside bubbles or outside text, give a small breathing room
                val r = RectF(region.rect)
                if (!region.isOutsideBubble) {
                    val padX = r.width() * 0.08f
                    val padY = r.height() * 0.08f
                    r.inset(-padX, -padY)
                }
                r
            }

            val isOval = !region.isOutsideBubble && region.category != "narration"

            val chosenStyle = when (region.category) {
                "narration" -> config.narrationStyle ?: config.dialogueStyle
                "shout" -> config.shoutStyle ?: config.dialogueStyle
                "outside", "sfx" -> config.outsideStyle
                else -> if (region.isOutsideBubble) config.outsideStyle else config.dialogueStyle
            }

            val layer = buildEditableTextLayer(
                sourceBitmap = sourceBitmap,
                text = region.translatedText,
                targetRect = targetRect,
                isOval = isOval,
                isOutside = region.isOutsideBubble,
                category = region.category,
                style = chosenStyle,
                smartReshape = config.smartReshape && !region.isOutsideBubble
            )
            textLayers.add(layer)
            if (region.isOutsideBubble) outsideCount++ else dialogueCount++

            val pct = 90 + (((idx + 1).toFloat() / dedupedRegions.size) * 10f).toInt()
            onProgress(
                Progress(
                    phase = "Typesetting",
                    detail = "Placed ${idx + 1}/${dedupedRegions.size} text layers...",
                    percent = pct.coerceIn(90, 99),
                    currentStrip = totalStrips,
                    totalStrips = totalStrips
                )
            )
        }

        onProgress(
            Progress(
                phase = "Done",
                detail = "Added ${textLayers.size} editable layers ($dialogueCount bubbles, $outsideCount outside).",
                percent = 100,
                currentStrip = totalStrips,
                totalStrips = totalStrips
            )
        )

        WorkflowResult(
            textLayers = textLayers,
            inpaintPatches = inpaintPatches,
            cleanedFullBitmap = cleanedFullBitmap,
            dialogueCount = dialogueCount,
            outsideCount = outsideCount,
            updatedStoryHistory = storyHistory,
            warningMessage = warningMsg
        )
    }

    private fun buildEditableTextLayer(
        sourceBitmap: Bitmap,
        text: String,
        targetRect: RectF,
        isOval: Boolean,
        isOutside: Boolean,
        category: String,
        style: StyleManager.StyleModel?,
        smartReshape: Boolean
    ): TextLayer {
        val layer = TextLayer(text)
        layer.isOval = false
        layer.x = targetRect.centerX()
        layer.y = targetRect.centerY()

        if (style != null) {
            applyStyleToLayer(layer, style)
        } else {
            layer.fontSize = 100f
            layer.textAlign = Layout.Alignment.ALIGN_CENTER
            if (isOutside) {
                // Auto-contrast styling based on sampled background luminance
                val bgLuma = sampleBackgroundLuma(sourceBitmap, targetRect)
                if (bgLuma < 130f) {
                    layer.color = Color.WHITE
                    layer.strokeColor = Color.rgb(18, 18, 18)
                    layer.strokeWidth = 8f
                } else {
                    layer.color = Color.rgb(18, 18, 18)
                    layer.strokeColor = Color.WHITE
                    layer.strokeWidth = 8f
                }
            } else {
                layer.color = Color.BLACK
                if (category == "shout") {
                    layer.text.setSpan(StyleSpan(Typeface.BOLD), 0, layer.text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                } else if (category == "thought") {
                    layer.text.setSpan(StyleSpan(Typeface.ITALIC), 0, layer.text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }

        val basePaint = TextPaint().apply {
            textSize = layer.fontSize
            typeface = layer.typeface
            letterSpacing = layer.letterSpacing
        }

        val layoutSolution = TyperLayoutSolver.solveLayout(
            rawText = text,
            bubbleRect = targetRect,
            isOval = isOval,
            basePaint = basePaint,
            minScale = 0.05f,
            smartReshape = smartReshape
        )

        if (layoutSolution.formattedText != text) {
            layer.text = SpannableStringBuilder(layoutSolution.formattedText)
            if (style != null) {
                applyStyleSpans(layer, style)
            } else if (!isOutside) {
                if (category == "shout") {
                    layer.text.setSpan(StyleSpan(Typeface.BOLD), 0, layer.text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                } else if (category == "thought") {
                    layer.text.setSpan(StyleSpan(Typeface.ITALIC), 0, layer.text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }

        val finalScale = layoutSolution.scale.coerceAtLeast(0.05f)
        layer.boxWidth = (layoutSolution.boxWidth / finalScale).coerceAtLeast(40f)
        layer.fontSize = basePaint.textSize
        layer.scaleX = finalScale
        layer.scaleY = finalScale
        layer.isOval = false
        return layer
    }

    private fun applyStyleToLayer(layer: TextLayer, style: StyleManager.StyleModel) {
        layer.color = style.color
        layer.fontSize = style.fontSize
        if (style.fontPath != null) {
            val found = FontManager.findMatchingFont(context, style.fontPath)
            if (found != null) {
                layer.typeface = found.typeface ?: Typeface.DEFAULT
                layer.fontPath = if (found.isCustom) found.path else found.name
            }
        } else {
            layer.typeface = Typeface.DEFAULT
        }
        layer.opacity = style.opacity
        layer.shadowColor = style.shadowColor
        layer.shadowRadius = style.shadowRadius
        layer.shadowDx = style.shadowDx
        layer.shadowDy = style.shadowDy
        layer.isMotionShadow = style.isMotionShadow
        layer.motionShadowAngle = style.motionAngle
        layer.motionShadowDistance = style.motionDist
        layer.motionShadowDx = style.motionDx
        layer.motionShadowDy = style.motionDy
        layer.motionShadowThickness = style.motionThickness
        layer.motionShadowSmoothness = style.motionSmoothness
        layer.motionShadowKernelSize = style.motionKernelSize
        layer.shadowThickness = style.shadowThickness ?: 0f
        layer.isGradient = style.isGradient
        layer.gradientStartColor = style.gradientStart
        layer.gradientEndColor = style.gradientEnd
        layer.gradientAngle = style.gradientAngle
        layer.hasMiddleColor = style.hasMiddleColor
        layer.gradientMiddleColor = style.gradientMiddleColor
        layer.isGradientText = style.isGradientText
        layer.isGradientStroke1 = style.isGradientStroke1
        layer.isGradientStroke2 = style.isGradientStroke2
        layer.isGradientStroke3 = style.isGradientStroke3
        layer.isGradientShadow = style.isGradientShadow
        layer.strokeColor = style.strokeColor
        layer.strokeWidth = style.strokeWidth
        layer.doubleStrokeColor = style.doubleStrokeColor
        layer.doubleStrokeWidth = style.doubleStrokeWidth
        layer.tripleStrokeColor = style.tripleStrokeColor ?: Color.WHITE
        layer.tripleStrokeWidth = style.tripleStrokeWidth ?: 0f
        layer.letterSpacing = style.letterSpacing
        layer.lineSpacing = style.lineSpacing
        layer.textWeight = style.textWeight
        layer.textAlign = if (style.textAlign in Layout.Alignment.values().indices) {
            Layout.Alignment.values()[style.textAlign]
        } else {
            Layout.Alignment.ALIGN_CENTER
        }
        layer.isJustified = style.isJustified
        applyStyleSpans(layer, style)
    }

    private fun applyStyleSpans(layer: TextLayer, style: StyleManager.StyleModel) {
        if (style.isBold) layer.text.setSpan(StyleSpan(Typeface.BOLD), 0, layer.text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (style.isItalic) layer.text.setSpan(StyleSpan(Typeface.ITALIC), 0, layer.text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (style.isUnderline) layer.text.setSpan(UnderlineSpan(), 0, layer.text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (style.isStrike) layer.text.setSpan(StrikethroughSpan(), 0, layer.text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun sampleBackgroundLuma(bitmap: Bitmap, rect: RectF): Float {
        val l = rect.left.toInt().coerceIn(0, bitmap.width - 1)
        val t = rect.top.toInt().coerceIn(0, bitmap.height - 1)
        val r = rect.right.toInt().coerceIn(l, bitmap.width - 1)
        val b = rect.bottom.toInt().coerceIn(t, bitmap.height - 1)
        val stepX = max(1, (r - l) / 8)
        val stepY = max(1, (b - t) / 8)
        var sumLuma = 0f
        var count = 0

        var x = l
        while (x <= r) {
            for (y in listOf(t, b)) {
                val p = bitmap.getPixel(x, y)
                sumLuma += 0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p)
                count++
            }
            x += stepX
        }
        var y = t
        while (y <= b) {
            for (xEdge in listOf(l, r)) {
                val p = bitmap.getPixel(xEdge, y)
                sumLuma += 0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p)
                count++
            }
            y += stepY
        }
        return if (count > 0) sumLuma / count else 255f
    }

    private fun sortReadingOrder(rects: List<RectF>): List<RectF> {
        // Top-to-bottom bands (tolerance 60px), left-to-right within same band
        return rects.sortedWith(Comparator { a, b ->
            val yDiff = a.top - b.top
            if (kotlin.math.abs(yDiff) > 60f) {
                yDiff.compareTo(0f)
            } else {
                a.left.compareTo(b.left)
            }
        })
    }
}
