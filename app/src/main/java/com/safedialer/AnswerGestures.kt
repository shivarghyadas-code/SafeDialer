package com.safedialer

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/**
 * iPhone-style "slide to answer" bar, used when the phone is LOCKED.
 * Drag the green phone knob all the way to the right to answer.
 */
class SlideToAnswerView @JvmOverloads constructor(
    ctx: Context, attrs: AttributeSet? = null
) : View(ctx, attrs) {

    var onAnswered: (() -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val sp = resources.displayMetrics.scaledDensity
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1DB954.toInt() }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 21 * sp; textAlign = Paint.Align.CENTER
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 28 * sp; textAlign = Paint.Align.CENTER
    }

    private var thumbX = 0f
    private var dragging = false
    private var grab = 0f
    private var done = false
    private var textAlpha = 255

    private val pulse = ValueAnimator.ofInt(70, 255).apply {
        duration = 1100
        repeatMode = ValueAnimator.REVERSE
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener { textAlpha = it.animatedValue as Int; invalidate() }
    }

    init {
        contentDescription = "Slide to answer"
        isClickable = true
    }

    private val inset get() = 5 * d
    private val thumbSize get() = height - 2 * inset
    private val maxX get() = (width - 2 * inset - thumbSize).coerceAtLeast(1f)

    override fun onAttachedToWindow() { super.onAttachedToWindow(); pulse.start() }
    override fun onDetachedFromWindow() { pulse.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val r = h / 2
        canvas.drawRoundRect(0f, 0f, w, h, r, r, trackPaint)

        textPaint.alpha = (textAlpha * (1f - thumbX / maxX)).toInt().coerceIn(0, 255)
        val ty = h / 2 - (textPaint.descent() + textPaint.ascent()) / 2
        canvas.drawText("slide to answer  ›››", w / 2 + thumbSize / 3, ty, textPaint)

        val cx = inset + thumbX + thumbSize / 2
        val cy = h / 2
        canvas.drawCircle(cx, cy, thumbSize / 2, thumbPaint)
        canvas.drawText("📞", cx, cy - (iconPaint.descent() + iconPaint.ascent()) / 2, iconPaint)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (done) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val cx = inset + thumbX + thumbSize / 2
                if (abs(e.x - cx) > thumbSize) return false
                dragging = true
                grab = e.x - thumbX
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> if (dragging) {
                thumbX = (e.x - grab).coerceIn(0f, maxX)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                if (e.actionMasked == MotionEvent.ACTION_UP && thumbX >= maxX * 0.85f) performClick()
                else animateBack()
            }
        }
        return true
    }

    /** Also used by TalkBack (accessibility) to answer with a double-tap. */
    override fun performClick(): Boolean {
        super.performClick()
        if (!done) {
            done = true
            thumbX = maxX
            invalidate()
            onAnswered?.invoke()
        }
        return true
    }

    private fun animateBack() {
        ValueAnimator.ofFloat(thumbX, 0f).apply {
            duration = 250
            addUpdateListener { thumbX = it.animatedValue as Float; invalidate() }
        }.start()
    }

    fun reset() { done = false; thumbX = 0f; invalidate() }
}

/**
 * Round button that must be SWIPED UP to act (used when the phone is unlocked):
 * one green "Answer", one red "Decline". A simple tap only bounces it as a hint,
 * so a call is never answered or cut by accident in the pocket.
 */
class SwipeUpButton @JvmOverloads constructor(
    ctx: Context, attrs: AttributeSet? = null
) : View(ctx, attrs) {

    var onSwiped: (() -> Unit)? = null
    var label: String = ""
        set(v) { field = v; contentDescription = "Swipe up to $v"; invalidate() }
    var circleColor: Int = 0xFF1DB954.toInt()
        set(v) { field = v; circlePaint.color = v; invalidate() }
    var icon: String = "📞"
        set(v) { field = v; invalidate() }

    private val d = resources.displayMetrics.density
    private val sp = resources.displayMetrics.scaledDensity
    private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = circleColor }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 30 * sp; textAlign = Paint.Align.CENTER
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 18 * sp; textAlign = Paint.Align.CENTER
    }
    private val chevronPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; strokeWidth = 3 * d; style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val circle get() = 78 * d
    private val labelArea get() = 30 * d
    private val restCy get() = height - labelArea - circle / 2
    private val maxOffset get() = (restCy - circle / 2 - 4 * d).coerceAtLeast(1f)

    private var offset = 0f
    private var startY = 0f
    private var tracking = false
    private var done = false
    private var bob = 0f

    private val bobAnim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1000
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener { bob = it.animatedValue as Float; invalidate() }
    }

    init { isClickable = true }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); bobAnim.start() }
    override fun onDetachedFromWindow() { bobAnim.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = restCy - offset

        // "swipe up" chevrons above the circle
        val fade = (1f - offset / maxOffset).coerceIn(0f, 1f)
        val half = 12 * d
        for (i in 0..2) {
            val y = restCy - circle / 2 - 16 * d - i * 16 * d - bob * 10 * d
            chevronPaint.alpha = ((255 - i * 70) * fade * (1f - bob * 0.5f)).toInt().coerceIn(0, 255)
            canvas.drawLine(cx - half, y + 7 * d, cx, y, chevronPaint)
            canvas.drawLine(cx, y, cx + half, y + 7 * d, chevronPaint)
        }

        canvas.drawCircle(cx, cy, circle / 2, circlePaint)
        canvas.drawText(icon, cx, cy - (iconPaint.descent() + iconPaint.ascent()) / 2, iconPaint)
        canvas.drawText(label, cx, height - 8 * d, labelPaint)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (done) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val cy = restCy - offset
                if (abs(e.x - width / 2f) > circle || abs(e.y - cy) > circle) return false
                tracking = true
                startY = e.y
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> if (tracking) {
                offset = (startY - e.y).coerceIn(0f, maxOffset)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (tracking) {
                tracking = false
                when {
                    e.actionMasked == MotionEvent.ACTION_UP && offset >= maxOffset * 0.6f -> performClick()
                    offset < 8 * d -> hintBounce()
                    else -> animateTo(0f)
                }
            }
        }
        return true
    }

    /** Also used by TalkBack (accessibility). */
    override fun performClick(): Boolean {
        super.performClick()
        if (!done) {
            done = true
            animateTo(maxOffset)
            onSwiped?.invoke()
        }
        return true
    }

    private fun animateTo(target: Float) {
        ValueAnimator.ofFloat(offset, target).apply {
            duration = 220
            addUpdateListener { offset = it.animatedValue as Float; invalidate() }
        }.start()
    }

    private fun hintBounce() {
        ValueAnimator.ofFloat(0f, 36 * d, 0f).apply {
            duration = 500
            addUpdateListener { offset = it.animatedValue as Float; invalidate() }
        }.start()
    }

    fun reset() { done = false; offset = 0f; invalidate() }
}
