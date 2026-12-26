package com.mutesee.feature.recognize

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.content.ContextCompat
import com.mutesee.R
import kotlin.math.hypot

/**
 * Small floating pill shown while a capture session is active.
 *
 * Left round button takes one screenshot; right "done" area ends the session and brings the
 * app back. Drag anywhere to move it; the service persists the position between sessions.
 */
@SuppressLint("ViewConstructor")
class CaptureOverlayView(
    context: Context,
    private val onCapture: () -> Unit,
    private val onFinish: () -> Unit,
) : View(context) {

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F21B1D22") }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = Color.parseColor("#33FFFFFF")
    }
    private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2AFFFFFF") }
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1f * density
        color = Color.parseColor("#26FFFFFF")
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 13f * density
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#4FD1C5") }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0E2E2C")
        textSize = 10f * density
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val flashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    private val shotIcon: Drawable? = ContextCompat.getDrawable(context, R.drawable.ic_overlay_shot)
        ?.mutate()
        ?.apply { setTint(Color.WHITE) }

    private val pillRect = RectF()
    private val iconRect = RectF()
    private var count = 0
    private var flashAlpha = 0f
    private var flashAnimator: ValueAnimator? = null

    private var downRawX = 0f
    private var downRawY = 0f
    private var downWindowX = 0
    private var downWindowY = 0
    private var dragging = false
    private var downInsideCapture = false

    /** Moves the overlay to the given window coordinates; wired by the service. */
    var moveListener: (Int, Int) -> Unit = { _, _ -> }

    init {
        isClickable = true
        contentDescription = context.getString(R.string.recognize_overlay_capture)
    }

    fun setCount(value: Int) {
        if (count == value) return
        count = value
        contentDescription = if (value > 0) {
            context.getString(R.string.recognize_overlay_done_count, value)
        } else {
            context.getString(R.string.recognize_overlay_capture)
        }
        invalidate()
    }

    /** Brief glow and bounce after a screenshot was saved. */
    fun flash() {
        flashAnimator?.cancel()
        flashAnimator = ValueAnimator.ofFloat(1f, 0f).apply {
            duration = 420
            addUpdateListener {
                flashAlpha = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        animate().scaleX(1.05f).scaleY(1.05f).setDuration(90).withEndAction {
            animate().scaleX(1f).scaleY(1f).setDuration(170).start()
        }.start()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = (146f * density).toInt() + paddingLeft + paddingRight
        val h = (52f * density).toInt() + paddingTop + paddingBottom
        setMeasuredDimension(resolveSize(w, widthMeasureSpec), resolveSize(h, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val radius = h / 2f
        pillRect.set(0f, 0f, w, h)
        canvas.drawRoundRect(pillRect, radius, radius, pillPaint)
        val inset = 0.5f * density
        pillRect.inset(inset, inset)
        canvas.drawRoundRect(pillRect, radius - inset, radius - inset, borderPaint)
        pillRect.inset(-inset, -inset)

        val circleSize = 44f * density
        val circleLeft = 4f * density
        val circleTop = (h - circleSize) / 2f
        canvas.drawCircle(circleLeft + circleSize / 2f, h / 2f, circleSize / 2f, circlePaint)
        val iconSize = 22f * density
        iconRect.set(
            circleLeft + (circleSize - iconSize) / 2f,
            circleTop + (circleSize - iconSize) / 2f,
            circleLeft + (circleSize + iconSize) / 2f,
            circleTop + (circleSize + iconSize) / 2f,
        )
        shotIcon?.let {
            it.setBounds(iconRect.left.toInt(), iconRect.top.toInt(), iconRect.right.toInt(), iconRect.bottom.toInt())
            it.draw(canvas)
        }

        if (count > 0) {
            val cx = circleLeft + circleSize - 5f * density
            val cy = circleTop + 5f * density
            val r = 9f * density
            canvas.drawCircle(cx, cy, r, badgePaint)
            val label = if (count > 99) "99+" else count.toString()
            val baseline = cy - (badgeTextPaint.descent() + badgeTextPaint.ascent()) / 2f
            canvas.drawText(label, cx, baseline, badgeTextPaint)
        }

        val dividerX = circleLeft + circleSize + 10f * density
        canvas.drawLine(dividerX, 14f * density, dividerX, h - 14f * density, dividerPaint)
        val label = context.getString(R.string.recognize_overlay_done)
        val textLeft = dividerX + (w - dividerX - textPaint.measureText(label)) / 2f
        val textBaseline = h / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(label, textLeft, textBaseline, textPaint)

        if (flashAlpha > 0f) {
            flashPaint.alpha = (flashAlpha * 90).toInt().coerceIn(0, 255)
            canvas.drawRoundRect(pillRect, radius, radius, flashPaint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                downWindowX = left
                downWindowY = top
                dragging = false
                downInsideCapture = event.x < width * 0.5f
                animate().scaleX(0.94f).scaleY(0.94f).setDuration(80).start()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!dragging && hypot(dx, dy) > touchSlop) dragging = true
                if (dragging) moveListener(downWindowX + dx.toInt(), downWindowY + dy.toInt())
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                if (!dragging && event.actionMasked == MotionEvent.ACTION_UP) {
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    if (downInsideCapture) onCapture() else onFinish()
                }
                dragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
