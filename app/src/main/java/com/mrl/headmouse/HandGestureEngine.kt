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
    val scrollNormY: Float,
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
            return HandFrameEvaluation(HandAction.NONE, 0.5f, 0.5f, 0.5f, true, "No Hand")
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
        middlePinchActive = systemActionsEnabled && updatePinchState(middlePinchActive, middlePinch)
        ringPinchActive = systemActionsEnabled && updatePinchState(ringPinchActive, ringPinch)
        pinkyPinchActive = systemActionsEnabled && updatePinchState(pinkyPinchActive, pinkyPinch)

        val rawPtrX = 0.72f * lm[8].x() + 0.28f * lm[5].x()
        val rawPtrY = 0.72f * lm[8].y() + 0.28f * lm[5].y()
        val mx = if (mirrorX) 1f - rawPtrX else rawPtrX

        val nx = (0.5f + (mx - 0.5f) * 1.48f * (sensitivity / 1.5f)).coerceIn(0.01f, 0.99f)
        val ny = (0.5f + (rawPtrY - 0.52f) * 1.56f * (sensitivity / 1.5f)).coerceIn(0.01f, 0.99f)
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
        val approachingOtherPinch = systemActionsEnabled &&
            (middlePinch < FREEZE_PINCH_RATIO || ringPinch < FREEZE_PINCH_RATIO || pinkyPinch < FREEZE_PINCH_RATIO)
        val approachingIndexPinch = indexPinch < FREEZE_PINCH_RATIO

        return when {
            indexPinchActive -> HandFrameEvaluation(
                HandAction.INDEX_PINCH, nx, ny, scrollY, false, "Pinch Active",
            )
            middlePinchActive && indexPinch > 0.42f -> HandFrameEvaluation(
                HandAction.MIDDLE_PINCH, nx, ny, scrollY, true, "Middle Pinch · Back",
            )
            ringPinchActive && indexPinch > 0.42f -> HandFrameEvaluation(
                HandAction.RING_PINCH, nx, ny, scrollY, true, "Ring Pinch · Screenshot",
            )
            pinkyPinchActive && indexPinch > 0.42f -> HandFrameEvaluation(
                HandAction.PINKY_PINCH, nx, ny, scrollY, true, "Pinky Pinch · Home",
            )
            waveAction == HandAction.WAVE_SWIPE_LEFT -> HandFrameEvaluation(
                HandAction.WAVE_SWIPE_LEFT, nx, ny, scrollY, true, "Wave Swipe Left",
            )
            waveAction == HandAction.WAVE_SWIPE_RIGHT -> HandFrameEvaluation(
                HandAction.WAVE_SWIPE_RIGHT, nx, ny, scrollY, true, "Wave Swipe Right",
            )
            allFourCurled -> HandFrameEvaluation(
                HandAction.FIST_CLUTCH, nx, ny, scrollY, true, "Fist · Clutch / Media",
            )
            scrollEnabled && indexExt && middleExt && !ringExt && !pinkyExt &&
                indexPinch > 0.44f && middlePinch > 0.44f -> HandFrameEvaluation(
                HandAction.SCROLL_MODE, nx, ny, scrollY, true, "2-Finger Scroll",
            )
            else -> HandFrameEvaluation(
                HandAction.POINTING,
                nx,
                ny,
                scrollY,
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
        private const val PINCH_ENTER_RATIO = 0.29f
        private const val PINCH_EXIT_RATIO = 0.41f
        private const val FREEZE_PINCH_RATIO = 0.43f
    }
}
