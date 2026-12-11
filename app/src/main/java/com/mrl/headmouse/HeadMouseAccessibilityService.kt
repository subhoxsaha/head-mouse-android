package com.mrl.headmouse

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

class HeadMouseAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Not needed — we dispatch touch & global navigation gestures
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    fun performTap(screenX: Float, screenY: Float): Boolean {
        val path = Path().apply { moveTo(screenX, screenY) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 50L)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    fun performLongPress(screenX: Float, screenY: Float): Boolean {
        val path = Path().apply { moveTo(screenX, screenY) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 620L)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    fun performScroll(screenX: Float, startY: Float, dyPx: Float, screenH: Int): Boolean {
        val y1 = startY.coerceIn(140f, (screenH - 140).toFloat())
        val y2 = (y1 + dyPx).coerceIn(80f, (screenH - 80).toFloat())
        if (kotlin.math.abs(y2 - y1) < 12f) return false
        val path = Path().apply {
            moveTo(screenX, y1)
            lineTo(screenX, y2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 170L)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    fun performBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun performHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    companion object {
        @Volatile
        var instance: HeadMouseAccessibilityService? = null
            private set
    }
}
