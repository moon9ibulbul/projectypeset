package com.astral.typer.views

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import com.astral.typer.R
import com.astral.typer.utils.ThemeUtils

/**
 * Fluid stacked thumbnail preview for project folders.
 * Displays up to 4 thumbnails tightly stacked at rest, and smoothly fans them out
 * when pressed so the user can peek at up to 3 additional preview thumbnails.
 */
class FolderStackThumbnailView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var thumbnails: List<Bitmap> = emptyList()
    private var expandProgress: Float = 0f
    private var animator: ValueAnimator? = null
    private var isExpandedState: Boolean = false

    private val density = resources.displayMetrics.density
    private val cornerRadius = 8f * density

    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val outerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
        color = Color.argb(150, 0, 0, 0)
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.0f * density
        color = Color.argb(225, 255, 255, 255)
    }
    private val innerBorderRect = RectF()
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(65, 0, 0, 0)
    }
    private val cardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(255, 38, 38, 44)
    }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(170, 0, 0, 0)
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 10f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private val clipPath = Path()
    private val cardRect = RectF()
    private val shadowRect = RectF()
    private val srcRect = Rect()
    private var totalItemCount: Int = 0

    fun setThumbnails(bitmaps: List<Bitmap>, totalCount: Int = bitmaps.size) {
        thumbnails = bitmaps.filter { !it.isRecycled }.take(4)
        totalItemCount = totalCount
        invalidate()
    }

    fun clearThumbnails() {
        thumbnails = emptyList()
        totalItemCount = 0
        expandProgress = 0f
        isExpandedState = false
        animator?.cancel()
        invalidate()
    }

    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed)
        animateExpanded(pressed)
    }

    fun animateExpanded(expanded: Boolean) {
        if (isExpandedState == expanded) return
        isExpandedState = expanded
        animator?.cancel()
        val target = if (expanded) 1f else 0f
        animator = ValueAnimator.ofFloat(expandProgress, target).apply {
            duration = if (expanded) 240L else 200L
            interpolator = if (expanded) OvershootInterpolator(1.15f) else DecelerateInterpolator()
            addUpdateListener {
                expandProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        animator?.cancel()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val validThumbs = thumbnails.filter { !it.isRecycled }
        if (validThumbs.isEmpty()) {
            drawEmptyFolderPlaceholder(canvas, w, h)
            return
        }

        val count = validThumbs.size
        val cx = w / 2f
        val cy = h / 2f
        val baseSize = minOf(w, h) * 0.72f
        val t = expandProgress

        // Draw back-to-front so index 0 stays on top
        for (i in (count - 1) downTo 0) {
            val bmp = validThumbs[i]

            // Tightly stacked resting offsets vs wide fanned-out expanded offsets
            val restDx: Float
            val restDy: Float
            val restRot: Float
            val restScale: Float

            val expDx: Float
            val expDy: Float
            val expRot: Float
            val expScale: Float

            when (count) {
                1 -> {
                    restDx = 0f; restDy = 0f; restRot = 0f; restScale = 1.0f
                    expDx = 0f; expDy = 0f; expRot = 0f; expScale = 1.05f
                }
                2 -> {
                    if (i == 0) {
                        restDx = 0f; restDy = 2f * density; restRot = 1.5f; restScale = 0.96f
                        expDx = w * 0.14f; expDy = h * 0.05f; expRot = 10f; expScale = 0.84f
                    } else {
                        restDx = -4f * density; restDy = -4f * density; restRot = -4f; restScale = 0.90f
                        expDx = -w * 0.16f; expDy = -h * 0.05f; expRot = -12f; expScale = 0.80f
                    }
                }
                3 -> {
                    when (i) {
                        0 -> {
                            restDx = 0f; restDy = 3f * density; restRot = 0f; restScale = 0.96f
                            expDx = 0f; expDy = h * 0.12f; expRot = 0f; expScale = 0.78f
                        }
                        1 -> {
                            restDx = -4.5f * density; restDy = -3f * density; restRot = -4f; restScale = 0.90f
                            expDx = -w * 0.20f; expDy = -h * 0.08f; expRot = -14f; expScale = 0.74f
                        }
                        else -> {
                            restDx = 4.5f * density; restDy = -5f * density; restRot = 4.5f; restScale = 0.85f
                            expDx = w * 0.20f; expDy = -h * 0.08f; expRot = 14f; expScale = 0.74f
                        }
                    }
                }
                else -> { // 4 thumbnails (front + 3 peeking previews)
                    when (i) {
                        0 -> {
                            restDx = 0f; restDy = 4f * density; restRot = 0f; restScale = 0.95f
                            expDx = 0f; expDy = h * 0.15f; expRot = 0f; expScale = 0.74f
                        }
                        1 -> {
                            restDx = -4f * density; restDy = -2f * density; restRot = -3.5f; restScale = 0.90f
                            expDx = -w * 0.22f; expDy = -h * 0.02f; expRot = -16f; expScale = 0.70f
                        }
                        2 -> {
                            restDx = 4f * density; restDy = -4.5f * density; restRot = 3.5f; restScale = 0.86f
                            expDx = w * 0.22f; expDy = -h * 0.02f; expRot = 16f; expScale = 0.70f
                        }
                        else -> {
                            restDx = 0f; restDy = -8f * density; restRot = -1.5f; restScale = 0.82f
                            expDx = 0f; expDy = -h * 0.19f; expRot = -3f; expScale = 0.68f
                        }
                    }
                }
            }

            val dx = lerp(restDx, expDx, t)
            val dy = lerp(restDy, expDy, t)
            val rot = lerp(restRot, expRot, t)
            val scale = lerp(restScale, expScale, t)

            val halfSize = (baseSize * scale) / 2f
            cardRect.set(-halfSize, -halfSize, halfSize, halfSize)

            canvas.save()
            canvas.translate(cx + dx, cy + dy)
            canvas.rotate(rot)

            // Subtle drop shadow behind each card
            shadowRect.set(
                cardRect.left + 1.5f * density,
                cardRect.top + 2.5f * density,
                cardRect.right + 1.5f * density,
                cardRect.bottom + 2.5f * density
            )
            canvas.drawRoundRect(shadowRect, cornerRadius, cornerRadius, shadowPaint)

            // Rounded card clip + center-cropped bitmap
            clipPath.reset()
            clipPath.addRoundRect(cardRect, cornerRadius, cornerRadius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(clipPath)
            canvas.drawRect(cardRect, cardBgPaint)

            val bw = bmp.width
            val bh = bmp.height
            if (bw > bh) {
                val left = (bw - bh) / 2
                srcRect.set(left, 0, left + bh, bh)
            } else {
                val top = (bh - bw) / 2
                srcRect.set(0, top, bw, top + bw)
            }
            canvas.drawBitmap(bmp, srcRect, cardRect, cardPaint)
            canvas.restore()

            // Crisp dual-contrast thin border so each stacked card clearly separates on light and dark themes
            canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, outerBorderPaint)
            val inset = 0.8f * density
            innerBorderRect.set(
                cardRect.left + inset,
                cardRect.top + inset,
                cardRect.right - inset,
                cardRect.bottom - inset
            )
            canvas.drawRoundRect(innerBorderRect, (cornerRadius - inset).coerceAtLeast(0f), (cornerRadius - inset).coerceAtLeast(0f), borderPaint)
            canvas.restore()
        }

        // Compact folder item count badge in bottom-right corner
        if (totalItemCount > 0) {
            val label = totalItemCount.toString()
            val padH = 6f * density
            val badgeH = 16f * density
            val badgeW = maxOf(badgeH, badgeTextPaint.measureText(label) + padH * 2f)
            val margin = 5f * density
            val left = w - margin - badgeW
            val top = h - margin - badgeH
            cardRect.set(left, top, left + badgeW, top + badgeH)
            canvas.drawRoundRect(cardRect, badgeH / 2f, badgeH / 2f, badgeBgPaint)
            val textY = cardRect.centerY() - (badgeTextPaint.descent() + badgeTextPaint.ascent()) / 2f
            canvas.drawText(label, cardRect.centerX(), textY, badgeTextPaint)
        }
    }

    private fun drawEmptyFolderPlaceholder(canvas: Canvas, w: Float, h: Float) {
        val drawable = ContextCompat.getDrawable(context, android.R.drawable.ic_menu_directions)?.mutate() ?: return
        val tintColor = ThemeUtils.getColorFromAttr(context, R.attr.appIconTint)
        DrawableCompat.setTint(drawable, tintColor)
        val iconSize = (minOf(w, h) * 0.4f).toInt()
        val left = ((w - iconSize) / 2f).toInt()
        val top = ((h - iconSize) / 2f).toInt()
        drawable.setBounds(left, top, left + iconSize, top + iconSize)
        drawable.alpha = 140
        drawable.draw(canvas)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}
