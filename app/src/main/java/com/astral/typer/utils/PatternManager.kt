package com.astral.typer.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.util.LruCache
import com.astral.typer.utils.textures.T8rinGlRenderer
import com.astral.typer.utils.textures.T8rinPatternType
import com.astral.typer.utils.textures.T8rinRaymarchType
import com.astral.typer.utils.textures.T8rinTextureConfig
import com.caverock.androidsvg.SVG
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.charset.Charset

object PatternManager {

    const val T8RIN_PREFIX = "t8rin:"
    private const val T8RIN_THUMB_SIZE = 96
    private const val T8RIN_TILE_SIZE = 512

    private val bitmapCache = LruCache<String, Bitmap>(36)
    private val thumbnailCache = LruCache<String, Bitmap>(120)

    fun isT8rinPattern(patternName: String?): Boolean =
        patternName?.startsWith(T8RIN_PREFIX) == true

    fun findT8rinPatternType(patternName: String?): T8rinPatternType? {
        if (!isT8rinPattern(patternName)) return null
        val key = patternName!!.removePrefix(T8RIN_PREFIX)
        return T8rinPatternType.values().find { it.name == key }
    }

    fun findT8rinRaymarchType(patternName: String?): T8rinRaymarchType? {
        if (!isT8rinPattern(patternName)) return null
        val key = patternName!!.removePrefix(T8RIN_PREFIX)
        return T8rinRaymarchType.values().find { it.name == key }
    }

    fun getDisplayName(patternId: String): String {
        if (isT8rinPattern(patternId)) {
            findT8rinPatternType(patternId)?.let { return it.displayName }
            findT8rinRaymarchType(patternId)?.let { return it.displayName }
            return patternId.removePrefix(T8RIN_PREFIX)
        }
        return patternId.substringAfterLast("/").substringBeforeLast(".")
    }

    fun listPatterns(context: Context): List<String> {
        val svgPatterns = mutableListOf<String>()
        try {
            val root = "patterns"
            context.assets.list(root)?.forEach { dir ->
                context.assets.list("$root/$dir")?.forEach { file ->
                    if (file.endsWith(".svg")) {
                        svgPatterns.add("$root/$dir/$file")
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        val result = svgPatterns.sorted().toMutableList()
        T8rinPatternType.values().forEach { type ->
            result.add("$T8RIN_PREFIX${type.name}")
        }
        T8rinRaymarchType.values().forEach { type ->
            result.add("$T8RIN_PREFIX${type.name}")
        }
        return result
    }

    private fun loadSvgAsString(context: Context, assetPath: String): String? {
        return try {
            val inputStream: InputStream = context.assets.open(assetPath)
            val size: Int = inputStream.available()
            val buffer = ByteArray(size)
            inputStream.read(buffer)
            inputStream.close()
            String(buffer, Charset.forName("UTF-8"))
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    fun getPatternBitmap(
        context: Context,
        assetPath: String,
        color: Int,
        patternParams: String? = null
    ): Bitmap? {
        if (isT8rinPattern(assetPath)) {
            val cacheKey = "$assetPath|${patternParams ?: ""}"
            val cached = bitmapCache.get(cacheKey)
            if (cached != null && !cached.isRecycled) return cached

            val config = T8rinTextureConfig.fromJson(patternParams, assetPath)
            val bmp = T8rinGlRenderer.render(
                patternId = assetPath,
                config = config,
                width = T8RIN_TILE_SIZE,
                height = T8RIN_TILE_SIZE,
                forThumbnail = false
            ) ?: return null
            bitmapCache.put(cacheKey, bmp)
            return bmp
        }

        val cacheKey = "$assetPath-${Integer.toHexString(color)}"
        val cached = bitmapCache.get(cacheKey)
        if (cached != null && !cached.isRecycled) return cached

        val svgString = loadSvgAsString(context, assetPath) ?: return null

        // Color Manipulation
        val hexColor = String.format("#%06X", 0xFFFFFF and color)

        val manipulatedSvg = svgString
            .replace("<%= background %>", "none")
            .replace("<%= foreground %>", hexColor)
            .replace("fill='#fff'", "fill='none'")
            .replace("fill=\"#fff\"", "fill=\"none\"")
            .replace("stroke='#aaa'", "stroke='$hexColor'")
            .replace("stroke=\"#aaa\"", "stroke=\"$hexColor\"")
            .replace("stroke='#000'", "stroke='$hexColor'")
            .replace("stroke=\"#000\"", "stroke=\"$hexColor\"")
            .replace("fill='#000'", "fill='$hexColor'")
            .replace("fill=\"#000\"", "fill=\"$hexColor\"")

        return try {
            val svg = SVG.getFromString(manipulatedSvg)

            // Use intrinsic dimensions if available, otherwise default to 20x20 for patterns
            val w = if (svg.documentWidth > 0) svg.documentWidth.toInt() else 20
            val h = if (svg.documentHeight > 0) svg.documentHeight.toInt() else 20

            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            svg.renderToCanvas(canvas)

            bitmapCache.put(cacheKey, bitmap)
            bitmap
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    fun getCachedSampleBitmap(assetPath: String, color: Int, size: Int = 150): Bitmap? {
        if (isT8rinPattern(assetPath)) {
            val cached = thumbnailCache.get(assetPath)
            return if (cached != null && !cached.isRecycled) cached else null
        }
        val cacheKey = "sample-$assetPath-${Integer.toHexString(color)}-$size"
        val cached = bitmapCache.get(cacheKey)
        return if (cached != null && !cached.isRecycled) cached else null
    }

    fun getPatternSampleBitmap(context: Context, assetPath: String, color: Int, size: Int = 150): Bitmap? {
        if (isT8rinPattern(assetPath)) {
            val cached = thumbnailCache.get(assetPath)
            if (cached != null && !cached.isRecycled) return cached

            val thumbDir = File(context.cacheDir, "t8rin_thumbs_v1")
            val safeName = assetPath.removePrefix(T8RIN_PREFIX)
            val thumbFile = File(thumbDir, "$safeName.jpg")
            if (thumbFile.exists() && thumbFile.length() > 0L) {
                val opts = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                val decoded = BitmapFactory.decodeFile(thumbFile.absolutePath, opts)
                if (decoded != null) {
                    thumbnailCache.put(assetPath, decoded)
                    return decoded
                }
            }

            val defaultConfig = T8rinTextureConfig.defaultForId(assetPath)
            val rendered = T8rinGlRenderer.render(
                patternId = assetPath,
                config = defaultConfig,
                width = T8RIN_THUMB_SIZE,
                height = T8RIN_THUMB_SIZE,
                forThumbnail = true
            ) ?: return null

            thumbnailCache.put(assetPath, rendered)
            try {
                if (!thumbDir.exists()) thumbDir.mkdirs()
                FileOutputStream(thumbFile).use { fos ->
                    rendered.compress(Bitmap.CompressFormat.JPEG, 82, fos)
                }
            } catch (_: Exception) {
                // Disk cache is best-effort
            }
            return rendered
        }

        val cacheKey = "sample-$assetPath-${Integer.toHexString(color)}-$size"
        val cached = bitmapCache.get(cacheKey)
        if (cached != null && !cached.isRecycled) return cached

        val patternBmp = getPatternBitmap(context, assetPath, color) ?: return null

        val sampleBmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sampleBmp)

        // Fill with pattern
        val shader = android.graphics.BitmapShader(patternBmp, android.graphics.Shader.TileMode.REPEAT, android.graphics.Shader.TileMode.REPEAT)
        val paint = android.graphics.Paint()
        paint.shader = shader
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)

        bitmapCache.put(cacheKey, sampleBmp)
        return sampleBmp
    }

    fun clearCache() {
        bitmapCache.evictAll()
        thumbnailCache.evictAll()
    }
}
