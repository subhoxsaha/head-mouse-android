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

    enum class State { ACTIVE, ACTION, SCROLL, PAUSED }

    fun setBubbleState(state: State) {
        if (activeState == state) return
        activeState = state
        val col = when (state) {
            State.ACTIVE -> Color.parseColor("#22E58B")
            State.ACTION -> Color.parseColor("#FF9436")
            State.SCROLL -> Color.parseColor("#4DA3FF")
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
        color = Color.argb(72, 255, 255, 255)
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
    private var visualMode = FloatingBubbleView.State.ACTIVE

    fun updateVisual(progress: Float, mode: FloatingBubbleView.State) {
        val clamped = progress.coerceIn(0f, 1f)
        if (clamped == dwellProgress && mode == visualMode) return
        dwellProgress = clamped
        visualMode = mode
        val col = when (mode) {
            FloatingBubbleView.State.ACTIVE -> Color.parseColor("#22E58B")
            FloatingBubbleView.State.ACTION -> Color.parseColor("#FF9436")
            FloatingBubbleView.State.SCROLL -> Color.parseColor("#4DA3FF")
            FloatingBubbleView.State.PAUSED -> Color.parseColor("#71717A")
        }
        ringPaint.color = col
        dotPaint.color = col
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width * 0.5f
        val cy = height * 0.5f
        val r = minOf(cx, cy) - dp(3f)
        canvas.drawCircle(cx, cy, r, trackPaint)
        if (dwellProgress > 0.01f || visualMode == FloatingBubbleView.State.ACTION || visualMode == FloatingBubbleView.State.SCROLL) {
            arcBounds.set(cx - r, cy - r, cx + r, cy + r)
            val sweep = if (dwellProgress > 0.01f) 360f * dwellProgress else 360f
            canvas.drawArc(arcBounds, -90f, sweep, false, ringPaint)
        }
        canvas.drawCircle(cx, cy, dp(4f), dotPaint)
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density
}
