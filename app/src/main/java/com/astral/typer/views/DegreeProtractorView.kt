package com.astral.typer.views

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.astral.typer.R
import com.astral.typer.utils.ThemeUtils
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Smooth, high-precision degree protractor ("busur derajat") for Cut Canvas rotation.
 * Supports [-45.00°, +45.00°] in 0.01° increments and double-tap to reset to 0.00°.
 */
class DegreeProtractorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        const val MIN_ANGLE = -45f
        const val MAX_ANGLE = 45f
    }

    var angle: Float = 0f
        private set

    var onAngleChanged: ((Float) -> Unit)? = null
    var onInteractionStateChanged: ((Boolean) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val pixelsPerDegree = 9.5f * density

    private val primaryTextColor = ThemeUtils.getColorFromAttr(context, R.attr.appTextColorPrimary)
    private val secondaryTextColor = ThemeUtils.getColorFromAttr(context, R.attr.appTextColorSecondary)
    private val accentColor = Color.parseColor("#00BCD4")

    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
    }

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 9.5f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }

    private val readoutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 12.5f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private val needlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val needlePath = Path()

    private var lastTouchX = 0f
    private var isDragging = false
    private var resetAnimator: ValueAnimator? = null

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            animateToAngle(0f)
            return true
        }
    })

    fun setAngle(newAngle: Float, notify: Boolean = false) {
        val clamped = quantize(newAngle)
        if (clamped != angle) {
            angle = clamped
            invalidate()
            if (notify) {
                onAngleChanged?.invoke(angle)
            }
        }
    }

    private fun quantize(value: Float): Float {
        val clamped = value.coerceIn(MIN_ANGLE, MAX_ANGLE)
        val rounded = (clamped * 100f).roundToInt() / 100f
        return if (abs(rounded) < 0.005f) 0f else rounded
    }

    private fun animateToAngle(target: Float) {
        resetAnimator?.cancel()
        val start = angle
        val end = quantize(target)
        if (start == end) {
            onAngleChanged?.invoke(end)
            return
        }
        onInteractionStateChanged?.invoke(true)
        resetAnimator = ValueAnimator.ofFloat(start, end).apply {
            duration = 200L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val v = quantize(anim.animatedValue as Float)
                if (v != angle) {
                    angle = v
                    invalidate()
                    onAngleChanged?.invoke(angle)
                }
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    angle = end
                    invalidate()
                    onAngleChanged?.invoke(angle)
                    onInteractionStateChanged?.invoke(false)
                }
            })
            start()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (gestureDetector.onTouchEvent(event)) {
            return true
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                resetAnimator?.cancel()
                lastTouchX = event.x
                isDragging = true
                parent?.requestDisallowInterceptTouchEvent(true)
                onInteractionStateChanged?.invoke(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (isDragging) {
                    val dx = event.x - lastTouchX
                    lastTouchX = event.x
                    // Dragging left increases positive angle (natural ruler scrolling)
                    val deltaDeg = -dx / pixelsPerDegree
                    val next = quantize(angle + deltaDeg)
                    if (next != angle) {
                        angle = next
                        invalidate()
                        onAngleChanged?.invoke(angle)
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isDragging) {
                    isDragging = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    onInteractionStateChanged?.invoke(false)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val centerX = w / 2f
        val isNonZero = abs(angle) >= 0.005f

        // 1. Degree readout text at the top
        val formatted = if (angle > 0f) {
            String.format(Locale.US, "+%.2f°", angle)
        } else {
            String.format(Locale.US, "%.2f°", angle)
        }
        readoutPaint.color = if (isNonZero) accentColor else primaryTextColor
        val readoutY = 15f * density
        canvas.drawText(formatted, centerX, readoutY, readoutPaint)

        // 2. Center indicator triangle below readout
        val needleTopY = 20f * density
        val needleSize = 4.5f * density
        needlePaint.color = if (isNonZero) accentColor else primaryTextColor
        needlePath.reset()
        needlePath.moveTo(centerX, needleTopY + needleSize)
        needlePath.lineTo(centerX - needleSize, needleTopY)
        needlePath.lineTo(centerX + needleSize, needleTopY)
        needlePath.close()
        canvas.drawPath(needlePath, needlePaint)

        // 3. Graduated protractor ticks with subtle edge curve & fade
        val tickBaseY = 39f * density
        val halfSpanDeg = (w / 2f) / pixelsPerDegree
        val minVisibleDeg = maxOf(MIN_ANGLE.toInt(), floor((angle - halfSpanDeg - 1f).toDouble()).toInt())
        val maxVisibleDeg = minOf(MAX_ANGLE.toInt(), ceil((angle + halfSpanDeg + 1f).toDouble()).toInt())

        for (deg in minVisibleDeg..maxVisibleDeg) {
            val dx = (deg - angle) * pixelsPerDegree
            val x = centerX + dx
            if (x < 0f || x > w) continue

            val normDist = (abs(dx) / (w * 0.5f)).coerceIn(0f, 1f)
            val edgeAlpha = ((1f - normDist * normDist) * 255f).roundToInt().coerceIn(0, 255)
            // Subtle downward arc toward edges like a real protractor
            val arcOffset = normDist * normDist * 4.5f * density

            val isZero = (deg == 0)
            val isMajor = (deg % 15 == 0)
            val isMedium = (deg % 5 == 0)

            val tickHeight = when {
                isZero -> 13f * density
                isMajor -> 11.5f * density
                isMedium -> 8.5f * density
                else -> 5.5f * density
            }

            tickPaint.strokeWidth = when {
                isZero -> 2.2f * density
                isMedium -> 1.5f * density
                else -> 1.0f * density
            }

            val baseColor = when {
                isZero && isNonZero -> accentColor
                isMajor || isZero -> primaryTextColor
                else -> secondaryTextColor
            }
            tickPaint.color = Color.argb(
                if (isMedium || isZero) edgeAlpha else (edgeAlpha * 0.65f).roundToInt(),
                Color.red(baseColor),
                Color.green(baseColor),
                Color.blue(baseColor)
            )

            val topY = tickBaseY - tickHeight + arcOffset
            val bottomY = tickBaseY + arcOffset
            canvas.drawLine(x, topY, x, bottomY, tickPaint)

            // Draw degree labels at multiples of 15° (-45, -30, -15, 0, 15, 30, 45)
            if (isMajor) {
                labelPaint.color = Color.argb(
                    (edgeAlpha * 0.85f).roundToInt(),
                    Color.red(secondaryTextColor),
                    Color.green(secondaryTextColor),
                    Color.blue(secondaryTextColor)
                )
                canvas.drawText("$deg°", x, bottomY + 11f * density, labelPaint)
            }

            // Small dot above 0° when rotated away from 0
            if (isZero && isNonZero) {
                dotPaint.color = Color.argb(edgeAlpha, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
                canvas.drawCircle(x, topY - 3.5f * density, 2.2f * density, dotPaint)
            }
        }
    }
}
