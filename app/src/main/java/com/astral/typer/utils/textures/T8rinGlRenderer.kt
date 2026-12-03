package com.astral.typer.utils.textures

import android.graphics.Bitmap
import android.graphics.Color
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Lightweight, persistent single-thread EGL14 + GLES20 offscreen renderer
 * for all T8RIN procedural pattern and 3D raymarch shaders.
 */
object T8rinGlRenderer {

    private const val VERTEX_SHADER = """
        attribute vec4 position;
        attribute vec2 inputTextureCoordinate;
        varying vec2 textureCoordinate;
        void main() {
            gl_Position = position;
            textureCoordinate = inputTextureCoordinate;
        }
    """

    // Vertex (-1,-1) writes to GL framebuffer row 0 -> glReadPixels row 0 -> Android Bitmap top row (y=0).
    // Mapping (-1,-1) -> uv(0,0) and (1,1) -> uv(1,1) matches top-left UV origin with zero CPU row flip.
    private val QUAD_VERTICES = floatArrayOf(
        -1f, -1f,
         1f, -1f,
        -1f,  1f,
         1f,  1f
    )

    private val QUAD_TEX_COORDS = floatArrayOf(
        0f, 0f,
        1f, 0f,
        0f, 1f,
        1f, 1f
    )

    private val glExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "T8rinGlRenderer").apply { isDaemon = true }
    }

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglConfig: EGLConfig? = null
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var surfaceWidth = 0
    private var surfaceHeight = 0

    private var vertexBuffer: FloatBuffer? = null
    private var texCoordBuffer: FloatBuffer? = null
    private var vertexShaderId: Int = 0
    private var dummyTextureId: Int = 0
    private var pixelBuffer: ByteBuffer? = null
    private var pixelBufferCapacity = 0

    // LRU cache of compiled GL programs keyed by shader name
    private val programCache = object : LinkedHashMap<String, Int>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>): Boolean {
            if (size > 32) {
                if (eldest.value != 0) {
                    GLES20.glDeleteProgram(eldest.value)
                }
                return true
            }
            return false
        }
    }

    fun render(
        patternId: String,
        config: T8rinTextureConfig,
        width: Int,
        height: Int,
        forThumbnail: Boolean = false
    ): Bitmap? {
        val key = patternId.removePrefix("t8rin:")
        val patternType = T8rinPatternType.values().find { it.name == key }
        val raymarchType = if (patternType == null) T8rinRaymarchType.values().find { it.name == key } else null
        if (patternType == null && raymarchType == null) return null

        return try {
            glExecutor.submit(Callable {
                renderOnGlThread(patternType, raymarchType, config, width, height, forThumbnail)
            }).get()
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun ensureEgl(width: Int, height: Int): Boolean {
        if (eglDisplay === EGL14.EGL_NO_DISPLAY) {
            val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display === EGL14.EGL_NO_DISPLAY) return false
            val version = IntArray(2)
            if (!EGL14.eglInitialize(display, version, 0, version, 1)) return false

            val configAttribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] <= 0) {
                return false
            }
            val cfg = configs[0] ?: return false
            val ctxAttribs = intArrayOf(
                EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
                EGL14.EGL_NONE
            )
            val context = EGL14.eglCreateContext(display, cfg, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            if (context === EGL14.EGL_NO_CONTEXT) return false

            eglDisplay = display
            eglConfig = cfg
            eglContext = context
        }

        if (eglSurface === EGL14.EGL_NO_SURFACE || surfaceWidth != width || surfaceHeight != height) {
            if (eglSurface !== EGL14.EGL_NO_SURFACE) {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroySurface(eglDisplay, eglSurface)
                eglSurface = EGL14.EGL_NO_SURFACE
            }
            val surfaceAttribs = intArrayOf(
                EGL14.EGL_WIDTH, width,
                EGL14.EGL_HEIGHT, height,
                EGL14.EGL_NONE
            )
            val surface = EGL14.eglCreatePbufferSurface(eglDisplay, eglConfig, surfaceAttribs, 0)
            if (surface === EGL14.EGL_NO_SURFACE) return false
            eglSurface = surface
            surfaceWidth = width
            surfaceHeight = height
        }

        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
            return false
        }

        if (vertexBuffer == null) {
            vertexBuffer = ByteBuffer.allocateDirect(QUAD_VERTICES.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply { put(QUAD_VERTICES); position(0) }
            texCoordBuffer = ByteBuffer.allocateDirect(QUAD_TEX_COORDS.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply { put(QUAD_TEX_COORDS); position(0) }
        }

        if (vertexShaderId == 0) {
            vertexShaderId = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
            if (vertexShaderId == 0) return false
        }

        if (dummyTextureId == 0) {
            val tex = IntArray(1)
            GLES20.glGenTextures(1, tex, 0)
            dummyTextureId = tex[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, dummyTextureId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
            val onePixel = ByteBuffer.allocateDirect(4).apply {
                put(byteArrayOf(0, 0, 0, 0))
                position(0)
            }
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 1, 1, 0,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, onePixel
            )
        }

        return true
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        if (shader == 0) return 0
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            GLES20.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    private fun getOrCreateProgram(cacheKey: String, fragmentSource: String): Int {
        programCache[cacheKey]?.let { return it }
        val fragShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        if (fragShader == 0) return 0

        val program = GLES20.glCreateProgram()
        if (program == 0) {
            GLES20.glDeleteShader(fragShader)
            return 0
        }
        GLES20.glAttachShader(program, vertexShaderId)
        GLES20.glAttachShader(program, fragShader)
        GLES20.glLinkProgram(program)
        GLES20.glDeleteShader(fragShader)

        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == 0) {
            GLES20.glDeleteProgram(program)
            return 0
        }
        programCache[cacheKey] = program
        return program
    }

    private fun setUniformFloat(program: Int, name: String, value: Float) {
        val loc = GLES20.glGetUniformLocation(program, name)
        if (loc >= 0) GLES20.glUniform1f(loc, value)
    }

    private fun setUniformVec2(program: Int, name: String, x: Float, y: Float) {
        val loc = GLES20.glGetUniformLocation(program, name)
        if (loc >= 0) GLES20.glUniform2f(loc, x, y)
    }

    private fun setUniformColor(program: Int, name: String, color: Int) {
        val loc = GLES20.glGetUniformLocation(program, name)
        if (loc >= 0) {
            GLES20.glUniform4f(
                loc,
                Color.red(color) / 255f,
                Color.green(color) / 255f,
                Color.blue(color) / 255f,
                Color.alpha(color) / 255f
            )
        }
    }

    private fun renderOnGlThread(
        patternType: T8rinPatternType?,
        raymarchType: T8rinRaymarchType?,
        config: T8rinTextureConfig,
        width: Int,
        height: Int,
        forThumbnail: Boolean
    ): Bitmap? {
        if (!ensureEgl(width, height)) return null

        val program = if (patternType != null) {
            getOrCreateProgram("p:${patternType.name}", patternShader(patternType))
        } else {
            getOrCreateProgram("r:${raymarchType!!.name}", raymarchShader(raymarchType))
        }
        if (program == 0) return null

        GLES20.glViewport(0, 0, width, height)
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)

        if (patternType != null) {
            val frequency = patternType.resolveFrequency(config.frequency)
            patternType.resolve(config.values).forEach { (name, value) ->
                setUniformFloat(program, name, value)
            }
            setUniformFloat(program, "frequency", frequency)
            setUniformFloat(program, "pixelWidth", frequency / minOf(width, height).toFloat())
            setUniformVec2(
                program,
                "aspect",
                width.toFloat() / minOf(width, height).toFloat(),
                height.toFloat() / minOf(width, height).toFloat()
            )
            when (patternType.placement) {
                T8rinPatternPlacement.Canvas -> {
                    setUniformFloat(program, "offsetX", config.offsetX.takeIf { it.isFinite() }?.coerceIn(-1f, 1f) ?: 0f)
                    setUniformFloat(program, "offsetY", config.offsetY.takeIf { it.isFinite() }?.coerceIn(-1f, 1f) ?: 0f)
                }
                T8rinPatternPlacement.Phase -> {
                    setUniformFloat(program, "phaseX", config.phaseX.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f)
                }
                T8rinPatternPlacement.PhaseXY -> {
                    setUniformFloat(program, "phaseX", config.phaseX.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f)
                    setUniformFloat(program, "phaseY", config.phaseY.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f)
                }
                T8rinPatternPlacement.None -> Unit
            }
            if (patternType.hasRotation) {
                setUniformFloat(program, "rotation", config.shaderRotation.takeIf { it.isFinite() }?.coerceIn(-180f, 180f) ?: 0f)
            } else {
                setUniformFloat(program, "rotation", 0f)
            }
            val colors = if (config.colors.isNotEmpty()) config.colors else patternType.defaultColors
            repeat(4) { idx ->
                val c = colors.getOrElse(idx) { patternType.defaultColors.getOrElse(idx) { Color.WHITE } }
                setUniformColor(program, "color${idx + 1}", c)
            }
        } else {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, dummyTextureId)
            val texLoc = GLES20.glGetUniformLocation(program, "inputImageTexture2")
            if (texLoc >= 0) GLES20.glUniform1i(texLoc, 0)

            setUniformFloat(program, "aspect", width.toFloat() / height.toFloat())
            setUniformFloat(program, "hasEnvironment", 0f)
            setUniformFloat(program, "innerRadius", config.innerRadius.coerceIn(0.5f, 1.2f))
            setUniformFloat(program, "objectSize", config.objectSize.coerceIn(0.25f, 2.5f))
            setUniformFloat(program, "thickness", config.thickness.coerceIn(0.03f, 0.4f))
            setUniformFloat(program, "roundness", config.roundness.coerceIn(0f, 0.2f))
            setUniformFloat(program, "count", config.count.toFloat().coerceIn(1f, 12f))
            setUniformFloat(program, "rotationX", config.rotationX.coerceIn(-180f, 180f))
            setUniformFloat(program, "rotationY", config.rotationY.coerceIn(-180f, 180f))
            setUniformFloat(program, "rotationZ", config.rotationZ.coerceIn(-180f, 180f))
            setUniformFloat(program, "cameraDistance", config.cameraDistance.coerceIn(1.5f, 8f))
            setUniformFloat(program, "cameraYaw", config.cameraYaw.coerceIn(-180f, 180f))
            setUniformFloat(program, "cameraPitch", config.cameraPitch.coerceIn(-80f, 80f))
            setUniformFloat(program, "fieldOfView", config.fieldOfView.coerceIn(20f, 90f))
            setUniformFloat(program, "metallic", config.metallic.coerceIn(0f, 1f))
            setUniformFloat(program, "roughness", config.roughness.coerceIn(0.03f, 1f))
            setUniformFloat(program, "transmission", config.transmission.coerceIn(0f, 1f))
            setUniformFloat(program, "lightAngle", config.lightAngle.coerceIn(-180f, 180f))
            setUniformFloat(program, "lightElevation", config.lightElevation.coerceIn(-80f, 80f))
            setUniformColor(program, "objectColor", config.objectColor)
            setUniformColor(program, "backgroundColor", config.backgroundColor)
        }

        val posLoc = GLES20.glGetAttribLocation(program, "position")
        val texCoordLoc = GLES20.glGetAttribLocation(program, "inputTextureCoordinate")
        if (posLoc >= 0) {
            GLES20.glEnableVertexAttribArray(posLoc)
            GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)
        }
        if (texCoordLoc >= 0) {
            GLES20.glEnableVertexAttribArray(texCoordLoc)
            GLES20.glVertexAttribPointer(texCoordLoc, 2, GLES20.GL_FLOAT, false, 0, texCoordBuffer)
        }

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        if (posLoc >= 0) GLES20.glDisableVertexAttribArray(posLoc)
        if (texCoordLoc >= 0) GLES20.glDisableVertexAttribArray(texCoordLoc)

        val requiredBytes = width * height * 4
        if (pixelBuffer == null || pixelBufferCapacity < requiredBytes) {
            pixelBuffer = ByteBuffer.allocateDirect(requiredBytes).order(ByteOrder.nativeOrder())
            pixelBufferCapacity = requiredBytes
        }
        val buf = pixelBuffer!!
        buf.position(0)
        GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
        buf.position(0)

        val argbBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        argbBitmap.copyPixelsFromBuffer(buf)

        return if (forThumbnail) {
            val rgb565 = argbBitmap.copy(Bitmap.Config.RGB_565, false)
            argbBitmap.recycle()
            rgb565
        } else {
            argbBitmap
        }
    }
}
