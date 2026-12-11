package com.mrl.headmouse

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import kotlin.math.abs

class HeadMouseAccessibilityService : AccessibilityService() {

    private val audioManager: AudioManager by lazy {
        getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }

    @Volatile
    private var gestureInFlight = false

    @Volatile
    private var gestureStartedMs = 0L

    private val gestureCallback = object : GestureResultCallback() {
        override fun onCompleted(gestureDescription: GestureDescription?) {
            gestureInFlight = false
        }

        override fun onCancelled(gestureDescription: GestureDescription?) {
            gestureInFlight = false
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Not needed — we dispatch touch, media & global navigation actions
    }

    override fun onInterrupt() {
        gestureInFlight = false
    }

    override fun onDestroy() {
        gestureInFlight = false
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    private fun canDispatchStroke(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (gestureInFlight && now - gestureStartedMs > 800L) {
            gestureInFlight = false
        }
        return !gestureInFlight
    }

    private fun dispatchStroke(path: Path, durationMs: Long, force: Boolean = false): Boolean {
        if (!force && !canDispatchStroke()) return false
        gestureInFlight = true
        gestureStartedMs = SystemClock.uptimeMillis()
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val ok = dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), gestureCallback, null)
        if (!ok) gestureInFlight = false
        return ok
    }

    fun performTap(screenX: Float, screenY: Float): Boolean {
        val path = Path().apply { moveTo(screenX, screenY) }
        return dispatchStroke(path, 45L, force = true)
    }

    fun performLongPress(screenX: Float, screenY: Float): Boolean {
        val path = Path().apply { moveTo(screenX, screenY) }
        return dispatchStroke(path, 620L, force = true)
    }

    fun performDrag(startX: Float, startY: Float, endX: Float, endY: Float): Boolean {
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        return dispatchStroke(path, 360L, force = true)
    }

    fun performScroll(screenX: Float, startY: Float, dyPx: Float, screenH: Int): Boolean {
        if (!canDispatchStroke()) return false
        val y1 = startY.coerceIn(160f, (screenH - 160).toFloat())
        val y2 = (y1 + dyPx).coerceIn(80f, (screenH - 80).toFloat())
        if (abs(y2 - y1) < 14f) return false
        val path = Path().apply {
            moveTo(screenX, y1)
            lineTo(screenX, y2)
        }
        return dispatchStroke(path, 150L, force = false)
    }

    fun performHorizontalSwipe(swipeRight: Boolean, screenW: Int, screenH: Int): Boolean {
        val cy = screenH * 0.5f
        val startX = if (swipeRight) screenW * 0.20f else screenW * 0.80f
        val endX = if (swipeRight) screenW * 0.80f else screenW * 0.20f
        val path = Path().apply {
            moveTo(startX, cy)
            lineTo(endX, cy)
        }
        return dispatchStroke(path, 200L, force = true)
    }

    fun performBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun performHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    fun performRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)

    fun performScreenshot(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        } else {
            false
        }

    fun dispatchMediaPlayPause() {
        val now = SystemClock.uptimeMillis()
        audioManager.dispatchMediaKeyEvent(
            KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0)
        )
        audioManager.dispatchMediaKeyEvent(
            KeyEvent(now, now + 20L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0)
        )
    }

    companion object {
        @Volatile
        var instance: HeadMouseAccessibilityService? = null
            private set
    }
}
