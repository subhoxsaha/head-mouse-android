package com.mrl.headmouse

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max

class OneEuroFilter(
    private val minCutoff: Double = 0.65,
    private val beta: Double = 0.035,
    private val dCutoff: Double = 1.0,
) {
    private var hasLast = false
    private var lastX = 0.0
    private var lastDx = 0.0
    private var lastTSec = 0.0

    fun reset() {
        hasLast = false
        lastX = 0.0
        lastDx = 0.0
        lastTSec = 0.0
    }

    fun filter(x: Float, tSec: Double): Float {
        val xd = x.toDouble()
        if (!hasLast) {
            hasLast = true
            lastX = xd
            lastDx = 0.0
            lastTSec = tSec
            return x
        }
        val dt = max(tSec - lastTSec, 1e-3)
        lastTSec = tSec
        val dx = (xd - lastX) / dt
        val aD = alpha(dCutoff, dt)
        lastDx = aD * dx + (1.0 - aD) * lastDx
        val cutoff = minCutoff + beta * abs(lastDx)
        val aX = alpha(cutoff, dt)
        lastX = aX * xd + (1.0 - aX) * lastX
        return lastX.toFloat()
    }

    private fun alpha(cutoff: Double, dt: Double): Double {
        val tau = 1.0 / (2.0 * PI * max(cutoff, 1e-4))
        return 1.0 / (1.0 + tau / max(dt, 1e-4))
    }
}
