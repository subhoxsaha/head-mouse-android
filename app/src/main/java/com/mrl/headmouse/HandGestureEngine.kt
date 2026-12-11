package com.mrl.headmouse

import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

enum class HandAction {
    NONE,
    POINTING,
    FIST_CLUTCH,
    SCROLL_MODE,
    WAVE_SWIPE_LEFT,
    WAVE_SWIPE_RIGHT,
    INDEX_PINCH,
    MIDDLE_PINCH,
    RING_PINCH,
    PINKY_PINCH,
}

data class HandFrameEvaluation(
    val action: HandAction,
    val pointerNormX: Float,
    val pointerNormY: Float,
    val rawHandX: Float,
    val rawHandY: Float,
    val scrollNormY: Float,
    val pinchProximity: Float,
    val freezePointer: Boolean,
    val label: String,
)

class HandGestureEngine {
    private var indexPinchActive = false
    private var middlePinchActive = false
    private var ringPinchActive = false
    private var pinkyPinchActive = false

    private var prevPalmX: Float? = null
    private var prevPalmTimeMs: Long = 0L

    fun reset() {
        indexPinchActive = false
        middlePinchActive = false
        ringPinchActive = false
        pinkyPinchActive = false
        prevPalmX = null
        prevPalmTimeMs = 0L
    }

    fun evaluate(
        lm: List<NormalizedLandmark>,
        nowMs: Long,
        mirrorX: Boolean,
        sensitivity: Float,
        scrollEnabled: Boolean,
        systemActionsEnabled: Boolean,
    ): HandFrameEvaluation {
        if (lm.size < 21) {
            return HandFrameEvaluation(HandAction.NONE, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 0f, true, "No Hand")
        }

        val handScale = max(
            max(dist(lm[0], lm[9]), dist(lm[5], lm[17])),
            0.055f,
        )

        val indexExt = isExtended(lm, 8, 6, 5)
        val middleExt = isExtended(lm, 12, 10, 9)
        val ringExt = isExtended(lm, 16, 14, 13)
        val pinkyExt = isExtended(lm, 20, 18, 17)

        val indexPinch = dist(lm[4], lm[8]) / handScale
        val middlePinch = dist(lm[4], lm[12]) / handScale
        val ringPinch = dist(lm[4], lm[16]) / handScale
        val pinkyPinch = dist(lm[4], lm[20]) / handScale

        indexPinchActive = updatePinchState(indexPinchActive, indexPinch)
        // Require index finger clearly open so closing a fist never misfires Back / Screenshot / Home
        val safeForSystemPinch = systemActionsEnabled && indexExt && indexPinch > 0.50f
        middlePinchActive = safeForSystemPinch && updatePinchState(middlePinchActive, middlePinch)
        ringPinchActive = safeForSystemPinch && updatePinchState(ringPinchActive, ringPinch)
        pinkyPinchActive = safeForSystemPinch && updatePinchState(pinkyPinchActive, pinkyPinch)

        // Blend index tip, PIP, and MCP to damp fingertip tremor while pointing
        val rawPtrX = 0.55f * lm[8].x() + 0.30f * lm[6].x() + 0.15f * lm[5].x()
        val rawPtrY = 0.55f * lm[8].y() + 0.30f * lm[6].y() + 0.15f * lm[5].y()
        val mx = if (mirrorX) 1f - rawPtrX else rawPtrX

        // Ergonomic active zone tuned for tall portrait phone displays
        val sensScale = sensitivity / 1.5f
        val nx = (0.5f + (mx - 0.5f) * 1.85f * sensScale).coerceIn(0.0f, 1.0f)
        val ny = (0.5f + (rawPtrY - 0.50f) * 2.10f * sensScale).coerceIn(0.0f, 1.0f)
        val scrollY = 0.5f * (lm[8].y() + lm[12].y())

        val palmX = if (mirrorX) 1f - lm[9].x() else lm[9].x()
        var waveAction: HandAction? = null
        val allFourOpen = indexExt && middleExt && ringExt && pinkyExt
        if (systemActionsEnabled && allFourOpen && prevPalmX != null && prevPalmTimeMs > 0L) {
            val dtSec = ((nowMs - prevPalmTimeMs).coerceAtLeast(8L)) / 1000f
            if (dtSec < 0.16f) {
                val vx = (palmX - prevPalmX!!) / dtSec
                if (abs(vx) > handScale * 8.5f && abs(vx) > 0.95f) {
                    waveAction = if (vx > 0f) HandAction.WAVE_SWIPE_RIGHT else HandAction.WAVE_SWIPE_LEFT
                }
            }
        }
        prevPalmX = palmX
        prevPalmTimeMs = nowMs

        val allFourCurled = !indexExt && !middleExt && !ringExt && !pinkyExt
        val approachingOtherPinch = safeForSystemPinch &&
            (middlePinch < FREEZE_PINCH_RATIO || ringPinch < FREEZE_PINCH_RATIO || pinkyPinch < FREEZE_PINCH_RATIO)
        val approachingIndexPinch = indexPinch < FREEZE_PINCH_RATIO
        val pinchProximity = (1f - ((indexPinch - PINCH_ENTER_RATIO) / 0.45f)).coerceIn(0f, 1f)

        return when {
            indexPinchActive -> HandFrameEvaluation(
                HandAction.INDEX_PINCH, nx, ny, mx, rawPtrY, scrollY, 1f, false, "Pinch Active",
            )
            middlePinchActive -> HandFrameEvaluation(
                HandAction.MIDDLE_PINCH, nx, ny, mx, rawPtrY, scrollY, pinchProximity, true, "Middle Pinch · Back",
            )
            ringPinchActive -> HandFrameEvaluation(
                HandAction.RING_PINCH, nx, ny, mx, rawPtrY, scrollY, pinchProximity, true, "Ring Pinch · Screenshot",
            )
            pinkyPinchActive -> HandFrameEvaluation(
                HandAction.PINKY_PINCH, nx, ny, mx, rawPtrY, scrollY, pinchProximity, true, "Pinky Pinch · Home",
            )
            waveAction == HandAction.WAVE_SWIPE_LEFT -> HandFrameEvaluation(
                HandAction.WAVE_SWIPE_LEFT, nx, ny, mx, rawPtrY, scrollY, pinchProximity, true, "Wave Swipe Left",
            )
            waveAction == HandAction.WAVE_SWIPE_RIGHT -> HandFrameEvaluation(
                HandAction.WAVE_SWIPE_RIGHT, nx, ny, mx, rawPtrY, scrollY, pinchProximity, true, "Wave Swipe Right",
            )
            allFourCurled -> HandFrameEvaluation(
                HandAction.FIST_CLUTCH, nx, ny, mx, rawPtrY, scrollY, 0f, true, "Fist · Clutch / Media",
            )
            scrollEnabled && indexExt && middleExt && !ringExt && !pinkyExt &&
                indexPinch > 0.44f && middlePinch > 0.44f -> HandFrameEvaluation(
                HandAction.SCROLL_MODE, nx, ny, mx, rawPtrY, scrollY, 0f, true, "2-Finger Scroll",
            )
            else -> HandFrameEvaluation(
                HandAction.POINTING,
                nx,
                ny,
                mx,
                rawPtrY,
                scrollY,
                pinchProximity,
                approachingIndexPinch || approachingOtherPinch,
                if (approachingIndexPinch || approachingOtherPinch) "Pre-Pinch Lock" else "Point · Move",
            )
        }
    }

    private fun updatePinchState(current: Boolean, ratio: Float): Boolean =
        if (current) ratio <= PINCH_EXIT_RATIO else ratio <= PINCH_ENTER_RATIO

    private fun isExtended(
        lm: List<NormalizedLandmark>,
        tipIdx: Int,
        pipIdx: Int,
        mcpIdx: Int,
    ): Boolean {
        val w = lm[0]
        val dTip = dist(w, lm[tipIdx])
        val dPip = dist(w, lm[pipIdx])
        val dMcp = dist(w, lm[mcpIdx])
        return dTip > dPip * 1.12f && dTip > dMcp * 1.28f
    }

    private fun dist(a: NormalizedLandmark, b: NormalizedLandmark): Float =
        hypot(a.x() - b.x(), a.y() - b.y())

    companion object {
        private const val PINCH_ENTER_RATIO = 0.28f
        private const val PINCH_EXIT_RATIO = 0.40f
        private const val FREEZE_PINCH_RATIO = 0.42f
    }
}
