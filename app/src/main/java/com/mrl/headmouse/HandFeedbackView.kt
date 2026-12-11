package com.mrl.headmouse

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

data class HandFeedbackSnapshot(
    val action: HandAction,
    val label: String,
    val points: List<Pair<Float, Float>>,
)

class HandFeedbackView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val bonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(170, 255, 255, 255)
        strokeWidth = dp(1.8f)
        style = Paint.Style.STROKE
    }
    private val jointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#22E58B")
        style = Paint.Style.FILL
    }
    private val tipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF9436")
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8A8F98")
        textSize = dp(12f)
        textAlign = Paint.Align.CENTER
    }

    private var snapshot: HandFeedbackSnapshot? = null

    fun setSnapshot(snap: HandFeedbackSnapshot) {
        snapshot = snap
        val col = when (snap.action) {
            HandAction.INDEX_PINCH,
            HandAction.MIDDLE_PINCH,
            HandAction.RING_PINCH,
            HandAction.PINKY_PINCH -> Color.parseColor("#FF9436")
            HandAction.SCROLL_MODE -> Color.parseColor("#4DA3FF")
            HandAction.WAVE_SWIPE_LEFT,
            HandAction.WAVE_SWIPE_RIGHT -> Color.parseColor("#C084FC")
            HandAction.FIST_CLUTCH, HandAction.NONE -> Color.parseColor("#71717A")
            HandAction.POINTING -> Color.parseColor("#22E58B")
        }
        jointPaint.color = col
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val snap = snapshot
        val pts = snap?.points
        if (pts == null || pts.size < 21) {
            val msg = snap?.label ?: "Start Hand Mouse to see live hand skeleton"
            canvas.drawText(msg, width * 0.5f, height * 0.52f, textPaint)
            return
        }

        val padX = dp(16f)
        val padY = dp(12f)
        val w = (width - padX * 2).coerceAtLeast(1f)
        val h = (height - padY * 2).coerceAtLeast(1f)

        for ((a, b) in BONE_CONNECTIONS) {
            val p1 = pts[a]
            val p2 = pts[b]
            canvas.drawLine(
                padX + p1.first * w,
                padY + p1.second * h,
                padX + p2.first * w,
                padY + p2.second * h,
                bonePaint,
            )
        }

        val rJoint = dp(2.8f)
        val rTip = dp(4.6f)
        for (i in 0 until 21) {
            val (px, py) = pts[i]
            val sx = padX + px * w
            val sy = padY + py * h
            val isActionTip = i == 4 || i == 8 || i == 12 || i == 16 || i == 20
            canvas.drawCircle(
                sx,
                sy,
                if (isActionTip) rTip else rJoint,
                if (i == 4 || i == 8) tipPaint else jointPaint,
            )
        }
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density

    companion object {
        private val BONE_CONNECTIONS = listOf(
            0 to 1, 1 to 2, 2 to 3, 3 to 4,
            0 to 5, 5 to 6, 6 to 7, 7 to 8,
            5 to 9, 9 to 10, 10 to 11, 11 to 12,
            9 to 13, 13 to 14, 14 to 15, 15 to 16,
            13 to 17, 0 to 17, 17 to 18, 18 to 19, 19 to 20,
        )
    }
}
