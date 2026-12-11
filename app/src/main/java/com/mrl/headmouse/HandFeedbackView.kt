package com.mrl.headmouse

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.hypot

data class HandFeedbackSnapshot(
    val action: HandAction,
    val label: String,
    val points: List<Pair<Float, Float>>,
    val pinchProximity: Float = 0f,
    val previewBitmap: Bitmap? = null,
)

class HandFeedbackView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val bgPaint = Paint().apply {
        color = Color.BLACK
        style = Paint.Style.FILL
    }
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val shadePaint = Paint().apply {
        color = Color.argb(65, 0, 0, 0)
        style = Paint.Style.FILL
    }
    private val bonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = dp(2.2f)
        strokeCap = Paint.Cap.ROUND
        style = Paint.Style.STROKE
    }
    private val jointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.0f)
    }
    private val pinchLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = dp(2.2f)
        style = Paint.Style.STROKE
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A1A1AA")
        textSize = dp(12.5f)
        textAlign = Paint.Align.CENTER
    }

    private var snapshot: HandFeedbackSnapshot? = null
    private var ownedBitmap: Bitmap? = null
    private val drawRect = RectF()

    fun setSnapshot(snap: HandFeedbackSnapshot) {
        if (!isAttachedToWindow) {
            if (snap.previewBitmap !== ownedBitmap) {
                snap.previewBitmap?.recycle()
            }
            return
        }
        if (snap.previewBitmap !== ownedBitmap) {
            ownedBitmap?.recycle()
            ownedBitmap = snap.previewBitmap
        }
        snapshot = snap
        invalidate()
    }

    override fun onDetachedFromWindow() {
        ownedBitmap?.recycle()
        ownedBitmap = null
        snapshot = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val vw = width.toFloat().coerceAtLeast(1f)
        val vh = height.toFloat().coerceAtLeast(1f)
        canvas.drawRect(0f, 0f, vw, vh, bgPaint)

        val bmp = ownedBitmap
        if (bmp != null && !bmp.isRecycled) {
            val scale = minOf(vw / bmp.width, vh / bmp.height)
            val dw = bmp.width * scale
            val dh = bmp.height * scale
            val ox = (vw - dw) * 0.5f
            val oy = (vh - dh) * 0.5f
            drawRect.set(ox, oy, ox + dw, oy + dh)
            canvas.drawBitmap(bmp, null, drawRect, bmpPaint)
            canvas.drawRect(drawRect, shadePaint)
        } else {
            val pad = dp(8f)
            drawRect.set(pad, pad, vw - pad, vh - pad)
        }

        val snap = snapshot
        val pts = snap?.points
        if (pts == null || pts.size < 21) {
            val msg = snap?.label ?: "Start Hand Mouse to see live camera & hand skeleton"
            canvas.drawText(msg, vw * 0.5f, vh * 0.53f, textPaint)
            return
        }

        val ox = drawRect.left
        val oy = drawRect.top
        val rw = drawRect.width().coerceAtLeast(1f)
        val rh = drawRect.height().coerceAtLeast(1f)

        // Draw colored finger skeleton groups
        for ((a, b, color) in COLORED_BONES) {
            val p1 = pts[a]
            val p2 = pts[b]
            bonePaint.color = color
            canvas.drawLine(
                ox + p1.first * rw,
                oy + p1.second * rh,
                ox + p2.first * rw,
                oy + p2.second * rh,
                bonePaint,
            )
        }

        // Draw pinch proximity guide between Thumb tip (4) and Index tip (8)
        val tx = ox + pts[4].first * rw
        val ty = oy + pts[4].second * rh
        val ix = ox + pts[8].first * rw
        val iy = oy + pts[8].second * rh
        val pinchReady = snap.pinchProximity > 0.65f
        pinchLinePaint.color = if (pinchReady) COL_THUMB else Color.argb(120, 255, 255, 255)
        canvas.drawLine(tx, ty, ix, iy, pinchLinePaint)

        if (snap.pinchProximity > 0.25f) {
            val mx = 0.5f * (tx + ix)
            val my = 0.5f * (ty + iy)
            val gap = hypot(ix - tx, iy - ty)
            ringPaint.color = if (snap.action == HandAction.INDEX_PINCH) COL_THUMB else COL_INDEX
            canvas.drawCircle(mx, my, maxOf(dp(6f), gap * 0.45f), ringPaint)
        }

        val rJoint = dp(2.8f)
        val rTip = dp(4.8f)
        for (i in 0 until 21) {
            val px = ox + pts[i].first * rw
            val py = oy + pts[i].second * rh
            val col = jointColor(i)
            val isTip = i == 4 || i == 8 || i == 12 || i == 16 || i == 20
            jointPaint.color = col
            canvas.drawCircle(px, py, if (isTip) rTip else rJoint, jointPaint)
        }
    }

    private fun jointColor(idx: Int): Int = when {
        idx in 1..4 -> COL_THUMB
        idx in 5..8 -> COL_INDEX
        idx in 9..12 -> COL_MIDDLE
        idx in 13..16 -> COL_RING
        idx in 17..20 -> COL_PINKY
        else -> COL_PALM
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density

    companion object {
        private val COL_PALM = Color.argb(185, 228, 228, 231)
        private val COL_THUMB = Color.parseColor("#FF9436")
        private val COL_INDEX = Color.parseColor("#22E58B")
        private val COL_MIDDLE = Color.parseColor("#4DA3FF")
        private val COL_RING = Color.parseColor("#C084FC")
        private val COL_PINKY = Color.parseColor("#FB7185")

        private val COLORED_BONES = listOf(
            // Palm frame
            Triple(0, 1, COL_PALM),
            Triple(0, 5, COL_PALM),
            Triple(5, 9, COL_PALM),
            Triple(9, 13, COL_PALM),
            Triple(13, 17, COL_PALM),
            Triple(0, 17, COL_PALM),
            // Thumb
            Triple(1, 2, COL_THUMB),
            Triple(2, 3, COL_THUMB),
            Triple(3, 4, COL_THUMB),
            // Index
            Triple(5, 6, COL_INDEX),
            Triple(6, 7, COL_INDEX),
            Triple(7, 8, COL_INDEX),
            // Middle
            Triple(9, 10, COL_MIDDLE),
            Triple(10, 11, COL_MIDDLE),
            Triple(11, 12, COL_MIDDLE),
            // Ring
            Triple(13, 14, COL_RING),
            Triple(14, 15, COL_RING),
            Triple(15, 16, COL_RING),
            // Pinky
            Triple(17, 18, COL_PINKY),
            Triple(18, 19, COL_PINKY),
            Triple(19, 20, COL_PINKY),
        )
    }
}
