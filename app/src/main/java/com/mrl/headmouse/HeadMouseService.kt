package com.mrl.headmouse

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Size
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot

class HeadMouseService : LifecycleService() {

    private lateinit var windowManager: WindowManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var mainHandler: Handler
    private lateinit var analysisExecutor: ExecutorService

    private var handLandmarker: HandLandmarker? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private val gestureEngine = HandGestureEngine()

    private var bubbleView: FloatingBubbleView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var cursorView: CursorOverlayView? = null
    private var cursorParams: WindowManager.LayoutParams? = null

    private var screenW = 1080
    private var screenH = 2400

    @Volatile private var paused = false

    // Double-stage stabilization: normalized landmark filter + screen cursor filter
    private var normFilterX = OneEuroFilter(1.4, 0.08)
    private var normFilterY = OneEuroFilter(1.4, 0.08)
    private var filterX = OneEuroFilter(0.55, 0.03)
    private var filterY = OneEuroFilter(0.55, 0.03)

    private var cursorX = 540f
    private var cursorY = 1200f
    private var hasCursor = false
    private var prevNormRawX: Float? = null
    private var prevNormRawY: Float? = null

    private val cleanCursorRing = ArrayDeque<Pair<Float, Float>>(4)
    private var wasFrozenByPinch = false
    private var postActionFreezeUntilMs = 0L
    private var lastActionTriggerMs = 0L
    private var lastGlobalTriggerMs = 0L
    private var lastScrollTriggerMs = 0L
    private var lastScrollAnchorY: Float? = null
    private var lastActionState = HandAction.NONE
    private var lastStatusLabel = "Point · Move"
    private var lastNotifyMs = 0L
    private var lastFrameTimestampMs = -1L

    private var pinchActiveStartMs = 0L
    private var pinchLockX = 0f
    private var pinchLockY = 0f
    private var pinchAccumX = 0f
    private var pinchAccumY = 0f
    private var pinchDragging = false
    private var longPressFiredForPinch = false
    private var lastTapReleaseMs = 0L
    private var lastTapX = 0f
    private var lastTapY = 0f

    private var fistStartMs = 0L
    private var fistMediaFired = false

    private var dwellOriginX = 0f
    private var dwellOriginY = 0f
    private var dwellStartMs = 0L

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        mainHandler = Handler(Looper.getMainLooper())
        analysisExecutor = Executors.newSingleThreadExecutor()

        updateScreenMetrics()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification("Loading HandLandmarker…"))

        setupOverlays()
        initHandLandmarkerAndCamera()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_RECENTER -> recenterCursor()
            ACTION_TOGGLE_PAUSE -> togglePause()
            ACTION_REBIND_CAMERA -> bindCamera()
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        try {
            cameraProvider?.unbindAll()
        } catch (_: Exception) {
        }
        try {
            handLandmarker?.close()
        } catch (_: Exception) {
        }
        analysisExecutor.shutdownNow()
        removeOverlays()
        mainHandler.post { stateListener?.invoke(false) }
        super.onDestroy()
    }

    private fun updateScreenMetrics() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            screenW = bounds.width().coerceAtLeast(320)
            screenH = bounds.height().coerceAtLeast(320)
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(dm)
            screenW = dm.widthPixels.coerceAtLeast(320)
            screenH = dm.heightPixels.coerceAtLeast(320)
        }
        cursorX = screenW * 0.5f
        cursorY = screenH * 0.5f
    }

    private fun overlayWindowType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density).toInt()

    private fun setupOverlays() {
        val cursorSize = dp(34f)
        val cParams = WindowManager.LayoutParams(
            cursorSize,
            cursorSize,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (cursorX - cursorSize * 0.5f).toInt()
            y = (cursorY - cursorSize * 0.5f).toInt()
        }
        val cView = CursorOverlayView(this).apply { visibility = View.GONE }
        windowManager.addView(cView, cParams)
        cursorView = cView
        cursorParams = cParams

        val bubbleSize = dp(46f)
        val bParams = WindowManager.LayoutParams(
            bubbleSize,
            bubbleSize,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = screenW - bubbleSize - dp(12f)
            y = (screenH * 0.35f).toInt()
        }

        val bView = FloatingBubbleView(this)
        val detector = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    recenterCursor()
                    return true
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    togglePause()
                    return true
                }

                override fun onLongPress(e: MotionEvent) {
                    val settingsIntent = Intent(this@HeadMouseService, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                    startActivity(settingsIntent)
                }
            },
        )

        bView.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var touchX = 0f
            private var touchY = 0f
            private var moved = false

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                detector.onTouchEvent(event)
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = bParams.x
                        startY = bParams.y
                        touchX = event.rawX
                        touchY = event.rawY
                        moved = false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - touchX).toInt()
                        val dy = (event.rawY - touchY).toInt()
                        if (abs(dx) > 8 || abs(dy) > 8) moved = true
                        if (moved) {
                            bParams.x = (startX + dx).coerceIn(0, screenW - bubbleSize)
                            bParams.y = (startY + dy).coerceIn(0, screenH - bubbleSize)
                            try { windowManager.updateViewLayout(bView, bParams) } catch (_: Exception) {}
                        }
                    }
                }
                return true
            }
        })

        windowManager.addView(bView, bParams)
        bubbleView = bView
        bubbleParams = bParams
    }

    private fun removeOverlays() {
        bubbleView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        cursorView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        bubbleView = null
        cursorView = null
    }

    private fun recenterCursor() {
        cursorX = screenW * 0.5f
        cursorY = screenH * 0.5f
        normFilterX.reset()
        normFilterY.reset()
        filterX.reset()
        filterY.reset()
        prevNormRawX = null
        prevNormRawY = null
        cleanCursorRing.clear()
        gestureEngine.reset()
        resetPinchState()
        updateNotification("Centered · Show hand to steer")
    }

    private fun resetPinchState() {
        pinchActiveStartMs = 0L
        pinchDragging = false
        longPressFiredForPinch = false
    }

    private fun togglePause() {
        paused = !paused
        mainHandler.post {
            if (paused) {
                bubbleView?.setBubbleState(FloatingBubbleView.State.PAUSED)
                cursorView?.visibility = View.GONE
                updateNotification("Paused · Double-tap bubble to resume")
            } else {
                gestureEngine.reset()
                resetPinchState()
                prevNormRawX = null
                prevNormRawY = null
                bubbleView?.setBubbleState(FloatingBubbleView.State.ACTIVE)
                updateNotification("Active · Point to move, pinch to click")
            }
        }
    }

    private fun initHandLandmarkerAndCamera() {
        analysisExecutor.execute {
            handLandmarker = createLandmarker(Delegate.GPU) ?: createLandmarker(Delegate.CPU)
            if (handLandmarker == null) {
                mainHandler.post { updateNotification("Failed to load hand_landmarker.task") }
            } else {
                mainHandler.post { bindCamera() }
            }
        }
    }

    private fun createLandmarker(delegate: Delegate): HandLandmarker? {
        return try {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath("hand_landmarker.task")
                .setDelegate(delegate)
                .build()
            val options = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.VIDEO)
                .setNumHands(1)
                .setMinHandDetectionConfidence(0.60f)
                .setMinHandPresenceConfidence(0.60f)
                .setMinTrackingConfidence(0.65f)
                .build()
            HandLandmarker.createFromOptions(this, options)
        } catch (_: Exception) {
            null
        }
    }

    private fun bindCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            cameraProvider = provider
            provider.unbindAll()

            val resSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(
                        Size(480, 360),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                    )
                )
                .build()

            val analysis = ImageAnalysis.Builder()
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .setResolutionSelector(resSelector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()

            analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                processCameraFrame(imageProxy)
            }

            val selector = if (HeadMousePrefs.isUseBackCamera(this)) {
                CameraSelector.DEFAULT_BACK_CAMERA
            } else {
                CameraSelector.DEFAULT_FRONT_CAMERA
            }

            try {
                normFilterX.reset()
                normFilterY.reset()
                prevNormRawX = null
                prevNormRawY = null
                gestureEngine.reset()
                provider.bindToLifecycle(this, selector, analysis)
                mainHandler.post { stateListener?.invoke(true) }
                updateNotification("Active · Show hand to control")
            } catch (e: Exception) {
                updateNotification("Camera error: ${e.message}")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun createUprightBitmap(src: Bitmap, rotDeg: Int, mirrorX: Boolean): Bitmap {
        if (rotDeg == 0 && !mirrorX) return src
        val m = Matrix().apply {
            if (rotDeg != 0) postRotate(rotDeg.toFloat())
            if (mirrorX) postScale(-1f, 1f)
        }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    private fun buildPreviewThumbnail(upright: Bitmap): Bitmap? {
        return try {
            val maxDim = 220f
            val scale = maxDim / maxOf(upright.width, upright.height).coerceAtLeast(1)
            val w = (upright.width * scale).toInt().coerceAtLeast(1)
            val h = (upright.height * scale).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(upright, w, h, true)
        } catch (_: Exception) {
            null
        }
    }

    private fun processCameraFrame(imageProxy: ImageProxy) {
        if (paused) {
            imageProxy.close()
            return
        }
        val landmarker = handLandmarker
        if (landmarker == null) {
            imageProxy.close()
            return
        }

        val rot = imageProxy.imageInfo.rotationDegrees
        val rawBitmap = try {
            imageProxy.toBitmap()
        } catch (_: Exception) {
            imageProxy.close()
            return
        }
        imageProxy.close()

        val useBack = HeadMousePrefs.isUseBackCamera(this)
        val mirrorX = !useBack && HeadMousePrefs.isMirrorFront(this)
        val uprightBitmap = createUprightBitmap(rawBitmap, rot, mirrorX)
        if (uprightBitmap !== rawBitmap) {
            rawBitmap.recycle()
        }

        val now = SystemClock.uptimeMillis()
        val ts = if (now > lastFrameTimestampMs) now else lastFrameTimestampMs + 1L
        lastFrameTimestampMs = ts

        // Feed the already-upright & mirrored bitmap directly so MediaPipe coords match preview 1:1
        val result = try {
            val mpImage = BitmapImageBuilder(uprightBitmap).build()
            landmarker.detectForVideo(mpImage, ts)
        } catch (_: Exception) {
            null
        }

        val listener = feedbackListener
        val previewBmp = if (listener != null) buildPreviewThumbnail(uprightBitmap) else null
        uprightBitmap.recycle()

        val hand = result?.landmarks()?.firstOrNull()
        if (hand == null) {
            gestureEngine.reset()
            resetPinchState()
            normFilterX.reset()
            normFilterY.reset()
            prevNormRawX = null
            prevNormRawY = null
            lastScrollAnchorY = null
            fistStartMs = 0L
            lastActionState = HandAction.NONE
            mainHandler.post {
                bubbleView?.setBubbleState(FloatingBubbleView.State.PAUSED)
                cursorView?.visibility = View.GONE
                val activeListener = feedbackListener
                if (activeListener != null) {
                    activeListener.invoke(
                        HandFeedbackSnapshot(
                            action = HandAction.NONE,
                            label = "No hand in camera",
                            points = emptyList(),
                            pinchProximity = 0f,
                            previewBitmap = previewBmp,
                        )
                    )
                } else {
                    previewBmp?.recycle()
                }
            }
            return
        }

        val eval = gestureEngine.evaluate(
            lm = hand,
            nowMs = now,
            mirrorX = false,
            sensitivity = HeadMousePrefs.getSensitivity(this),
            scrollEnabled = HeadMousePrefs.isScrollEnabled(this),
            systemActionsEnabled = HeadMousePrefs.isSystemActionsEnabled(this),
        )

        val ptsForPreview = if (listener != null) {
            hand.map { p -> p.x() to p.y() }
        } else {
            null
        }

        handleHandEvaluation(eval, now, ptsForPreview, previewBmp)
    }

    private fun handleHandEvaluation(
        eval: HandFrameEvaluation,
        now: Long,
        ptsForPreview: List<Pair<Float, Float>>?,
        previewBmp: Bitmap?,
    ) {
        val prevAction = lastActionState
        val enteredNewAction = eval.action != prevAction
        lastActionState = eval.action

        // Release handler when transitioning out of INDEX_PINCH -> Tap / Double-Tap / Drag Drop
        if (prevAction == HandAction.INDEX_PINCH && eval.action != HandAction.INDEX_PINCH) {
            if (pinchDragging) {
                postActionFreezeUntilMs = maxOf(postActionFreezeUntilMs, now + POST_ACTION_FREEZE_MS)
                HeadMouseAccessibilityService.instance?.performDrag(pinchLockX, pinchLockY, cursorX, cursorY)
            } else if (!longPressFiredForPinch && now - lastActionTriggerMs > PINCH_COOLDOWN_MS) {
                lastActionTriggerMs = now
                postActionFreezeUntilMs = maxOf(postActionFreezeUntilMs, now + POST_ACTION_FREEZE_MS)
                val isDouble = (now - lastTapReleaseMs <= DOUBLE_TAP_WINDOW_MS) &&
                    hypot(pinchLockX - lastTapX, pinchLockY - lastTapY) < 56f
                val tapX = if (isDouble) lastTapX else pinchLockX
                val tapY = if (isDouble) lastTapY else pinchLockY
                HeadMouseAccessibilityService.instance?.performTap(tapX, tapY)
                lastTapReleaseMs = if (isDouble) 0L else now
                lastTapX = tapX
                lastTapY = tapY
            }
            resetPinchState()
        }

        val tSec = now / 1000.0
        val trackpadMode = HeadMousePrefs.isTrackpadMode(this)
        val sens = HeadMousePrefs.getSensitivity(this)

        // Trackpad & Direct Pointing coordinate computation
        val rawPx: Float
        val rawPy: Float
        if (trackpadMode) {
            val smoothRawX = normFilterX.filter(eval.rawHandX, tSec)
            val smoothRawY = normFilterY.filter(eval.rawHandY, tSec)
            val pxPrev = prevNormRawX
            val pyPrev = prevNormRawY
            if (pxPrev != null && pyPrev != null && eval.action != HandAction.FIST_CLUTCH && !eval.freezePointer) {
                val gainX = screenW * 2.15f * (sens / 1.5f)
                val gainY = screenH * 1.95f * (sens / 1.5f)
                val dX = (smoothRawX - pxPrev) * gainX
                val dY = (smoothRawY - pyPrev) * gainY
                if (eval.action == HandAction.INDEX_PINCH && !enteredNewAction) {
                    pinchAccumX = (pinchAccumX + dX).coerceIn(16f, screenW - 16f)
                    pinchAccumY = (pinchAccumY + dY).coerceIn(16f, screenH - 16f)
                    rawPx = pinchAccumX
                    rawPy = pinchAccumY
                } else {
                    rawPx = (cursorX + dX).coerceIn(16f, screenW - 16f)
                    rawPy = (cursorY + dY).coerceIn(16f, screenH - 16f)
                }
            } else {
                rawPx = cursorX
                rawPy = cursorY
            }
            prevNormRawX = smoothRawX
            prevNormRawY = smoothRawY
        } else {
            val sNormX = normFilterX.filter(eval.pointerNormX, tSec)
            val sNormY = normFilterY.filter(eval.pointerNormY, tSec)
            rawPx = (sNormX * screenW).coerceIn(16f, screenW - 16f)
            rawPy = (sNormY * screenH).coerceIn(16f, screenH - 16f)
            prevNormRawX = null
            prevNormRawY = null
        }

        // Index pinch lifecycle: lock first 240ms; moving > 42px enters Drag Mode; holding still >= 540ms fires Long Press
        var pinchFreeze = false
        var activeStatusLabel = eval.label
        if (eval.action == HandAction.INDEX_PINCH) {
            if (enteredNewAction) {
                val snap = cleanCursorRing.firstOrNull()
                pinchLockX = snap?.first ?: cursorX
                pinchLockY = snap?.second ?: cursorY
                pinchAccumX = pinchLockX
                pinchAccumY = pinchLockY
                cursorX = pinchLockX
                cursorY = pinchLockY
                pinchActiveStartMs = now
                pinchDragging = false
                longPressFiredForPinch = false
            }
            val moveFromLock = hypot(rawPx - pinchLockX, rawPy - pinchLockY)
            val heldMs = now - pinchActiveStartMs
            if (!longPressFiredForPinch && !pinchDragging && heldMs >= 240L && moveFromLock > DRAG_START_PX) {
                pinchDragging = true
            }
            if (!pinchDragging) {
                pinchFreeze = true
                if (!longPressFiredForPinch && heldMs >= LONG_PRESS_HOLD_MS) {
                    longPressFiredForPinch = true
                    postActionFreezeUntilMs = maxOf(postActionFreezeUntilMs, now + 420L)
                    HeadMouseAccessibilityService.instance?.performLongPress(pinchLockX, pinchLockY)
                    activeStatusLabel = "Long Press Triggered"
                } else {
                    activeStatusLabel = if (longPressFiredForPinch) "Long Press OK" else "Pinch · Tap / Move=Drag"
                }
            } else {
                activeStatusLabel = "Pinch Dragging…"
            }
        }

        if (eval.freezePointer || pinchFreeze) {
            if (!wasFrozenByPinch && cleanCursorRing.isNotEmpty() && eval.action != HandAction.INDEX_PINCH) {
                val snap = cleanCursorRing.first()
                cursorX = snap.first
                cursorY = snap.second
            }
            wasFrozenByPinch = true
        }

        val isFrozen = eval.freezePointer || pinchFreeze || now < postActionFreezeUntilMs
        if (!isFrozen || !hasCursor) {
            if (wasFrozenByPinch) {
                filterX.reset()
                filterY.reset()
                filterX.filter(cursorX, tSec)
                filterY.filter(cursorY, tSec)
                wasFrozenByPinch = false
            } else {
                val fx = filterX.filter(rawPx, tSec)
                val fy = filterY.filter(rawPy, tSec)
                val dist = hypot(fx - cursorX, fy - cursorY)
                // Velocity-adaptive deadzone locks micro-shake when still while staying crisp in motion
                val dz = if (dist < 14f) SLOW_DEADZONE_PX else FAST_DEADZONE_PX
                if (!hasCursor || dist > dz) {
                    cursorX = fx
                    cursorY = fy
                }
            }
            hasCursor = true
            if (eval.action == HandAction.POINTING && !eval.freezePointer) {
                if (cleanCursorRing.size >= 4) cleanCursorRing.removeFirst()
                cleanCursorRing.addLast(cursorX to cursorY)
            }
        }

        when (eval.action) {
            HandAction.MIDDLE_PINCH -> {
                lastScrollAnchorY = null
                fistStartMs = 0L
                if (enteredNewAction && now - lastGlobalTriggerMs > GLOBAL_COOLDOWN_MS) {
                    lastGlobalTriggerMs = now
                    postActionFreezeUntilMs = maxOf(postActionFreezeUntilMs, now + POST_ACTION_FREEZE_MS)
                    HeadMouseAccessibilityService.instance?.performBack()
                }
            }
            HandAction.RING_PINCH -> {
                lastScrollAnchorY = null
                fistStartMs = 0L
                if (enteredNewAction && now - lastGlobalTriggerMs > GLOBAL_COOLDOWN_MS) {
                    lastGlobalTriggerMs = now
                    postActionFreezeUntilMs = maxOf(postActionFreezeUntilMs, now + 420L)
                    HeadMouseAccessibilityService.instance?.performScreenshot()
                }
            }
            HandAction.PINKY_PINCH -> {
                lastScrollAnchorY = null
                fistStartMs = 0L
                if (enteredNewAction && now - lastGlobalTriggerMs > GLOBAL_COOLDOWN_MS) {
                    lastGlobalTriggerMs = now
                    postActionFreezeUntilMs = maxOf(postActionFreezeUntilMs, now + POST_ACTION_FREEZE_MS)
                    HeadMouseAccessibilityService.instance?.performHome()
                }
            }
            HandAction.WAVE_SWIPE_LEFT, HandAction.WAVE_SWIPE_RIGHT -> {
                lastScrollAnchorY = null
                fistStartMs = 0L
                if (now - lastGlobalTriggerMs > GLOBAL_COOLDOWN_MS) {
                    lastGlobalTriggerMs = now
                    postActionFreezeUntilMs = maxOf(postActionFreezeUntilMs, now + POST_ACTION_FREEZE_MS)
                    HeadMouseAccessibilityService.instance?.performHorizontalSwipe(
                        swipeRight = eval.action == HandAction.WAVE_SWIPE_RIGHT,
                        screenW = screenW,
                        screenH = screenH,
                    )
                }
            }
            HandAction.FIST_CLUTCH -> {
                lastScrollAnchorY = null
                if (fistStartMs == 0L) {
                    fistStartMs = now
                    fistMediaFired = false
                } else if (
                    HeadMousePrefs.isSystemActionsEnabled(this) &&
                    !fistMediaFired &&
                    now - fistStartMs >= FIST_MEDIA_HOLD_MS
                ) {
                    fistMediaFired = true
                    HeadMouseAccessibilityService.instance?.dispatchMediaPlayPause()
                    activeStatusLabel = "Fist Hold · Media Play/Pause"
                }
            }
            HandAction.SCROLL_MODE -> {
                fistStartMs = 0L
                val anchor = lastScrollAnchorY
                if (anchor == null) {
                    lastScrollAnchorY = eval.scrollNormY
                } else if (now - lastScrollTriggerMs > SCROLL_INTERVAL_MS) {
                    val delta = eval.scrollNormY - anchor
                    if (abs(delta) > SCROLL_DEADZONE_NORM) {
                        val swipeDy = (delta * screenH * 1.45f).coerceIn(-400f, 400f)
                        val dispatched = HeadMouseAccessibilityService.instance?.performScroll(
                            cursorX,
                            cursorY,
                            swipeDy,
                            screenH,
                        ) == true
                        if (dispatched) {
                            lastScrollAnchorY = eval.scrollNormY
                            lastScrollTriggerMs = now
                        }
                    }
                }
            }
            else -> {
                lastScrollAnchorY = null
                fistStartMs = 0L
            }
        }

        // Optional Dwell hover click backup while steadily pointing
        var dwellProgress = 0f
        if (HeadMousePrefs.isDwellBackup(this) && eval.action == HandAction.POINTING && !isFrozen) {
            if (hypot(cursorX - dwellOriginX, cursorY - dwellOriginY) > DWELL_RADIUS_PX) {
                dwellOriginX = cursorX
                dwellOriginY = cursorY
                dwellStartMs = now
            } else {
                dwellProgress = ((now - dwellStartMs).toFloat() / DWELL_MS).coerceIn(0f, 1f)
                if (dwellProgress >= 1f && now - lastActionTriggerMs > PINCH_COOLDOWN_MS) {
                    lastActionTriggerMs = now
                    dwellStartMs = now + 350L
                    postActionFreezeUntilMs = maxOf(postActionFreezeUntilMs, now + POST_ACTION_FREEZE_MS)
                    HeadMouseAccessibilityService.instance?.performTap(cursorX, cursorY)
                }
            }
        } else {
            dwellOriginX = cursorX
            dwellOriginY = cursorY
            dwellStartMs = now
        }

        val visualState = when {
            pinchDragging -> FloatingBubbleView.State.DRAG
            eval.action == HandAction.INDEX_PINCH ||
                eval.action == HandAction.MIDDLE_PINCH ||
                eval.action == HandAction.RING_PINCH ||
                eval.action == HandAction.PINKY_PINCH ||
                eval.action == HandAction.WAVE_SWIPE_LEFT ||
                eval.action == HandAction.WAVE_SWIPE_RIGHT -> FloatingBubbleView.State.ACTION
            eval.action == HandAction.SCROLL_MODE -> FloatingBubbleView.State.SCROLL
            eval.action == HandAction.FIST_CLUTCH -> FloatingBubbleView.State.PAUSED
            else -> FloatingBubbleView.State.ACTIVE
        }

        if (activeStatusLabel != lastStatusLabel && now - lastNotifyMs > 900L) {
            lastStatusLabel = activeStatusLabel
            lastNotifyMs = now
            updateNotification(activeStatusLabel)
        }

        val cx = cursorX
        val cy = cursorY
        mainHandler.post {
            bubbleView?.setBubbleState(visualState)
            cursorView?.let { cv ->
                if (cv.visibility != View.VISIBLE) cv.visibility = View.VISIBLE
                cv.updateVisual(dwellProgress, visualState)
                cursorParams?.let { lp ->
                    lp.x = (cx - cv.width * 0.5f).toInt()
                    lp.y = (cy - cv.height * 0.5f).toInt()
                    try { windowManager.updateViewLayout(cv, lp) } catch (_: Exception) {}
                }
            }
            val activeListener = feedbackListener
            if (activeListener != null && ptsForPreview != null) {
                activeListener.invoke(
                    HandFeedbackSnapshot(
                        action = eval.action,
                        label = activeStatusLabel,
                        points = ptsForPreview,
                        pinchProximity = eval.pinchProximity,
                        previewBitmap = previewBmp,
                    )
                )
            } else {
                previewBmp?.recycle()
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Hand Mouse Service",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Controls floating hand-gesture mouse and system actions"
            }
            notificationManager.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val recenterIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, HeadMouseService::class.java).setAction(ACTION_RECENTER),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val pauseIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, HeadMouseService::class.java).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            3,
            Intent(this, HeadMouseService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_headmouse)
            .setContentTitle("Hand Mouse")
            .setContentText(statusText)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "Recenter", recenterIntent)
            .addAction(0, if (paused) "Resume" else "Pause", pauseIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun updateNotification(statusText: String) {
        notificationManager.notify(NOTIFICATION_ID, buildNotification(statusText))
    }

    companion object {
        @Volatile
        var isRunning = false
            private set

        @Volatile
        var feedbackListener: ((HandFeedbackSnapshot) -> Unit)? = null

        @Volatile
        var stateListener: ((Boolean) -> Unit)? = null

        private const val CHANNEL_ID = "head_mouse_channel"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_RECENTER = "com.mrl.headmouse.RECENTER"
        const val ACTION_TOGGLE_PAUSE = "com.mrl.headmouse.TOGGLE_PAUSE"
        const val ACTION_REBIND_CAMERA = "com.mrl.headmouse.REBIND_CAMERA"
        const val ACTION_STOP = "com.mrl.headmouse.STOP"

        private const val SLOW_DEADZONE_PX = 6.5f
        private const val FAST_DEADZONE_PX = 2.0f
        private const val POST_ACTION_FREEZE_MS = 280L
        private const val PINCH_COOLDOWN_MS = 180L
        private const val DOUBLE_TAP_WINDOW_MS = 450L
        private const val DRAG_START_PX = 42f
        private const val LONG_PRESS_HOLD_MS = 540L
        private const val FIST_MEDIA_HOLD_MS = 1050L
        private const val GLOBAL_COOLDOWN_MS = 950L
        private const val SCROLL_INTERVAL_MS = 210L
        private const val SCROLL_DEADZONE_NORM = 0.028f
        private const val DWELL_MS = 900f
        private const val DWELL_RADIUS_PX = 42f
    }
}
