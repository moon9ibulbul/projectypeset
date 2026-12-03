package com.astral.typer.utils

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.SeekBar
import android.widget.Switch
import androidx.cardview.widget.CardView
import androidx.core.view.ViewCompat
import com.astral.typer.EditorActivity
import com.astral.typer.R
import com.astral.typer.views.AstralCanvasView
import com.google.android.material.card.MaterialCardView

/**
 * Authentic iOS 26 / HyperOS Liquid Glass rendering drawables and view-tree stylist.
 *
 * Renders multi-layer frosted glass surfaces (translucent body, curved top lens sheen,
 * diagonal specular rim highlight, subtle inner depth) over a sculpted satin-titanium
 * ambient backdrop.
 */
object LiquidGlassEffect {

    /**
     * Sculpted satin-titanium / warm-pearl curved ambient backdrop (inspired by iOS Liquid Glass
     * wallpaper depth) so translucent glass panels visibly refract light and depth behind them.
     */
    class LiquidGlassBackdropDrawable : Drawable() {
        private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ribbonPaint1 = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ribbonPaint2 = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ribbonStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        private val glowPaint1 = Paint(Paint.ANTI_ALIAS_FLAG)
        private val glowPaint2 = Paint(Paint.ANTI_ALIAS_FLAG)

        private val ribbonPath1 = Path()
        private val ribbonPath2 = Path()
        private var lastW = -1
        private var lastH = -1

        private fun rebuildShaders(w: Int, h: Int) {
            if (w <= 0 || h <= 0 || (w == lastW && h == lastH)) return
            lastW = w
            lastH = h
            val wf = w.toFloat()
            val hf = h.toFloat()

            basePaint.shader = LinearGradient(
                0f, 0f, wf * 0.85f, hf,
                intArrayOf(
                    Color.parseColor("#2A282B"),
                    Color.parseColor("#3F3B3A"),
                    Color.parseColor("#25262B"),
                    Color.parseColor("#181A20")
                ),
                floatArrayOf(0f, 0.35f, 0.72f, 1f),
                Shader.TileMode.CLAMP
            )

            // Upper-left luminous warm-platinum wave
            ribbonPath1.reset()
            ribbonPath1.moveTo(-wf * 0.1f, -hf * 0.05f)
            ribbonPath1.cubicTo(
                wf * 0.65f, hf * 0.06f,
                wf * 0.78f, hf * 0.34f,
                -wf * 0.1f, hf * 0.48f
            )
            ribbonPath1.close()

            ribbonPaint1.shader = LinearGradient(
                0f, 0f, wf * 0.75f, hf * 0.45f,
                intArrayOf(
                    Color.parseColor("#55EAE2DA"),
                    Color.parseColor("#30C8BEB5"),
                    Color.parseColor("#0D1C1E24")
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )

            // Lower-right sweeping titanium curve
            ribbonPath2.reset()
            ribbonPath2.moveTo(wf * 1.15f, hf * 0.28f)
            ribbonPath2.cubicTo(
                wf * 0.25f, hf * 0.48f,
                wf * 0.18f, hf * 0.82f,
                wf * 1.15f, hf * 0.96f
            )
            ribbonPath2.close()

            ribbonPaint2.shader = LinearGradient(
                wf, hf * 0.3f, wf * 0.15f, hf * 0.92f,
                intArrayOf(
                    Color.parseColor("#4CD9DCE3"),
                    Color.parseColor("#288F95A3"),
                    Color.parseColor("#1014171D")
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )

            ribbonStrokePaint.shader = LinearGradient(
                0f, 0f, wf, hf,
                intArrayOf(
                    Color.parseColor("#66FFFFFF"),
                    Color.parseColor("#22FFFFFF"),
                    Color.parseColor("#55FFFFFF")
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )

            glowPaint1.shader = RadialGradient(
                wf * 0.18f, hf * 0.16f, wf * 0.85f,
                intArrayOf(Color.parseColor("#38F5ECE2"), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )

            glowPaint2.shader = RadialGradient(
                wf * 0.88f, hf * 0.72f, wf * 0.9f,
                intArrayOf(Color.parseColor("#30C4D0E0"), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            val w = b.width()
            val h = b.height()
            if (w <= 0 || h <= 0) return
            rebuildShaders(w, h)

            canvas.save()
            canvas.translate(b.left.toFloat(), b.top.toFloat())
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), basePaint)
            canvas.drawCircle(w * 0.18f, h * 0.16f, w * 0.85f, glowPaint1)
            canvas.drawCircle(w * 0.88f, h * 0.72f, w * 0.9f, glowPaint2)
            canvas.drawPath(ribbonPath1, ribbonPaint1)
            canvas.drawPath(ribbonPath1, ribbonStrokePaint)
            canvas.drawPath(ribbonPath2, ribbonPaint2)
            canvas.drawPath(ribbonPath2, ribbonStrokePaint)
            canvas.restore()
        }

        override fun setAlpha(alpha: Int) {
            basePaint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            basePaint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.OPAQUE
    }

    /**
     * Multi-layer iOS 26 / HyperOS Liquid Glass surface drawable:
     * - Smoked translucent glass base + diagonal frosted sheen
     * - Curved top-edge specular lens gloss
     * - Diagonal bright-white-to-translucent specular rim highlight
     * - Subtle inner refraction border
     */
    class LiquidGlassDrawable(
        private val density: Float,
        private val cornerRadiusDp: Float = 18f,
        private val isPill: Boolean = false,
        private val isBrightActive: Boolean = false,
        private val isElevated: Boolean = false
    ) : Drawable() {

        private val baseTintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val frostGradientPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val topSheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val outerRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val innerRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

        private val rectF = RectF()
        private val sheenRectF = RectF()
        private val rimRectF = RectF()
        private val innerRimRectF = RectF()
        private val clipPath = Path()

        private var lastW = -1
        private var lastH = -1

        private fun rebuildForBounds(w: Int, h: Int) {
            if (w <= 0 || h <= 0 || (w == lastW && h == lastH)) return
            lastW = w
            lastH = h
            val wf = w.toFloat()
            val hf = h.toFloat()

            val strokeW = (if (isElevated) 1.35f else 1.15f) * density
            outerRimPaint.strokeWidth = strokeW
            innerRimPaint.strokeWidth = 0.75f * density

            rectF.set(0f, 0f, wf, hf)
            val halfStroke = strokeW * 0.5f
            rimRectF.set(halfStroke, halfStroke, wf - halfStroke, hf - halfStroke)
            val innerInset = strokeW + 0.5f * density
            innerRimRectF.set(innerInset, innerInset, wf - innerInset, hf - innerInset)
            sheenRectF.set(0f, 0f, wf, hf * 0.46f)

            if (isBrightActive) {
                // Active bright frosted white pill (like active Wi-Fi/Bluetooth tiles in HyperOS / iOS)
                baseTintPaint.color = Color.parseColor("#E4F4F6FA")
                frostGradientPaint.shader = LinearGradient(
                    0f, 0f, wf, hf,
                    intArrayOf(
                        Color.parseColor("#F5FFFFFF"),
                        Color.parseColor("#D8E8EDF5"),
                        Color.parseColor("#EBFFFFFF")
                    ),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP
                )
                topSheenPaint.shader = LinearGradient(
                    0f, 0f, 0f, hf * 0.46f,
                    intArrayOf(Color.parseColor("#88FFFFFF"), Color.TRANSPARENT),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
                outerRimPaint.shader = LinearGradient(
                    0f, 0f, wf, hf,
                    intArrayOf(
                        Color.parseColor("#FFFFFFFF"),
                        Color.parseColor("#66FFFFFF"),
                        Color.parseColor("#CCFFFFFF")
                    ),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
                innerRimPaint.color = Color.parseColor("#44FFFFFF")
            } else {
                // Neutral clear/smoked liquid glass (like iOS 26 widgets & HyperOS Control Center)
                baseTintPaint.color = if (isElevated) {
                    Color.parseColor("#661A1C22")
                } else {
                    Color.parseColor("#441B1D24")
                }
                frostGradientPaint.shader = LinearGradient(
                    0f, 0f, wf, hf,
                    intArrayOf(
                        Color.parseColor("#3BFFFFFF"),
                        Color.parseColor("#18FFFFFF"),
                        Color.parseColor("#29FFFFFF")
                    ),
                    floatArrayOf(0f, 0.48f, 1f),
                    Shader.TileMode.CLAMP
                )
                topSheenPaint.shader = LinearGradient(
                    0f, 0f, 0f, hf * 0.46f,
                    intArrayOf(Color.parseColor("#34FFFFFF"), Color.TRANSPARENT),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
                // Signature diagonal specular rim refraction highlight
                outerRimPaint.shader = LinearGradient(
                    0f, 0f, wf, hf,
                    intArrayOf(
                        Color.parseColor("#D8FFFFFF"),
                        Color.parseColor("#2EFFFFFF"),
                        Color.parseColor("#1AFFFFFF"),
                        Color.parseColor("#99FFFFFF")
                    ),
                    floatArrayOf(0f, 0.35f, 0.68f, 1f),
                    Shader.TileMode.CLAMP
                )
                innerRimPaint.color = Color.parseColor("#24FFFFFF")
            }
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            val w = b.width()
            val h = b.height()
            if (w <= 0 || h <= 0) return
            rebuildForBounds(w, h)

            val radius = if (isPill) {
                Math.min(w, h) * 0.5f
            } else {
                Math.min(cornerRadiusDp * density, Math.min(w, h) * 0.5f)
            }

            canvas.save()
            canvas.translate(b.left.toFloat(), b.top.toFloat())

            // 1. Translucent smoked-glass backing + frosted diagonal gradient
            canvas.drawRoundRect(rectF, radius, radius, baseTintPaint)
            canvas.drawRoundRect(rectF, radius, radius, frostGradientPaint)

            // 2. Curved top lens sheen clipped cleanly inside the rounded glass shape
            clipPath.reset()
            clipPath.addRoundRect(rectF, radius, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(clipPath)
            canvas.drawRect(sheenRectF, topSheenPaint)
            canvas.restore()

            // 3. Inner subtle thickness rim + signature diagonal specular outer glass rim
            val innerR = (radius - 1.5f * density).coerceAtLeast(0f)
            canvas.drawRoundRect(innerRimRectF, innerR, innerR, innerRimPaint)
            canvas.drawRoundRect(rimRectF, radius, radius, outerRimPaint)

            canvas.restore()
        }

        override fun setAlpha(alpha: Int) {
            baseTintPaint.alpha = alpha
            frostGradientPaint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            baseTintPaint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    fun isLiquidGlassTheme(context: Context): Boolean {
        val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        return prefs.getString("app_theme", "Light Grey") == "Liquid Glass"
    }

    /**
     * Applies Liquid Glass visual styling to an Activity's window and inflated view hierarchy.
     */
    fun applyToActivity(activity: Activity) {
        if (!isLiquidGlassTheme(activity)) return
        val contentRoot = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val rootView = contentRoot.getChildAt(0) ?: return
        val density = activity.resources.displayMetrics.density

        val isEditor = activity is EditorActivity
        if (!isEditor) {
            val backdrop = LiquidGlassBackdropDrawable()
            activity.window.setBackgroundDrawable(backdrop)
            rootView.background = LiquidGlassBackdropDrawable()
        }

        val surfaceColor = ThemeUtils.getColorFromAttr(activity, R.attr.appSurfaceColor)
        val buttonColor = ThemeUtils.getColorFromAttr(activity, R.attr.appButtonBgColor)
        val cardColor = ThemeUtils.getColorFromAttr(activity, R.attr.appCardBgColor)
        val inputColor = ThemeUtils.getColorFromAttr(activity, R.attr.appInputBgColor)
        val importBtnColor = ThemeUtils.getColorFromAttr(activity, R.attr.appImportBtnColor)

        styleViewTree(
            view = rootView,
            isRoot = true,
            density = density,
            surfaceColor = surfaceColor,
            buttonColor = buttonColor,
            cardColor = cardColor,
            inputColor = inputColor,
            importBtnColor = importBtnColor
        )
    }

    /**
     * Applies Liquid Glass surface + real Android 12+ window blur behind a Dialog.
     */
    fun applyToDialog(context: Context, dialog: Dialog, rootView: View) {
        if (!isLiquidGlassTheme(context)) return
        val density = context.resources.displayMetrics.density
        rootView.background = LiquidGlassDrawable(
            density = density,
            cornerRadiusDp = 22f,
            isElevated = true
        )
        dialog.window?.let { win ->
            win.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                win.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                win.attributes = win.attributes.apply {
                    blurBehindRadius = 40
                }
            }
        }
        val surfaceColor = ThemeUtils.getColorFromAttr(context, R.attr.appSurfaceColor)
        val buttonColor = ThemeUtils.getColorFromAttr(context, R.attr.appButtonBgColor)
        val cardColor = ThemeUtils.getColorFromAttr(context, R.attr.appCardBgColor)
        val inputColor = ThemeUtils.getColorFromAttr(context, R.attr.appInputBgColor)
        val importBtnColor = ThemeUtils.getColorFromAttr(context, R.attr.appImportBtnColor)
        styleViewTree(
            view = rootView,
            isRoot = true,
            density = density,
            surfaceColor = surfaceColor,
            buttonColor = buttonColor,
            cardColor = cardColor,
            inputColor = inputColor,
            importBtnColor = importBtnColor
        )
    }

    private fun styleViewTree(
        view: View,
        isRoot: Boolean,
        density: Float,
        surfaceColor: Int,
        buttonColor: Int,
        cardColor: Int,
        inputColor: Int,
        importBtnColor: Int
    ) {
        if (view is AstralCanvasView || view is SeekBar || view is ProgressBar ||
            view is CheckBox || view is RadioButton || view is Switch
        ) {
            return
        }

        if (!isRoot) {
            when (view) {
                is MaterialCardView -> {
                    view.setCardBackgroundColor(Color.TRANSPARENT)
                    view.strokeWidth = 0
                    view.cardElevation = 0f
                    view.background = LiquidGlassDrawable(density = density, cornerRadiusDp = 16f)
                }
                is CardView -> {
                    view.setCardBackgroundColor(Color.TRANSPARENT)
                    view.cardElevation = 0f
                    view.background = LiquidGlassDrawable(density = density, cornerRadiusDp = 16f)
                }
                is Button -> {
                    val tintColor = ViewCompat.getBackgroundTintList(view)?.defaultColor
                    val isBright = tintColor == importBtnColor || view.id == R.id.btnImportImage
                    ViewCompat.setBackgroundTintList(view, null)
                    view.stateListAnimator = null
                    view.background = LiquidGlassDrawable(
                        density = density,
                        cornerRadiusDp = 24f,
                        isPill = true,
                        isBrightActive = isBright
                    )
                }
                is EditText -> {
                    ViewCompat.setBackgroundTintList(view, null)
                    view.background = LiquidGlassDrawable(
                        density = density,
                        cornerRadiusDp = 12f
                    )
                }
                is ImageView -> {
                    if (view.id == R.id.btnSettings) {
                        view.background = LiquidGlassDrawable(
                            density = density,
                            cornerRadiusDp = 24f,
                            isPill = true
                        )
                    }
                }
                else -> {
                    val bg = view.background
                    val tintColor = ViewCompat.getBackgroundTintList(view)?.defaultColor
                    val isGlassCandidate = when {
                        bg is LiquidGlassDrawable || bg is LiquidGlassBackdropDrawable -> false
                        bg is GradientDrawable -> true
                        bg is ColorDrawable && (
                            bg.color == surfaceColor ||
                                bg.color == buttonColor ||
                                bg.color == cardColor ||
                                bg.color == inputColor
                            ) -> true
                        tintColor != null && (
                            tintColor == surfaceColor ||
                                tintColor == buttonColor ||
                                tintColor == cardColor ||
                                tintColor == inputColor
                            ) -> true
                        else -> false
                    }
                    if (isGlassCandidate) {
                        val isBar = view.id == R.id.topBar || view.id == R.id.toolbar
                        ViewCompat.setBackgroundTintList(view, null)
                        view.background = LiquidGlassDrawable(
                            density = density,
                            cornerRadiusDp = if (isBar) 0f else 18f,
                            isElevated = true
                        )
                    }
                }
            }
        }

        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                styleViewTree(
                    view = view.getChildAt(i),
                    isRoot = false,
                    density = density,
                    surfaceColor = surfaceColor,
                    buttonColor = buttonColor,
                    cardColor = cardColor,
                    inputColor = inputColor,
                    importBtnColor = importBtnColor
                )
            }
        }
    }
}
