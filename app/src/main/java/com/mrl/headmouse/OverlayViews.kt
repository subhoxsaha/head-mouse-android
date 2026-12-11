package com.mrl.headmouse

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

class FloatingBubbleView(context: Context) : View(context) {
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(232, 8, 8, 10)
        style = Paint.Style.FILL
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#22E58B")
        style = Paint.Style.STROKE
        strokeWidth = dp(2.4f)
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#22E58B")
        style = Paint.Style.FILL
    }

    private var activeState = State.ACTIVE

    enum class State { ACTIVE, PAUSED, BLINK }

    fun setBubbleState(state: State) {
        if (activeState == state) return
        activeState = state
        val col = when (state) {
            State.ACTIVE -> Color.parseColor("#22E58B")
            State.BLINK -> Color.parseColor("#FF9436")
            State.PAUSED -> Color.parseColor("#71717A")
        }
        ringPaint.color = col
        dotPaint.color = col
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width * 0.5f
        val cy = height * 0.5f
        val r = minOf(cx, cy) - dp(2f)
        canvas.drawCircle(cx, cy, r, bgPaint)
        canvas.drawCircle(cx, cy, r, ringPaint)
        canvas.drawCircle(cx, cy, dp(5.5f), dotPaint)
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density
}

class CursorOverlayView(context: Context) : View(context) {
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(65, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = dp(2.5f)
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#22E58B")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = dp(3.0f)
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#22E58B")
        style = Paint.Style.FILL
    }
    private val arcBounds = RectF()
    private var dwellProgress = 0f
    private var blinking = false

    fun updateVisual(progress: Float, isBlinking: Boolean) {
        val clamped = progress.coerceIn(0f, 1f)
        if (clamped == dwellProgress && isBlinking == blinking) return
        dwellProgress = clamped
        blinking = isBlinking
        val col = if (isBlinking) Color.parseColor("#FF9436") else Color.parseColor("#22E58B")
        ringPaint.color = col
        dotPaint.color = col
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width * 0.5f
        val cy = height * 0.5f
        val r = minOf(cx, cy) - dp(3f)
        canvas.drawCircle(cx, cy, r, trackPaint)
        if (dwellProgress > 0.01f || blinking) {
            arcBounds.set(cx - r, cy - r, cx + r, cy + r)
            val sweep = if (blinking) 360f else 360f * dwellProgress
            canvas.drawArc(arcBounds, -90f, sweep, false, ringPaint)
        }
        canvas.drawCircle(cx, cy, dp(4f), dotPaint)
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density
}
