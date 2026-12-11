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
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.hypot

class HeadMouseService : LifecycleService() {

    private lateinit var windowManager: WindowManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var mainHandler: Handler
    private lateinit var analysisExecutor: ExecutorService

    private var faceDetector: FaceDetector? = null
    private var blinkClassifier: EyeBlinkClassifier? = null
    private var cameraProvider: ProcessCameraProvider? = null

    private var bubbleView: FloatingBubbleView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var cursorView: CursorOverlayView? = null
    private var cursorParams: WindowManager.LayoutParams? = null

    private var screenW = 1080
    private var screenH = 2400

    @Volatile private var paused = false
    @Volatile private var pendingRecenter = false

    private data class PoseAnchor(var noseX: Float, var noseY: Float, var yaw: Float, var pitch: Float)
    private var neutral: PoseAnchor? = null
    private var staticAnchor: PoseAnchor? = null
    private var staticStartMs = 0L

    private var filterX = OneEuroFilter(0.65, 0.035)
    private var filterY = OneEuroFilter(0.65, 0.035)
    private var cursorX = 540f
    private var cursorY = 1200f
    private var hasCursor = false

    private val cleanCursorRing = ArrayDeque<Pair<Float, Float>>(4)
    private var wasFrozenByBlink = false
    private var blinkActive = false
    private var postBlinkFreezeUntilMs = 0L
    private var blinkFrames = 0
    private var lastClickMs = 0L

    private var dwellOriginX = 0f
    private var dwellOriginY = 0f
    private var dwellStartMs = 0L
    private var lastFrameMs = 0L

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        mainHandler = Handler(Looper.getMainLooper())
        analysisExecutor = Executors.newSingleThreadExecutor()

        updateScreenMetrics()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification("Starting camera…"))

        setupOverlays()
        initDetectorsAndCamera()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_RECENTER -> recenterCursor()
            ACTION_TOGGLE_PAUSE -> togglePause()
            ACTION_RELOAD_MODEL -> reloadBlinkModel()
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
        faceDetector?.close()
        blinkClassifier?.close()
        analysisExecutor.shutdownNow()
        removeOverlays()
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
                        if (kotlin.math.abs(dx) > 8 || kotlin.math.abs(dy) > 8) moved = true
                        if (moved) {
                            bParams.x = (startX + dx).coerceIn(0, screenW - bubbleSize)
                            bParams.y = (startY + dy).coerceIn(0, screenH - bubbleSize)
                            windowManager.updateViewLayout(bView, bParams)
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
        pendingRecenter = true
        filterX.reset()
        filterY.reset()
        cleanCursorRing.clear()
        updateNotification("Centered · Move head")
    }

    private fun reloadBlinkModel() {
        analysisExecutor.execute {
            blinkClassifier?.close()
            blinkClassifier = if (HeadMousePrefs.useTinyOnnxBlink(this)) {
                try {
                    EyeBlinkClassifier(this)
                } catch (_: Exception) {
                    null
                }
            } else {
                null
            }
            val label = blinkClassifier?.sourceLabel ?: "ML Kit fallback"
            updateNotification("Blink model: $label")
        }
    }

    private fun togglePause() {
        paused = !paused
        mainHandler.post {
            if (paused) {
                bubbleView?.setBubbleState(FloatingBubbleView.State.PAUSED)
                cursorView?.visibility = View.GONE
                updateNotification("Paused · Double-tap bubble to resume")
            } else {
                pendingRecenter = true
                bubbleView?.setBubbleState(FloatingBubbleView.State.ACTIVE)
                updateNotification("Active · Move head, blink to click")
            }
        }
    }

    private fun initDetectorsAndCamera() {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .build()
        faceDetector = FaceDetection.getClient(options)

        analysisExecutor.execute {
            if (HeadMousePrefs.useTinyOnnxBlink(this)) {
                try {
                    blinkClassifier = EyeBlinkClassifier(this)
                } catch (_: Exception) {
                    blinkClassifier = null
                }
            }
            mainHandler.post { bindCamera() }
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
                .setResolutionSelector(resSelector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()

            analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                processCameraFrame(imageProxy)
            }

            try {
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)
                updateNotification("Active · Move head, blink to click")
            } catch (e: Exception) {
                updateNotification("Camera error: ${e.message}")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    @androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
    private fun processCameraFrame(imageProxy: ImageProxy) {
        if (paused) {
            imageProxy.close()
            return
        }
        val mediaImage = imageProxy.image
        val detector = faceDetector
        if (mediaImage == null || detector == null) {
            imageProxy.close()
            return
        }

        val rot = imageProxy.imageInfo.rotationDegrees
        val inputImage = InputImage.fromMediaImage(mediaImage, rot)
        val uprightW = if (rot == 90 || rot == 270) imageProxy.height else imageProxy.width
        val uprightH = if (rot == 90 || rot == 270) imageProxy.width else imageProxy.height

        detector.process(inputImage)
            .addOnSuccessListener(analysisExecutor) { faces ->
                val face = faces.firstOrNull()
                if (face == null) {
                    imageProxy.close()
                    mainHandler.post { cursorView?.visibility = View.GONE }
                    return@addOnSuccessListener
                }
                val closedProb = computeBlinkProb(imageProxy, rot, face)
                imageProxy.close()
                handleTrackedFace(face, uprightW.toFloat(), uprightH.toFloat(), closedProb)
            }
            .addOnFailureListener(analysisExecutor) {
                imageProxy.close()
            }
    }

    private fun computeBlinkProb(imageProxy: ImageProxy, rotationDeg: Int, face: Face): Float {
        val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position
        val classifier = if (HeadMousePrefs.useTinyOnnxBlink(this)) blinkClassifier else null

        if (classifier != null && leftEye != null && rightEye != null) {
            try {
                val rawBmp = imageProxy.toBitmap()
                val upright = if (rotationDeg != 0) {
                    val m = Matrix().apply { postRotate(rotationDeg.toFloat()) }
                    Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, m, true).also {
                        rawBmp.recycle()
                    }
                } else {
                    rawBmp
                }
                val span = hypot(rightEye.x - leftEye.x, rightEye.y - leftEye.y)
                val prob = classifier.predictClosedProb(
                    upright,
                    listOf(leftEye.x to leftEye.y, rightEye.x to rightEye.y),
                    cropSizePx = (span * 0.72f).coerceAtLeast(36f),
                )
                upright.recycle()
                if (prob != null) return prob
            } catch (_: Exception) {
            }
        }

        // Fallback to ML Kit eye-open probabilities if landmark crop unavailable
        val lOpen = face.leftEyeOpenProbability ?: 1f
        val rOpen = face.rightEyeOpenProbability ?: 1f
        return 1f - minOf(lOpen, rOpen)
    }

    private fun handleTrackedFace(face: Face, w: Float, h: Float, closedConf: Float) {
        val now = SystemClock.uptimeMillis()
        val nose = face.getLandmark(FaceLandmark.NOSE_BASE)?.position
        val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position
        if (nose == null || leftEye == null || rightEye == null) return

        // Front camera is mirrored along X for selfie alignment
        val screenNoseX = 1f - (nose.x / w)
        val screenNoseY = nose.y / h
        val eyeMidX = 0.5f * (leftEye.x + rightEye.x)
        val eyeMidY = 0.5f * (leftEye.y + rightEye.y)
        val interOcular = hypot(rightEye.x - leftEye.x, rightEye.y - leftEye.y).coerceAtLeast(1e-3f)
        val yawRatio = (eyeMidX - nose.x) / interOcular
        val pitchRatio = (nose.y - eyeMidY) / interOcular

        if (neutral == null || pendingRecenter) {
            neutral = PoseAnchor(screenNoseX, screenNoseY, yawRatio, pitchRatio)
            staticAnchor = PoseAnchor(screenNoseX, screenNoseY, yawRatio, pitchRatio)
            staticStartMs = now
            pendingRecenter = false
        }
        val n = neutral!!

        blinkActive = if (blinkActive) closedConf >= BLINK_EXIT_PROB else closedConf >= BLINK_ENTER_PROB
        val blinkSuspicious = blinkActive || closedConf >= BLINK_FREEZE_PROB

        if (blinkSuspicious) {
            if (!wasFrozenByBlink && cleanCursorRing.isNotEmpty()) {
                val snap = cleanCursorRing.first()
                cursorX = snap.first
                cursorY = snap.second
            }
            wasFrozenByBlink = true
            if (blinkActive) {
                postBlinkFreezeUntilMs = maxOf(postBlinkFreezeUntilMs, now + POST_BLINK_FREEZE_MS)
            }
        }

        val isFrozen = blinkSuspicious || now < postBlinkFreezeUntilMs

        // Auto-recenter smoothly if head stays static for 2.8 seconds
        if (!isFrozen && HeadMousePrefs.isAutoRecenter(this)) {
            val s = staticAnchor!!
            val move = hypot(screenNoseX - s.noseX, screenNoseY - s.noseY) +
                0.6f * hypot(yawRatio - s.yaw, pitchRatio - s.pitch)
            if (move > STATIC_MOVE_THRESH) {
                s.noseX = screenNoseX
                s.noseY = screenNoseY
                s.yaw = yawRatio
                s.pitch = pitchRatio
                staticStartMs = now
            } else if (now - staticStartMs >= STATIC_RECENTER_MS) {
                val off = hypot(screenNoseX - n.noseX, screenNoseY - n.noseY) +
                    0.6f * hypot(yawRatio - n.yaw, pitchRatio - n.pitch)
                if (off > 0.015f) {
                    val a = 0.085f
                    n.noseX += a * (screenNoseX - n.noseX)
                    n.noseY += a * (screenNoseY - n.noseY)
                    n.yaw += a * (yawRatio - n.yaw)
                    n.pitch += a * (pitchRatio - n.pitch)
                } else {
                    n.noseX = screenNoseX
                    n.noseY = screenNoseY
                    n.yaw = yawRatio
                    n.pitch = pitchRatio
                    staticStartMs = now
                }
            }
        } else if (isFrozen && lastFrameMs > 0L) {
            staticStartMs += (now - lastFrameMs).coerceIn(0L, 60L)
        }
        lastFrameMs = now

        val sens = HeadMousePrefs.getSensitivity(this)
        val dx = ((screenNoseX - n.noseX) * 1.35f + (yawRatio - n.yaw) * 1.15f) * sens
        val dy = ((screenNoseY - n.noseY) * 1.35f + (pitchRatio - n.pitch) * 1.30f) * sens
        val rawPx = ((0.5f + dx).coerceIn(0.01f, 0.99f)) * screenW
        val rawPy = ((0.5f + dy).coerceIn(0.01f, 0.99f)) * screenH
        val tSec = now / 1000.0

        if (!isFrozen || !hasCursor) {
            if (wasFrozenByBlink) {
                filterX.reset()
                filterY.reset()
                filterX.filter(cursorX, tSec)
                filterY.filter(cursorY, tSec)
                wasFrozenByBlink = false
            } else {
                val fx = filterX.filter(rawPx, tSec)
                val fy = filterY.filter(rawPy, tSec)
                if (!hasCursor || hypot(fx - cursorX, fy - cursorY) > CURSOR_DEADZONE_PX) {
                    cursorX = fx
                    cursorY = fy
                }
            }
            hasCursor = true
            if (closedConf < BLINK_FREEZE_PROB) {
                if (cleanCursorRing.size >= 4) cleanCursorRing.removeFirst()
                cleanCursorRing.addLast(cursorX to cursorY)
            }
        }

        val mode = HeadMousePrefs.getClickMode(this)
        var clickNow = false
        if (blinkActive) {
            blinkFrames += 1
            if (blinkFrames == 2 && (mode == HeadMousePrefs.MODE_BLINK || mode == HeadMousePrefs.MODE_BOTH)) {
                if (now - lastClickMs > CLICK_COOLDOWN_MS) {
                    clickNow = true
                    lastClickMs = now
                }
            }
        } else {
            blinkFrames = 0
        }

        var dwellProgress = 0f
        if (!clickNow && (mode == HeadMousePrefs.MODE_DWELL || mode == HeadMousePrefs.MODE_BOTH) && !isFrozen) {
            if (hypot(cursorX - dwellOriginX, cursorY - dwellOriginY) > DWELL_RADIUS_PX) {
                dwellOriginX = cursorX
                dwellOriginY = cursorY
                dwellStartMs = now
            } else {
                dwellProgress = ((now - dwellStartMs).toFloat() / DWELL_MS).coerceIn(0f, 1f)
                if (dwellProgress >= 1f && now - lastClickMs > CLICK_COOLDOWN_MS) {
                    clickNow = true
                    lastClickMs = now
                    dwellStartMs = now + 300L
                }
            }
        } else if (!isFrozen) {
            dwellOriginX = cursorX
            dwellOriginY = cursorY
            dwellStartMs = now
        }

        if (clickNow) {
            postBlinkFreezeUntilMs = maxOf(postBlinkFreezeUntilMs, now + 280L)
            HeadMouseAccessibilityService.instance?.performTap(cursorX, cursorY)
        }

        val cx = cursorX
        val cy = cursorY
        val isBlinkVis = blinkActive
        mainHandler.post {
            bubbleView?.setBubbleState(
                if (isBlinkVis) FloatingBubbleView.State.BLINK else FloatingBubbleView.State.ACTIVE
            )
            cursorView?.let { cv ->
                if (cv.visibility != View.VISIBLE) cv.visibility = View.VISIBLE
                cv.updateVisual(dwellProgress, isBlinkVis)
                cursorParams?.let { lp ->
                    lp.x = (cx - cv.width * 0.5f).toInt()
                    lp.y = (cy - cv.height * 0.5f).toInt()
                    try { windowManager.updateViewLayout(cv, lp) } catch (_: Exception) {}
                }
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Head Mouse Service",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Controls floating head-mouse cursor and blink clicks"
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
            .setContentTitle("Head Mouse")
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

        private const val CHANNEL_ID = "head_mouse_channel"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_RECENTER = "com.mrl.headmouse.RECENTER"
        const val ACTION_TOGGLE_PAUSE = "com.mrl.headmouse.TOGGLE_PAUSE"
        const val ACTION_RELOAD_MODEL = "com.mrl.headmouse.RELOAD_MODEL"
        const val ACTION_STOP = "com.mrl.headmouse.STOP"

        private const val BLINK_ENTER_PROB = 0.62f
        private const val BLINK_EXIT_PROB = 0.34f
        private const val BLINK_FREEZE_PROB = 0.28f
        private const val POST_BLINK_FREEZE_MS = 240L
        private const val CLICK_COOLDOWN_MS = 750L
        private const val DWELL_MS = 800f
        private const val DWELL_RADIUS_PX = 44f
        private const val CURSOR_DEADZONE_PX = 4.0f
        private const val STATIC_RECENTER_MS = 2800L
        private const val STATIC_MOVE_THRESH = 0.011f
    }
}
