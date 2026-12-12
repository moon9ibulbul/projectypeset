package com.astral.typer.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Path
import android.os.Environment
import android.text.Layout
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import com.astral.typer.models.ImageLayer
import com.astral.typer.models.Layer
import com.astral.typer.TyperApplication
import com.astral.typer.models.TextEffectType
import com.astral.typer.models.TextLayer
import com.google.gson.GsonBuilder
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object ProjectManager {

    private val thumbnailCacheMaxKb: Int =
        ((Runtime.getRuntime().maxMemory() / 1024L) / 10L).toInt().coerceIn(4096, 32768)

    private val thumbnailLruCache = object : android.util.LruCache<String, Bitmap>(thumbnailCacheMaxKb) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    private fun thumbnailCacheKey(file: File, prefix: String = "thumb"): String {
        return "${prefix}:${file.absolutePath}:${file.lastModified()}"
    }

    fun getCachedThumbnail(file: File, isFolder: Boolean = false): Bitmap? {
        val key = thumbnailCacheKey(file, if (isFolder) "folder" else "thumb")
        val bmp = thumbnailLruCache.get(key)
        return if (bmp != null && !bmp.isRecycled) bmp else null
    }

    fun invalidateThumbnailCache(file: File) {
        val pathPrefix = ":${file.absolutePath}:"
        val keys = thumbnailLruCache.snapshot().keys.filter { it.contains(pathPrefix) }
        keys.forEach { thumbnailLruCache.remove(it) }
    }

    data class ProjectData(
        val canvasWidth: Int,
        val canvasHeight: Int,
        val canvasColor: Int,
        val layers: List<LayerModel>
    )

    data class SpanModel(
        val type: String, // "BOLD", "ITALIC", "BOLD_ITALIC", "UNDERLINE", "STRIKETHROUGH", "COLOR", "FONT", "SIZE", "LETTER_SPACING"
        val start: Int,
        val end: Int,
        val value: String? = null
    )

    data class ErasePointModel(
        val x: Float,
        val y: Float
    )

    data class ErasePathModel(
        val points: List<ErasePointModel>,
        val size: Float,
        val opacity: Int,
        val hardness: Float
    )

    data class LayerModel(
        val type: String, // "TEXT" or "IMAGE"
        val x: Float, val y: Float, val rotation: Float, val scaleX: Float, val scaleY: Float,
        val isVisible: Boolean, val isLocked: Boolean, val isClipped: Boolean? = null, val name: String,
        val groupId: String? = null, val groupName: String? = null,
        val opacity: Int, val blendMode: String,
        val isOpacityGradient: Boolean, val opacityStart: Int, val opacityEnd: Int, val opacityAngle: Int,

        // Brush Layer
        val brushPath: String? = null,
        val brushName: String? = null,
        val brushColor: Int? = null,
        val brushSize: Float? = null,
        val brushHardness: Float? = null,
        val brushOpacity: Int? = null,
        val brushDabsPerActualRadius: Float? = null,
        val brushDabsPerBasicRadius: Float? = null,
        val brushDabsPerSecond: Float? = null,
        val brushOffsetByRandom: Float? = null,
        val brushRadiusByRandom: Float? = null,
        val brushEllipticalDabRatio: Float? = null,
        val brushEllipticalDabAngle: Float? = null,
        val brushSmudge: Float? = null,
        val brushSmudgeLength: Float? = null,
        val brushSlowTracking: Float? = null,
        val brushCorrection: Int? = null,

        // Shape Layer
        val shapeName: String? = null,

        // Image Layer
        val imagePath: String? = null,

        // Text Layer
        val text: String? = null,
        val spans: List<SpanModel>? = null,
        val color: Int? = null,
        val fontSize: Float? = null,
        val fontPath: String? = null,
        val textAlign: String? = null, // ALIGN_NORMAL, ALIGN_CENTER, ALIGN_OPPOSITE
        val isJustified: Boolean? = null,
        val letterSpacing: Float? = null,
        val lineSpacing: Float? = null,
        val boxWidth: Float? = null,

        // Shadow
        val shadowColor: Int? = null, val shadowRadius: Float? = null, val shadowDx: Float? = null, val shadowDy: Float? = null,
        val isDropShadowIncludeStroke: Boolean? = null,
        val isMotionShadow: Boolean? = null, val isMotionShadowIncludeStroke: Boolean? = null, val isMotionShadowTwoWay: Boolean? = null, val motionShadowAngle: Int? = null, val motionShadowDistance: Float? = null,
        val motionShadowDx: Float? = null, val motionShadowDy: Float? = null,
        val motionShadowThickness: Float? = null, val motionShadowSmoothness: Int? = null, val motionShadowKernelSize: Int? = null,
        val shadowThickness: Float? = null, val isTextBlending: Boolean? = null, val blendingStrength: Float? = null,
        val highlightCornerRadius: Float? = null,
        val highlightPaddingTop: Float? = null,
        val highlightPaddingRight: Float? = null,
        val highlightPaddingBottom: Float? = null,
        val highlightPaddingLeft: Float? = null,

        // Gradient
        val isGradient: Boolean? = null, val gradientStartColor: Int? = null, val gradientEndColor: Int? = null, val gradientAngle: Int? = null,
        val hasMiddleColor: Boolean? = null, val gradientMiddleColor: Int? = null,
        val gradientStartPos: Float? = null, val gradientMiddlePos: Float? = null, val gradientEndPos: Float? = null,
        val gradientStrength: Float? = null,
        val isGradientText: Boolean? = null, val isGradientStroke1: Boolean? = null, val isGradientStroke2: Boolean? = null, val isGradientStroke3: Boolean? = null, val isGradientShadow: Boolean? = null,

        // Stroke
        val strokeColor: Int? = null, val strokeWidth: Float? = null,
        val doubleStrokeColor: Int? = null, val doubleStrokeWidth: Float? = null,
        val tripleStrokeColor: Int? = null, val tripleStrokeWidth: Float? = null,
        val isRoughStroke: Boolean? = null,
        val roughStrokeRoughness: Float? = null,

        // Perspective
        val isPerspective: Boolean? = null, val perspectivePoints: List<Float>? = null,

        // Warp
        val isWarp: Boolean? = null, val warpRows: Int? = null, val warpCols: Int? = null, val warpMesh: List<Float>? = null,
        val letterWarpMeshes: Map<String, List<Float>>? = null,
        val letterWarpRows: Map<String, Int>? = null,
        val letterWarpCols: Map<String, Int>? = null,

        // Texture
        val texturePath: String? = null, val textureOffsetX: Float? = null, val textureOffsetY: Float? = null,

        // Built-in Pattern
        val patternName: String? = null,
        val patternColor: Int? = null,
        val patternAlpha: Int? = null,
        val patternScale: Float? = null,
        val patternRotation: Float? = null,
        val patternParams: String? = null,

        // Erase
        val eraseMaskPath: String? = null,
        val erasePaths: List<ErasePathModel>? = null,

        // Effect
        val currentEffect: String? = null, val secondaryEffect: String? = null, val tertiaryEffect: String? = null, val effectSeed: Long? = null,
        val glitchSeed: Long? = null,
        val decaySeed: Long? = null,
        val woodScratchSeed: Long? = null,
        val chromaticColors: List<Int>? = null,
        val blurRadius: Float? = null,
        val isGradientBlur: Boolean? = null,
        val blurLeft: Float? = null,
        val blurRight: Float? = null,
        val blurAngle: Float? = null,
        val longShadowLength: Float? = null, val longShadowColor: Int? = null, val longShadowAngle: Float? = null,
        val motionBlurLength: Float? = null, val motionBlurAngle: Int? = null,
        val motionBlurKernelSize: Int? = null,
        val motionBlurOffset: Float? = null,
        val motionBlurVelocityX: Float? = null,
        val motionBlurVelocityY: Float? = null,
        val motionBlurWeightMode: Int? = null,
        val motionBlurShaderVersion: Int? = null,
        val halftoneDotSize: Float? = null, val halftoneDotColor: Int? = null, val halftoneThreshold: Float? = null,
        val halftoneType: String? = null,
        val halftoneAlpha: Float? = null,
        val halftoneRange: Float? = null,
        val halftoneDensity: Float? = null,
        val halftoneFadingIntensity: Float? = null,
        val halftoneShape: String? = null,
        val neonRadius: Float? = null, val neonColor: Int? = null,
        val neonAlpha: Float? = null,
        val neonInnerStrength: Float? = null,
        val neonOuterStrength: Float? = null,
        val neonKnockout: Boolean? = null,
        val neonQuality: Float? = null,
        val glitchIntensity: Float? = null,
        val glitchAmount: Float? = null,
        val glitchDistance: Float? = null,
        val glitchDirection: Float? = null,
        val pixelBlockSize: Float? = null,
        val chromaticShift: Float? = null,
        val chromaticAngle: Float? = null,
        val chromaticBlur: Float? = null,
        val fieryColor: Int? = null, val fieryIntensity: Float? = null,
        val wavyIntensity: Float? = null, val wavyFrequency: Float? = null,
        val particleSize: Float? = null, val particleSpread: Float? = null, val particleDissolveAngle: Float? = null,
        val multiGradientColors: List<Int>? = null, val multiGradientAngle: Float? = null, val multiGradientPositions: List<Float>? = null,
        val radialBlurInnerRadius: Float? = null, val radialBlurMotionStrength: Float? = null,
        val radialBlurCenterX: Float? = null, val radialBlurCenterY: Float? = null,
        val decayIntensity: Float? = null, val decayFadingLevel: Float? = null,
        val woodScratchIntensity: Float? = null,
        val woodScratchColor: Int? = null,

        // Twist
        val twistAngle: Float? = null,
        val twistOffsetX: Float? = null,
        val twistOffsetY: Float? = null,
        val twistRadius: Float? = null,

        // Bulge & Pinch
        val bulgeCenterX: Float? = null,
        val bulgeCenterY: Float? = null,
        val bulgeRadius: Float? = null,
        val bulgeStrength: Float? = null,

        // Reflection
        val reflectionAlphaStart: Float? = null,
        val reflectionAlphaEnd: Float? = null,
        val reflectionAmplitudeStart: Float? = null,
        val reflectionAmplitudeEnd: Float? = null,
        val reflectionBoundary: Float? = null,
        val reflectionMirror: Boolean? = null,
        val reflectionTime: Float? = null,
        val reflectionWavelengthStart: Float? = null,
        val reflectionWavelengthEnd: Float? = null,
        val reflectionBlur: Float? = null,

        // Zoom Blur
        val zoomBlurCenterX: Float? = null,
        val zoomBlurCenterY: Float? = null,
        val zoomBlurInnerRadius: Float? = null,
        val zoomBlurRadius: Float? = null,
        val zoomBlurStrength: Float? = null,

        // Speed Line
        val speedLineType: String? = null,
        val speedLineWidth: Float? = null,
        val speedLineHeight: Float? = null,
        val speedLineCount: Int? = null,
        val speedLineThickness: Float? = null,
        val speedLineLength: Float? = null,
        val speedLineAdditional: Int? = null,
        val speedLineColor: Int? = null,
        val speedLineAngle: Float? = null,

        // Text Tail
        val tailLength: Float? = null,
        val tailWavyIntensity: Float? = null,
        val tailAngle: Float? = null,
        val tailArrowPoint: Boolean? = null,
        val tailOffsetX: Float? = null,
        val tailOffsetY: Float? = null,
        val tailThickness: Float? = null,
        val bevelDepth: Float? = null,
        val bevelAngle: Int? = null,
        val bevelHighlightAlpha: Float? = null,
        val bevelShadowAlpha: Float? = null,
        val bevelSoftness: Float? = null,
        val extrudeDepth: Float? = null,
        val extrudeAngle: Int? = null,
        val extrudeColor: Int? = null,
        val extrudeOutlineColor: Int? = null,
        val extrudeOutlineWidth: Float? = null,
        val inkBleedIntensity: Float? = null,
        val inkBleedRoughness: Float? = null,
        val inkBleedSeed: Int? = null,
        val tailSeed: Long? = null,

        val isOval: Boolean? = null,
        val fixedHeight: Float? = null,
        val isGlobalGradient: Boolean? = null,
        val globalP1X: Float? = null, val globalP1Y: Float? = null,
        val globalP2X: Float? = null, val globalP2Y: Float? = null,
        val caseType: String? = null,
        val transformTypes: Set<String>? = null,
        val transformSizeMultiplier: Float? = null,
        val transformAngleMultiplier: Float? = null,
        val transformDotsMultiplier: Float? = null,
        val flagIntensity: Float? = null
    ) {
        // Declared in class body to keep LayerModel's synthetic default constructor within the 255-register DEX limit
        var noiseEffect: NoiseEffectModel? = null
        var textWeight: Float? = null
        var isHalftoneSecondColor: Boolean? = null
        var halftoneSecondColor: Int? = null
        var halftoneGradientAngle: Int? = null
        var isHalftoneInnerContinuous: Boolean? = null
        var halftoneOffsetX: Float? = null
        var halftoneOffsetY: Float? = null
        var chromaticShaderVersion: Int? = null
    }

    data class SessionInfo(
        val projectName: String?,
        val parentFolderName: String?,
        val timestamp: Long
    )

    private val gson = GsonBuilder().setPrettyPrinting().create()

    private var cachedMaxTextureSize = 0

    fun getMaxTextureSize(): Int {
        if (cachedMaxTextureSize > 0) return cachedMaxTextureSize

        // Try calling GLES20 directly first (in case we are already on a GL thread)
        val max = IntArray(1)
        try {
            android.opengl.GLES20.glGetIntegerv(android.opengl.GLES20.GL_MAX_TEXTURE_SIZE, max, 0)
            if (max[0] > 0) {
                cachedMaxTextureSize = max[0]
                return cachedMaxTextureSize
            }
        } catch (e: Throwable) {
            e.printStackTrace()
        }

        // Create dummy EGL context to query GL_MAX_TEXTURE_SIZE
        try {
            val egl = javax.microedition.khronos.egl.EGLContext.getEGL() as javax.microedition.khronos.egl.EGL10
            val dpy = egl.eglGetDisplay(javax.microedition.khronos.egl.EGL10.EGL_DEFAULT_DISPLAY)
            val vers = IntArray(2)
            egl.eglInitialize(dpy, vers)

            val configAttr = intArrayOf(
                javax.microedition.khronos.egl.EGL10.EGL_SURFACE_TYPE, javax.microedition.khronos.egl.EGL10.EGL_PBUFFER_BIT,
                javax.microedition.khronos.egl.EGL10.EGL_RED_SIZE, 8,
                javax.microedition.khronos.egl.EGL10.EGL_GREEN_SIZE, 8,
                javax.microedition.khronos.egl.EGL10.EGL_BLUE_SIZE, 8,
                javax.microedition.khronos.egl.EGL10.EGL_ALPHA_SIZE, 8,
                javax.microedition.khronos.egl.EGL10.EGL_NONE
            )
            val configs = arrayOfNulls<javax.microedition.khronos.egl.EGLConfig>(1)
            val numConfig = IntArray(1)
            egl.eglChooseConfig(dpy, configAttr, configs, 1, numConfig)
            if (numConfig[0] > 0) {
                val config = configs[0]
                val attribList = intArrayOf(
                    0x3098, 2, // EGL_CONTEXT_CLIENT_VERSION = 2
                    javax.microedition.khronos.egl.EGL10.EGL_NONE
                )
                val ctx = egl.eglCreateContext(dpy, config, javax.microedition.khronos.egl.EGL10.EGL_NO_CONTEXT, attribList)
                val pbufferAttr = intArrayOf(
                    javax.microedition.khronos.egl.EGL10.EGL_WIDTH, 1,
                    javax.microedition.khronos.egl.EGL10.EGL_HEIGHT, 1,
                    javax.microedition.khronos.egl.EGL10.EGL_NONE
                )
                val surf = egl.eglCreatePbufferSurface(dpy, config, pbufferAttr)
                egl.eglMakeCurrent(dpy, surf, surf, ctx)

                val maxTex = IntArray(1)
                android.opengl.GLES20.glGetIntegerv(android.opengl.GLES20.GL_MAX_TEXTURE_SIZE, maxTex, 0)

                egl.eglMakeCurrent(dpy, javax.microedition.khronos.egl.EGL10.EGL_NO_SURFACE, javax.microedition.khronos.egl.EGL10.EGL_NO_SURFACE, javax.microedition.khronos.egl.EGL10.EGL_NO_CONTEXT)
                egl.eglDestroySurface(dpy, surf)
                egl.eglDestroyContext(dpy, ctx)
                egl.eglTerminate(dpy)

                if (maxTex[0] > 0) {
                    cachedMaxTextureSize = maxTex[0]
                    return cachedMaxTextureSize
                }
            }
        } catch (e: Throwable) {
            e.printStackTrace()
        }

        cachedMaxTextureSize = 2048 // Absolute safe fallback
        return cachedMaxTextureSize
    }

    @Volatile
    var isSaving = false

    sealed class LoadResult {
        data class Success(val projectData: ProjectData, val images: Map<String, Bitmap>) : LoadResult()
        data class MissingAssets(val projectData: ProjectData, val images: Map<String, Bitmap>, val missingFonts: List<String>) : LoadResult()
        data class Error(val message: String) : LoadResult()
    }

    fun saveProject(
        context: Context,
        layers: List<Layer>,
        width: Int,
        height: Int,
        canvasColor: Int,
        bgBitmap: Bitmap?,
        projectName: String,
        thumbnail: Bitmap? = null,
        subFolder: String? = null,
        sourceProjectName: String? = null
    ): Boolean {
        val tempDir = File(context.cacheDir, "temp_save_${System.currentTimeMillis()}_${(0..9999).random()}")
        try {
            if (tempDir.exists()) tempDir.deleteRecursively()
            if (!tempDir.mkdirs() && !tempDir.exists()) return false

            val imagesDir = File(tempDir, "images")
            if (!imagesDir.mkdirs() && !imagesDir.exists()) return false

            var targetProjectName = projectName.trim()
            if (targetProjectName.startsWith("autosave")) {
                val cleanSource = sourceProjectName?.trim()
                targetProjectName = if (!cleanSource.isNullOrEmpty() && cleanSource.startsWith("autosave_")) {
                    cleanSource
                } else if (!cleanSource.isNullOrEmpty() && cleanSource != "autosave") {
                    "autosave_$cleanSource"
                } else {
                    "autosave_default"
                }
            }

            if (bgBitmap != null) {
                saveBitmap(bgBitmap, File(imagesDir, "background.png"))
            } else {
                // Background was not modified. Preserve existing background.png if available from source or target project.
                val lookupName = if (!sourceProjectName.isNullOrEmpty()) sourceProjectName else targetProjectName
                val existingBg = findExistingBackgroundFile(context, lookupName, subFolder)
                if (existingBg != null && existingBg.exists()) {
                    existingBg.copyTo(File(imagesDir, "background.png"), overwrite = true)
                }
            }

            if (thumbnail != null) {
                saveBitmap(thumbnail, File(tempDir, "thumbnail.png"))
            }

            val layerModels = mutableListOf<LayerModel>()

            for ((index, layer) in layers.withIndex()) {
                if (layer is TextLayer) {
                    // Save Bitmaps
                    var texPath: String? = null
                    if (layer.textureBitmap != null) {
                        val name = "tex_$index.png"
                        saveBitmap(layer.textureBitmap!!, File(imagesDir, name))
                        texPath = "images/$name"
                    }

                    var erasePath: String? = null
                    val textEraseMask = layer.eraseMask
                    if (textEraseMask != null && !textEraseMask.isRecycled) {
                        val name = "erase_$index.png"
                        try {
                            saveBitmap(textEraseMask, File(imagesDir, name))
                            erasePath = "images/$name"
                        } catch (e: Throwable) {
                            e.printStackTrace()
                        }
                    }

                    val erasePathModels = layer.erasePaths.map { ep ->
                        ErasePathModel(
                            points = ep.points.map { ErasePointModel(it.x, it.y) },
                            size = ep.size,
                            opacity = ep.opacity,
                            hardness = ep.hardness
                        )
                    }

                    // Extract Spans
                    val spanModels = mutableListOf<SpanModel>()
                    val spanStr = layer.text
                    val styles = spanStr.getSpans(0, spanStr.length, StyleSpan::class.java)
                    for (s in styles) {
                        val type = when(s.style) {
                            android.graphics.Typeface.BOLD -> "BOLD"
                            android.graphics.Typeface.ITALIC -> "ITALIC"
                            android.graphics.Typeface.BOLD_ITALIC -> "BOLD_ITALIC"
                            else -> "NORMAL"
                        }
                        spanModels.add(SpanModel(type, spanStr.getSpanStart(s), spanStr.getSpanEnd(s)))
                    }
                    val underlines = spanStr.getSpans(0, spanStr.length, UnderlineSpan::class.java)
                    for (u in underlines) {
                        spanModels.add(SpanModel("UNDERLINE", spanStr.getSpanStart(u), spanStr.getSpanEnd(u)))
                    }
                    val strikes = spanStr.getSpans(0, spanStr.length, StrikethroughSpan::class.java)
                    for (s in strikes) {
                        spanModels.add(SpanModel("STRIKETHROUGH", spanStr.getSpanStart(s), spanStr.getSpanEnd(s)))
                    }
                    val foregroundColors = spanStr.getSpans(0, spanStr.length, android.text.style.ForegroundColorSpan::class.java)
                    for (fc in foregroundColors) {
                        val hexColor = String.format("#%08X", fc.foregroundColor)
                        spanModels.add(SpanModel("COLOR", spanStr.getSpanStart(fc), spanStr.getSpanEnd(fc), hexColor))
                    }
                    val backgroundColors = spanStr.getSpans(0, spanStr.length, android.text.style.BackgroundColorSpan::class.java)
                    for (bc in backgroundColors) {
                        val hexColor = String.format("#%08X", bc.backgroundColor)
                        spanModels.add(SpanModel("HIGHLIGHT", spanStr.getSpanStart(bc), spanStr.getSpanEnd(bc), hexColor))
                    }
                    val customFonts = spanStr.getSpans(0, spanStr.length, CustomTypefaceSpan::class.java)
                    for (cf in customFonts) {
                        spanModels.add(SpanModel("FONT", spanStr.getSpanStart(cf), spanStr.getSpanEnd(cf), cf.fontPath))
                    }
                    val absoluteSizes = spanStr.getSpans(0, spanStr.length, android.text.style.AbsoluteSizeSpan::class.java)
                    for (asize in absoluteSizes) {
                        spanModels.add(SpanModel("SIZE", spanStr.getSpanStart(asize), spanStr.getSpanEnd(asize), asize.size.toString()))
                    }
                    val letterSpacings = spanStr.getSpans(0, spanStr.length, LetterSpacingSpan::class.java)
                    for (ls in letterSpacings) {
                        spanModels.add(SpanModel("LETTER_SPACING", spanStr.getSpanStart(ls), spanStr.getSpanEnd(ls), ls.spacing.toString()))
                    }
                    val positionShifts = spanStr.getSpans(0, spanStr.length, PositionShiftSpan::class.java)
                    for (ps in positionShifts) {
                        spanModels.add(SpanModel("POSITION_SHIFT", spanStr.getSpanStart(ps), spanStr.getSpanEnd(ps), "${ps.shiftX},${ps.shiftY}"))
                    }
                    val strokeSpans = spanStr.getSpans(0, spanStr.length, StrokeSpan::class.java)
                    for (ss in strokeSpans) {
                        val hexColor = String.format("#%08X", ss.strokeColor)
                        spanModels.add(SpanModel("STROKE", spanStr.getSpanStart(ss), spanStr.getSpanEnd(ss), "$hexColor,${ss.strokeWidth}"))
                    }

                    layerModels.add(LayerModel(
                        type = "TEXT",
                        x = layer.x, y = layer.y, rotation = layer.rotation, scaleX = layer.scaleX, scaleY = layer.scaleY,
                        isVisible = layer.isVisible, isLocked = layer.isLocked, isClipped = layer.isClipped, name = layer.name,
                        groupId = layer.groupId, groupName = layer.groupName,
                        opacity = layer.opacity, blendMode = layer.blendMode,
                        isOpacityGradient = layer.isOpacityGradient, opacityStart = layer.opacityStart, opacityEnd = layer.opacityEnd, opacityAngle = layer.opacityAngle,

                        text = layer.text.toString(),
                        spans = spanModels,
                        color = layer.color,
                        fontSize = layer.fontSize,
                        fontPath = layer.fontPath,
                        textAlign = layer.textAlign.name,
                        isJustified = layer.isJustified,
                        letterSpacing = layer.letterSpacing,
                        lineSpacing = layer.lineSpacing,
                        boxWidth = layer.boxWidth,

                        shadowColor = layer.shadowColor, shadowRadius = layer.shadowRadius, shadowDx = layer.shadowDx, shadowDy = layer.shadowDy,
                        isDropShadowIncludeStroke = layer.isDropShadowIncludeStroke,
                        isMotionShadow = layer.isMotionShadow, isMotionShadowIncludeStroke = layer.isMotionShadowIncludeStroke, isMotionShadowTwoWay = layer.isMotionShadowTwoWay, motionShadowAngle = layer.motionShadowAngle, motionShadowDistance = layer.motionShadowDistance,
                        motionShadowDx = layer.motionShadowDx, motionShadowDy = layer.motionShadowDy,
                        motionShadowThickness = layer.motionShadowThickness, motionShadowSmoothness = layer.motionShadowSmoothness, motionShadowKernelSize = layer.motionShadowKernelSize,
                        shadowThickness = layer.shadowThickness, isTextBlending = layer.isTextBlending, blendingStrength = layer.blendingStrength,
                        highlightCornerRadius = layer.highlightCornerRadius,
                        highlightPaddingTop = layer.highlightPaddingTop,
                        highlightPaddingRight = layer.highlightPaddingRight,
                        highlightPaddingBottom = layer.highlightPaddingBottom,
                        highlightPaddingLeft = layer.highlightPaddingLeft,

                        isGradient = layer.isGradient, gradientStartColor = layer.gradientStartColor, gradientEndColor = layer.gradientEndColor, gradientAngle = layer.gradientAngle,
                        hasMiddleColor = layer.hasMiddleColor, gradientMiddleColor = layer.gradientMiddleColor,
                        gradientStartPos = layer.gradientStartPos, gradientMiddlePos = layer.gradientMiddlePos, gradientEndPos = layer.gradientEndPos,
                        gradientStrength = layer.gradientStrength,
                        isGradientText = layer.isGradientText, isGradientStroke1 = layer.isGradientStroke1, isGradientStroke2 = layer.isGradientStroke2, isGradientStroke3 = layer.isGradientStroke3, isGradientShadow = layer.isGradientShadow,

                        strokeColor = layer.strokeColor, strokeWidth = layer.strokeWidth,
                        doubleStrokeColor = layer.doubleStrokeColor, doubleStrokeWidth = layer.doubleStrokeWidth,
                        tripleStrokeColor = layer.tripleStrokeColor, tripleStrokeWidth = layer.tripleStrokeWidth,
                        isRoughStroke = layer.isRoughStroke,
                        roughStrokeRoughness = layer.roughStrokeRoughness,

                        isPerspective = layer.isPerspective, perspectivePoints = layer.perspectivePoints?.toList(),
                        isWarp = layer.isWarp, warpRows = layer.mainWarpRows, warpCols = layer.mainWarpCols, warpMesh = layer.mainWarpMesh?.toList(),
                        letterWarpMeshes = layer.letterWarpMeshes.mapKeys { it.key.toString() }.mapValues { it.value.toList() },
                        letterWarpRows = layer.letterWarpRows.mapKeys { it.key.toString() },
                        letterWarpCols = layer.letterWarpCols.mapKeys { it.key.toString() },

                        texturePath = texPath, textureOffsetX = layer.textureOffsetX, textureOffsetY = layer.textureOffsetY,
                        patternName = layer.patternName,
                        patternColor = layer.patternColor,
                        patternAlpha = layer.patternAlpha,
                        patternScale = layer.patternScale,
                        patternRotation = layer.patternRotation,
                        patternParams = layer.patternParams,
                        eraseMaskPath = erasePath,
                        erasePaths = erasePathModels,
                        currentEffect = layer.currentEffect.name, secondaryEffect = layer.secondaryEffect.name, tertiaryEffect = layer.tertiaryEffect.name, effectSeed = layer.effectSeed,
                        glitchSeed = layer.glitchSeed,
                        decaySeed = layer.decaySeed,
                        woodScratchSeed = layer.woodScratchSeed,
                        chromaticColors = layer.chromaticColors.toList(),
                        blurRadius = layer.blurRadius,
                        isGradientBlur = layer.isGradientBlur,
                        blurLeft = layer.blurLeft,
                        blurRight = layer.blurRight,
                        blurAngle = layer.blurAngle,
                        longShadowLength = layer.longShadowLength, longShadowColor = layer.longShadowColor, longShadowAngle = layer.longShadowAngle,
                        motionBlurLength = layer.motionBlurLength, motionBlurAngle = layer.motionBlurAngle,
                        motionBlurKernelSize = layer.motionBlurKernelSize,
                        motionBlurOffset = layer.motionBlurOffset,
                        motionBlurVelocityX = layer.motionBlurVelocityX,
                        motionBlurVelocityY = layer.motionBlurVelocityY,
                        motionBlurWeightMode = layer.motionBlurWeightMode,
                        motionBlurShaderVersion = layer.motionBlurShaderVersion,
                        halftoneDotSize = layer.halftoneDotSize, halftoneDotColor = layer.halftoneDotColor, halftoneThreshold = layer.halftoneThreshold,
                        halftoneType = layer.halftoneType, halftoneAlpha = layer.halftoneAlpha, halftoneRange = layer.halftoneRange,
                        halftoneDensity = layer.halftoneDensity, halftoneFadingIntensity = layer.halftoneFadingIntensity, halftoneShape = layer.halftoneShape,
                        neonRadius = layer.neonRadius, neonColor = layer.neonColor,
                        neonAlpha = layer.neonAlpha,
                        neonInnerStrength = layer.neonInnerStrength,
                        neonOuterStrength = layer.neonOuterStrength,
                        neonKnockout = layer.neonKnockout,
                        neonQuality = layer.neonQuality,
                        glitchIntensity = layer.glitchIntensity,
                        glitchAmount = layer.glitchAmount,
                        glitchDistance = layer.glitchDistance,
                        glitchDirection = layer.glitchDirection,
                        pixelBlockSize = layer.pixelBlockSize,
                        chromaticShift = layer.chromaticShift,
                        chromaticAngle = layer.chromaticAngle,
                        chromaticBlur = layer.chromaticBlur,
                        fieryColor = layer.fieryColor, fieryIntensity = layer.fieryIntensity,
                        wavyIntensity = layer.wavyIntensity, wavyFrequency = layer.wavyFrequency,
                        particleSize = layer.particleSize, particleSpread = layer.particleSpread, particleDissolveAngle = layer.particleDissolveAngle,
                        multiGradientColors = layer.multiGradientColors.toList(), multiGradientAngle = layer.multiGradientAngle, multiGradientPositions = layer.multiGradientPositions?.toList(),
                        radialBlurInnerRadius = layer.radialBlurInnerRadius, radialBlurMotionStrength = layer.radialBlurMotionStrength,
                        radialBlurCenterX = layer.radialBlurCenterX, radialBlurCenterY = layer.radialBlurCenterY,
                        decayIntensity = layer.decayIntensity, decayFadingLevel = layer.decayFadingLevel,
                        woodScratchIntensity = layer.woodScratchIntensity,
                        woodScratchColor = layer.woodScratchColor,

                        // Twist
                        twistAngle = layer.twistAngle,
                        twistOffsetX = layer.twistOffsetX,
                        twistOffsetY = layer.twistOffsetY,
                        twistRadius = layer.twistRadius,

                        // Bulge & Pinch
                        bulgeCenterX = layer.bulgeCenterX,
                        bulgeCenterY = layer.bulgeCenterY,
                        bulgeRadius = layer.bulgeRadius,
                        bulgeStrength = layer.bulgeStrength,

                        // Reflection
                        reflectionAlphaStart = layer.reflectionAlphaStart,
                        reflectionAlphaEnd = layer.reflectionAlphaEnd,
                        reflectionAmplitudeStart = layer.reflectionAmplitudeStart,
                        reflectionAmplitudeEnd = layer.reflectionAmplitudeEnd,
                        reflectionBoundary = layer.reflectionBoundary,
                        reflectionMirror = layer.reflectionMirror,
                        reflectionTime = layer.reflectionTime,
                        reflectionWavelengthStart = layer.reflectionWavelengthStart,
                        reflectionWavelengthEnd = layer.reflectionWavelengthEnd,
                        reflectionBlur = layer.reflectionBlur,

                        // Zoom Blur
                        zoomBlurCenterX = layer.zoomBlurCenterX,
                        zoomBlurCenterY = layer.zoomBlurCenterY,
                        zoomBlurInnerRadius = layer.zoomBlurInnerRadius,
                        zoomBlurRadius = layer.zoomBlurRadius,
                        zoomBlurStrength = layer.zoomBlurStrength,

                        // Speed Line
                        speedLineType = layer.speedLineType,
                        speedLineWidth = layer.speedLineWidth,
                        speedLineHeight = layer.speedLineHeight,
                        speedLineCount = layer.speedLineCount,
                        speedLineThickness = layer.speedLineThickness,
                        speedLineLength = layer.speedLineLength,
                        speedLineAdditional = layer.speedLineAdditional,
                        speedLineColor = layer.speedLineColor,
                        speedLineAngle = layer.speedLineAngle,

                        // Text Tail
                        tailLength = layer.tailLength,
                        tailWavyIntensity = layer.tailWavyIntensity,
                        tailAngle = layer.tailAngle,
                        tailArrowPoint = layer.tailArrowPoint,
                        tailOffsetX = layer.tailOffsetX,
                        tailOffsetY = layer.tailOffsetY,
                        tailThickness = layer.tailThickness,
                        bevelDepth = layer.bevelDepth,
                        bevelAngle = layer.bevelAngle,
                        bevelHighlightAlpha = layer.bevelHighlightAlpha,
                        bevelShadowAlpha = layer.bevelShadowAlpha,
                        bevelSoftness = layer.bevelSoftness,
                        extrudeDepth = layer.extrudeDepth,
                        extrudeAngle = layer.extrudeAngle,
                        extrudeColor = layer.extrudeColor,
                        extrudeOutlineColor = layer.extrudeOutlineColor,
                        extrudeOutlineWidth = layer.extrudeOutlineWidth,
                        inkBleedIntensity = layer.inkBleedIntensity,
                        inkBleedRoughness = layer.inkBleedRoughness,
                        inkBleedSeed = layer.inkBleedSeed,
                        tailSeed = layer.tailSeed,

                        isOval = layer.isOval,
                        fixedHeight = layer.fixedHeight,
                        isGlobalGradient = layer.isGlobalGradient,
                        globalP1X = layer.globalP1.x, globalP1Y = layer.globalP1.y,
                        globalP2X = layer.globalP2.x, globalP2Y = layer.globalP2.y,
                        caseType = layer.caseType,
                        transformTypes = layer.transformTypes,
                        transformSizeMultiplier = layer.transformSizeMultiplier,
                        transformAngleMultiplier = layer.transformAngleMultiplier,
                        transformDotsMultiplier = layer.transformDotsMultiplier,
                        flagIntensity = layer.flagIntensity
                    ).apply {
                        noiseEffect = NoiseEffectModel.fromLayer(layer)
                        textWeight = layer.textWeight
                        isHalftoneSecondColor = layer.isHalftoneSecondColor
                        halftoneSecondColor = layer.halftoneSecondColor
                        halftoneGradientAngle = layer.halftoneGradientAngle
                        isHalftoneInnerContinuous = layer.isHalftoneInnerContinuous
                        halftoneOffsetX = layer.halftoneOffsetX
                        halftoneOffsetY = layer.halftoneOffsetY
                        chromaticShaderVersion = layer.chromaticShaderVersion
                    })

                } else if (layer is com.astral.typer.models.ShapeLayer) {
                    var texPath: String? = null
                    if (layer.textureBitmap != null) {
                        val name = "shape_tex_$index.png"
                        saveBitmap(layer.textureBitmap!!, File(imagesDir, name))
                        texPath = "images/$name"
                    }
                    var erasePath: String? = null
                    val shapeEraseMask = layer.eraseMask
                    if (shapeEraseMask != null && !shapeEraseMask.isRecycled) {
                        val name = "shape_erase_$index.png"
                        try {
                            saveBitmap(shapeEraseMask, File(imagesDir, name))
                            erasePath = "images/$name"
                        } catch (e: Throwable) {
                            e.printStackTrace()
                        }
                    }
                    val erasePathModels = layer.erasePaths.map { ep ->
                        ErasePathModel(
                            points = ep.points.map { ErasePointModel(it.x, it.y) },
                            size = ep.size,
                            opacity = ep.opacity,
                            hardness = ep.hardness
                        )
                    }
                    layerModels.add(LayerModel(
                        type = "SHAPE",
                        x = layer.x, y = layer.y, rotation = layer.rotation, scaleX = layer.scaleX, scaleY = layer.scaleY,
                        isVisible = layer.isVisible, isLocked = layer.isLocked, isClipped = layer.isClipped, name = layer.name,
                        groupId = layer.groupId, groupName = layer.groupName,
                        opacity = layer.opacity, blendMode = layer.blendMode,
                        isOpacityGradient = layer.isOpacityGradient, opacityStart = layer.opacityStart, opacityEnd = layer.opacityEnd, opacityAngle = layer.opacityAngle,
                        shapeName = layer.shapeName, color = layer.color,
                        shadowColor = layer.shadowColor, shadowRadius = layer.shadowRadius, shadowDx = layer.shadowDx, shadowDy = layer.shadowDy,
                        isDropShadowIncludeStroke = layer.isDropShadowIncludeStroke,
                        isMotionShadow = layer.isMotionShadow, isMotionShadowIncludeStroke = layer.isMotionShadowIncludeStroke, isMotionShadowTwoWay = layer.isMotionShadowTwoWay, motionShadowAngle = layer.motionShadowAngle, motionShadowDistance = layer.motionShadowDistance,
                        motionShadowThickness = layer.motionShadowThickness, motionShadowSmoothness = layer.motionShadowSmoothness, motionShadowKernelSize = layer.motionShadowKernelSize,
                        shadowThickness = layer.shadowThickness,
                        isGradient = layer.isGradient, gradientStartColor = layer.gradientStartColor, gradientEndColor = layer.gradientEndColor, gradientAngle = layer.gradientAngle,
                        hasMiddleColor = layer.hasMiddleColor, gradientMiddleColor = layer.gradientMiddleColor,
                        gradientStartPos = layer.gradientStartPos, gradientMiddlePos = layer.gradientMiddlePos, gradientEndPos = layer.gradientEndPos,
                        gradientStrength = layer.gradientStrength,
                        isGradientText = layer.isGradientText, isGradientStroke1 = layer.isGradientStroke1, isGradientStroke2 = layer.isGradientStroke2, isGradientStroke3 = layer.isGradientStroke3, isGradientShadow = layer.isGradientShadow,
                        strokeColor = layer.strokeColor, strokeWidth = layer.strokeWidth,
                        doubleStrokeColor = layer.doubleStrokeColor, doubleStrokeWidth = layer.doubleStrokeWidth,
                        tripleStrokeColor = layer.tripleStrokeColor, tripleStrokeWidth = layer.tripleStrokeWidth,
                        isRoughStroke = layer.isRoughStroke,
                        roughStrokeRoughness = layer.roughStrokeRoughness,
                        isPerspective = layer.isPerspective, perspectivePoints = layer.perspectivePoints?.toList(),
                        isWarp = layer.isWarp, warpRows = layer.warpRows, warpCols = layer.warpCols, warpMesh = layer.warpMesh?.toList(),
                        texturePath = texPath, textureOffsetX = layer.textureOffsetX, textureOffsetY = layer.textureOffsetY,
                        patternName = layer.patternName, patternColor = layer.patternColor, patternAlpha = layer.patternAlpha, patternScale = layer.patternScale, patternRotation = layer.patternRotation, patternParams = layer.patternParams,
                        eraseMaskPath = erasePath,
                        erasePaths = erasePathModels,
                        currentEffect = layer.currentEffect.name, secondaryEffect = layer.secondaryEffect.name, tertiaryEffect = layer.tertiaryEffect.name, effectSeed = layer.effectSeed,
                        glitchSeed = layer.glitchSeed,
                        decaySeed = layer.decaySeed,
                        woodScratchSeed = layer.woodScratchSeed,
                        chromaticColors = layer.chromaticColors.toList(), blurRadius = layer.blurRadius,
                        isGradientBlur = layer.isGradientBlur, blurLeft = layer.blurLeft, blurRight = layer.blurRight, blurAngle = layer.blurAngle,
                        longShadowLength = layer.longShadowLength, longShadowColor = layer.longShadowColor, longShadowAngle = layer.longShadowAngle,
                        motionBlurLength = layer.motionBlurLength, motionBlurAngle = layer.motionBlurAngle,
                        halftoneDotSize = layer.halftoneDotSize, halftoneDotColor = layer.halftoneDotColor, halftoneThreshold = layer.halftoneThreshold,
                        halftoneType = layer.halftoneType, halftoneAlpha = layer.halftoneAlpha, halftoneRange = layer.halftoneRange,
                        halftoneDensity = layer.halftoneDensity, halftoneFadingIntensity = layer.halftoneFadingIntensity, halftoneShape = layer.halftoneShape,
                        neonRadius = layer.neonRadius, neonColor = layer.neonColor,
                        neonAlpha = layer.neonAlpha,
                        neonInnerStrength = layer.neonInnerStrength,
                        neonOuterStrength = layer.neonOuterStrength,
                        neonKnockout = layer.neonKnockout,
                        neonQuality = layer.neonQuality,
                        glitchIntensity = layer.glitchIntensity,
                        glitchAmount = layer.glitchAmount,
                        glitchDistance = layer.glitchDistance,
                        glitchDirection = layer.glitchDirection,
                        pixelBlockSize = layer.pixelBlockSize, chromaticShift = layer.chromaticShift,
                        chromaticAngle = layer.chromaticAngle,
                        chromaticBlur = layer.chromaticBlur,
                        fieryColor = layer.fieryColor, fieryIntensity = layer.fieryIntensity, wavyIntensity = layer.wavyIntensity, wavyFrequency = layer.wavyFrequency,
                        particleSize = layer.particleSize, particleSpread = layer.particleSpread, particleDissolveAngle = layer.particleDissolveAngle,
                        multiGradientColors = layer.multiGradientColors.toList(), multiGradientAngle = layer.multiGradientAngle, multiGradientPositions = layer.multiGradientPositions?.toList(),
                        radialBlurInnerRadius = layer.radialBlurInnerRadius, radialBlurMotionStrength = layer.radialBlurMotionStrength,
                        radialBlurCenterX = layer.radialBlurCenterX, radialBlurCenterY = layer.radialBlurCenterY,
                        decayIntensity = layer.decayIntensity, decayFadingLevel = layer.decayFadingLevel,
                        woodScratchIntensity = layer.woodScratchIntensity,
                        woodScratchColor = layer.woodScratchColor,

                        // Twist
                        twistAngle = layer.twistAngle,
                        twistOffsetX = layer.twistOffsetX,
                        twistOffsetY = layer.twistOffsetY,
                        twistRadius = layer.twistRadius,

                        // Bulge & Pinch
                        bulgeCenterX = layer.bulgeCenterX,
                        bulgeCenterY = layer.bulgeCenterY,
                        bulgeRadius = layer.bulgeRadius,
                        bulgeStrength = layer.bulgeStrength,

                        // Reflection
                        reflectionAlphaStart = layer.reflectionAlphaStart,
                        reflectionAlphaEnd = layer.reflectionAlphaEnd,
                        reflectionAmplitudeStart = layer.reflectionAmplitudeStart,
                        reflectionAmplitudeEnd = layer.reflectionAmplitudeEnd,
                        reflectionBoundary = layer.reflectionBoundary,
                        reflectionMirror = layer.reflectionMirror,
                        reflectionTime = layer.reflectionTime,
                        reflectionWavelengthStart = layer.reflectionWavelengthStart,
                        reflectionWavelengthEnd = layer.reflectionWavelengthEnd,
                        reflectionBlur = layer.reflectionBlur,

                        // Zoom Blur
                        zoomBlurCenterX = layer.zoomBlurCenterX,
                        zoomBlurCenterY = layer.zoomBlurCenterY,
                        zoomBlurInnerRadius = layer.zoomBlurInnerRadius,
                        zoomBlurRadius = layer.zoomBlurRadius,
                        zoomBlurStrength = layer.zoomBlurStrength,

                        // Speed Line
                        speedLineType = layer.speedLineType,
                        speedLineWidth = layer.speedLineWidth,
                        speedLineHeight = layer.speedLineHeight,
                        speedLineCount = layer.speedLineCount,
                        speedLineThickness = layer.speedLineThickness,
                        speedLineLength = layer.speedLineLength,
                        speedLineAdditional = layer.speedLineAdditional,
                        speedLineColor = layer.speedLineColor,
                        speedLineAngle = layer.speedLineAngle,

                        // Text Tail
                        tailLength = layer.tailLength,
                        tailWavyIntensity = layer.tailWavyIntensity,
                        tailAngle = layer.tailAngle,
                        tailArrowPoint = layer.tailArrowPoint,
                        tailOffsetX = layer.tailOffsetX,
                        tailOffsetY = layer.tailOffsetY,
                        tailThickness = layer.tailThickness,
                        bevelDepth = layer.bevelDepth,
                        bevelAngle = layer.bevelAngle,
                        bevelHighlightAlpha = layer.bevelHighlightAlpha,
                        bevelShadowAlpha = layer.bevelShadowAlpha,
                        bevelSoftness = layer.bevelSoftness,
                        extrudeDepth = layer.extrudeDepth,
                        extrudeAngle = layer.extrudeAngle,
                        extrudeColor = layer.extrudeColor,
                        extrudeOutlineColor = layer.extrudeOutlineColor,
                        extrudeOutlineWidth = layer.extrudeOutlineWidth,
                        inkBleedIntensity = layer.inkBleedIntensity,
                        inkBleedRoughness = layer.inkBleedRoughness,
                        inkBleedSeed = layer.inkBleedSeed,
                        tailSeed = layer.tailSeed,

                        motionBlurKernelSize = layer.motionBlurKernelSize,
                        motionBlurOffset = layer.motionBlurOffset,
                        motionBlurVelocityX = layer.motionBlurVelocityX,
                        motionBlurVelocityY = layer.motionBlurVelocityY,
                        motionBlurWeightMode = layer.motionBlurWeightMode,
                        motionBlurShaderVersion = layer.motionBlurShaderVersion,
                        isGlobalGradient = layer.isGlobalGradient, globalP1X = layer.globalP1.x, globalP1Y = layer.globalP1.y, globalP2X = layer.globalP2.x, globalP2Y = layer.globalP2.y
                    ).apply {
                        noiseEffect = NoiseEffectModel.fromLayer(layer)
                        isHalftoneSecondColor = layer.isHalftoneSecondColor
                        halftoneSecondColor = layer.halftoneSecondColor
                        halftoneGradientAngle = layer.halftoneGradientAngle
                        isHalftoneInnerContinuous = layer.isHalftoneInnerContinuous
                        halftoneOffsetX = layer.halftoneOffsetX
                        halftoneOffsetY = layer.halftoneOffsetY
                        chromaticShaderVersion = layer.chromaticShaderVersion
                    })
                } else if (layer is ImageLayer) {
                    val imgName = "layer_$index.png"
                    saveBitmap(layer.bitmap, File(imagesDir, imgName))

                    var erasePath: String? = null
                    val imageEraseMask = layer.eraseMask
                    if (imageEraseMask != null && !imageEraseMask.isRecycled) {
                        val name = "image_erase_$index.png"
                        try {
                            saveBitmap(imageEraseMask, File(imagesDir, name))
                            erasePath = "images/$name"
                        } catch (e: Throwable) {
                            e.printStackTrace()
                        }
                    }
                    val erasePathModels = layer.erasePaths.map { ep ->
                        ErasePathModel(
                            points = ep.points.map { ErasePointModel(it.x, it.y) },
                            size = ep.size,
                            opacity = ep.opacity,
                            hardness = ep.hardness
                        )
                    }

                    layerModels.add(LayerModel(
                        type = "IMAGE",
                        x = layer.x, y = layer.y, rotation = layer.rotation, scaleX = layer.scaleX, scaleY = layer.scaleY,
                        isVisible = layer.isVisible, isLocked = layer.isLocked, isClipped = layer.isClipped, name = layer.name,
                        groupId = layer.groupId, groupName = layer.groupName,
                        opacity = layer.opacity, blendMode = layer.blendMode,
                        isOpacityGradient = layer.isOpacityGradient, opacityStart = layer.opacityStart, opacityEnd = layer.opacityEnd, opacityAngle = layer.opacityAngle,
                        imagePath = "images/$imgName",
                        isPerspective = layer.isPerspective, perspectivePoints = layer.perspectivePoints?.toList(),
                        isWarp = layer.isWarp, warpRows = layer.warpRows, warpCols = layer.warpCols, warpMesh = layer.warpMesh?.toList(),
                        eraseMaskPath = erasePath,
                        erasePaths = erasePathModels,
                        decayIntensity = layer.decayIntensity, decayFadingLevel = layer.decayFadingLevel
                    ))
                } else if (layer is com.astral.typer.models.BrushLayer) {
                    val brushImgName = "brush_$index.png"
                    saveBitmap(layer.bitmap, File(imagesDir, brushImgName))

                    var erasePath: String? = null
                    val brushEraseMask = layer.eraseMask
                    if (brushEraseMask != null && !brushEraseMask.isRecycled) {
                        val name = "brush_erase_$index.png"
                        try {
                            saveBitmap(brushEraseMask, File(imagesDir, name))
                            erasePath = "images/$name"
                        } catch (e: Throwable) {
                            e.printStackTrace()
                        }
                    }
                    val erasePathModels = layer.erasePaths.map { ep ->
                        ErasePathModel(
                            points = ep.points.map { ErasePointModel(it.x, it.y) },
                            size = ep.size,
                            opacity = ep.opacity,
                            hardness = ep.hardness
                        )
                    }

                    layerModels.add(LayerModel(
                        type = "BRUSH",
                        x = layer.x, y = layer.y, rotation = layer.rotation, scaleX = layer.scaleX, scaleY = layer.scaleY,
                        isVisible = layer.isVisible, isLocked = layer.isLocked, isClipped = layer.isClipped, name = layer.name,
                        groupId = layer.groupId, groupName = layer.groupName,
                        opacity = layer.opacity, blendMode = layer.blendMode,
                        isOpacityGradient = layer.isOpacityGradient, opacityStart = layer.opacityStart, opacityEnd = layer.opacityEnd, opacityAngle = layer.opacityAngle,
                        brushPath = "images/$brushImgName",
                        brushName = layer.brushName,
                        brushColor = layer.brushColor,
                        brushSize = layer.brushSize,
                        brushHardness = layer.brushHardness,
                        brushOpacity = layer.brushOpacity,
                        brushDabsPerActualRadius = layer.brushDabsPerActualRadius,
                        brushDabsPerBasicRadius = layer.brushDabsPerBasicRadius,
                        brushDabsPerSecond = layer.brushDabsPerSecond,
                        brushOffsetByRandom = layer.brushOffsetByRandom,
                        brushRadiusByRandom = layer.brushRadiusByRandom,
                        brushEllipticalDabRatio = layer.brushEllipticalDabRatio,
                        brushEllipticalDabAngle = layer.brushEllipticalDabAngle,
                        brushSmudge = layer.brushSmudge,
                        brushSmudgeLength = layer.brushSmudgeLength,
                        brushSlowTracking = layer.brushSlowTracking,
                        brushCorrection = layer.brushCorrection,
                        eraseMaskPath = erasePath,
                        erasePaths = erasePathModels,
                        isGradient = layer.isGradient,
                        gradientStartColor = layer.gradientStartColor,
                        gradientEndColor = layer.gradientEndColor,
                        gradientAngle = layer.gradientAngle,
                        hasMiddleColor = layer.hasMiddleColor,
                        gradientMiddleColor = layer.gradientMiddleColor,
                        gradientStartPos = layer.gradientStartPos,
                        gradientMiddlePos = layer.gradientMiddlePos,
                        gradientEndPos = layer.gradientEndPos,
                        gradientStrength = layer.gradientStrength,
                        isGradientText = layer.isGradientText,
                        isGradientStroke1 = layer.isGradientStroke1,
                        isGradientStroke2 = layer.isGradientStroke2,
                        isGradientStroke3 = layer.isGradientStroke3,
                        isGradientShadow = layer.isGradientShadow,
                        strokeColor = layer.strokeColor,
                        strokeWidth = layer.strokeWidth,
                        doubleStrokeColor = layer.doubleStrokeColor,
                        doubleStrokeWidth = layer.doubleStrokeWidth,
                        tripleStrokeColor = layer.tripleStrokeColor,
                        tripleStrokeWidth = layer.tripleStrokeWidth,
                        isRoughStroke = layer.isRoughStroke,
                        roughStrokeRoughness = layer.roughStrokeRoughness,
                        shadowColor = layer.shadowColor,
                        shadowRadius = layer.shadowRadius,
                        shadowDx = layer.shadowDx,
                        shadowDy = layer.shadowDy,
                        isDropShadowIncludeStroke = layer.isDropShadowIncludeStroke,
                        isMotionShadow = layer.isMotionShadow,
                        isMotionShadowIncludeStroke = layer.isMotionShadowIncludeStroke,
                        isMotionShadowTwoWay = layer.isMotionShadowTwoWay,
                        motionShadowAngle = layer.motionShadowAngle,
                        motionShadowDistance = layer.motionShadowDistance,
                        motionShadowDx = layer.motionShadowDx,
                        motionShadowDy = layer.motionShadowDy,
                        motionShadowThickness = layer.motionShadowThickness,
                        motionShadowSmoothness = layer.motionShadowSmoothness,
                        motionShadowKernelSize = layer.motionShadowKernelSize,
                        shadowThickness = layer.shadowThickness
                    ))
                }
            }

            val projectData = ProjectData(width, height, canvasColor, layerModels)
            File(tempDir, "project.json").writeText(gson.toJson(projectData))

            return finalizeSave(context, tempDir, targetProjectName, subFolder)

        } catch (e: Exception) {
            e.printStackTrace()
            return false
        } finally {
            try {
                if (tempDir.exists()) tempDir.deleteRecursively()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private fun findExistingBackgroundFile(context: Context, cleanName: String, subFolder: String?): File? {
        val publicFolder = getPublicProjectFile(cleanName, subFolder)
        val publicBg = File(publicFolder, "images/background.png")
        if (publicBg.exists()) return publicBg

        val privateFolder = getPrivateProjectFile(context, cleanName, subFolder)
        val privateBg = File(privateFolder, "images/background.png")
        if (privateBg.exists()) return privateBg

        // If lookup failed and cleanName is an autosave, check original project or existing autosave
        if (cleanName.startsWith("autosave_")) {
            val origName = cleanName.substringAfter("autosave_")
            if (origName.isNotEmpty()) {
                val origPublic = getPublicProjectFile(origName, subFolder)
                val origPublicBg = File(origPublic, "images/background.png")
                if (origPublicBg.exists()) return origPublicBg

                val origPrivate = getPrivateProjectFile(context, origName, subFolder)
                val origPrivateBg = File(origPrivate, "images/background.png")
                if (origPrivateBg.exists()) return origPrivateBg
            }

            val recentAutosaves = getRecentProjects(context).filter { it.name.startsWith("autosave_") }
                .sortedByDescending { it.lastModified() }
            for (autosaveFolder in recentAutosaves) {
                val bgFile = File(autosaveFolder, "images/background.png")
                if (bgFile.exists()) return bgFile
            }
        }

        return null
    }

    private fun finalizeSave(context: Context, tempDir: File, projectName: String, subFolder: String? = null): Boolean {
        var cleanName = projectName.trim()

        // Invalidate Thumbnail Cache for this project
        try {
            val cacheDir = File(context.cacheDir, "thumbnails")
            val cachePrefix = "$cleanName.atd_"
            cacheDir.listFiles()?.forEach { f ->
                if (f.name.startsWith(cachePrefix)) {
                    f.delete()
                }
            }
            val legacyCacheFile = File(cacheDir, "$cleanName.atd.png")
            if (legacyCacheFile.exists()) legacyCacheFile.delete()
        } catch (e: Exception) { e.printStackTrace() }

        var success = false

        // Try public root first
        var targetFolder = getPublicProjectFile(cleanName, subFolder)
        try {
            if (targetFolder.exists()) {
                deleteProjectFolder(context, targetFolder)
            }
            if (targetFolder.mkdirs() || targetFolder.exists()) {
                tempDir.copyRecursively(targetFolder, overwrite = true)
                success = true
            }
        } catch (e: Exception) {
            e.printStackTrace()
            success = false
            try {
                if (targetFolder.exists()) {
                    targetFolder.deleteRecursively()
                }
            } catch (ex: Exception) {
                ex.printStackTrace()
            }
        }

        if (!success) {
            // Fallback to private folder
            targetFolder = getPrivateProjectFile(context, cleanName, subFolder)
            try {
                if (targetFolder.exists()) {
                    deleteProjectFolder(context, targetFolder)
                }
                if (targetFolder.mkdirs() || targetFolder.exists()) {
                    tempDir.copyRecursively(targetFolder, overwrite = true)
                    success = true
                }
            } catch (e: Exception) {
                e.printStackTrace()
                success = false
                try {
                    if (targetFolder.exists()) {
                        targetFolder.deleteRecursively()
                    }
                } catch (ex: Exception) {
                    ex.printStackTrace()
                }
            }
        }

        return success
    }

    fun loadProject(context: Context, file: File): LoadResult {
        var resolvedFile = file
        if (file.isDirectory && !File(file, "project.json").exists()) {
            val roots = mutableListOf<File>()
            val publicRoot = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "AstralTyper/Project")
            roots.add(publicRoot)
            val rootPath = File(Environment.getExternalStorageDirectory(), "AstralTyper/Project")
            roots.add(rootPath)
            val privateRoot = context.getExternalFilesDir("Projects")
            if (privateRoot != null) {
                roots.add(privateRoot)
            }
            roots.add(File(context.filesDir, "Projects"))
            val uniqueRoots = roots.distinctBy { it.absolutePath }

            var relativePath: String? = null
            for (root in uniqueRoots.sortedByDescending { it.absolutePath.length }) {
                if (file.absolutePath.startsWith(root.absolutePath)) {
                    relativePath = file.absolutePath.substring(root.absolutePath.length)
                    break
                }
            }

            if (relativePath != null) {
                for (root in uniqueRoots) {
                    val candidate = File(root, relativePath)
                    if (File(candidate, "project.json").exists()) {
                        resolvedFile = candidate
                        break
                    }
                }
            }
        }

        val finalFile = resolvedFile
        if (finalFile.isDirectory) {
            val jsonFile = File(finalFile, "project.json")
            if (!jsonFile.exists()) return LoadResult.Error("project.json missing")

            val projectData = gson.fromJson(jsonFile.readText(), ProjectData::class.java)
            val imageMap = mutableMapOf<String, Bitmap>()

            File(finalFile, "images").listFiles()?.forEach {
                try {
                    val bmp = BitmapFactory.decodeFile(it.absolutePath)
                    if (bmp != null) imageMap["images/${it.name}"] = bmp
                } catch (e: Exception) { }
            }

            val finalData = projectData.copy(layers = projectData.layers.map { model ->
                model
            })

            return checkMissingFontsAndReturn(context, finalData, imageMap)
        }

        val tempDir = File(context.cacheDir, "temp_load")
        if (tempDir.exists()) tempDir.deleteRecursively()
        tempDir.mkdirs()

        if (!unzip(file, tempDir)) return LoadResult.Error("Failed to unzip project file")

        val jsonFile = File(tempDir, "project.json")
        if (!jsonFile.exists()) return LoadResult.Error("project.json missing")

        val projectData = gson.fromJson(jsonFile.readText(), ProjectData::class.java)
        val imageMap = mutableMapOf<String, Bitmap>()

        File(tempDir, "images").listFiles()?.forEach {
            try {
                val bmp = BitmapFactory.decodeFile(it.absolutePath)
                if (bmp != null) imageMap["images/${it.name}"] = bmp
            } catch (e: Exception) { }
        }

        val finalData = projectData.copy(layers = projectData.layers.map { model ->
            model
        })

        return checkMissingFontsAndReturn(context, finalData, imageMap)
    }

    private fun checkMissingFontsAndReturn(context: Context, finalData: ProjectData, imageMap: Map<String, Bitmap>): LoadResult {
        val availableFonts = FontManager.getStandardFonts(context) + FontManager.getCustomFonts(context)
        val missingFonts = mutableListOf<String>()

        for (layer in finalData.layers) {
            if (layer.type == "TEXT" && !layer.fontPath.isNullOrEmpty()) {
                val found = FontManager.findMatchingFont(availableFonts, layer.fontPath)
                if (found == null) {
                    val fontName = layer.fontPath.substringAfterLast("/").substringAfterLast(":").substringBeforeLast(".")
                    if (!missingFonts.contains("• $fontName")) {
                        missingFonts.add("• $fontName")
                    }
                }
            }
        }
        return if (missingFonts.isNotEmpty()) {
            LoadResult.MissingAssets(finalData, imageMap, missingFonts)
        } else {
            LoadResult.Success(finalData, imageMap)
        }
    }

    fun loadFolderThumbnail(context: Context, folder: File): Bitmap? {
        val cacheKey = thumbnailCacheKey(folder, "folder")
        thumbnailLruCache.get(cacheKey)?.let { cached ->
            if (!cached.isRecycled) return cached
        }

        val projects = folder.listFiles { f -> f.extension == "atd" || (f.isDirectory && isProjectDirectory(context, f)) }?.sortedByDescending { it.lastModified() }?.take(3) ?: return null
        if (projects.isEmpty()) return null

        val size = 300
        val result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(result)

        val itemSize = (size * 0.8f).toInt()
        for (i in projects.indices.reversed()) {
            val bmp = loadThumbnail(context, projects[i])
            if (bmp != null && !bmp.isRecycled) {
                val offset = (i * 20).toFloat()

                // Draw center-cropped
                val src = android.graphics.Rect()
                val dst = android.graphics.RectF(offset, offset, offset + itemSize, offset + itemSize)

                val bmpW = bmp.width
                val bmpH = bmp.height
                if (bmpW > bmpH) {
                    val left = (bmpW - bmpH) / 2
                    src.set(left, 0, left + bmpH, bmpH)
                } else {
                    val top = (bmpH - bmpW) / 2
                    src.set(0, top, bmpW, top + bmpW)
                }

                canvas.drawBitmap(bmp, src, dst, null)
            }
        }
        thumbnailLruCache.put(cacheKey, result)
        return result
    }

    fun loadThumbnail(context: Context, file: File): Bitmap? {
        val cacheKey = thumbnailCacheKey(file, "thumb")
        thumbnailLruCache.get(cacheKey)?.let { cached ->
            if (!cached.isRecycled) return cached
        }

        var resolvedFile = file
        if (file.isDirectory && !File(file, "project.json").exists()) {
            val roots = mutableListOf<File>()
            val publicRoot = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "AstralTyper/Project")
            roots.add(publicRoot)
            val rootPath = File(Environment.getExternalStorageDirectory(), "AstralTyper/Project")
            roots.add(rootPath)
            val privateRoot = context.getExternalFilesDir("Projects")
            if (privateRoot != null) {
                roots.add(privateRoot)
            }
            roots.add(File(context.filesDir, "Projects"))
            val uniqueRoots = roots.distinctBy { it.absolutePath }

            var relativePath: String? = null
            for (root in uniqueRoots.sortedByDescending { it.absolutePath.length }) {
                if (file.absolutePath.startsWith(root.absolutePath)) {
                    relativePath = file.absolutePath.substring(root.absolutePath.length)
                    break
                }
            }

            if (relativePath != null) {
                for (root in uniqueRoots) {
                    val candidate = File(root, relativePath)
                    if (File(candidate, "project.json").exists()) {
                        resolvedFile = candidate
                        break
                    }
                }
            }
        }

        val finalFile = resolvedFile
        if (finalFile.isDirectory) {
            val thumbFile = File(finalFile, "thumbnail.png")
            if (thumbFile.exists()) {
                val bmp = BitmapFactory.decodeFile(thumbFile.absolutePath)
                if (bmp != null) thumbnailLruCache.put(cacheKey, bmp)
                return bmp
            }
            return null
        }

        // First check disk cache
        val cacheDir = File(context.cacheDir, "thumbnails")
        if (!cacheDir.exists()) cacheDir.mkdirs()
        val pathHash = file.absolutePath.hashCode().toString()
        val cacheFile = File(cacheDir, "${file.name}_${pathHash}.png")

        if (cacheFile.exists()) {
            val bmp = BitmapFactory.decodeFile(cacheFile.absolutePath)
            if (bmp != null) thumbnailLruCache.put(cacheKey, bmp)
            return bmp
        }

        // Extract from Zip
        try {
            ZipFile(file).use { zip ->
                val entry = zip.getEntry("thumbnail.png") ?: zip.entries().asSequence().firstOrNull { it.name.endsWith("thumbnail.png") }
                if (entry != null) {
                    zip.getInputStream(entry).use { input ->
                        val bmp = BitmapFactory.decodeStream(input)
                        if (bmp != null) {
                            // Save to disk cache & memory LruCache
                            saveBitmap(bmp, cacheFile)
                            thumbnailLruCache.put(cacheKey, bmp)
                            return bmp
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return null
    }

    fun unzipProjectFolder(zipFile: File, targetDirectory: File): Boolean {
        return unzip(zipFile, targetDirectory)
    }

    private fun restoreErasePaths(layer: Layer, model: LayerModel) {
        if (layer is com.astral.typer.models.StylableLayer) {
            model.erasePaths?.let { list ->
                layer.erasePaths.clear()
                for (epm in list) {
                    val path = android.graphics.Path()
                    if (epm.points.isNotEmpty()) {
                        path.moveTo(epm.points[0].x, epm.points[0].y)
                        if (epm.points.size == 1) {
                            path.lineTo(epm.points[0].x + 0.01f, epm.points[0].y)
                        } else {
                            for (i in 1 until epm.points.size) {
                                path.lineTo(epm.points[i].x, epm.points[i].y)
                            }
                        }
                    }
                    layer.erasePaths.add(
                        com.astral.typer.models.ErasePathData(
                            path = path,
                            size = epm.size,
                            opacity = epm.opacity,
                            hardness = epm.hardness,
                            points = epm.points.map { com.astral.typer.models.ErasePoint(it.x, it.y) }
                        )
                    )
                }
            }
        }
    }

    // Helper to Convert Model to Layer
    fun createLayerFromModel(model: LayerModel, imageMap: Map<String, Bitmap>): Layer? {
        if (model.type == "IMAGE" && model.imagePath != null) {
            val bmp = imageMap[model.imagePath] ?: return null
            val layer = ImageLayer(bmp)

            model.isPerspective?.let { layer.isPerspective = it }
            model.perspectivePoints?.let { layer.perspectivePoints = it.toFloatArray() }
            model.isWarp?.let { layer.isWarp = it }
            model.warpRows?.let { layer.warpRows = it }
            model.warpCols?.let { layer.warpCols = it }
            model.warpMesh?.let { layer.warpMesh = it.toFloatArray() }
            model.decayIntensity?.let { layer.decayIntensity = it }
            model.decayFadingLevel?.let { layer.decayFadingLevel = it }
            model.woodScratchIntensity?.let { layer.woodScratchIntensity = it }
            model.woodScratchColor?.let { layer.woodScratchColor = it }
            model.woodScratchSeed?.let { layer.woodScratchSeed = it }
            if (model.eraseMaskPath != null) {
                layer.eraseMask = imageMap[model.eraseMaskPath]?.copy(android.graphics.Bitmap.Config.ARGB_8888, true)
            }
            restoreErasePaths(layer, model)

            model.shadowColor?.let { layer.shadowColor = it }
            model.shadowRadius?.let { layer.shadowRadius = it }
            model.shadowDx?.let { layer.shadowDx = it }
            model.shadowDy?.let { layer.shadowDy = it }
            model.isDropShadowIncludeStroke?.let { layer.isDropShadowIncludeStroke = it }

            model.isMotionShadow?.let { layer.isMotionShadow = it }
            model.isMotionShadowIncludeStroke?.let { layer.isMotionShadowIncludeStroke = it }
            model.isMotionShadowTwoWay?.let { layer.isMotionShadowTwoWay = it }
            model.motionShadowAngle?.let { layer.motionShadowAngle = it }
            model.motionShadowDistance?.let { layer.motionShadowDistance = it }
            model.motionShadowDx?.let { layer.motionShadowDx = it }
            model.motionShadowDy?.let { layer.motionShadowDy = it }
            model.motionShadowThickness?.let { layer.motionShadowThickness = it }
            model.motionShadowSmoothness?.let { layer.motionShadowSmoothness = it }
            model.motionShadowKernelSize?.let { layer.motionShadowKernelSize = it }
            model.shadowThickness?.let { layer.shadowThickness = it }

            model.isGradient?.let { layer.isGradient = it }
            model.gradientStartColor?.let { layer.gradientStartColor = it }
            model.gradientEndColor?.let { layer.gradientEndColor = it }
            model.gradientAngle?.let { layer.gradientAngle = it }
            model.hasMiddleColor?.let { layer.hasMiddleColor = it }
            model.gradientMiddleColor?.let { layer.gradientMiddleColor = it }
            model.gradientStartPos?.let { layer.gradientStartPos = it }
            model.gradientMiddlePos?.let { layer.gradientMiddlePos = it }
            model.gradientEndPos?.let { layer.gradientEndPos = it }
            model.gradientStrength?.let { layer.gradientStrength = it }
            model.isGradientText?.let { layer.isGradientText = it }
            model.isGradientStroke1?.let { layer.isGradientStroke1 = it }
            model.isGradientStroke2?.let { layer.isGradientStroke2 = it }
            model.isGradientStroke3?.let { layer.isGradientStroke3 = it }
            model.isGradientShadow?.let { layer.isGradientShadow = it }

            if (layer.isGradient && !layer.isGradientText && !layer.isGradientStroke1 && !layer.isGradientStroke2 && !layer.isGradientStroke3 && !layer.isGradientShadow) {
                layer.isGradientText = true
            }

            model.strokeColor?.let { layer.strokeColor = it }
            model.strokeWidth?.let { layer.strokeWidth = it }
            model.doubleStrokeColor?.let { layer.doubleStrokeColor = it }
            model.doubleStrokeWidth?.let { layer.doubleStrokeWidth = it }
            model.tripleStrokeColor?.let { layer.tripleStrokeColor = it }
            model.tripleStrokeWidth?.let { layer.tripleStrokeWidth = it }
            model.isRoughStroke?.let { layer.isRoughStroke = it }
            model.roughStrokeRoughness?.let { layer.roughStrokeRoughness = it }

            applyCommonProperties(layer, model)
            return layer
        } else if (model.type == "TEXT") {
            val layer = TextLayer(model.text ?: "", model.color ?: Color.BLACK)

            // Restore Spans
            if (!model.text.isNullOrEmpty() && model.spans != null) {
                 val sb = SpannableStringBuilder(model.text)
                 val availableFonts = FontManager.getStandardFonts(TyperApplication.instance!!) + FontManager.getCustomFonts(TyperApplication.instance!!)

                 for (span in model.spans) {
                     val start = span.start.coerceIn(0, sb.length)
                     val end = span.end.coerceIn(0, sb.length)
                     if (start < end) {
                         when(span.type) {
                             "BOLD" -> sb.setSpan(StyleSpan(android.graphics.Typeface.BOLD), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                             "ITALIC" -> sb.setSpan(StyleSpan(android.graphics.Typeface.ITALIC), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                             "BOLD_ITALIC" -> sb.setSpan(StyleSpan(android.graphics.Typeface.BOLD_ITALIC), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                             "UNDERLINE" -> sb.setSpan(UnderlineSpan(), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                             "STRIKETHROUGH" -> sb.setSpan(StrikethroughSpan(), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                             "COLOR" -> {
                                 span.value?.let { colorStr ->
                                     try {
                                         sb.setSpan(android.text.style.ForegroundColorSpan(Color.parseColor(colorStr)), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                                     } catch (e: Exception) {}
                                 }
                             }
                             "HIGHLIGHT" -> {
                                 span.value?.let { colorStr ->
                                     try {
                                         sb.setSpan(android.text.style.BackgroundColorSpan(Color.parseColor(colorStr)), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                                     } catch (e: Exception) {}
                                 }
                             }
                             "FONT" -> {
                                 span.value?.let { fontPath ->
                                     val found = FontManager.findMatchingFont(availableFonts, fontPath)
                                     if (found != null) {
                                         val matchedPath = if (found.isCustom) found.path else found.name
                                         sb.setSpan(CustomTypefaceSpan(found.typeface ?: android.graphics.Typeface.DEFAULT, matchedPath), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                                     }
                                 }
                             }
                             "SIZE" -> {
                                 span.value?.let { sizeStr ->
                                     try {
                                         sb.setSpan(android.text.style.AbsoluteSizeSpan(sizeStr.toInt()), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                                     } catch (e: Exception) {}
                                 }
                             }
                             "LETTER_SPACING" -> {
                                 span.value?.let { lsStr ->
                                     try {
                                         sb.setSpan(LetterSpacingSpan(lsStr.toFloat()), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                                     } catch (e: Exception) {}
                                 }
                             }
                             "POSITION_SHIFT" -> {
                                 span.value?.let { shiftVal ->
                                     try {
                                         val parts = shiftVal.split(",")
                                         if (parts.size == 2) {
                                             val sx = parts[0].toFloat()
                                             val sy = parts[1].toFloat()
                                             sb.setSpan(PositionShiftSpan(sx, sy), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                                         }
                                     } catch (e: Exception) {}
                                 }
                             }
                             "STROKE" -> {
                                 span.value?.let { strokeVal ->
                                     try {
                                         val parts = strokeVal.split(",")
                                         if (parts.isNotEmpty()) {
                                             val color = Color.parseColor(parts[0])
                                             val width = if (parts.size > 1) parts[1].toFloatOrNull() ?: 5f else 5f
                                             sb.setSpan(StrokeSpan(color, width), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                                         }
                                     } catch (e: Exception) {}
                                 }
                             }
                         }
                     }
                 }
                 layer.text = sb
                 layer.syncFlagsFromSpans()
            }

            model.caseType?.let { layer.caseType = it }
            model.transformTypes?.let { layer.transformTypes = it.toMutableSet() }
            model.transformSizeMultiplier?.let { layer.transformSizeMultiplier = it }
            model.transformAngleMultiplier?.let { layer.transformAngleMultiplier = it }
            model.transformDotsMultiplier?.let { layer.transformDotsMultiplier = it }
            model.flagIntensity?.let { layer.flagIntensity = it }
            model.fontSize?.let { layer.fontSize = it }
            layer.fontPath = model.fontPath
            val appInstance = TyperApplication.instance
            if (appInstance != null && !model.fontPath.isNullOrEmpty()) {
                val availableFonts = FontManager.getStandardFonts(appInstance) + FontManager.getCustomFonts(appInstance)
                val found = FontManager.findMatchingFont(availableFonts, model.fontPath)
                if (found != null) {
                    layer.typeface = found.typeface ?: android.graphics.Typeface.DEFAULT
                    layer.fontPath = if (found.isCustom) found.path else found.name
                } else {
                    layer.typeface = android.graphics.Typeface.DEFAULT
                }
            }
            model.textAlign?.let {
                try { layer.textAlign = Layout.Alignment.valueOf(it) } catch(e:Exception){}
            }
            model.isJustified?.let { layer.isJustified = it }
            model.letterSpacing?.let { layer.letterSpacing = it }
            model.lineSpacing?.let { layer.lineSpacing = it }
            model.textWeight?.let { layer.textWeight = it }
            layer.boxWidth = model.boxWidth

            model.shadowColor?.let { layer.shadowColor = it }
            model.shadowRadius?.let { layer.shadowRadius = it }
            model.shadowDx?.let { layer.shadowDx = it }
            model.shadowDy?.let { layer.shadowDy = it }
            model.isDropShadowIncludeStroke?.let { layer.isDropShadowIncludeStroke = it }

            model.isMotionShadow?.let { layer.isMotionShadow = it }
            model.isMotionShadowIncludeStroke?.let { layer.isMotionShadowIncludeStroke = it }
            model.isMotionShadowTwoWay?.let { layer.isMotionShadowTwoWay = it }
            model.motionShadowAngle?.let { layer.motionShadowAngle = it }
            model.motionShadowDistance?.let { layer.motionShadowDistance = it }
            model.motionShadowDx?.let { layer.motionShadowDx = it }
            model.motionShadowDy?.let { layer.motionShadowDy = it }
            model.motionShadowThickness?.let { layer.motionShadowThickness = it }
            model.motionShadowSmoothness?.let { layer.motionShadowSmoothness = it }
            model.motionShadowKernelSize?.let { layer.motionShadowKernelSize = it }
            model.shadowThickness?.let { layer.shadowThickness = it }
            model.isTextBlending?.let { layer.isTextBlending = it }
            model.blendingStrength?.let { layer.blendingStrength = it }
            model.highlightCornerRadius?.let { layer.highlightCornerRadius = it }
            model.highlightPaddingTop?.let { layer.highlightPaddingTop = it }
            model.highlightPaddingRight?.let { layer.highlightPaddingRight = it }
            model.highlightPaddingBottom?.let { layer.highlightPaddingBottom = it }
            model.highlightPaddingLeft?.let { layer.highlightPaddingLeft = it }

            model.isGradient?.let { layer.isGradient = it }
            model.gradientStartColor?.let { layer.gradientStartColor = it }
            model.gradientEndColor?.let { layer.gradientEndColor = it }
            model.gradientAngle?.let { layer.gradientAngle = it }
            model.hasMiddleColor?.let { layer.hasMiddleColor = it }
            model.gradientMiddleColor?.let { layer.gradientMiddleColor = it }
            model.gradientStartPos?.let { layer.gradientStartPos = it }
            model.gradientMiddlePos?.let { layer.gradientMiddlePos = it }
            model.gradientEndPos?.let { layer.gradientEndPos = it }
            model.gradientStrength?.let { layer.gradientStrength = it }
            model.isGradientText?.let { layer.isGradientText = it }
            model.isGradientStroke1?.let { layer.isGradientStroke1 = it }
            model.isGradientStroke2?.let { layer.isGradientStroke2 = it }
            model.isGradientStroke3?.let { layer.isGradientStroke3 = it }
            model.isGradientShadow?.let { layer.isGradientShadow = it }

            model.strokeColor?.let { layer.strokeColor = it }
            model.strokeWidth?.let { layer.strokeWidth = it }
            model.doubleStrokeColor?.let { layer.doubleStrokeColor = it }
            model.doubleStrokeWidth?.let { layer.doubleStrokeWidth = it }
            model.tripleStrokeColor?.let { layer.tripleStrokeColor = it }
            model.tripleStrokeWidth?.let { layer.tripleStrokeWidth = it }
            model.isRoughStroke?.let { layer.isRoughStroke = it }
            model.roughStrokeRoughness?.let { layer.roughStrokeRoughness = it }

            model.isPerspective?.let { layer.isPerspective = it }
            model.perspectivePoints?.let { layer.perspectivePoints = it.toFloatArray() }

            model.isWarp?.let { layer.isWarp = it }
            model.warpRows?.let { layer.warpRows = it }
            model.warpCols?.let { layer.warpCols = it }
            model.warpMesh?.let { layer.warpMesh = it.toFloatArray() }

            model.letterWarpMeshes?.forEach { (k, v) ->
                val idx = k.toIntOrNull()
                if (idx != null) {
                    layer.letterWarpMeshes[idx] = v.toFloatArray()
                }
            }
            model.letterWarpRows?.forEach { (k, v) ->
                val idx = k.toIntOrNull()
                if (idx != null) {
                    layer.letterWarpRows[idx] = v
                }
            }
            model.letterWarpCols?.forEach { (k, v) ->
                val idx = k.toIntOrNull()
                if (idx != null) {
                    layer.letterWarpCols[idx] = v
                }
            }

            if (model.texturePath != null) {
                layer.textureBitmap = imageMap[model.texturePath]
                layer.textureOffsetX = model.textureOffsetX ?: 0f
                layer.textureOffsetY = model.textureOffsetY ?: 0f
            }

            model.patternName?.let { layer.patternName = it }
            model.patternColor?.let { layer.patternColor = it }
            model.patternAlpha?.let { layer.patternAlpha = it }
            model.patternScale?.let { layer.patternScale = it }
            model.patternRotation?.let { layer.patternRotation = it }
            layer.patternParams = model.patternParams

            if (model.eraseMaskPath != null) {
                layer.eraseMask = imageMap[model.eraseMaskPath]?.copy(android.graphics.Bitmap.Config.ARGB_8888, true)
            }
            restoreErasePaths(layer, model)

            model.currentEffect?.let {
                try { layer.currentEffect = TextEffectType.valueOf(it) } catch(e:Exception){}
            }
            model.secondaryEffect?.let {
                try { layer.secondaryEffect = TextEffectType.valueOf(it) } catch(e:Exception){}
            }
            model.tertiaryEffect?.let {
                try { layer.tertiaryEffect = TextEffectType.valueOf(it) } catch(e:Exception){}
            }
            model.effectSeed?.let { layer.effectSeed = it }
            model.glitchSeed?.let { layer.glitchSeed = it }
            model.decaySeed?.let { layer.decaySeed = it }
            model.woodScratchSeed?.let { layer.woodScratchSeed = it }
            model.effectSeed?.let {
                if (model.glitchSeed == null) layer.glitchSeed = it
                if (model.decaySeed == null) layer.decaySeed = it
                if (model.woodScratchSeed == null) layer.woodScratchSeed = it
            }
            model.chromaticColors?.let { layer.chromaticColors = it.toIntArray() }

            model.blurRadius?.let { layer.blurRadius = it }
            model.isGradientBlur?.let { layer.isGradientBlur = it }
            model.blurLeft?.let { layer.blurLeft = it }
            model.blurRight?.let { layer.blurRight = it }
            model.blurAngle?.let { layer.blurAngle = it }
            model.longShadowLength?.let { layer.longShadowLength = it }
            model.longShadowColor?.let { layer.longShadowColor = it }
            model.longShadowAngle?.let { layer.longShadowAngle = it }
            model.motionBlurLength?.let { layer.motionBlurLength = it }
            model.motionBlurAngle?.let { layer.motionBlurAngle = it }
            model.motionBlurKernelSize?.let { layer.motionBlurKernelSize = it }
            model.motionBlurOffset?.let { layer.motionBlurOffset = it }
            model.motionBlurVelocityX?.let { layer.motionBlurVelocityX = it }
            model.motionBlurVelocityY?.let { layer.motionBlurVelocityY = it }
            model.motionBlurWeightMode?.let { layer.motionBlurWeightMode = it }
            model.motionBlurShaderVersion?.let { layer.motionBlurShaderVersion = it }
            model.halftoneDotSize?.let { layer.halftoneDotSize = it }
            model.halftoneDotColor?.let { layer.halftoneDotColor = it }
            model.halftoneThreshold?.let { layer.halftoneThreshold = it }
            model.halftoneType?.let { layer.halftoneType = it }
            model.halftoneAlpha?.let { layer.halftoneAlpha = it }
            model.halftoneRange?.let { layer.halftoneRange = it }
            model.halftoneDensity?.let { layer.halftoneDensity = it }
            model.halftoneFadingIntensity?.let { layer.halftoneFadingIntensity = it }
            model.halftoneShape?.let { layer.halftoneShape = it }
            model.isHalftoneSecondColor?.let { layer.isHalftoneSecondColor = it }
            model.halftoneSecondColor?.let { layer.halftoneSecondColor = it }
            model.halftoneGradientAngle?.let { layer.halftoneGradientAngle = it }
            model.isHalftoneInnerContinuous?.let { layer.isHalftoneInnerContinuous = it }
            model.halftoneOffsetX?.let { layer.halftoneOffsetX = it }
            model.halftoneOffsetY?.let { layer.halftoneOffsetY = it }
            model.neonRadius?.let { layer.neonRadius = it }
            model.neonColor?.let { layer.neonColor = it }
            model.neonAlpha?.let { layer.neonAlpha = it }
            model.neonInnerStrength?.let { layer.neonInnerStrength = it }
            model.neonOuterStrength?.let { layer.neonOuterStrength = it }
            model.neonKnockout?.let { layer.neonKnockout = it }
            model.neonQuality?.let { layer.neonQuality = it }
            model.glitchIntensity?.let { layer.glitchIntensity = it }
            model.glitchAmount?.let { layer.glitchAmount = it }
            model.glitchDistance?.let { layer.glitchDistance = it }
            model.glitchDirection?.let { layer.glitchDirection = it }
            model.pixelBlockSize?.let { layer.pixelBlockSize = it }
            model.chromaticShift?.let { layer.chromaticShift = it }
            model.chromaticAngle?.let { layer.chromaticAngle = it }
            model.chromaticBlur?.let { layer.chromaticBlur = it }
            model.chromaticShaderVersion?.let { layer.chromaticShaderVersion = it }
            if (layer.currentEffect == com.astral.typer.models.TextEffectType.CHROMATIC_ABERRATION_2) {
                layer.currentEffect = com.astral.typer.models.TextEffectType.CHROMATIC_ABERRATION
                if (model.chromaticShaderVersion == null) layer.chromaticShaderVersion = 2
            }
            if (layer.secondaryEffect == com.astral.typer.models.TextEffectType.CHROMATIC_ABERRATION_2) {
                layer.secondaryEffect = com.astral.typer.models.TextEffectType.CHROMATIC_ABERRATION
                if (model.chromaticShaderVersion == null) layer.chromaticShaderVersion = 2
            }
            if (layer.tertiaryEffect == com.astral.typer.models.TextEffectType.CHROMATIC_ABERRATION_2) {
                layer.tertiaryEffect = com.astral.typer.models.TextEffectType.CHROMATIC_ABERRATION
                if (model.chromaticShaderVersion == null) layer.chromaticShaderVersion = 2
            }
            model.fieryColor?.let { layer.fieryColor = it }
            model.fieryIntensity?.let { layer.fieryIntensity = it }
            model.wavyIntensity?.let { layer.wavyIntensity = it }
            model.wavyFrequency?.let { layer.wavyFrequency = it }
            model.particleSize?.let { layer.particleSize = it }
            model.particleSpread?.let { layer.particleSpread = it }
            model.particleDissolveAngle?.let { layer.particleDissolveAngle = it }
            model.multiGradientColors?.let { layer.multiGradientColors = it.toIntArray() }
            model.multiGradientAngle?.let { layer.multiGradientAngle = it }
            model.multiGradientPositions?.let { layer.multiGradientPositions = it.toFloatArray() }
            model.radialBlurInnerRadius?.let { layer.radialBlurInnerRadius = it }
            model.radialBlurMotionStrength?.let { layer.radialBlurMotionStrength = it }
            model.radialBlurCenterX?.let { layer.radialBlurCenterX = it }
            model.radialBlurCenterY?.let { layer.radialBlurCenterY = it }
            model.decayIntensity?.let { layer.decayIntensity = it }
            model.decayFadingLevel?.let { layer.decayFadingLevel = it }
            model.woodScratchIntensity?.let { layer.woodScratchIntensity = it }
            model.woodScratchColor?.let { layer.woodScratchColor = it }

            // Twist
            model.twistAngle?.let { layer.twistAngle = it }
            model.twistOffsetX?.let { layer.twistOffsetX = it }
            model.twistOffsetY?.let { layer.twistOffsetY = it }
            model.twistRadius?.let { layer.twistRadius = it }

            // Bulge & Pinch
            model.bulgeCenterX?.let { layer.bulgeCenterX = it }
            model.bulgeCenterY?.let { layer.bulgeCenterY = it }
            model.bulgeRadius?.let { layer.bulgeRadius = it }
            model.bulgeStrength?.let { layer.bulgeStrength = it }

            // Reflection
            model.reflectionAlphaStart?.let { layer.reflectionAlphaStart = it }
            model.reflectionAlphaEnd?.let { layer.reflectionAlphaEnd = it }
            model.reflectionAmplitudeStart?.let { layer.reflectionAmplitudeStart = it }
            model.reflectionAmplitudeEnd?.let { layer.reflectionAmplitudeEnd = it }
            model.reflectionBoundary?.let { layer.reflectionBoundary = it }
            model.reflectionMirror?.let { layer.reflectionMirror = it }
            model.reflectionTime?.let { layer.reflectionTime = it }
            model.reflectionWavelengthStart?.let { layer.reflectionWavelengthStart = it }
            model.reflectionWavelengthEnd?.let { layer.reflectionWavelengthEnd = it }
            model.reflectionBlur?.let { layer.reflectionBlur = it }

            // Zoom Blur
            model.zoomBlurCenterX?.let { layer.zoomBlurCenterX = it }
            model.zoomBlurCenterY?.let { layer.zoomBlurCenterY = it }
            model.zoomBlurInnerRadius?.let { layer.zoomBlurInnerRadius = it }
            model.zoomBlurRadius?.let { layer.zoomBlurRadius = it }
            model.zoomBlurStrength?.let { layer.zoomBlurStrength = it }

            // Speed Line
            model.speedLineType?.let { layer.speedLineType = it }
            model.speedLineWidth?.let { layer.speedLineWidth = it }
            model.speedLineHeight?.let { layer.speedLineHeight = it }
            model.speedLineCount?.let { layer.speedLineCount = it }
            model.speedLineThickness?.let { layer.speedLineThickness = it }
            model.speedLineLength?.let { layer.speedLineLength = it }
            model.speedLineAdditional?.let { layer.speedLineAdditional = it }
            model.speedLineColor?.let { layer.speedLineColor = it }
            model.speedLineAngle?.let { layer.speedLineAngle = it }

            model.noiseEffect?.applyTo(layer)

            // Text Tail
            model.tailLength?.let { layer.tailLength = it }
            model.tailWavyIntensity?.let { layer.tailWavyIntensity = it }
            model.tailAngle?.let { layer.tailAngle = it }
            model.tailArrowPoint?.let { layer.tailArrowPoint = it }
            model.tailOffsetX?.let { layer.tailOffsetX = it }
            model.tailOffsetY?.let { layer.tailOffsetY = it }
            model.tailThickness?.let { layer.tailThickness = it }
            model.bevelDepth?.let { layer.bevelDepth = it }
            model.bevelAngle?.let { layer.bevelAngle = it }
            model.bevelHighlightAlpha?.let { layer.bevelHighlightAlpha = it }
            model.bevelShadowAlpha?.let { layer.bevelShadowAlpha = it }
            model.bevelSoftness?.let { layer.bevelSoftness = it }
            model.extrudeDepth?.let { layer.extrudeDepth = it }
            model.extrudeAngle?.let { layer.extrudeAngle = it }
            model.extrudeColor?.let { layer.extrudeColor = it }
            model.extrudeOutlineColor?.let { layer.extrudeOutlineColor = it }
            model.extrudeOutlineWidth?.let { layer.extrudeOutlineWidth = it }
            model.inkBleedIntensity?.let { layer.inkBleedIntensity = it }
            model.inkBleedRoughness?.let { layer.inkBleedRoughness = it }
            model.inkBleedSeed?.let { layer.inkBleedSeed = it }
            model.tailSeed?.let { layer.tailSeed = it }

            model.isOval?.let { layer.isOval = it }
            model.fixedHeight?.let { layer.fixedHeight = it }
            model.isGlobalGradient?.let { layer.isGlobalGradient = it }
            if (model.globalP1X != null && model.globalP1Y != null) {
                layer.globalP1.set(model.globalP1X, model.globalP1Y)
            }
            if (model.globalP2X != null && model.globalP2Y != null) {
                layer.globalP2.set(model.globalP2X, model.globalP2Y)
            }

            applyCommonProperties(layer, model)
            return layer
        } else if (model.type == "SHAPE" && model.shapeName != null) {
            val layer = com.astral.typer.models.ShapeLayer(model.shapeName, model.color ?: Color.BLACK)
            model.motionBlurKernelSize?.let { layer.motionBlurKernelSize = it }
            model.motionBlurOffset?.let { layer.motionBlurOffset = it }
            model.motionBlurVelocityX?.let { layer.motionBlurVelocityX = it }
            model.motionBlurVelocityY?.let { layer.motionBlurVelocityY = it }
            model.motionBlurWeightMode?.let { layer.motionBlurWeightMode = it }
            model.motionBlurShaderVersion?.let { layer.motionBlurShaderVersion = it }
            model.shadowColor?.let { layer.shadowColor = it }
            model.shadowRadius?.let { layer.shadowRadius = it }
            model.shadowDx?.let { layer.shadowDx = it }
            model.shadowDy?.let { layer.shadowDy = it }
            model.isDropShadowIncludeStroke?.let { layer.isDropShadowIncludeStroke = it }
            model.isMotionShadow?.let { layer.isMotionShadow = it }
            model.isMotionShadowIncludeStroke?.let { layer.isMotionShadowIncludeStroke = it }
            model.isMotionShadowTwoWay?.let { layer.isMotionShadowTwoWay = it }
            model.motionShadowAngle?.let { layer.motionShadowAngle = it }
            model.motionShadowDistance?.let { layer.motionShadowDistance = it }
            model.motionShadowDx?.let { layer.motionShadowDx = it }
            model.motionShadowDy?.let { layer.motionShadowDy = it }
            model.motionShadowThickness?.let { layer.motionShadowThickness = it }
            model.motionShadowSmoothness?.let { layer.motionShadowSmoothness = it }
            model.motionShadowKernelSize?.let { layer.motionShadowKernelSize = it }
            model.shadowThickness?.let { layer.shadowThickness = it }
            model.isTextBlending?.let { layer.isTextBlending = it }
            model.blendingStrength?.let { layer.blendingStrength = it }
            model.isGradient?.let { layer.isGradient = it }
            model.gradientStartColor?.let { layer.gradientStartColor = it }
            model.gradientEndColor?.let { layer.gradientEndColor = it }
            model.gradientAngle?.let { layer.gradientAngle = it }
            model.hasMiddleColor?.let { layer.hasMiddleColor = it }
            model.gradientMiddleColor?.let { layer.gradientMiddleColor = it }
            model.gradientStartPos?.let { layer.gradientStartPos = it }
            model.gradientMiddlePos?.let { layer.gradientMiddlePos = it }
            model.gradientEndPos?.let { layer.gradientEndPos = it }
            model.gradientStrength?.let { layer.gradientStrength = it }
            model.isGradientText?.let { layer.isGradientText = it }
            model.isGradientStroke1?.let { layer.isGradientStroke1 = it }
            model.isGradientStroke2?.let { layer.isGradientStroke2 = it }
            model.isGradientStroke3?.let { layer.isGradientStroke3 = it }
            model.isGradientShadow?.let { layer.isGradientShadow = it }
            model.strokeColor?.let { layer.strokeColor = it }
            model.strokeWidth?.let { layer.strokeWidth = it }
            model.doubleStrokeColor?.let { layer.doubleStrokeColor = it }
            model.doubleStrokeWidth?.let { layer.doubleStrokeWidth = it }
            model.tripleStrokeColor?.let { layer.tripleStrokeColor = it }
            model.tripleStrokeWidth?.let { layer.tripleStrokeWidth = it }
            model.isRoughStroke?.let { layer.isRoughStroke = it }
            model.roughStrokeRoughness?.let { layer.roughStrokeRoughness = it }
            model.isPerspective?.let { layer.isPerspective = it }
            model.perspectivePoints?.let { layer.perspectivePoints = it.toFloatArray() }
            model.isWarp?.let { layer.isWarp = it }
            model.warpRows?.let { layer.warpRows = it }
            model.warpCols?.let { layer.warpCols = it }
            model.warpMesh?.let { layer.warpMesh = it.toFloatArray() }
            if (model.texturePath != null) {
                layer.textureBitmap = imageMap[model.texturePath]
                layer.textureOffsetX = model.textureOffsetX ?: 0f
                layer.textureOffsetY = model.textureOffsetY ?: 0f
            }
            model.patternName?.let { layer.patternName = it }
            model.patternColor?.let { layer.patternColor = it }
            model.patternAlpha?.let { layer.patternAlpha = it }
            model.patternScale?.let { layer.patternScale = it }
            model.patternRotation?.let { layer.patternRotation = it }
            layer.patternParams = model.patternParams
            if (model.eraseMaskPath != null) {
                layer.eraseMask = imageMap[model.eraseMaskPath]?.copy(android.graphics.Bitmap.Config.ARGB_8888, true)
            }
            restoreErasePaths(layer, model)
            model.currentEffect?.let {
                try { layer.currentEffect = TextEffectType.valueOf(it) } catch(e:Exception){}
            }
            model.secondaryEffect?.let {
                try { layer.secondaryEffect = TextEffectType.valueOf(it) } catch(e:Exception){}
            }
            model.tertiaryEffect?.let {
                try { layer.tertiaryEffect = TextEffectType.valueOf(it) } catch(e:Exception){}
            }
            model.effectSeed?.let { layer.effectSeed = it }
            model.glitchSeed?.let { layer.glitchSeed = it }
            model.decaySeed?.let { layer.decaySeed = it }
            model.woodScratchSeed?.let { layer.woodScratchSeed = it }
            model.effectSeed?.let {
                if (model.glitchSeed == null) layer.glitchSeed = it
                if (model.decaySeed == null) layer.decaySeed = it
                if (model.woodScratchSeed == null) layer.woodScratchSeed = it
            }
            model.chromaticColors?.let { layer.chromaticColors = it.toIntArray() }
            model.blurRadius?.let { layer.blurRadius = it }
            model.isGradientBlur?.let { layer.isGradientBlur = it }
            model.blurLeft?.let { layer.blurLeft = it }
            model.blurRight?.let { layer.blurRight = it }
            model.blurAngle?.let { layer.blurAngle = it }
            model.longShadowLength?.let { layer.longShadowLength = it }
            model.longShadowColor?.let { layer.longShadowColor = it }
            model.longShadowAngle?.let { layer.longShadowAngle = it }
            model.motionBlurLength?.let { layer.motionBlurLength = it }
            model.motionBlurAngle?.let { layer.motionBlurAngle = it }
            model.halftoneDotSize?.let { layer.halftoneDotSize = it }
            model.halftoneDotColor?.let { layer.halftoneDotColor = it }
            model.halftoneThreshold?.let { layer.halftoneThreshold = it }
            model.halftoneType?.let { layer.halftoneType = it }
            model.halftoneAlpha?.let { layer.halftoneAlpha = it }
            model.halftoneRange?.let { layer.halftoneRange = it }
            model.halftoneDensity?.let { layer.halftoneDensity = it }
            model.halftoneFadingIntensity?.let { layer.halftoneFadingIntensity = it }
            model.halftoneShape?.let { layer.halftoneShape = it }
            model.isHalftoneSecondColor?.let { layer.isHalftoneSecondColor = it }
            model.halftoneSecondColor?.let { layer.halftoneSecondColor = it }
            model.halftoneGradientAngle?.let { layer.halftoneGradientAngle = it }
            model.isHalftoneInnerContinuous?.let { layer.isHalftoneInnerContinuous = it }
            model.halftoneOffsetX?.let { layer.halftoneOffsetX = it }
            model.halftoneOffsetY?.let { layer.halftoneOffsetY = it }
            model.neonRadius?.let { layer.neonRadius = it }
            model.neonColor?.let { layer.neonColor = it }
            model.neonAlpha?.let { layer.neonAlpha = it }
            model.neonInnerStrength?.let { layer.neonInnerStrength = it }
            model.neonOuterStrength?.let { layer.neonOuterStrength = it }
            model.neonKnockout?.let { layer.neonKnockout = it }
            model.neonQuality?.let { layer.neonQuality = it }
            model.glitchIntensity?.let { layer.glitchIntensity = it }
            model.glitchAmount?.let { layer.glitchAmount = it }
            model.glitchDistance?.let { layer.glitchDistance = it }
            model.glitchDirection?.let { layer.glitchDirection = it }
            model.pixelBlockSize?.let { layer.pixelBlockSize = it }
            model.chromaticShift?.let { layer.chromaticShift = it }
            model.chromaticAngle?.let { layer.chromaticAngle = it }
            model.chromaticBlur?.let { layer.chromaticBlur = it }
            model.chromaticShaderVersion?.let { layer.chromaticShaderVersion = it }
            if (layer.currentEffect == com.astral.typer.models.TextEffectType.CHROMATIC_ABERRATION_2) {
                layer.currentEffect = com.astral.typer.models.TextEffectType.CHROMATIC_ABERRATION
                if (model.chromaticShaderVersion == null) layer.chromaticShaderVersion = 2
            }
            if (layer.secondaryEffect == com.astral.typer.models.TextEffectType.CHROMATIC_ABERRATION_2) {
                layer.secondaryEffect = com.astral.typer.models.TextEffectType.CHROMATIC_ABERRATION
                if (model.chromaticShaderVersion == null) layer.chromaticShaderVersion = 2
            }
            if (layer.tertiaryEffect == com.astral.typer.models.TextEffectType.CHROMATIC_ABERRATION_2) {
                layer.tertiaryEffect = com.astral.typer.models.TextEffectType.CHROMATIC_ABERRATION
                if (model.chromaticShaderVersion == null) layer.chromaticShaderVersion = 2
            }
            model.fieryColor?.let { layer.fieryColor = it }
            model.fieryIntensity?.let { layer.fieryIntensity = it }
            model.wavyIntensity?.let { layer.wavyIntensity = it }
            model.wavyFrequency?.let { layer.wavyFrequency = it }
            model.particleSize?.let { layer.particleSize = it }
            model.particleSpread?.let { layer.particleSpread = it }
            model.particleDissolveAngle?.let { layer.particleDissolveAngle = it }
            model.multiGradientColors?.let { layer.multiGradientColors = it.toIntArray() }
            model.multiGradientAngle?.let { layer.multiGradientAngle = it }
            model.multiGradientPositions?.let { layer.multiGradientPositions = it.toFloatArray() }
            model.radialBlurInnerRadius?.let { layer.radialBlurInnerRadius = it }
            model.radialBlurMotionStrength?.let { layer.radialBlurMotionStrength = it }
            model.radialBlurCenterX?.let { layer.radialBlurCenterX = it }
            model.radialBlurCenterY?.let { layer.radialBlurCenterY = it }
            model.decayIntensity?.let { layer.decayIntensity = it }
            model.decayFadingLevel?.let { layer.decayFadingLevel = it }
            model.woodScratchIntensity?.let { layer.woodScratchIntensity = it }
            model.woodScratchColor?.let { layer.woodScratchColor = it }

            // Twist
            model.twistAngle?.let { layer.twistAngle = it }
            model.twistOffsetX?.let { layer.twistOffsetX = it }
            model.twistOffsetY?.let { layer.twistOffsetY = it }
            model.twistRadius?.let { layer.twistRadius = it }

            // Bulge & Pinch
            model.bulgeCenterX?.let { layer.bulgeCenterX = it }
            model.bulgeCenterY?.let { layer.bulgeCenterY = it }
            model.bulgeRadius?.let { layer.bulgeRadius = it }
            model.bulgeStrength?.let { layer.bulgeStrength = it }

            // Reflection
            model.reflectionAlphaStart?.let { layer.reflectionAlphaStart = it }
            model.reflectionAlphaEnd?.let { layer.reflectionAlphaEnd = it }
            model.reflectionAmplitudeStart?.let { layer.reflectionAmplitudeStart = it }
            model.reflectionAmplitudeEnd?.let { layer.reflectionAmplitudeEnd = it }
            model.reflectionBoundary?.let { layer.reflectionBoundary = it }
            model.reflectionMirror?.let { layer.reflectionMirror = it }
            model.reflectionTime?.let { layer.reflectionTime = it }
            model.reflectionWavelengthStart?.let { layer.reflectionWavelengthStart = it }
            model.reflectionWavelengthEnd?.let { layer.reflectionWavelengthEnd = it }
            model.reflectionBlur?.let { layer.reflectionBlur = it }

            // Zoom Blur
            model.zoomBlurCenterX?.let { layer.zoomBlurCenterX = it }
            model.zoomBlurCenterY?.let { layer.zoomBlurCenterY = it }
            model.zoomBlurInnerRadius?.let { layer.zoomBlurInnerRadius = it }
            model.zoomBlurRadius?.let { layer.zoomBlurRadius = it }
            model.zoomBlurStrength?.let { layer.zoomBlurStrength = it }

            // Speed Line
            model.speedLineType?.let { layer.speedLineType = it }
            model.speedLineWidth?.let { layer.speedLineWidth = it }
            model.speedLineHeight?.let { layer.speedLineHeight = it }
            model.speedLineCount?.let { layer.speedLineCount = it }
            model.speedLineThickness?.let { layer.speedLineThickness = it }
            model.speedLineLength?.let { layer.speedLineLength = it }
            model.speedLineAdditional?.let { layer.speedLineAdditional = it }
            model.speedLineColor?.let { layer.speedLineColor = it }
            model.speedLineAngle?.let { layer.speedLineAngle = it }

            model.noiseEffect?.applyTo(layer)

            // Text Tail
            model.tailLength?.let { layer.tailLength = it }
            model.tailWavyIntensity?.let { layer.tailWavyIntensity = it }
            model.tailAngle?.let { layer.tailAngle = it }
            model.tailArrowPoint?.let { layer.tailArrowPoint = it }
            model.tailOffsetX?.let { layer.tailOffsetX = it }
            model.tailOffsetY?.let { layer.tailOffsetY = it }
            model.tailThickness?.let { layer.tailThickness = it }
            model.bevelDepth?.let { layer.bevelDepth = it }
            model.bevelAngle?.let { layer.bevelAngle = it }
            model.bevelHighlightAlpha?.let { layer.bevelHighlightAlpha = it }
            model.bevelShadowAlpha?.let { layer.bevelShadowAlpha = it }
            model.bevelSoftness?.let { layer.bevelSoftness = it }
            model.extrudeDepth?.let { layer.extrudeDepth = it }
            model.extrudeAngle?.let { layer.extrudeAngle = it }
            model.extrudeColor?.let { layer.extrudeColor = it }
            model.extrudeOutlineColor?.let { layer.extrudeOutlineColor = it }
            model.extrudeOutlineWidth?.let { layer.extrudeOutlineWidth = it }
            model.inkBleedIntensity?.let { layer.inkBleedIntensity = it }
            model.inkBleedRoughness?.let { layer.inkBleedRoughness = it }
            model.inkBleedSeed?.let { layer.inkBleedSeed = it }
            model.tailSeed?.let { layer.tailSeed = it }

            model.isGlobalGradient?.let { layer.isGlobalGradient = it }
            if (model.globalP1X != null && model.globalP1Y != null) {
                layer.globalP1.set(model.globalP1X, model.globalP1Y)
            }
            if (model.globalP2X != null && model.globalP2Y != null) {
                layer.globalP2.set(model.globalP2X, model.globalP2Y)
            }

            applyCommonProperties(layer, model)
            return layer
        } else if (model.type == "BRUSH" && model.brushPath != null) {
            val bmp = imageMap[model.brushPath] ?: return null
            val layer = com.astral.typer.models.BrushLayer(bmp.width, bmp.height)
            layer.bitmap = try { bmp.copy(android.graphics.Bitmap.Config.ARGB_8888, true) } catch (e: Throwable) { bmp } ?: bmp

            model.brushName?.let { layer.brushName = it }
            model.brushColor?.let { layer.brushColor = it }
            model.brushSize?.let { layer.brushSize = it }
            model.brushHardness?.let { layer.brushHardness = it }
            model.brushOpacity?.let { layer.brushOpacity = it }
            model.brushDabsPerActualRadius?.let { layer.brushDabsPerActualRadius = it }
            model.brushDabsPerBasicRadius?.let { layer.brushDabsPerBasicRadius = it }
            model.brushDabsPerSecond?.let { layer.brushDabsPerSecond = it }
            model.brushOffsetByRandom?.let { layer.brushOffsetByRandom = it }
            model.brushRadiusByRandom?.let { layer.brushRadiusByRandom = it }
            model.brushEllipticalDabRatio?.let { layer.brushEllipticalDabRatio = it }
            model.brushEllipticalDabAngle?.let { layer.brushEllipticalDabAngle = it }
            model.brushSmudge?.let { layer.brushSmudge = it }
            model.brushSmudgeLength?.let { layer.brushSmudgeLength = it }
            model.brushSlowTracking?.let { layer.brushSlowTracking = it }
            model.brushCorrection?.let { layer.brushCorrection = it }
            if (model.eraseMaskPath != null) {
                layer.eraseMask = imageMap[model.eraseMaskPath]?.copy(android.graphics.Bitmap.Config.ARGB_8888, true)
            }
            restoreErasePaths(layer, model)

            model.shadowColor?.let { layer.shadowColor = it }
            model.shadowRadius?.let { layer.shadowRadius = it }
            model.shadowDx?.let { layer.shadowDx = it }
            model.shadowDy?.let { layer.shadowDy = it }
            model.isDropShadowIncludeStroke?.let { layer.isDropShadowIncludeStroke = it }

            model.isMotionShadow?.let { layer.isMotionShadow = it }
            model.isMotionShadowIncludeStroke?.let { layer.isMotionShadowIncludeStroke = it }
            model.isMotionShadowTwoWay?.let { layer.isMotionShadowTwoWay = it }
            model.motionShadowAngle?.let { layer.motionShadowAngle = it }
            model.motionShadowDistance?.let { layer.motionShadowDistance = it }
            model.motionShadowDx?.let { layer.motionShadowDx = it }
            model.motionShadowDy?.let { layer.motionShadowDy = it }
            model.motionShadowThickness?.let { layer.motionShadowThickness = it }
            model.motionShadowSmoothness?.let { layer.motionShadowSmoothness = it }
            model.motionShadowKernelSize?.let { layer.motionShadowKernelSize = it }
            model.shadowThickness?.let { layer.shadowThickness = it }

            model.isGradient?.let { layer.isGradient = it }
            model.gradientStartColor?.let { layer.gradientStartColor = it }
            model.gradientEndColor?.let { layer.gradientEndColor = it }
            model.gradientAngle?.let { layer.gradientAngle = it }
            model.hasMiddleColor?.let { layer.hasMiddleColor = it }
            model.gradientMiddleColor?.let { layer.gradientMiddleColor = it }
            model.gradientStartPos?.let { layer.gradientStartPos = it }
            model.gradientMiddlePos?.let { layer.gradientMiddlePos = it }
            model.gradientEndPos?.let { layer.gradientEndPos = it }
            model.gradientStrength?.let { layer.gradientStrength = it }
            model.isGradientText?.let { layer.isGradientText = it }
            model.isGradientStroke1?.let { layer.isGradientStroke1 = it }
            model.isGradientStroke2?.let { layer.isGradientStroke2 = it }
            model.isGradientStroke3?.let { layer.isGradientStroke3 = it }
            model.isGradientShadow?.let { layer.isGradientShadow = it }

            if (layer.isGradient && !layer.isGradientText && !layer.isGradientStroke1 && !layer.isGradientStroke2 && !layer.isGradientStroke3 && !layer.isGradientShadow) {
                layer.isGradientText = true
            }

            model.strokeColor?.let { layer.strokeColor = it }
            model.strokeWidth?.let { layer.strokeWidth = it }
            model.doubleStrokeColor?.let { layer.doubleStrokeColor = it }
            model.doubleStrokeWidth?.let { layer.doubleStrokeWidth = it }
            model.tripleStrokeColor?.let { layer.tripleStrokeColor = it }
            model.tripleStrokeWidth?.let { layer.tripleStrokeWidth = it }
            model.isRoughStroke?.let { layer.isRoughStroke = it }
            model.roughStrokeRoughness?.let { layer.roughStrokeRoughness = it }

            applyCommonProperties(layer, model)
            return layer
        }
        return null
    }

    private fun applyCommonProperties(layer: Layer, model: LayerModel) {
        layer.x = model.x
        layer.y = model.y
        layer.rotation = model.rotation
        layer.scaleX = model.scaleX
        layer.scaleY = model.scaleY
        layer.isVisible = model.isVisible
        layer.isLocked = model.isLocked
        layer.isClipped = model.isClipped ?: false
        layer.groupId = model.groupId
        layer.groupName = model.groupName
        layer.name = model.name
        layer.opacity = model.opacity
        layer.blendMode = model.blendMode
        layer.isOpacityGradient = model.isOpacityGradient
        layer.opacityStart = model.opacityStart
        layer.opacityEnd = model.opacityEnd
        layer.opacityAngle = model.opacityAngle
        if (layer is com.astral.typer.models.StylableLayer) {
            val hasValidPathPoints = layer.erasePaths.any { it.points.isNotEmpty() }
            if (hasValidPathPoints) {
                try {
                    if (layer is com.astral.typer.models.BrushLayer) {
                        if (layer.eraseMask == null) {
                            layer.eraseMask = android.graphics.Bitmap.createBitmap(
                                layer.canvasWidth.coerceAtLeast(1),
                                layer.canvasHeight.coerceAtLeast(1),
                                android.graphics.Bitmap.Config.ARGB_8888
                            )
                        }
                        layer.rebuildEraseMask(null)
                    } else {
                        val oldMask = layer.eraseMask
                        layer.rebuildEraseMask(null)
                        if (oldMask != null && oldMask !== layer.eraseMask && !oldMask.isRecycled) {
                            oldMask.recycle()
                        }
                    }
                } catch (t: Throwable) {
                    t.printStackTrace()
                }
            }
        }
    }

    // --- Helper Methods ---

    fun projectExists(context: Context, projectName: String, subFolder: String? = null): Boolean {
        val cleanName = projectName.trim()

        // Check MediaStore (Android 10+)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            val relativePath = if (subFolder.isNullOrEmpty()) "Pictures/AstralTyper/Project" else "Pictures/AstralTyper/Project/$subFolder"
            val selection = "${android.provider.MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${android.provider.MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
            val selectionArgs = arrayOf("$cleanName.atd", "%$relativePath%")
            try {
                context.contentResolver.query(
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(android.provider.MediaStore.MediaColumns._ID),
                    selection,
                    selectionArgs,
                    null
                )?.use { cursor ->
                    if (cursor.count > 0) return true
                }
            } catch (e: Exception) {}
        }

        // Check Legacy/Public
        val publicFile = getPublicProjectFile(cleanName, subFolder)
        if (publicFile.exists()) return true

        // Check Private Fallback
        val privateFile = getPrivateProjectFile(context, cleanName, subFolder)
        if (privateFile.exists()) return true

        return false
    }

    fun isProjectDirectory(context: Context?, file: File): Boolean {
        if (!file.isDirectory) return false
        if (File(file, "project.json").exists()) return true

        val roots = mutableListOf<File>()
        val publicRoot = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "AstralTyper/Project")
        roots.add(publicRoot)
        val rootPath = File(Environment.getExternalStorageDirectory(), "AstralTyper/Project")
        roots.add(rootPath)
        if (context != null) {
            val privateRoot = context.getExternalFilesDir("Projects")
            if (privateRoot != null) {
                roots.add(privateRoot)
            }
            roots.add(File(context.filesDir, "Projects"))
        }
        val uniqueRoots = roots.distinctBy { it.absolutePath }

        var relativePath: String? = null
        for (root in uniqueRoots.sortedByDescending { it.absolutePath.length }) {
            if (file.absolutePath.startsWith(root.absolutePath)) {
                relativePath = file.absolutePath.substring(root.absolutePath.length)
                break
            }
        }

        if (relativePath != null) {
            for (root in uniqueRoots) {
                val targetFile = File(File(root, relativePath), "project.json")
                if (targetFile.exists()) {
                    return true
                }
            }
        }
        return false
    }

    private fun isValidProjectOrSubFolder(context: Context?, file: File): Boolean {
        if (!file.isDirectory) return false
        if (context == null) return true // Fallback if no context to check

        // If it is a valid project directory (has project.json in some root), it's valid!
        if (isProjectDirectory(context, file)) return true

        // If it's a directory, let's see if it's in public root
        val isPublic = isPublicPath(file)

        if (isPublic) {
            // Under public root, a sub-folder is only valid if it contains at least one valid project or valid sub-folder.
            return hasAnyValidProjectInside(context, file)
        }

        // In private root, empty sub-folders are allowed and valid
        return true
    }

    private fun isPublicPath(file: File): Boolean {
        val path = file.absolutePath
        val publicRoot = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "AstralTyper/Project").absolutePath
        val legacyRoot = File(Environment.getExternalStorageDirectory(), "AstralTyper/Project").absolutePath
        return path.startsWith(publicRoot) || path.startsWith(legacyRoot)
    }

    private fun hasAnyValidProjectInside(context: Context, folder: File): Boolean {
        val files = folder.listFiles() ?: return false
        for (f in files) {
            if (f.isDirectory) {
                if (isProjectDirectory(context, f) || hasAnyValidProjectInside(context, f)) {
                    return true
                }
            }
        }
        return false
    }

    fun getRecentProjects(context: Context? = null, parentFolder: File? = null): List<File> {
        if (parentFolder != null) {
            val roots = mutableListOf<File>()
            val publicRoot = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "AstralTyper/Project")
            roots.add(publicRoot)
            val rootPath = File(Environment.getExternalStorageDirectory(), "AstralTyper/Project")
            roots.add(rootPath)
            if (context != null) {
                val privateRoot = context.getExternalFilesDir("Projects")
                if (privateRoot != null) {
                    roots.add(privateRoot)
                }
                roots.add(File(context.filesDir, "Projects"))
            }
            val uniqueRoots = roots.distinctBy { it.absolutePath }

            var relativePath: String? = null
            for (root in uniqueRoots.sortedByDescending { it.absolutePath.length }) {
                if (parentFolder.absolutePath.startsWith(root.absolutePath)) {
                    relativePath = parentFolder.absolutePath.substring(root.absolutePath.length)
                    break
                }
            }

            val mergedProjects = mutableListOf<File>()
            if (relativePath != null) {
                for (root in uniqueRoots) {
                    val targetFolder = File(root, relativePath)
                    if (targetFolder.exists() && targetFolder.isDirectory) {
                        targetFolder.listFiles()?.let { mergedProjects.addAll(it) }
                    }
                }
            } else {
                parentFolder.listFiles()?.let { mergedProjects.addAll(it) }
            }

            val filteredProjects = mergedProjects.filter { isValidProjectOrSubFolder(context, it) }

            return filteredProjects.sortedWith { f1, f2 ->
                val f1HasJson = File(f1, "project.json").exists()
                val f2HasJson = File(f2, "project.json").exists()
                if (f1HasJson && !f2HasJson) {
                    -1
                } else if (!f1HasJson && f2HasJson) {
                    1
                } else {
                    AlphanumComparator.compare(f1.name, f2.name)
                }
            }.distinctBy { it.name }
        }

        val projects = mutableListOf<File>()
        val publicRoot = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "AstralTyper/Project")
        if (publicRoot.exists()) {
            publicRoot.listFiles()?.let { projects.addAll(it) }
        }

        // Legacy / Root Path scan
        val rootPath = File(Environment.getExternalStorageDirectory(), "AstralTyper/Project")
        if (rootPath.exists()) {
            rootPath.listFiles()?.let { projects.addAll(it) }
        }

        if (context != null) {
             val privateRoot = context.getExternalFilesDir("Projects")
             if (privateRoot != null && privateRoot.exists()) {
                  privateRoot.listFiles()?.let { projects.addAll(it) }
             }
             val internalPrivateRoot = File(context.filesDir, "Projects")
             if (internalPrivateRoot.exists()) {
                  internalPrivateRoot.listFiles()?.let { projects.addAll(it) }
             }
        }

        val filteredProjects = projects.filter { isValidProjectOrSubFolder(context, it) }

        return filteredProjects.sortedWith { f1, f2 ->
            val f1HasJson = File(f1, "project.json").exists()
            val f2HasJson = File(f2, "project.json").exists()
            if (f1HasJson && !f2HasJson) {
                -1
            } else if (!f1HasJson && f2HasJson) {
                1
            } else {
                f2.lastModified().compareTo(f1.lastModified())
            }
        }.distinctBy { it.name }
    }

    fun createFolder(context: Context, parentFolder: File?, name: String): Boolean {
        val root = if (parentFolder != null) {
            parentFolder
        } else {
             // Use private root for simplicity in creating folders
             context.getExternalFilesDir("Projects") ?: File(context.filesDir, "Projects")
        }
        val newFolder = File(root, name)
        return newFolder.mkdirs()
    }

    fun renameFile(file: File, newName: String): Boolean {
        val cleanName = newName.trim()
        if (cleanName.isEmpty()) return false
        val currentName = if (file.isDirectory) file.name else file.nameWithoutExtension
        if (cleanName == currentName) return true

        val ext = if (file.isDirectory) "" else if (file.extension.isNotEmpty()) "." + file.extension else ""
        val target = File(file.parentFile, cleanName + ext)
        if (target.exists() && target != file) return false
        return file.renameTo(target)
    }

    fun deleteProjectFolder(context: Context, folder: File): Boolean {
        val roots = mutableListOf<File>()
        val publicRoot = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "AstralTyper/Project")
        roots.add(publicRoot)
        val rootPath = File(Environment.getExternalStorageDirectory(), "AstralTyper/Project")
        roots.add(rootPath)
        val privateRoot = context.getExternalFilesDir("Projects")
        if (privateRoot != null) {
            roots.add(privateRoot)
        }
        roots.add(File(context.filesDir, "Projects"))

        val uniqueRoots = roots.distinctBy { it.absolutePath }

        var relativePath: String? = null
        for (root in uniqueRoots.sortedByDescending { it.absolutePath.length }) {
            if (folder.absolutePath.startsWith(root.absolutePath)) {
                relativePath = folder.absolutePath.substring(root.absolutePath.length)
                break
            }
        }

        if (relativePath != null) {
            for (root in uniqueRoots) {
                val target = File(root, relativePath)
                if (target.exists()) {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        val resolver = context.contentResolver
                        val uri = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                        val selection = "${android.provider.MediaStore.MediaColumns.DATA} LIKE ?"
                        val selectionArgs = arrayOf("${target.absolutePath}%")
                        try {
                            resolver.delete(uri, selection, selectionArgs)
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }
                    target.deleteRecursively()
                    if (target.exists()) {
                        target.delete()
                    }
                }
            }
        } else {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val uri = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                val selection = "${android.provider.MediaStore.MediaColumns.DATA} LIKE ?"
                val selectionArgs = arrayOf("${folder.absolutePath}%")
                try {
                    resolver.delete(uri, selection, selectionArgs)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
            folder.deleteRecursively()
            if (folder.exists()) {
                folder.delete()
            }
        }

        return !folder.exists()
    }

    private fun getPublicProjectFile(name: String, subFolder: String? = null): File {
        var root = if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) {
            File(Environment.getExternalStorageDirectory(), "AstralTyper/Project")
        } else {
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "AstralTyper/Project")
        }
        if (subFolder != null) {
            root = File(root, subFolder)
        }
        if (!root.exists()) root.mkdirs()
        return File(root, name)
    }

    private fun getPrivateProjectFile(context: Context, name: String, subFolder: String? = null): File {
        var root = context.getExternalFilesDir("Projects") ?: File(context.filesDir, "Projects")
        if (subFolder != null) {
            root = File(root, subFolder)
        }
        if (!root.exists()) root.mkdirs()
        return File(root, name)
    }

    private fun saveBitmap(bitmap: Bitmap, file: File) {
        val tempFile = File(file.parentFile, "${file.name}.tmp")
        var success = false
        try {
            // Try PNG (lossless 100% quality) first
            try {
                java.io.BufferedOutputStream(FileOutputStream(tempFile)).use { out ->
                    success = bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    out.flush()
                }
            } catch (oom: OutOfMemoryError) {
                android.util.Log.e("ProjectManager", "OOM during PNG compression, falling back to JPEG")
                System.gc()
                success = false
            } catch (e: Exception) {
                android.util.Log.e("ProjectManager", "Error during PNG compression, falling back to JPEG", e)
                success = false
            }

            // Fallback to WEBP (preserves alpha channel) or JPEG if PNG compression failed
            if (!success) {
                if (tempFile.exists()) tempFile.delete()
                try {
                    java.io.BufferedOutputStream(FileOutputStream(tempFile)).use { out ->
                        @Suppress("DEPRECATION")
                        val webpFormat = if (android.os.Build.VERSION.SDK_INT >= 30) {
                            Bitmap.CompressFormat.WEBP_LOSSY
                        } else {
                            Bitmap.CompressFormat.WEBP
                        }
                        success = bitmap.compress(webpFormat, 90, out)
                        out.flush()
                    }
                } catch (e: Throwable) {
                    android.util.Log.e("ProjectManager", "WEBP compression failed, falling back to JPEG", e)
                    success = false
                }
            }

            if (!success) {
                if (tempFile.exists()) tempFile.delete()
                try {
                    java.io.BufferedOutputStream(FileOutputStream(tempFile)).use { out ->
                        success = bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                        out.flush()
                    }
                } catch (e: Throwable) {
                    android.util.Log.e("ProjectManager", "JPEG compression failed as well", e)
                    success = false
                }
            }

            if (success && tempFile.exists() && tempFile.length() > 0) {
                if (file.exists()) file.delete()
                if (!tempFile.renameTo(file)) {
                    throw IOException("Failed to rename temporary file to ${file.name}")
                }
            } else {
                throw IOException("Bitmap compression failed for both PNG and JPEG")
            }
        } catch (e: Exception) {
            if (tempFile.exists()) tempFile.delete()
            throw e
        }
    }

    fun zipProjectFolder(folder: File, zipFile: File): Boolean {
        return zipFolder(folder, zipFile)
    }

    private fun zipFolder(srcFolder: File, destZipFile: File): Boolean {
        try {
            ZipOutputStream(FileOutputStream(destZipFile)).use { zipOut ->
                zipFile(srcFolder, srcFolder.name, zipOut, srcFolder)
            }
            return true
        } catch (e: Exception) { return false }
    }

    private fun zipFile(fileToZip: File, fileName: String, zipOut: ZipOutputStream, rootFolder: File) {
        if (fileToZip.isHidden) return
        if (fileToZip.isDirectory) {
            if (fileToZip != rootFolder && File(fileToZip, "project.json").exists()) {
                val tempAtd = File.createTempFile("export_atd_", ".atd")
                try {
                    if (zipFolder(fileToZip, tempAtd)) {
                        val entryName = if (fileName.endsWith(".atd")) fileName else "$fileName.atd"
                        zipOut.putNextEntry(ZipEntry(entryName))
                        tempAtd.inputStream().use { it.copyTo(zipOut) }
                        zipOut.closeEntry()
                    }
                } finally {
                    tempAtd.delete()
                }
                return
            }
            val name = if (fileName.endsWith("/")) fileName else "$fileName/"
            zipOut.putNextEntry(ZipEntry(name))
            zipOut.closeEntry()
            fileToZip.listFiles()?.forEach { child -> zipFile(child, "$fileName/${child.name}", zipOut, rootFolder) }
            return
        }
        FileInputStream(fileToZip).use { fis ->
            zipOut.putNextEntry(ZipEntry(fileName))
            fis.copyTo(zipOut)
        }
    }

    private fun drawLayers(canvas: android.graphics.Canvas, layersList: List<Layer>) {
        var i = 0
        while (i < layersList.size) {
            val layer = layersList[i]
            // A folder is drawn (and clipped against) as one unit; its children are consumed here.
            if (layer.groupId != null && i > 0 && layersList[i - 1].groupId == layer.groupId) {
                i++
                continue
            }
            i = drawChain(canvas, layersList, i)
        }
    }

    private fun drawChain(canvas: android.graphics.Canvas, layersList: List<Layer>, index: Int): Int {
        val layer = layersList[index]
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
            member.isDrawingClippingMask = asMask
            member.draw(canvas)
            member.isDrawingClippingMask = false
        }

        if (hasClippedChildren) {
            for (i in index..groupEnd) drawMember(i, false)

            val saveCount = canvas.saveLayer(null, null)
            for (i in index..groupEnd) drawMember(i, true)

            val clipPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_ATOP)
            }
            canvas.saveLayer(null, clipPaint)
            val finalIndex = drawChain(canvas, layersList, nextIndex)
            canvas.restore()
            canvas.restoreToCount(saveCount)
            return finalIndex
        } else {
            for (i in index..groupEnd) drawMember(i, false)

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

    private fun renderPageToBitmapHardware(data: ProjectData, images: Map<String, Bitmap>, targetWidth: Int, targetHeight: Int, scale: Float): Bitmap? {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) return null
        val limit = getMaxTextureSize()
        val maxDim = minOf(2048, limit)
        if (targetWidth <= maxDim && targetHeight <= maxDim) {
            try {
                val reader = android.media.ImageReader.newInstance(
                    targetWidth, targetHeight,
                    android.graphics.PixelFormat.RGBA_8888, 1,
                    android.hardware.HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or android.hardware.HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE
                )
                val surface = reader.surface

                val rootNode = android.graphics.RenderNode("RootNode")
                rootNode.setPosition(0, 0, targetWidth, targetHeight)
                val canvas = rootNode.beginRecording()
                canvas.scale(scale, scale)

                // Draw Content
                canvas.drawColor(data.canvasColor)
                if (images.containsKey("images/background.png")) {
                    canvas.drawBitmap(images["images/background.png"]!!, 0f, 0f, null)
                }
                val loadedLayers = mutableListOf<Layer>()
                for (model in data.layers) {
                    val layer = createLayerFromModel(model, images)
                    if (layer != null) {
                        loadedLayers.add(layer)
                    }
                }
                drawLayers(canvas, loadedLayers)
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
                val finalBitmap = android.graphics.Bitmap.createBitmap(targetWidth, targetHeight, android.graphics.Bitmap.Config.ARGB_8888)
                val finalCanvas = android.graphics.Canvas(finalBitmap)
                for (y in 0 until targetHeight step maxDim) {
                    val sliceH = kotlin.math.min(maxDim, targetHeight - y)
                    for (x in 0 until targetWidth step maxDim) {
                        val sliceW = kotlin.math.min(maxDim, targetWidth - x)
                        val sliceBmp = renderPageSliceHardware(data, images, scale, x, y, sliceW, sliceH)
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

    private fun renderPageSliceHardware(data: ProjectData, images: Map<String, Bitmap>, scale: Float, startX: Int, startY: Int, sliceW: Int, sliceH: Int): Bitmap? {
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

            // Translate first (using target pixel offset), then apply the scale
            canvas.translate(-startX.toFloat(), -startY.toFloat())
            canvas.scale(scale, scale)

            // Draw Content
            canvas.drawColor(data.canvasColor)
            if (images.containsKey("images/background.png")) {
                canvas.drawBitmap(images["images/background.png"]!!, 0f, 0f, null)
            }
            val loadedLayers = mutableListOf<Layer>()
            for (model in data.layers) {
                val layer = createLayerFromModel(model, images)
                if (layer != null) {
                    loadedLayers.add(layer)
                }
            }
            drawLayers(canvas, loadedLayers)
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

    private fun isBitmapBlankOrBlack(bitmap: Bitmap): Boolean {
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

    private fun isBitmapCropped(bitmap: Bitmap, data: ProjectData, images: Map<String, Bitmap>): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 10 || h <= 10) return false

        val hasBackground = images.containsKey("images/background.png") || data.canvasColor != android.graphics.Color.TRANSPARENT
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

    fun exportFolderToPdf(context: Context, folder: File, outputFile: File, quality: Int = 80, onProgress: (Int, Int) -> Unit = {_,_ ->}): Boolean {
        val projects = folder.listFiles { f -> f.extension == "atd" || (f.isDirectory && isProjectDirectory(context, f)) }?.sortedWith { f1, f2 -> AlphanumComparator.compare(f1.name, f2.name) } ?: return false
        if (projects.isEmpty()) return false

        try {
            // Pass 1: Find max width
            var maxWidth = 0
            for (projectFile in projects) {
                val loadResult = loadProject(context, projectFile)
                if (loadResult is LoadResult.Success) {
                    if (loadResult.projectData.canvasWidth > maxWidth) {
                        maxWidth = loadResult.projectData.canvasWidth
                    }
                    loadResult.images.values.forEach { it.recycle() }
                }
            }

            if (maxWidth == 0) return false

            // Dynamically scale target page width based on quality setting to reduce file size quadratically
            val baseWidth = if (maxWidth > 1080) 1080 else maxWidth
            val scaleFactor = (quality.toFloat() / 100f).coerceIn(0.3f, 1.0f)
            val targetPageWidth = (baseWidth * scaleFactor).toInt()

            val jpegBytesList = mutableListOf<ByteArray>()
            val widths = mutableListOf<Int>()
            val heights = mutableListOf<Int>()

            // Pass 2: Process one project at a time and render to JPEG bytes
            for (i in projects.indices) {
                onProgress(i + 1, projects.size)
                val loadResult = loadProject(context, projects[i])
                if (loadResult is LoadResult.Success) {
                    val data = loadResult.projectData
                    val images = loadResult.images

                    val scale = targetPageWidth.toFloat() / data.canvasWidth
                    val targetHeight = (data.canvasHeight * scale).toInt()

                    // Intermediate bitmap for rendering
                    var pageBitmap: Bitmap? = null
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                        val hwBmp = renderPageToBitmapHardware(data, images, targetPageWidth, targetHeight, scale)
                        if (hwBmp != null && !isBitmapBlankOrBlack(hwBmp) && !isBitmapCropped(hwBmp, data, images)) {
                            pageBitmap = hwBmp
                        }
                    }

                    if (pageBitmap == null) {
                        pageBitmap = Bitmap.createBitmap(targetPageWidth, targetHeight, Bitmap.Config.ARGB_8888)
                        val tempCanvas = android.graphics.Canvas(pageBitmap)
                        tempCanvas.scale(scale, scale)

                        // Draw Content to tempCanvas
                        tempCanvas.drawColor(data.canvasColor)
                        if (images.containsKey("images/background.png")) {
                            tempCanvas.drawBitmap(images["images/background.png"]!!, 0f, 0f, null)
                        }
                        val loadedLayers = mutableListOf<Layer>()
                        for (model in data.layers) {
                            val layer = createLayerFromModel(model, images)
                            if (layer != null) {
                                loadedLayers.add(layer)
                            }
                        }
                        drawLayers(tempCanvas, loadedLayers)
                    }

                    // Compress using a high JPEG quality to ensure presentable visual clarity (no blocky artifacts)
                    val stream = java.io.ByteArrayOutputStream()
                    val jpegQuality = quality.coerceAtLeast(80)
                    pageBitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, stream)
                    jpegBytesList.add(stream.toByteArray())
                    widths.add(targetPageWidth)
                    heights.add(targetHeight)

                    pageBitmap.recycle()
                    images.values.forEach { it.recycle() }
                }
            }

            if (jpegBytesList.isEmpty()) return false

            // Pass 3: Write PDF using direct JPEG embedding (DCTDecode)
            FileOutputStream(outputFile).use { fos ->
                val out = java.io.ByteArrayOutputStream()
                val offsets = mutableListOf<Long>()

                fun writeStr(str: String) {
                    out.write(str.toByteArray(Charsets.ISO_8859_1))
                }

                writeStr("%PDF-1.4\n")
                writeStr("%\u00e2\u00e3\u00cf\u00d3\n")

                // 1. Catalog Object
                offsets.add(out.size().toLong())
                writeStr("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")

                // 2. Pages Object
                val kids = StringBuilder()
                for (idx in jpegBytesList.indices) {
                    kids.append("${3 + 3 * idx} 0 R ")
                }
                offsets.add(out.size().toLong())
                writeStr("2 0 obj\n<< /Type /Pages /Kids [ $kids] /Count ${jpegBytesList.size} >>\nendobj\n")

                // Pages and Resources
                for (idx in jpegBytesList.indices) {
                    val pageObjectId = 3 + 3 * idx
                    val imageObjectId = 4 + 3 * idx
                    val contentObjectId = 5 + 3 * idx
                    val w = widths[idx]
                    val h = heights[idx]
                    val jpegBytes = jpegBytesList[idx]

                    // Page Object
                    offsets.add(out.size().toLong())
                    writeStr("$pageObjectId 0 obj\n")
                    writeStr("<< /Type /Page\n")
                    writeStr(" /Parent 2 0 R\n")
                    writeStr(" /MediaBox [ 0 0 $w $h ]\n")
                    writeStr(" /Resources << /XObject << /Im1 $imageObjectId 0 R >> >>\n")
                    writeStr(" /Contents $contentObjectId 0 R\n")
                    writeStr(">>\n")
                    writeStr("endobj\n")

                    // Image Object (DCTDecode)
                    offsets.add(out.size().toLong())
                    writeStr("$imageObjectId 0 obj\n")
                    writeStr("<< /Type /XObject\n")
                    writeStr(" /Subtype /Image\n")
                    writeStr(" /Width $w\n")
                    writeStr(" /Height $h\n")
                    writeStr(" /ColorSpace /DeviceRGB\n")
                    writeStr(" /BitsPerComponent 8\n")
                    writeStr(" /Filter /DCTDecode\n")
                    writeStr(" /Length ${jpegBytes.size}\n")
                    writeStr(">>\n")
                    writeStr("stream\n")
                    out.write(jpegBytes)
                    writeStr("\nendstream\n")
                    writeStr("endobj\n")

                    // Content Stream Object
                    val contentStream = "q\n$w 0 0 $h 0 0 cm\n/Im1 Do\nQ\n"
                    val contentBytes = contentStream.toByteArray(Charsets.ISO_8859_1)

                    offsets.add(out.size().toLong())
                    writeStr("$contentObjectId 0 obj\n")
                    writeStr("<< /Length ${contentBytes.size} >>\n")
                    writeStr("stream\n")
                    out.write(contentBytes)
                    writeStr("\nendstream\n")
                    writeStr("endobj\n")
                }

                // Xref table
                val xrefStart = out.size().toLong()
                writeStr("xref\n")
                writeStr("0 ${offsets.size + 1}\n")
                writeStr("0000000000 65535 f\r\n")
                for (offset in offsets) {
                    writeStr(String.format(java.util.Locale.US, "%010d 00000 n\r\n", offset))
                }

                // Trailer
                writeStr("trailer\n")
                writeStr("<< /Size ${offsets.size + 1}\n")
                writeStr(" /Root 1 0 R\n")
                writeStr(">>\n")
                writeStr("startxref\n")
                writeStr("$xrefStart\n")
                writeStr("%%EOF\n")

                out.writeTo(fos)
            }
            return true
        } catch (e: Exception) {
            e.printStackTrace()
            return false
        }
    }

    fun saveProjectWithImageFile(
        context: Context,
        imgFile: File,
        projectName: String,
        subFolder: String? = null
    ): Boolean {
        val tempDir = File(context.cacheDir, "temp_save_import")
        if (tempDir.exists()) tempDir.deleteRecursively()
        if (!tempDir.mkdirs() && !tempDir.exists()) return false

        try {
            val imagesDir = File(tempDir, "images")
            if (!imagesDir.mkdirs() && !imagesDir.exists()) return false

            // Get original image bounds
            val options = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(imgFile.absolutePath, options)
            val width = options.outWidth
            val height = options.outHeight

            if (width <= 0 || height <= 0) return false

            // Copy original image directly to images/background.png (bypass bitmap decode + compress)
            val destBg = File(imagesDir, "background.png")
            imgFile.copyTo(destBg, overwrite = true)

            // Create scaled thumbnail to avoid OOM and save CPU/disk
            val thumbFile = File(tempDir, "thumbnail.png")
            val thumbBmp = decodeSampledBitmapFromFile(imgFile, 300, 300)
            if (thumbBmp != null) {
                saveBitmap(thumbBmp, thumbFile)
                thumbBmp.recycle()
            }

            val projectData = ProjectData(width, height, Color.TRANSPARENT, emptyList())
            File(tempDir, "project.json").writeText(gson.toJson(projectData))

            return finalizeSave(context, tempDir, projectName, subFolder)
        } catch (e: Exception) {
            e.printStackTrace()
            return false
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun decodeSampledBitmapFromFile(file: File, reqWidth: Int, reqHeight: Int): Bitmap? {
        val options = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeFile(file.absolutePath, options)
        options.inSampleSize = calculateInSampleSize(options, reqWidth, reqHeight)
        options.inJustDecodeBounds = false
        return BitmapFactory.decodeFile(file.absolutePath, options)
    }

    private fun calculateInSampleSize(options: BitmapFactory.Options, reqWidth: Int, reqHeight: Int): Int {
        val (height: Int, width: Int) = options.outHeight to options.outWidth
        var inSampleSize = 1

        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }

    fun importPdfContent(context: Context, pdfUri: android.net.Uri, pdfName: String, onProgress: (Int, Int) -> Unit): Boolean {
        var document: com.tom_roush.pdfbox.pdmodel.PDDocument? = null
        val tempPdfFile = File(context.cacheDir, "temp_import.pdf")
        try {
            context.contentResolver.openInputStream(pdfUri)?.use { input ->
                tempPdfFile.outputStream().use { out ->
                    input.copyTo(out)
                }
            } ?: return false

            document = com.tom_roush.pdfbox.pdmodel.PDDocument.load(tempPdfFile)
            val totalPages = document.numberOfPages
            if (totalPages <= 0) return false

            val renderer = com.tom_roush.pdfbox.rendering.PDFRenderer(document)

            var uniquePdfName = pdfName
            val privateRoot = context.getExternalFilesDir("Projects")
            val publicRoot = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "AstralTyper/Project")

            var targetFolder = File(privateRoot, uniquePdfName)
            var publicFolder = File(publicRoot, uniquePdfName)
            var counter = 1
            while ((targetFolder.exists() && targetFolder.list()?.isNotEmpty() == true) ||
                   (publicFolder.exists() && publicFolder.list()?.isNotEmpty() == true)) {
                uniquePdfName = "${pdfName}_$counter"
                targetFolder = File(privateRoot, uniquePdfName)
                publicFolder = File(publicRoot, uniquePdfName)
                counter++
            }
            targetFolder.mkdirs()

            val digits = if (totalPages >= 100) 3 else 2
            val tempImgDir = File(context.cacheDir, "pdf_extracted_temp")
            if (tempImgDir.exists()) tempImgDir.deleteRecursively()
            tempImgDir.mkdirs()

            try {
                for (i in 0 until totalPages) {
                    val pageBmp = renderer.renderImage(i, 1.0f)
                    val projName = String.format("%0${digits}d", i + 1)
                    val imgFile = File(tempImgDir, "$projName.png")
                    saveBitmap(pageBmp, imgFile)
                    pageBmp.recycle()

                    saveProjectWithImageFile(context, imgFile, projName, uniquePdfName)
                    imgFile.delete()
                    onProgress(i + 1, totalPages)
                }
            } finally {
                tempImgDir.deleteRecursively()
            }

            return true
        } catch (e: Exception) {
            e.printStackTrace()
            return false
        } finally {
            try {
                document?.close()
            } catch (e: Exception) {
                e.printStackTrace()
            }
            if (tempPdfFile.exists()) tempPdfFile.delete()
        }
    }

    fun importZipContent(context: Context, zipUri: android.net.Uri, zipName: String, onProgress: (Int, Int) -> Unit): Boolean {
        val tempDir = File(context.cacheDir, "import_zip_temp")
        if (tempDir.exists()) tempDir.deleteRecursively()
        tempDir.mkdirs()

        try {
            val extractDir = File(tempDir, "extracted")
            extractDir.mkdirs()

            // Unzip directly from InputStream to save memory and avoid writing temp ZIP to disk
            context.contentResolver.openInputStream(zipUri)?.use { input ->
                if (!unzip(input, extractDir)) return false
            } ?: return false

            var uniqueZipName = zipName
            val privateRoot = context.getExternalFilesDir("Projects")
            val publicRoot = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "AstralTyper/Project")

            var targetFolder = File(privateRoot, uniqueZipName)
            var publicFolder = File(publicRoot, uniqueZipName)
            var counter = 1
            while ((targetFolder.exists() && targetFolder.list()?.isNotEmpty() == true) ||
                   (publicFolder.exists() && publicFolder.list()?.isNotEmpty() == true)) {
                uniqueZipName = "${zipName}_$counter"
                targetFolder = File(privateRoot, uniqueZipName)
                publicFolder = File(publicRoot, uniqueZipName)
                counter++
            }
            targetFolder.mkdirs()

            val allExtractedFiles = extractDir.walkTopDown()
                .filter { it.isFile && !it.name.startsWith(".") && !it.path.contains("__MACOSX") }
                .toList()

            val atdFiles = allExtractedFiles.filter { it.extension.lowercase() == "atd" }
            val fontFiles = allExtractedFiles.filter { it.extension.lowercase() in listOf("ttf", "otf") }
            val projectJsonFiles = allExtractedFiles.filter { it.name == "project.json" }

            // Import any bundled font files found in the ZIP
            if (fontFiles.isNotEmpty()) {
                for (fontFile in fontFiles) {
                    try {
                        fontFile.inputStream().use { input ->
                            val dir = File(context.filesDir, "fonts")
                            if (!dir.exists()) dir.mkdirs()
                            val dest = File(dir, fontFile.name)
                            FileOutputStream(dest).use { out -> input.copyTo(out) }
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
                FontManager.refreshCache()
            }

            if (atdFiles.isNotEmpty()) {
                val sortedAtds = atdFiles.sortedWith { f1, f2 -> AlphanumComparator.compare(f1.name, f2.name) }
                for ((index, projFile) in sortedAtds.withIndex()) {
                    val childProjectFolder = File(targetFolder, projFile.nameWithoutExtension)
                    childProjectFolder.mkdirs()
                    unzipProjectFolder(projFile, childProjectFolder)
                    onProgress(index + 1, sortedAtds.size)
                }
                return true
            } else if (projectJsonFiles.isNotEmpty()) {
                val projectDirs = projectJsonFiles.mapNotNull { it.parentFile }.distinct()
                val sortedDirs = projectDirs.sortedWith { f1, f2 -> AlphanumComparator.compare(f1.name, f2.name) }
                for ((index, projDir) in sortedDirs.withIndex()) {
                    val destDir = File(targetFolder, projDir.name)
                    projDir.copyRecursively(destDir, overwrite = true)
                    onProgress(index + 1, sortedDirs.size)
                }
                return true
            } else {
                val imageFiles = allExtractedFiles.filter {
                    it.extension.lowercase() in listOf("jpg", "jpeg", "png", "webp") &&
                            !it.name.equals("thumbnail.png", ignoreCase = true)
                }
                if (imageFiles.isNotEmpty()) {
                    val sortedImages = imageFiles.sortedWith { f1, f2 -> AlphanumComparator.compare(f1.name, f2.name) }
                    for ((index, imgFile) in sortedImages.withIndex()) {
                        saveProjectWithImageFile(context, imgFile, imgFile.nameWithoutExtension, uniqueZipName)
                        onProgress(index + 1, sortedImages.size)
                    }
                    return true
                }
            }

            // If there were only font files and no projects/images, return false so caller can notify font import success if needed, or if font files were imported
            if (fontFiles.isNotEmpty()) {
                return true
            }
            return false
        } catch (e: Exception) {
            e.printStackTrace()
            return false
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun unzip(inputStream: java.io.InputStream, targetDirectory: File): Boolean {
        try {
            ZipInputStream(inputStream).use { zis ->
                var zipEntry = zis.nextEntry
                while (zipEntry != null) {
                    val fileName = zipEntry.name
                    val newFile = File(targetDirectory, fileName)
                    if (!newFile.canonicalPath.startsWith(targetDirectory.canonicalPath + File.separator)) {
                        throw IOException("Zip entry outside target dir")
                    }
                    if (zipEntry.isDirectory) {
                        newFile.mkdirs()
                    } else {
                        newFile.parentFile?.mkdirs()
                        FileOutputStream(newFile).use { fos -> zis.copyTo(fos) }
                    }
                    zipEntry = zis.nextEntry
                }
            }
            // Move content up if nested in single dir (fast, instant, OOM-proof using renameTo)
            val children = targetDirectory.listFiles()
            if (children != null && children.size == 1 && children[0].isDirectory) {
                val sub = children[0]
                sub.listFiles()?.forEach { child ->
                    val dest = File(targetDirectory, child.name)
                    child.renameTo(dest)
                }
                sub.delete()
            }
            return true
        } catch (e: Exception) {
            e.printStackTrace()
            return false
        }
    }

    private fun unzip(zipFile: File, targetDirectory: File): Boolean {
        return try {
            FileInputStream(zipFile).use { fis ->
                unzip(fis, targetDirectory)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    fun saveSessionRecovery(
        context: Context,
        layers: List<Layer>,
        width: Int,
        height: Int,
        canvasColor: Int,
        bgBitmap: Bitmap?,
        projectName: String?,
        parentFolder: String?
    ): Boolean {
        try {
            val recoveryDir = File(context.cacheDir, "session_recovery")
            if (!recoveryDir.exists()) recoveryDir.mkdirs()

            val imagesDir = File(recoveryDir, "images")
            if (!imagesDir.exists()) imagesDir.mkdirs()

            // 1. Save session_info.json
            val info = SessionInfo(projectName, parentFolder, System.currentTimeMillis())
            File(recoveryDir, "session_info.json").writeText(gson.toJson(info))

            // 2. Convert layers to LayerModels first
            val layerModels = mutableListOf<LayerModel>()

            for ((index, layer) in layers.withIndex()) {
                if (layer is TextLayer) {
                    var texPath: String? = null
                    if (layer.textureBitmap != null) {
                        val name = "tex_$index.png"
                        saveBitmap(layer.textureBitmap!!, File(imagesDir, name))
                        texPath = "images/$name"
                    }

                    var erasePath: String? = null
                    val textEraseMask = layer.eraseMask
                    if (textEraseMask != null && !textEraseMask.isRecycled) {
                        val name = "erase_$index.png"
                        try {
                            saveBitmap(textEraseMask, File(imagesDir, name))
                            erasePath = "images/$name"
                        } catch (e: Throwable) {
                            e.printStackTrace()
                        }
                    }

                    val erasePathModels = layer.erasePaths.map { ep ->
                        ErasePathModel(
                            points = ep.points.map { ErasePointModel(it.x, it.y) },
                            size = ep.size,
                            opacity = ep.opacity,
                            hardness = ep.hardness
                        )
                    }

                    val spanModels = mutableListOf<SpanModel>()
                    val spanStr = layer.text
                    val styles = spanStr.getSpans(0, spanStr.length, StyleSpan::class.java)
                    for (s in styles) {
                        val type = when(s.style) {
                            android.graphics.Typeface.BOLD -> "BOLD"
                            android.graphics.Typeface.ITALIC -> "ITALIC"
                            android.graphics.Typeface.BOLD_ITALIC -> "BOLD_ITALIC"
                            else -> "NORMAL"
                        }
                        spanModels.add(SpanModel(type, spanStr.getSpanStart(s), spanStr.getSpanEnd(s)))
                    }
                    val underlines = spanStr.getSpans(0, spanStr.length, UnderlineSpan::class.java)
                    for (u in underlines) {
                        spanModels.add(SpanModel("UNDERLINE", spanStr.getSpanStart(u), spanStr.getSpanEnd(u)))
                    }
                    val strikes = spanStr.getSpans(0, spanStr.length, StrikethroughSpan::class.java)
                    for (s in strikes) {
                        spanModels.add(SpanModel("STRIKETHROUGH", spanStr.getSpanStart(s), spanStr.getSpanEnd(s)))
                    }
                    val foregroundColors = spanStr.getSpans(0, spanStr.length, android.text.style.ForegroundColorSpan::class.java)
                    for (fc in foregroundColors) {
                        val hexColor = String.format("#%08X", fc.foregroundColor)
                        spanModels.add(SpanModel("COLOR", spanStr.getSpanStart(fc), spanStr.getSpanEnd(fc), hexColor))
                    }
                    val backgroundColors = spanStr.getSpans(0, spanStr.length, android.text.style.BackgroundColorSpan::class.java)
                    for (bc in backgroundColors) {
                        val hexColor = String.format("#%08X", bc.backgroundColor)
                        spanModels.add(SpanModel("HIGHLIGHT", spanStr.getSpanStart(bc), spanStr.getSpanEnd(bc), hexColor))
                    }
                    val customFonts = spanStr.getSpans(0, spanStr.length, CustomTypefaceSpan::class.java)
                    for (cf in customFonts) {
                        spanModels.add(SpanModel("FONT", spanStr.getSpanStart(cf), spanStr.getSpanEnd(cf), cf.fontPath))
                    }
                    val absoluteSizes = spanStr.getSpans(0, spanStr.length, android.text.style.AbsoluteSizeSpan::class.java)
                    for (asize in absoluteSizes) {
                        spanModels.add(SpanModel("SIZE", spanStr.getSpanStart(asize), spanStr.getSpanEnd(asize), asize.size.toString()))
                    }
                    val letterSpacings = spanStr.getSpans(0, spanStr.length, LetterSpacingSpan::class.java)
                    for (ls in letterSpacings) {
                        spanModels.add(SpanModel("LETTER_SPACING", spanStr.getSpanStart(ls), spanStr.getSpanEnd(ls), ls.spacing.toString()))
                    }
                    val positionShifts = spanStr.getSpans(0, spanStr.length, PositionShiftSpan::class.java)
                    for (ps in positionShifts) {
                        spanModels.add(SpanModel("POSITION_SHIFT", spanStr.getSpanStart(ps), spanStr.getSpanEnd(ps), "${ps.shiftX},${ps.shiftY}"))
                    }
                    val strokeSpans = spanStr.getSpans(0, spanStr.length, StrokeSpan::class.java)
                    for (ss in strokeSpans) {
                        val hexColor = String.format("#%08X", ss.strokeColor)
                        spanModels.add(SpanModel("STROKE", spanStr.getSpanStart(ss), spanStr.getSpanEnd(ss), "$hexColor,${ss.strokeWidth}"))
                    }

                    layerModels.add(LayerModel(
                        type = "TEXT",
                        x = layer.x, y = layer.y, rotation = layer.rotation, scaleX = layer.scaleX, scaleY = layer.scaleY,
                        isVisible = layer.isVisible, isLocked = layer.isLocked, isClipped = layer.isClipped, name = layer.name,
                        groupId = layer.groupId, groupName = layer.groupName,
                        opacity = layer.opacity, blendMode = layer.blendMode,
                        isOpacityGradient = layer.isOpacityGradient, opacityStart = layer.opacityStart, opacityEnd = layer.opacityEnd, opacityAngle = layer.opacityAngle,

                        text = layer.text.toString(),
                        spans = spanModels,
                        color = layer.color,
                        fontSize = layer.fontSize,
                        fontPath = layer.fontPath,
                        textAlign = layer.textAlign.name,
                        isJustified = layer.isJustified,
                        letterSpacing = layer.letterSpacing,
                        lineSpacing = layer.lineSpacing,
                        boxWidth = layer.boxWidth,

                        shadowColor = layer.shadowColor, shadowRadius = layer.shadowRadius, shadowDx = layer.shadowDx, shadowDy = layer.shadowDy,
                        isMotionShadow = layer.isMotionShadow, isMotionShadowIncludeStroke = layer.isMotionShadowIncludeStroke, isMotionShadowTwoWay = layer.isMotionShadowTwoWay, motionShadowAngle = layer.motionShadowAngle, motionShadowDistance = layer.motionShadowDistance,
                        motionShadowDx = layer.motionShadowDx, motionShadowDy = layer.motionShadowDy,
                        motionShadowThickness = layer.motionShadowThickness, motionShadowSmoothness = layer.motionShadowSmoothness, motionShadowKernelSize = layer.motionShadowKernelSize,
                        shadowThickness = layer.shadowThickness, isTextBlending = layer.isTextBlending, blendingStrength = layer.blendingStrength,
                        highlightCornerRadius = layer.highlightCornerRadius,
                        highlightPaddingTop = layer.highlightPaddingTop,
                        highlightPaddingRight = layer.highlightPaddingRight,
                        highlightPaddingBottom = layer.highlightPaddingBottom,
                        highlightPaddingLeft = layer.highlightPaddingLeft,

                        isGradient = layer.isGradient, gradientStartColor = layer.gradientStartColor, gradientEndColor = layer.gradientEndColor, gradientAngle = layer.gradientAngle,
                        hasMiddleColor = layer.hasMiddleColor, gradientMiddleColor = layer.gradientMiddleColor,
                        gradientStartPos = layer.gradientStartPos, gradientMiddlePos = layer.gradientMiddlePos, gradientEndPos = layer.gradientEndPos,
                        gradientStrength = layer.gradientStrength,
                        isGradientText = layer.isGradientText, isGradientStroke1 = layer.isGradientStroke1, isGradientStroke2 = layer.isGradientStroke2, isGradientStroke3 = layer.isGradientStroke3, isGradientShadow = layer.isGradientShadow,

                        strokeColor = layer.strokeColor, strokeWidth = layer.strokeWidth,
                        doubleStrokeColor = layer.doubleStrokeColor, doubleStrokeWidth = layer.doubleStrokeWidth,
                        tripleStrokeColor = layer.tripleStrokeColor, tripleStrokeWidth = layer.tripleStrokeWidth,
                        isRoughStroke = layer.isRoughStroke,
                        roughStrokeRoughness = layer.roughStrokeRoughness,

                        isPerspective = layer.isPerspective, perspectivePoints = layer.perspectivePoints?.toList(),
                        isWarp = layer.isWarp, warpRows = layer.mainWarpRows, warpCols = layer.mainWarpCols, warpMesh = layer.mainWarpMesh?.toList(),
                        letterWarpMeshes = layer.letterWarpMeshes.mapKeys { it.key.toString() }.mapValues { it.value.toList() },
                        letterWarpRows = layer.letterWarpRows.mapKeys { it.key.toString() },
                        letterWarpCols = layer.letterWarpCols.mapKeys { it.key.toString() },

                        texturePath = texPath, textureOffsetX = layer.textureOffsetX, textureOffsetY = layer.textureOffsetY,
                        patternName = layer.patternName,
                        patternColor = layer.patternColor,
                        patternAlpha = layer.patternAlpha,
                        patternScale = layer.patternScale,
                        patternRotation = layer.patternRotation,
                        patternParams = layer.patternParams,
                        eraseMaskPath = erasePath,
                        erasePaths = erasePathModels,
                        currentEffect = layer.currentEffect.name, secondaryEffect = layer.secondaryEffect.name, tertiaryEffect = layer.tertiaryEffect.name, effectSeed = layer.effectSeed,
                        glitchSeed = layer.glitchSeed,
                        decaySeed = layer.decaySeed,
                        woodScratchSeed = layer.woodScratchSeed,
                        chromaticColors = layer.chromaticColors.toList(),
                        blurRadius = layer.blurRadius,
                        isGradientBlur = layer.isGradientBlur,
                        blurLeft = layer.blurLeft,
                        blurRight = layer.blurRight,
                        blurAngle = layer.blurAngle,
                        longShadowLength = layer.longShadowLength, longShadowColor = layer.longShadowColor, longShadowAngle = layer.longShadowAngle,
                        motionBlurLength = layer.motionBlurLength, motionBlurAngle = layer.motionBlurAngle,
                        motionBlurKernelSize = layer.motionBlurKernelSize,
                        motionBlurOffset = layer.motionBlurOffset,
                        motionBlurVelocityX = layer.motionBlurVelocityX,
                        motionBlurVelocityY = layer.motionBlurVelocityY,
                        motionBlurWeightMode = layer.motionBlurWeightMode,
                        motionBlurShaderVersion = layer.motionBlurShaderVersion,
                        halftoneDotSize = layer.halftoneDotSize, halftoneDotColor = layer.halftoneDotColor, halftoneThreshold = layer.halftoneThreshold,
                        halftoneType = layer.halftoneType, halftoneAlpha = layer.halftoneAlpha, halftoneRange = layer.halftoneRange,
                        halftoneDensity = layer.halftoneDensity, halftoneFadingIntensity = layer.halftoneFadingIntensity, halftoneShape = layer.halftoneShape,
                        neonRadius = layer.neonRadius, neonColor = layer.neonColor,
                        neonAlpha = layer.neonAlpha,
                        neonInnerStrength = layer.neonInnerStrength,
                        neonOuterStrength = layer.neonOuterStrength,
                        neonKnockout = layer.neonKnockout,
                        neonQuality = layer.neonQuality,
                        glitchIntensity = layer.glitchIntensity,
                        glitchAmount = layer.glitchAmount,
                        glitchDistance = layer.glitchDistance,
                        glitchDirection = layer.glitchDirection,
                        pixelBlockSize = layer.pixelBlockSize,
                        chromaticShift = layer.chromaticShift,
                        chromaticAngle = layer.chromaticAngle,
                        chromaticBlur = layer.chromaticBlur,
                        fieryColor = layer.fieryColor, fieryIntensity = layer.fieryIntensity,
                        wavyIntensity = layer.wavyIntensity, wavyFrequency = layer.wavyFrequency,
                        particleSize = layer.particleSize, particleSpread = layer.particleSpread, particleDissolveAngle = layer.particleDissolveAngle,
                        multiGradientColors = layer.multiGradientColors.toList(), multiGradientAngle = layer.multiGradientAngle, multiGradientPositions = layer.multiGradientPositions?.toList(),
                        radialBlurInnerRadius = layer.radialBlurInnerRadius, radialBlurMotionStrength = layer.radialBlurMotionStrength,
                        radialBlurCenterX = layer.radialBlurCenterX, radialBlurCenterY = layer.radialBlurCenterY,
                        decayIntensity = layer.decayIntensity, decayFadingLevel = layer.decayFadingLevel,
                        woodScratchIntensity = layer.woodScratchIntensity,
                        woodScratchColor = layer.woodScratchColor,

                        twistAngle = layer.twistAngle,
                        twistOffsetX = layer.twistOffsetX,
                        twistOffsetY = layer.twistOffsetY,
                        twistRadius = layer.twistRadius,

                        bulgeCenterX = layer.bulgeCenterX,
                        bulgeCenterY = layer.bulgeCenterY,
                        bulgeRadius = layer.bulgeRadius,
                        bulgeStrength = layer.bulgeStrength,

                        reflectionAlphaStart = layer.reflectionAlphaStart,
                        reflectionAlphaEnd = layer.reflectionAlphaEnd,
                        reflectionAmplitudeStart = layer.reflectionAmplitudeStart,
                        reflectionAmplitudeEnd = layer.reflectionAmplitudeEnd,
                        reflectionBoundary = layer.reflectionBoundary,
                        reflectionMirror = layer.reflectionMirror,
                        reflectionTime = layer.reflectionTime,
                        reflectionWavelengthStart = layer.reflectionWavelengthStart,
                        reflectionWavelengthEnd = layer.reflectionWavelengthEnd,
                        reflectionBlur = layer.reflectionBlur,

                        zoomBlurCenterX = layer.zoomBlurCenterX,
                        zoomBlurCenterY = layer.zoomBlurCenterY,
                        zoomBlurInnerRadius = layer.zoomBlurInnerRadius,
                        zoomBlurRadius = layer.zoomBlurRadius,
                        zoomBlurStrength = layer.zoomBlurStrength,

                        speedLineType = layer.speedLineType,
                        speedLineWidth = layer.speedLineWidth,
                        speedLineHeight = layer.speedLineHeight,
                        speedLineCount = layer.speedLineCount,
                        speedLineThickness = layer.speedLineThickness,
                        speedLineLength = layer.speedLineLength,
                        speedLineAdditional = layer.speedLineAdditional,
                        speedLineColor = layer.speedLineColor,
                        speedLineAngle = layer.speedLineAngle,

                        tailLength = layer.tailLength,
                        tailWavyIntensity = layer.tailWavyIntensity,
                        tailAngle = layer.tailAngle,
                        tailArrowPoint = layer.tailArrowPoint,
                        tailOffsetX = layer.tailOffsetX,
                        tailOffsetY = layer.tailOffsetY,
                        tailThickness = layer.tailThickness,
                        bevelDepth = layer.bevelDepth,
                        bevelAngle = layer.bevelAngle,
                        bevelHighlightAlpha = layer.bevelHighlightAlpha,
                        bevelShadowAlpha = layer.bevelShadowAlpha,
                        bevelSoftness = layer.bevelSoftness,
                        extrudeDepth = layer.extrudeDepth,
                        extrudeAngle = layer.extrudeAngle,
                        extrudeColor = layer.extrudeColor,
                        extrudeOutlineColor = layer.extrudeOutlineColor,
                        extrudeOutlineWidth = layer.extrudeOutlineWidth,
                        inkBleedIntensity = layer.inkBleedIntensity,
                        inkBleedRoughness = layer.inkBleedRoughness,
                        inkBleedSeed = layer.inkBleedSeed,
                        tailSeed = layer.tailSeed,

                        isOval = layer.isOval,
                        fixedHeight = layer.fixedHeight,
                        isGlobalGradient = layer.isGlobalGradient,
                        globalP1X = layer.globalP1.x, globalP1Y = layer.globalP1.y,
                        globalP2X = layer.globalP2.x, globalP2Y = layer.globalP2.y,
                        caseType = layer.caseType,
                        transformTypes = layer.transformTypes,
                        transformSizeMultiplier = layer.transformSizeMultiplier,
                        transformAngleMultiplier = layer.transformAngleMultiplier,
                        transformDotsMultiplier = layer.transformDotsMultiplier,
                        flagIntensity = layer.flagIntensity
                    ).apply {
                        noiseEffect = NoiseEffectModel.fromLayer(layer)
                        textWeight = layer.textWeight
                        isHalftoneSecondColor = layer.isHalftoneSecondColor
                        halftoneSecondColor = layer.halftoneSecondColor
                        halftoneGradientAngle = layer.halftoneGradientAngle
                        isHalftoneInnerContinuous = layer.isHalftoneInnerContinuous
                        halftoneOffsetX = layer.halftoneOffsetX
                        halftoneOffsetY = layer.halftoneOffsetY
                        chromaticShaderVersion = layer.chromaticShaderVersion
                    })
                } else if (layer is com.astral.typer.models.ShapeLayer) {
                    var texPath: String? = null
                    if (layer.textureBitmap != null) {
                        val name = "shape_tex_$index.png"
                        saveBitmap(layer.textureBitmap!!, File(imagesDir, name))
                        texPath = "images/$name"
                    }
                    var erasePath: String? = null
                    val shapeEraseMask = layer.eraseMask
                    if (shapeEraseMask != null && !shapeEraseMask.isRecycled) {
                        val name = "shape_erase_$index.png"
                        try {
                            saveBitmap(shapeEraseMask, File(imagesDir, name))
                            erasePath = "images/$name"
                        } catch (e: Throwable) {
                            e.printStackTrace()
                        }
                    }
                    val erasePathModels = layer.erasePaths.map { ep ->
                        ErasePathModel(
                            points = ep.points.map { ErasePointModel(it.x, it.y) },
                            size = ep.size,
                            opacity = ep.opacity,
                            hardness = ep.hardness
                        )
                    }
                    layerModels.add(LayerModel(
                        type = "SHAPE",
                        x = layer.x, y = layer.y, rotation = layer.rotation, scaleX = layer.scaleX, scaleY = layer.scaleY,
                        isVisible = layer.isVisible, isLocked = layer.isLocked, isClipped = layer.isClipped, name = layer.name,
                        groupId = layer.groupId, groupName = layer.groupName,
                        opacity = layer.opacity, blendMode = layer.blendMode,
                        isOpacityGradient = layer.isOpacityGradient, opacityStart = layer.opacityStart, opacityEnd = layer.opacityEnd, opacityAngle = layer.opacityAngle,
                        shapeName = layer.shapeName, color = layer.color,
                        shadowColor = layer.shadowColor, shadowRadius = layer.shadowRadius, shadowDx = layer.shadowDx, shadowDy = layer.shadowDy,
                        isMotionShadow = layer.isMotionShadow, isMotionShadowIncludeStroke = layer.isMotionShadowIncludeStroke, isMotionShadowTwoWay = layer.isMotionShadowTwoWay, motionShadowAngle = layer.motionShadowAngle, motionShadowDistance = layer.motionShadowDistance,
                        motionShadowThickness = layer.motionShadowThickness, motionShadowSmoothness = layer.motionShadowSmoothness, motionShadowKernelSize = layer.motionShadowKernelSize,
                        shadowThickness = layer.shadowThickness,
                        isGradient = layer.isGradient, gradientStartColor = layer.gradientStartColor, gradientEndColor = layer.gradientEndColor, gradientAngle = layer.gradientAngle,
                        hasMiddleColor = layer.hasMiddleColor, gradientMiddleColor = layer.gradientMiddleColor,
                        gradientStartPos = layer.gradientStartPos, gradientMiddlePos = layer.gradientMiddlePos, gradientEndPos = layer.gradientEndPos,
                        gradientStrength = layer.gradientStrength,
                        isGradientText = layer.isGradientText, isGradientStroke1 = layer.isGradientStroke1, isGradientStroke2 = layer.isGradientStroke2, isGradientStroke3 = layer.isGradientStroke3, isGradientShadow = layer.isGradientShadow,
                        strokeColor = layer.strokeColor, strokeWidth = layer.strokeWidth,
                        doubleStrokeColor = layer.doubleStrokeColor, doubleStrokeWidth = layer.doubleStrokeWidth,
                        tripleStrokeColor = layer.tripleStrokeColor, tripleStrokeWidth = layer.tripleStrokeWidth,
                        isRoughStroke = layer.isRoughStroke,
                        roughStrokeRoughness = layer.roughStrokeRoughness,
                        isPerspective = layer.isPerspective, perspectivePoints = layer.perspectivePoints?.toList(),
                        isWarp = layer.isWarp, warpRows = layer.warpRows, warpCols = layer.warpCols, warpMesh = layer.warpMesh?.toList(),
                        texturePath = texPath, textureOffsetX = layer.textureOffsetX, textureOffsetY = layer.textureOffsetY,
                        patternName = layer.patternName, patternColor = layer.patternColor, patternAlpha = layer.patternAlpha, patternScale = layer.patternScale, patternRotation = layer.patternRotation, patternParams = layer.patternParams,
                        eraseMaskPath = erasePath,
                        erasePaths = erasePathModels,
                        currentEffect = layer.currentEffect.name, secondaryEffect = layer.secondaryEffect.name, tertiaryEffect = layer.tertiaryEffect.name, effectSeed = layer.effectSeed,
                        glitchSeed = layer.glitchSeed,
                        decaySeed = layer.decaySeed,
                        woodScratchSeed = layer.woodScratchSeed,
                        chromaticColors = layer.chromaticColors.toList(), blurRadius = layer.blurRadius,
                        isGradientBlur = layer.isGradientBlur, blurLeft = layer.blurLeft, blurRight = layer.blurRight, blurAngle = layer.blurAngle,
                        longShadowLength = layer.longShadowLength, longShadowColor = layer.longShadowColor, longShadowAngle = layer.longShadowAngle,
                        motionBlurLength = layer.motionBlurLength, motionBlurAngle = layer.motionBlurAngle,
                        halftoneDotSize = layer.halftoneDotSize, halftoneDotColor = layer.halftoneDotColor, halftoneThreshold = layer.halftoneThreshold,
                        halftoneType = layer.halftoneType, halftoneAlpha = layer.halftoneAlpha, halftoneRange = layer.halftoneRange,
                        halftoneDensity = layer.halftoneDensity, halftoneFadingIntensity = layer.halftoneFadingIntensity, halftoneShape = layer.halftoneShape,
                        neonRadius = layer.neonRadius, neonColor = layer.neonColor,
                        neonAlpha = layer.neonAlpha,
                        neonInnerStrength = layer.neonInnerStrength,
                        neonOuterStrength = layer.neonOuterStrength,
                        neonKnockout = layer.neonKnockout,
                        neonQuality = layer.neonQuality,
                        glitchIntensity = layer.glitchIntensity,
                        glitchAmount = layer.glitchAmount,
                        glitchDistance = layer.glitchDistance,
                        glitchDirection = layer.glitchDirection,
                        pixelBlockSize = layer.pixelBlockSize, chromaticShift = layer.chromaticShift,
                        chromaticAngle = layer.chromaticAngle,
                        chromaticBlur = layer.chromaticBlur,
                        fieryColor = layer.fieryColor, fieryIntensity = layer.fieryIntensity, wavyIntensity = layer.wavyIntensity, wavyFrequency = layer.wavyFrequency,
                        particleSize = layer.particleSize, particleSpread = layer.particleSpread, particleDissolveAngle = layer.particleDissolveAngle,
                        multiGradientColors = layer.multiGradientColors.toList(), multiGradientAngle = layer.multiGradientAngle, multiGradientPositions = layer.multiGradientPositions?.toList(),
                        radialBlurInnerRadius = layer.radialBlurInnerRadius, radialBlurMotionStrength = layer.radialBlurMotionStrength,
                        radialBlurCenterX = layer.radialBlurCenterX, radialBlurCenterY = layer.radialBlurCenterY,
                        decayIntensity = layer.decayIntensity, decayFadingLevel = layer.decayFadingLevel,
                        woodScratchIntensity = layer.woodScratchIntensity,
                        woodScratchColor = layer.woodScratchColor,

                        twistAngle = layer.twistAngle,
                        twistOffsetX = layer.twistOffsetX,
                        twistOffsetY = layer.twistOffsetY,
                        twistRadius = layer.twistRadius,

                        bulgeCenterX = layer.bulgeCenterX,
                        bulgeCenterY = layer.bulgeCenterY,
                        bulgeRadius = layer.bulgeRadius,
                        bulgeStrength = layer.bulgeStrength,

                        reflectionAlphaStart = layer.reflectionAlphaStart,
                        reflectionAlphaEnd = layer.reflectionAlphaEnd,
                        reflectionAmplitudeStart = layer.reflectionAmplitudeStart,
                        reflectionAmplitudeEnd = layer.reflectionAmplitudeEnd,
                        reflectionBoundary = layer.reflectionBoundary,
                        reflectionMirror = layer.reflectionMirror,
                        reflectionTime = layer.reflectionTime,
                        reflectionWavelengthStart = layer.reflectionWavelengthStart,
                        reflectionWavelengthEnd = layer.reflectionWavelengthEnd,
                        reflectionBlur = layer.reflectionBlur,

                        zoomBlurCenterX = layer.zoomBlurCenterX,
                        zoomBlurCenterY = layer.zoomBlurCenterY,
                        zoomBlurInnerRadius = layer.zoomBlurInnerRadius,
                        zoomBlurRadius = layer.zoomBlurRadius,
                        zoomBlurStrength = layer.zoomBlurStrength,

                        speedLineType = layer.speedLineType,
                        speedLineWidth = layer.speedLineWidth,
                        speedLineHeight = layer.speedLineHeight,
                        speedLineCount = layer.speedLineCount,
                        speedLineThickness = layer.speedLineThickness,
                        speedLineLength = layer.speedLineLength,
                        speedLineAdditional = layer.speedLineAdditional,
                        speedLineColor = layer.speedLineColor,
                        speedLineAngle = layer.speedLineAngle,

                        tailLength = layer.tailLength,
                        tailWavyIntensity = layer.tailWavyIntensity,
                        tailAngle = layer.tailAngle,
                        tailArrowPoint = layer.tailArrowPoint,
                        tailOffsetX = layer.tailOffsetX,
                        tailOffsetY = layer.tailOffsetY,
                        tailThickness = layer.tailThickness,
                        bevelDepth = layer.bevelDepth,
                        bevelAngle = layer.bevelAngle,
                        bevelHighlightAlpha = layer.bevelHighlightAlpha,
                        bevelShadowAlpha = layer.bevelShadowAlpha,
                        bevelSoftness = layer.bevelSoftness,
                        extrudeDepth = layer.extrudeDepth,
                        extrudeAngle = layer.extrudeAngle,
                        extrudeColor = layer.extrudeColor,
                        extrudeOutlineColor = layer.extrudeOutlineColor,
                        extrudeOutlineWidth = layer.extrudeOutlineWidth,
                        inkBleedIntensity = layer.inkBleedIntensity,
                        inkBleedRoughness = layer.inkBleedRoughness,
                        inkBleedSeed = layer.inkBleedSeed,
                        tailSeed = layer.tailSeed,

                        motionBlurKernelSize = layer.motionBlurKernelSize,
                        motionBlurOffset = layer.motionBlurOffset,
                        motionBlurVelocityX = layer.motionBlurVelocityX,
                        motionBlurVelocityY = layer.motionBlurVelocityY,
                        motionBlurWeightMode = layer.motionBlurWeightMode,
                        motionBlurShaderVersion = layer.motionBlurShaderVersion,
                        isGlobalGradient = layer.isGlobalGradient, globalP1X = layer.globalP1.x, globalP1Y = layer.globalP1.y, globalP2X = layer.globalP2.x, globalP2Y = layer.globalP2.y
                    ).apply {
                        noiseEffect = NoiseEffectModel.fromLayer(layer)
                        isHalftoneSecondColor = layer.isHalftoneSecondColor
                        halftoneSecondColor = layer.halftoneSecondColor
                        halftoneGradientAngle = layer.halftoneGradientAngle
                        isHalftoneInnerContinuous = layer.isHalftoneInnerContinuous
                        halftoneOffsetX = layer.halftoneOffsetX
                        halftoneOffsetY = layer.halftoneOffsetY
                        chromaticShaderVersion = layer.chromaticShaderVersion
                    })
                } else if (layer is ImageLayer) {
                    val imgName = "layer_$index.png"
                    saveBitmap(layer.bitmap, File(imagesDir, imgName))

                    var erasePath: String? = null
                    val imageEraseMask = layer.eraseMask
                    if (imageEraseMask != null && !imageEraseMask.isRecycled) {
                        val name = "image_erase_$index.png"
                        try {
                            saveBitmap(imageEraseMask, File(imagesDir, name))
                            erasePath = "images/$name"
                        } catch (e: Throwable) {
                            e.printStackTrace()
                        }
                    }
                    val erasePathModels = layer.erasePaths.map { ep ->
                        ErasePathModel(
                            points = ep.points.map { ErasePointModel(it.x, it.y) },
                            size = ep.size,
                            opacity = ep.opacity,
                            hardness = ep.hardness
                        )
                    }

                    layerModels.add(LayerModel(
                        type = "IMAGE",
                        x = layer.x, y = layer.y, rotation = layer.rotation, scaleX = layer.scaleX, scaleY = layer.scaleY,
                        isVisible = layer.isVisible, isLocked = layer.isLocked, isClipped = layer.isClipped, name = layer.name,
                        groupId = layer.groupId, groupName = layer.groupName,
                        opacity = layer.opacity, blendMode = layer.blendMode,
                        isOpacityGradient = layer.isOpacityGradient, opacityStart = layer.opacityStart, opacityEnd = layer.opacityEnd, opacityAngle = layer.opacityAngle,
                        imagePath = "images/$imgName",
                        isPerspective = layer.isPerspective, perspectivePoints = layer.perspectivePoints?.toList(),
                        isWarp = layer.isWarp, warpRows = layer.warpRows, warpCols = layer.warpCols, warpMesh = layer.warpMesh?.toList(),
                        eraseMaskPath = erasePath,
                        erasePaths = erasePathModels,
                        decayIntensity = layer.decayIntensity, decayFadingLevel = layer.decayFadingLevel
                    ))
                } else if (layer is com.astral.typer.models.BrushLayer) {
                    val brushImgName = "brush_$index.png"
                    saveBitmap(layer.bitmap, File(imagesDir, brushImgName))

                    var erasePath: String? = null
                    val brushEraseMask = layer.eraseMask
                    if (brushEraseMask != null && !brushEraseMask.isRecycled) {
                        val name = "brush_erase_$index.png"
                        try {
                            saveBitmap(brushEraseMask, File(imagesDir, name))
                            erasePath = "images/$name"
                        } catch (e: Throwable) {
                            e.printStackTrace()
                        }
                    }
                    val erasePathModels = layer.erasePaths.map { ep ->
                        ErasePathModel(
                            points = ep.points.map { ErasePointModel(it.x, it.y) },
                            size = ep.size,
                            opacity = ep.opacity,
                            hardness = ep.hardness
                        )
                    }

                    layerModels.add(LayerModel(
                        type = "BRUSH",
                        x = layer.x, y = layer.y, rotation = layer.rotation, scaleX = layer.scaleX, scaleY = layer.scaleY,
                        isVisible = layer.isVisible, isLocked = layer.isLocked, isClipped = layer.isClipped, name = layer.name,
                        groupId = layer.groupId, groupName = layer.groupName,
                        opacity = layer.opacity, blendMode = layer.blendMode,
                        isOpacityGradient = layer.isOpacityGradient, opacityStart = layer.opacityStart, opacityEnd = layer.opacityEnd, opacityAngle = layer.opacityAngle,
                        brushPath = "images/$brushImgName",
                        brushName = layer.brushName,
                        brushColor = layer.brushColor,
                        brushSize = layer.brushSize,
                        brushHardness = layer.brushHardness,
                        brushOpacity = layer.brushOpacity,
                        brushDabsPerActualRadius = layer.brushDabsPerActualRadius,
                        brushDabsPerBasicRadius = layer.brushDabsPerBasicRadius,
                        brushDabsPerSecond = layer.brushDabsPerSecond,
                        brushOffsetByRandom = layer.brushOffsetByRandom,
                        brushRadiusByRandom = layer.brushRadiusByRandom,
                        brushEllipticalDabRatio = layer.brushEllipticalDabRatio,
                        brushEllipticalDabAngle = layer.brushEllipticalDabAngle,
                        brushSmudge = layer.brushSmudge,
                        brushSmudgeLength = layer.brushSmudgeLength,
                        brushSlowTracking = layer.brushSlowTracking,
                        brushCorrection = layer.brushCorrection,
                        eraseMaskPath = erasePath,
                        erasePaths = erasePathModels,
                        isGradient = layer.isGradient,
                        gradientStartColor = layer.gradientStartColor,
                        gradientEndColor = layer.gradientEndColor,
                        gradientAngle = layer.gradientAngle,
                        hasMiddleColor = layer.hasMiddleColor,
                        gradientMiddleColor = layer.gradientMiddleColor,
                        gradientStartPos = layer.gradientStartPos,
                        gradientMiddlePos = layer.gradientMiddlePos,
                        gradientEndPos = layer.gradientEndPos,
                        gradientStrength = layer.gradientStrength,
                        isGradientText = layer.isGradientText,
                        isGradientStroke1 = layer.isGradientStroke1,
                        isGradientStroke2 = layer.isGradientStroke2,
                        isGradientStroke3 = layer.isGradientStroke3,
                        isGradientShadow = layer.isGradientShadow,
                        strokeColor = layer.strokeColor,
                        strokeWidth = layer.strokeWidth,
                        doubleStrokeColor = layer.doubleStrokeColor,
                        doubleStrokeWidth = layer.doubleStrokeWidth,
                        tripleStrokeColor = layer.tripleStrokeColor,
                        tripleStrokeWidth = layer.tripleStrokeWidth,
                        isRoughStroke = layer.isRoughStroke,
                        roughStrokeRoughness = layer.roughStrokeRoughness,
                        shadowColor = layer.shadowColor,
                        shadowRadius = layer.shadowRadius,
                        shadowDx = layer.shadowDx,
                        shadowDy = layer.shadowDy,
                        isDropShadowIncludeStroke = layer.isDropShadowIncludeStroke,
                        isMotionShadow = layer.isMotionShadow,
                        isMotionShadowIncludeStroke = layer.isMotionShadowIncludeStroke,
                        isMotionShadowTwoWay = layer.isMotionShadowTwoWay,
                        motionShadowAngle = layer.motionShadowAngle,
                        motionShadowDistance = layer.motionShadowDistance,
                        motionShadowDx = layer.motionShadowDx,
                        motionShadowDy = layer.motionShadowDy,
                        motionShadowThickness = layer.motionShadowThickness,
                        motionShadowSmoothness = layer.motionShadowSmoothness,
                        motionShadowKernelSize = layer.motionShadowKernelSize,
                        shadowThickness = layer.shadowThickness
                    ))
                }
            }

            // 3. Save project.json immediately so hasSessionRecovery evaluates to true instantly
            val projectData = ProjectData(width, height, canvasColor, layerModels)
            File(recoveryDir, "project.json").writeText(gson.toJson(projectData))

            // 4. Handle background.png
            val bgFile = File(imagesDir, "background.png")
            if (bgBitmap != null) {
                saveBitmap(bgBitmap, bgFile)
            } else if (!bgFile.exists()) {
                val lookupName = if (!projectName.isNullOrEmpty()) projectName else "autosave_default"
                val existingBg = findExistingBackgroundFile(context, lookupName, parentFolder)
                if (existingBg != null && existingBg.exists()) {
                    existingBg.copyTo(bgFile, overwrite = true)
                }
            }

            return true
        } catch (e: Exception) {
            e.printStackTrace()
            return false
        }
    }

    fun hasSessionRecovery(context: Context): Boolean {
        val jsonFile = File(context.cacheDir, "session_recovery/project.json")
        return jsonFile.exists() && jsonFile.length() > 0
    }

    fun getSessionRecoveryInfo(context: Context): SessionInfo? {
        try {
            val infoFile = File(context.cacheDir, "session_recovery/session_info.json")
            if (infoFile.exists()) {
                return gson.fromJson(infoFile.readText(), SessionInfo::class.java)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return null
    }

    fun clearSessionRecovery(context: Context) {
        try {
            val recoveryDir = File(context.cacheDir, "session_recovery")
            if (recoveryDir.exists()) {
                recoveryDir.deleteRecursively()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /**
     * Executes the Auto Detect Text + Inpainting pipeline on a single project file/directory.
     * Replaces background.png with the inpainted image and regenerates the thumbnail.
     * Returns true if processing succeeded (or if no text was detected, leaving it intact).
     */
    suspend fun autoInpaintProject(
        context: Context,
        projectFile: File,
        bubbleProcessor: BubbleDetectorProcessor,
        inpaintManager: InpaintManager,
        allowedLabels: Set<Long>,
        maskPadding: Int,
        engine: InpaintManager.Engine = InpaintManager.Engine.HYBRID,
        keepMaskLayer: Boolean = false
    ): Boolean {
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            var tempLoadDir: File? = null
            val projectDir: File

            try {
                var resolvedFile = projectFile
                if (projectFile.isDirectory && !File(projectFile, "project.json").exists()) {
                    val roots = mutableListOf<File>()
                    val publicRoot = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "AstralTyper/Project")
                    roots.add(publicRoot)
                    val rootPath = File(Environment.getExternalStorageDirectory(), "AstralTyper/Project")
                    roots.add(rootPath)
                    val privateRoot = context.getExternalFilesDir("Projects")
                    if (privateRoot != null) {
                        roots.add(privateRoot)
                    }
                    roots.add(File(context.filesDir, "Projects"))
                    val uniqueRoots = roots.distinctBy { it.absolutePath }

                    var relativePath: String? = null
                    for (root in uniqueRoots.sortedByDescending { it.absolutePath.length }) {
                        if (projectFile.absolutePath.startsWith(root.absolutePath)) {
                            relativePath = projectFile.absolutePath.substring(root.absolutePath.length)
                            break
                        }
                    }

                    if (relativePath != null) {
                        for (root in uniqueRoots) {
                            val candidate = File(root, relativePath)
                            if (File(candidate, "project.json").exists()) {
                                resolvedFile = candidate
                                break
                            }
                        }
                    }
                }

                val isZip = !resolvedFile.isDirectory && (resolvedFile.extension.equals("atd", ignoreCase = true) || resolvedFile.extension.equals("zip", ignoreCase = true))

                val imagesDir: File
                if (isZip) {
                    val temp = File(context.cacheDir, "temp_inpaint_${System.currentTimeMillis()}_${(0..9999).random()}")
                    temp.mkdirs()
                    if (!unzip(resolvedFile, temp)) {
                        temp.deleteRecursively()
                        return@withContext false
                    }
                    tempLoadDir = temp
                    projectDir = temp
                    imagesDir = File(temp, "images")
                } else {
                    projectDir = resolvedFile
                    imagesDir = File(resolvedFile, "images")
                }

                val bgFile = File(imagesDir, "background.png")
                if (!bgFile.exists()) {
                    return@withContext false
                }

                val bgBitmap = BitmapFactory.decodeFile(bgFile.absolutePath) ?: return@withContext false

                // Detect text boxes and bubble boxes
                val textRects = bubbleProcessor.detect(bgBitmap, allowedLabels, 1.0f)
                val bubbleRects = bubbleProcessor.detect(bgBitmap, setOf(0L), 1.0f)

                if (textRects.isEmpty()) {
                    bgBitmap.recycle()
                    return@withContext true
                }

                // Generate tight text masks
                val tightPaths = bubbleProcessor.generateTightTextMasks(bgBitmap, textRects, bubbleRects, maskPadding)
                if (tightPaths.isEmpty()) {
                    bgBitmap.recycle()
                    return@withContext true
                }

                // Calculate bounding box across tight paths
                val allBounds = android.graphics.RectF()
                val tempRectF = android.graphics.RectF()
                for (p in tightPaths) {
                    p.computeBounds(tempRectF, true)
                    allBounds.union(tempRectF)
                }

                val bounds = android.graphics.Rect()
                allBounds.roundOut(bounds)
                bounds.left = bounds.left.coerceIn(0, bgBitmap.width)
                bounds.right = bounds.right.coerceIn(0, bgBitmap.width)
                bounds.top = bounds.top.coerceIn(0, bgBitmap.height)
                bounds.bottom = bounds.bottom.coerceIn(0, bgBitmap.height)

                if (bounds.isEmpty) {
                    bounds.set(0, 0, bgBitmap.width, bgBitmap.height)
                }

                // Create mask bitmap cropped to bounds
                val maskW = bounds.width().coerceAtLeast(1)
                val maskH = bounds.height().coerceAtLeast(1)
                val maskBitmap = Bitmap.createBitmap(maskW, maskH, Bitmap.Config.ARGB_8888)
                val maskCanvas = android.graphics.Canvas(maskBitmap)
                maskCanvas.drawColor(Color.TRANSPARENT)
                maskCanvas.translate(-bounds.left.toFloat(), -bounds.top.toFloat())

                val maskPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    style = android.graphics.Paint.Style.FILL
                }
                for (path in tightPaths) {
                    maskCanvas.drawPath(path, maskPaint)
                }

                // Inpaint with chosen engine
                inpaintManager.setEngine(engine)
                val inpaintedBg = inpaintManager.inpaint(bgBitmap, maskBitmap, bounds)

                if (inpaintedBg == null) {
                    maskBitmap.recycle()
                    bgBitmap.recycle()
                    return@withContext false
                }

                val thumbFile = File(projectDir, "thumbnail.png")

                if (keepMaskLayer) {
                    // Only hold the inpainted region in memory: a full canvas-sized ARGB_8888 patch
                    // is 4 bytes per pixel and OOMs mid-range devices on large canvases.
                    val patchBounds = android.graphics.Rect(bounds)
                    val patchW = patchBounds.width().coerceAtLeast(1)
                    val patchH = patchBounds.height().coerceAtLeast(1)
                    val inpaintPatchBitmap = Bitmap.createBitmap(patchW, patchH, Bitmap.Config.ARGB_8888)
                    val patchCanvas = android.graphics.Canvas(inpaintPatchBitmap)
                    patchCanvas.drawColor(Color.TRANSPARENT)

                    // Draw the inpaint result cropped to bounds and masked by maskBitmap to ensure 100% pixel-perfect coverage and seamless blending
                    val saveCount = patchCanvas.save()
                    patchCanvas.translate(-patchBounds.left.toFloat(), -patchBounds.top.toFloat())
                    patchCanvas.clipRect(bounds)
                    patchCanvas.drawBitmap(inpaintedBg, 0f, 0f, null)

                    // Apply the alpha mask with DST_IN over bounds
                    val transferPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
                    }
                    patchCanvas.drawBitmap(maskBitmap, patchBounds.left.toFloat(), patchBounds.top.toFloat(), transferPaint)
                    patchCanvas.restoreToCount(saveCount)

                    // Read project.json to determine layer index and existing layers
                    val jsonFile = File(projectDir, "project.json")
                    val projectData: ProjectData = if (jsonFile.exists()) {
                        try {
                            gson.fromJson(jsonFile.readText(), ProjectData::class.java)
                        } catch (e: Exception) {
                            ProjectData(bgBitmap.width, bgBitmap.height, Color.TRANSPARENT, emptyList())
                        }
                    } else {
                        ProjectData(bgBitmap.width, bgBitmap.height, Color.TRANSPARENT, emptyList())
                    }

                    val layerIndex = projectData.layers.size
                    val maskImageName = "layer_inpaint_mask_${layerIndex}.png"
                    val maskImageFile = File(imagesDir, maskImageName)
                    saveBitmap(inpaintPatchBitmap, maskImageFile)

                    // Add ImageLayer representing the inpaint mask, locked by default and centered on canvas
                    val maskLayerModel = LayerModel(
                        type = "IMAGE",
                        x = patchBounds.exactCenterX(),
                        y = patchBounds.exactCenterY(),
                        rotation = 0f,
                        scaleX = 1f,
                        scaleY = 1f,
                        isVisible = true,
                        isLocked = true,
                        name = "Inpaint Mask",
                        groupId = com.astral.typer.models.Layer.INPAINT_GROUP_ID,
                        groupName = com.astral.typer.models.Layer.INPAINT_GROUP_NAME,
                        opacity = 255,
                        blendMode = "NORMAL",
                        isOpacityGradient = false,
                        opacityStart = 255,
                        opacityEnd = 0,
                        opacityAngle = 0,
                        imagePath = "images/$maskImageName"
                    )

                    // The inpaint folder is the bottom-most block of the stack, so it is kept
                    // together at the start, and the newest mask goes on top of that block rather
                    // than below the older masks.
                    val updatedLayers = projectData.layers.toMutableList().apply {
                        val existingMasks = filter {
                            it.groupId == com.astral.typer.models.Layer.INPAINT_GROUP_ID
                        }
                        if (existingMasks.isNotEmpty()) {
                            removeAll(existingMasks)
                            addAll(0, existingMasks)
                        }
                        add(existingMasks.size, maskLayerModel)
                    }
                    val updatedProjectData = projectData.copy(layers = updatedLayers)
                    jsonFile.writeText(gson.toJson(updatedProjectData))

                    // Regenerate thumbnail with composited preview (original bg + mask patch)
                    val thumbBmp = decodeSampledBitmapFromFile(bgFile, 300, 300)
                    if (thumbBmp != null) {
                        val thumbComposite = Bitmap.createBitmap(thumbBmp.width, thumbBmp.height, Bitmap.Config.ARGB_8888)
                        val thumbCanvas = android.graphics.Canvas(thumbComposite)
                        thumbCanvas.drawBitmap(thumbBmp, 0f, 0f, null)
                        val sx = thumbBmp.width.toFloat() / bgBitmap.width.toFloat()
                        val sy = thumbBmp.height.toFloat() / bgBitmap.height.toFloat()
                        val thumbMatrix = Matrix().apply {
                            setScale(sx, sy)
                            preTranslate(patchBounds.left.toFloat(), patchBounds.top.toFloat())
                        }
                        thumbCanvas.drawBitmap(inpaintPatchBitmap, thumbMatrix, null)
                        saveBitmap(thumbComposite, thumbFile)
                        thumbComposite.recycle()
                        thumbBmp.recycle()
                    }

                    inpaintPatchBitmap.recycle()
                } else {
                    // Overwrite background.png
                    saveBitmap(inpaintedBg, bgFile)

                    // Regenerate thumbnail
                    val thumbBmp = decodeSampledBitmapFromFile(bgFile, 300, 300)
                    if (thumbBmp != null) {
                        saveBitmap(thumbBmp, thumbFile)
                        thumbBmp.recycle()
                    }
                }

                maskBitmap.recycle()

                // Invalidate thumbnail cache
                try {
                    val cacheDir = File(context.cacheDir, "thumbnails")
                    val cachePrefix = "${resolvedFile.name}.atd_"
                    cacheDir.listFiles()?.forEach { f ->
                        if (f.name.startsWith(cachePrefix) || f.name.startsWith(resolvedFile.name)) {
                            f.delete()
                        }
                    }
                    val legacyCacheFile = File(cacheDir, "${resolvedFile.name}.atd.png")
                    if (legacyCacheFile.exists()) legacyCacheFile.delete()
                } catch (e: Exception) {
                    e.printStackTrace()
                }

                // If originally a zip, re-zip to target file
                if (isZip && tempLoadDir != null) {
                    val tempZip = File(context.cacheDir, "temp_rezip_${System.currentTimeMillis()}.atd")
                    if (zipFolder(tempLoadDir, tempZip)) {
                        tempZip.copyTo(resolvedFile, overwrite = true)
                        tempZip.delete()
                    } else {
                        tempZip.delete()
                        inpaintedBg.recycle()
                        bgBitmap.recycle()
                        return@withContext false
                    }
                }

                inpaintedBg.recycle()
                bgBitmap.recycle()
                true
            } catch (e: Exception) {
                e.printStackTrace()
                false
            } finally {
                tempLoadDir?.deleteRecursively()
            }
        }
    }

    /**
     * Runs Auto Detect Text + Inpaint on the specified list of project files/directories.
     */
    suspend fun autoInpaintProjects(
        context: Context,
        projects: List<File>,
        bubbleProcessor: BubbleDetectorProcessor,
        inpaintManager: InpaintManager,
        engine: InpaintManager.Engine = InpaintManager.Engine.HYBRID,
        keepMaskLayer: Boolean = false,
        onProgress: (current: Int, total: Int, currentName: String) -> Unit = { _, _, _ -> }
    ): Pair<Int, Int> {
        val validProjects = projects.filter {
            it.name.endsWith(".atd") || isProjectDirectory(context, it)
        }.sortedWith { f1, f2 -> AlphanumComparator.compare(f1.name, f2.name) }

        if (validProjects.isEmpty()) return Pair(0, 0)

        val prefs = context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)
        val detectInside = prefs.getBoolean("inpaint_detect_text_inside", true)
        val detectOutside = prefs.getBoolean("inpaint_detect_text_outside", false)
        val maskPadding = prefs.getInt("inpaint_text_padding", 2)

        val allowedLabels = mutableSetOf<Long>()
        if (detectInside) allowedLabels.add(1L)
        if (detectOutside) allowedLabels.add(2L)
        if (allowedLabels.isEmpty()) {
            allowedLabels.add(1L)
            allowedLabels.add(2L)
        }

        var successCount = 0
        for ((index, proj) in validProjects.withIndex()) {
            onProgress(index + 1, validProjects.size, proj.name)
            val success = autoInpaintProject(context, proj, bubbleProcessor, inpaintManager, allowedLabels, maskPadding, engine, keepMaskLayer)
            if (success) successCount++
        }

        return Pair(successCount, validProjects.size)
    }

    /**
     * Runs Auto Detect Text + Inpaint on all project items inside the specified folder.
     */
    suspend fun autoInpaintFolder(
        context: Context,
        folder: File,
        bubbleProcessor: BubbleDetectorProcessor,
        inpaintManager: InpaintManager,
        engine: InpaintManager.Engine = InpaintManager.Engine.HYBRID,
        keepMaskLayer: Boolean = false,
        onProgress: (current: Int, total: Int, currentName: String) -> Unit = { _, _, _ -> }
    ): Pair<Int, Int> {
        val projects = getRecentProjects(context, folder).filter {
            it.name.endsWith(".atd") || isProjectDirectory(context, it)
        }

        return autoInpaintProjects(context, projects, bubbleProcessor, inpaintManager, engine, keepMaskLayer, onProgress)
    }

    /**
     * Runs the full Auto Translate workflow on a single project file/directory.
     * Returns Pair(success, updatedStoryHistory).
     */
    suspend fun autoTranslateProject(
        context: Context,
        projectFile: File,
        config: AutoTranslateWorkflow.Config,
        storyHistory: List<String>,
        bubbleProcessor: BubbleDetectorProcessor,
        inpaintManager: InpaintManager,
        apiClient: OpenAiTranslateClient,
        onProgress: (AutoTranslateWorkflow.Progress) -> Unit = {}
    ): Pair<Boolean, List<String>> {
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            var tempLoadDir: File? = null
            val projectDir: File

            try {
                var resolvedFile = projectFile
                if (projectFile.isDirectory && !File(projectFile, "project.json").exists()) {
                    val roots = mutableListOf<File>()
                    roots.add(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "AstralTyper/Project"))
                    roots.add(File(Environment.getExternalStorageDirectory(), "AstralTyper/Project"))
                    context.getExternalFilesDir("Projects")?.let { roots.add(it) }
                    roots.add(File(context.filesDir, "Projects"))
                    val uniqueRoots = roots.distinctBy { it.absolutePath }

                    var relativePath: String? = null
                    for (root in uniqueRoots.sortedByDescending { it.absolutePath.length }) {
                        if (projectFile.absolutePath.startsWith(root.absolutePath)) {
                            relativePath = projectFile.absolutePath.substring(root.absolutePath.length)
                            break
                        }
                    }
                    if (relativePath != null) {
                        for (root in uniqueRoots) {
                            val candidate = File(root, relativePath)
                            if (File(candidate, "project.json").exists()) {
                                resolvedFile = candidate
                                break
                            }
                        }
                    }
                }

                val isZip = !resolvedFile.isDirectory && (resolvedFile.extension.equals("atd", ignoreCase = true) || resolvedFile.extension.equals("zip", ignoreCase = true))
                val imagesDir: File
                if (isZip) {
                    val temp = File(context.cacheDir, "temp_translate_${System.currentTimeMillis()}_${(0..9999).random()}")
                    temp.mkdirs()
                    if (!unzip(resolvedFile, temp)) {
                        temp.deleteRecursively()
                        return@withContext Pair(false, storyHistory)
                    }
                    tempLoadDir = temp
                    projectDir = temp
                    imagesDir = File(temp, "images")
                } else {
                    projectDir = resolvedFile
                    imagesDir = File(resolvedFile, "images")
                }

                val bgFile = File(imagesDir, "background.png")
                if (!bgFile.exists()) {
                    return@withContext Pair(false, storyHistory)
                }

                val bgBitmap = BitmapFactory.decodeFile(bgFile.absolutePath)
                    ?: return@withContext Pair(false, storyHistory)

                val workflow = AutoTranslateWorkflow(context)
                val result = workflow.run(
                    sourceBitmap = bgBitmap,
                    config = config,
                    initialStoryHistory = storyHistory,
                    bubbleProcessor = bubbleProcessor,
                    inpaintManager = inpaintManager,
                    apiClient = apiClient,
                    onProgress = onProgress
                )

                val jsonFile = File(projectDir, "project.json")
                val projectData: ProjectData = if (jsonFile.exists()) {
                    try {
                        gson.fromJson(jsonFile.readText(), ProjectData::class.java)
                    } catch (_: Exception) {
                        ProjectData(bgBitmap.width, bgBitmap.height, Color.TRANSPARENT, emptyList())
                    }
                } else {
                    ProjectData(bgBitmap.width, bgBitmap.height, Color.TRANSPARENT, emptyList())
                }

                val updatedLayers = projectData.layers.toMutableList()
                val thumbFile = File(projectDir, "thumbnail.png")

                // 1. Save cleaned background or non-destructive Inpaint Mask layer(s)
                if (result.inpaintPatches.isNotEmpty()) {
                    val existingMasks = updatedLayers.filter {
                        it.groupId == com.astral.typer.models.Layer.INPAINT_GROUP_ID
                    }
                    if (existingMasks.isNotEmpty()) {
                        updatedLayers.removeAll(existingMasks)
                        updatedLayers.addAll(0, existingMasks)
                    }
                    var insertIdx = existingMasks.size
                    val thumbBmp = decodeSampledBitmapFromFile(bgFile, 300, 300)
                    val thumbComposite = thumbBmp?.let { Bitmap.createBitmap(it.width, it.height, Bitmap.Config.ARGB_8888) }
                    val thumbCanvas = thumbComposite?.let { android.graphics.Canvas(it) }
                    if (thumbBmp != null && thumbCanvas != null) {
                        thumbCanvas.drawBitmap(thumbBmp, 0f, 0f, null)
                    }

                    for ((pIdx, patchItem) in result.inpaintPatches.withIndex()) {
                        val maskImageName = "layer_inpaint_mask_${updatedLayers.size}_$pIdx.png"
                        val maskImageFile = File(imagesDir, maskImageName)
                        saveBitmap(patchItem.bitmap, maskImageFile)

                        val maskLayerModel = LayerModel(
                            type = "IMAGE",
                            x = patchItem.bounds.exactCenterX(),
                            y = patchItem.bounds.exactCenterY(),
                            rotation = 0f,
                            scaleX = 1f,
                            scaleY = 1f,
                            isVisible = true,
                            isLocked = true,
                            name = "Inpaint Mask",
                            groupId = com.astral.typer.models.Layer.INPAINT_GROUP_ID,
                            groupName = com.astral.typer.models.Layer.INPAINT_GROUP_NAME,
                            opacity = 255,
                            blendMode = "NORMAL",
                            isOpacityGradient = false,
                            opacityStart = 255,
                            opacityEnd = 0,
                            opacityAngle = 0,
                            imagePath = "images/$maskImageName"
                        )
                        updatedLayers.add(insertIdx++, maskLayerModel)

                        if (thumbBmp != null && thumbCanvas != null) {
                            val sx = thumbBmp.width.toFloat() / bgBitmap.width.toFloat()
                            val sy = thumbBmp.height.toFloat() / bgBitmap.height.toFloat()
                            val thumbMatrix = Matrix().apply {
                                setScale(sx, sy)
                                preTranslate(patchItem.bounds.left.toFloat(), patchItem.bounds.top.toFloat())
                            }
                            thumbCanvas.drawBitmap(patchItem.bitmap, thumbMatrix, null)
                        }
                        patchItem.bitmap.recycle()
                    }

                    if (thumbComposite != null) {
                        saveBitmap(thumbComposite, thumbFile)
                        thumbComposite.recycle()
                    }
                    thumbBmp?.recycle()
                } else if (result.cleanedFullBitmap != null) {
                    saveBitmap(result.cleanedFullBitmap, bgFile)
                    val thumbBmp = decodeSampledBitmapFromFile(bgFile, 300, 300)
                    if (thumbBmp != null) {
                        saveBitmap(thumbBmp, thumbFile)
                        thumbBmp.recycle()
                    }
                    result.cleanedFullBitmap.recycle()
                }

                // 2. Append editable TextLayers
                for (layer in result.textLayers) {
                    val spanModels = mutableListOf<SpanModel>()
                    val allSpans = layer.text.getSpans(0, layer.text.length, Any::class.java)
                    for (span in allSpans) {
                        val st = layer.text.getSpanStart(span)
                        val en = layer.text.getSpanEnd(span)
                        if (st < 0 || en <= st) continue
                        when (span) {
                            is android.text.style.StyleSpan -> {
                                when (span.style) {
                                    android.graphics.Typeface.BOLD -> spanModels.add(SpanModel("BOLD", st, en))
                                    android.graphics.Typeface.ITALIC -> spanModels.add(SpanModel("ITALIC", st, en))
                                    android.graphics.Typeface.BOLD_ITALIC -> {
                                        spanModels.add(SpanModel("BOLD", st, en))
                                        spanModels.add(SpanModel("ITALIC", st, en))
                                    }
                                }
                            }
                            is android.text.style.UnderlineSpan -> spanModels.add(SpanModel("UNDERLINE", st, en))
                            is android.text.style.StrikethroughSpan -> spanModels.add(SpanModel("STRIKE", st, en))
                        }
                    }

                    val textModel = LayerModel(
                        type = "TEXT",
                        x = layer.x, y = layer.y, rotation = layer.rotation, scaleX = layer.scaleX, scaleY = layer.scaleY,
                        isVisible = layer.isVisible, isLocked = layer.isLocked, isClipped = layer.isClipped, name = layer.name,
                        groupId = layer.groupId, groupName = layer.groupName,
                        opacity = layer.opacity, blendMode = layer.blendMode,
                        isOpacityGradient = layer.isOpacityGradient, opacityStart = layer.opacityStart, opacityEnd = layer.opacityEnd, opacityAngle = layer.opacityAngle,
                        text = layer.text.toString(),
                        spans = spanModels,
                        color = layer.color,
                        fontSize = layer.fontSize,
                        fontPath = layer.fontPath,
                        textAlign = layer.textAlign.name,
                        isJustified = layer.isJustified,
                        letterSpacing = layer.letterSpacing,
                        lineSpacing = layer.lineSpacing,
                        boxWidth = layer.boxWidth,
                        shadowColor = layer.shadowColor, shadowRadius = layer.shadowRadius, shadowDx = layer.shadowDx, shadowDy = layer.shadowDy,
                        isMotionShadow = layer.isMotionShadow, motionShadowAngle = layer.motionShadowAngle, motionShadowDistance = layer.motionShadowDistance,
                        motionShadowDx = layer.motionShadowDx, motionShadowDy = layer.motionShadowDy,
                        motionShadowThickness = layer.motionShadowThickness, motionShadowSmoothness = layer.motionShadowSmoothness, motionShadowKernelSize = layer.motionShadowKernelSize,
                        shadowThickness = layer.shadowThickness,
                        isGradient = layer.isGradient, gradientStartColor = layer.gradientStartColor, gradientEndColor = layer.gradientEndColor, gradientAngle = layer.gradientAngle,
                        hasMiddleColor = layer.hasMiddleColor, gradientMiddleColor = layer.gradientMiddleColor,
                        isGradientText = layer.isGradientText, isGradientStroke1 = layer.isGradientStroke1, isGradientStroke2 = layer.isGradientStroke2, isGradientStroke3 = layer.isGradientStroke3, isGradientShadow = layer.isGradientShadow,
                        strokeColor = layer.strokeColor, strokeWidth = layer.strokeWidth,
                        doubleStrokeColor = layer.doubleStrokeColor, doubleStrokeWidth = layer.doubleStrokeWidth,
                        tripleStrokeColor = layer.tripleStrokeColor, tripleStrokeWidth = layer.tripleStrokeWidth
                    ).apply {
                        textWeight = layer.textWeight
                    }
                    updatedLayers.add(textModel)
                }

                val updatedProjectData = projectData.copy(layers = updatedLayers)
                jsonFile.writeText(gson.toJson(updatedProjectData))

                // Invalidate thumbnail cache
                try {
                    val cacheDir = File(context.cacheDir, "thumbnails")
                    val cachePrefix = "${resolvedFile.name}.atd_"
                    cacheDir.listFiles()?.forEach { f ->
                        if (f.name.startsWith(cachePrefix) || f.name.startsWith(resolvedFile.name)) {
                            f.delete()
                        }
                    }
                } catch (_: Exception) {}

                if (isZip && tempLoadDir != null) {
                    val tempZip = File(context.cacheDir, "temp_rezip_tr_${System.currentTimeMillis()}.atd")
                    if (zipFolder(tempLoadDir, tempZip)) {
                        tempZip.copyTo(resolvedFile, overwrite = true)
                        tempZip.delete()
                    } else {
                        tempZip.delete()
                        bgBitmap.recycle()
                        return@withContext Pair(false, result.updatedStoryHistory)
                    }
                }

                bgBitmap.recycle()
                Pair(true, result.updatedStoryHistory)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
                Pair(false, storyHistory)
            } finally {
                tempLoadDir?.deleteRecursively()
            }
        }
    }

    /**
     * Runs Auto Translate across a list of projects sequentially, carrying story context across pages.
     */
    suspend fun autoTranslateProjects(
        context: Context,
        projects: List<File>,
        config: AutoTranslateWorkflow.Config,
        bubbleProcessor: BubbleDetectorProcessor,
        inpaintManager: InpaintManager,
        apiClient: OpenAiTranslateClient,
        onProgress: (current: Int, total: Int, currentName: String, stepDetail: String, stepPercent: Int) -> Unit = { _, _, _, _, _ -> }
    ): Pair<Int, Int> {
        val validProjects = projects.filter {
            it.name.endsWith(".atd") || isProjectDirectory(context, it)
        }.sortedWith { f1, f2 -> AlphanumComparator.compare(f1.name, f2.name) }

        if (validProjects.isEmpty()) return Pair(0, 0)

        var successCount = 0
        var storyHistory: List<String> = emptyList()

        for ((index, proj) in validProjects.withIndex()) {
            onProgress(index + 1, validProjects.size, proj.name, "Starting...", 0)
            val (ok, nextHistory) = autoTranslateProject(
                context = context,
                projectFile = proj,
                config = config,
                storyHistory = storyHistory,
                bubbleProcessor = bubbleProcessor,
                inpaintManager = inpaintManager,
                apiClient = apiClient
            ) { prog ->
                onProgress(index + 1, validProjects.size, proj.name, "${prog.phase}: ${prog.detail}", prog.percent)
            }
            storyHistory = nextHistory
            if (ok) successCount++
        }

        return Pair(successCount, validProjects.size)
    }

    /**
     * Runs Auto Translate across all projects inside a folder.
     */
    suspend fun autoTranslateFolder(
        context: Context,
        folder: File,
        config: AutoTranslateWorkflow.Config,
        bubbleProcessor: BubbleDetectorProcessor,
        inpaintManager: InpaintManager,
        apiClient: OpenAiTranslateClient,
        onProgress: (current: Int, total: Int, currentName: String, stepDetail: String, stepPercent: Int) -> Unit = { _, _, _, _, _ -> }
    ): Pair<Int, Int> {
        val projects = getRecentProjects(context, folder).filter {
            it.name.endsWith(".atd") || isProjectDirectory(context, it)
        }
        return autoTranslateProjects(context, projects, config, bubbleProcessor, inpaintManager, apiClient, onProgress)
    }
}

object AlphanumComparator : java.util.Comparator<String> {
    private fun isDigit(ch: Char): Boolean {
        return ch in '0'..'9'
    }

    private fun getChunk(s: String, slength: Int, marker: Int): String {
        val chunk = StringBuilder()
        var curMarker = marker
        var c = s[curMarker]
        chunk.append(c)
        curMarker++
        if (isDigit(c)) {
            while (curMarker < slength) {
                c = s[curMarker]
                if (!isDigit(c)) break
                chunk.append(c)
                curMarker++
            }
        } else {
            while (curMarker < slength) {
                c = s[curMarker]
                if (isDigit(c)) break
                chunk.append(c)
                curMarker++
            }
        }
        return chunk.toString()
    }

    override fun compare(s1: String, s2: String): Int {
        var thisMarker = 0
        var thatMarker = 0
        val s1Length = s1.length
        val s2Length = s2.length

        while (thisMarker < s1Length && thatMarker < s2Length) {
            val thisChunk = getChunk(s1, s1Length, thisMarker)
            thisMarker += thisChunk.length

            val thatChunk = getChunk(s2, s2Length, thatMarker)
            thatMarker += thatChunk.length

            var result = 0
            if (isDigit(thisChunk[0]) && isDigit(thatChunk[0])) {
                val thisChunkLength = thisChunk.length
                result = thisChunkLength - thatChunk.length
                if (result == 0) {
                    for (i in 0 until thisChunkLength) {
                        result = thisChunk[i].code - thatChunk[i].code
                        if (result != 0) {
                            return result
                        }
                    }
                }
            } else {
                result = thisChunk.compareTo(thatChunk)
            }

            if (result != 0) return result
        }

        return s1Length - s2Length
    }
}
