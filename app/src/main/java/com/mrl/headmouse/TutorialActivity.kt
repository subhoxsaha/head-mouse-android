package com.mrl.headmouse

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.view.MotionEvent
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import kotlin.math.abs

class TutorialActivity : AppCompatActivity() {

    private lateinit var btnBack: Button
    private lateinit var btnService: Button
    private lateinit var tvLiveAction: TextView
    private lateinit var feedbackView: HandFeedbackView
    private lateinit var tvTryFeedback: TextView
    private lateinit var btnTryTap: Button
    private lateinit var btnTryLong: Button
    private lateinit var tvDragSwipeBox: TextView
    private lateinit var tryScrollBox: ScrollView

    private lateinit var chipMove: TextView
    private lateinit var chipPinch: TextView
    private lateinit var chipDrag: TextView
    private lateinit var chipScroll: TextView
    private lateinit var chipSwipe: TextView
    private lateinit var chipFist: TextView

    private lateinit var cardTutPoint: TextView
    private lateinit var cardTutPinch: TextView
    private lateinit var cardTutScroll: TextView
    private lateinit var cardTutSwipe: TextView
    private lateinit var cardTutSystem: TextView

    private var tapCount = 0
    private var lastTapAt = 0L
    private var dragPage = 1

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_tutorial)

        btnBack = findViewById(R.id.btnTutBack)
        btnService = findViewById(R.id.btnTutService)
        tvLiveAction = findViewById(R.id.tvTutLiveAction)
        feedbackView = findViewById(R.id.handFeedbackView)
        tvTryFeedback = findViewById(R.id.tvTryFeedback)
        btnTryTap = findViewById(R.id.btnTryTap)
        btnTryLong = findViewById(R.id.btnTryLong)
        tvDragSwipeBox = findViewById(R.id.tvDragSwipeBox)
        tryScrollBox = findViewById(R.id.tryScrollBox)

        chipMove = findViewById(R.id.chipMove)
        chipPinch = findViewById(R.id.chipPinch)
        chipDrag = findViewById(R.id.chipDrag)
        chipScroll = findViewById(R.id.chipScroll)
        chipSwipe = findViewById(R.id.chipSwipe)
        chipFist = findViewById(R.id.chipFist)

        cardTutPoint = findViewById(R.id.cardTutPoint)
        cardTutPinch = findViewById(R.id.cardTutPinch)
        cardTutScroll = findViewById(R.id.cardTutScroll)
        cardTutSwipe = findViewById(R.id.cardTutSwipe)
        cardTutSystem = findViewById(R.id.cardTutSystem)

        btnBack.setOnClickListener { finish() }

        btnService.setOnClickListener {
            if (HeadMouseService.isRunning) {
                startService(Intent(this, HeadMouseService::class.java).setAction(HeadMouseService.ACTION_RECENTER))
                tvTryFeedback.text = "Cursor recentered!"
            } else {
                val camOk = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                if (camOk && Settings.canDrawOverlays(this)) {
                    ContextCompat.startForegroundService(this, Intent(this, HeadMouseService::class.java))
                    btnService.postDelayed({ syncServiceButton() }, 250)
                } else {
                    tvTryFeedback.text = "Grant Camera & Overlay in Settings first"
                    finish()
                }
            }
        }

        btnTryTap.setOnClickListener {
            val now = System.currentTimeMillis()
            tapCount += 1
            val isDouble = now - lastTapAt <= 500L
            lastTapAt = now
            btnTryTap.text = if (isDouble) "Double-Tap OK! ($tapCount)" else "Tap / 2×Tap ($tapCount)"
            tvTryFeedback.text = if (isDouble) "Double-Tap detected! (#$tapCount)" else "Tap detected! (#$tapCount)"
            tvTryFeedback.setTextColor(Color.parseColor("#22E58B"))
            markChipDone(chipPinch, "Tap ✓")
        }

        btnTryLong.setOnLongClickListener {
            tvTryFeedback.text = "Long Press detected!"
            tvTryFeedback.setTextColor(Color.parseColor("#FF9436"))
            btnTryLong.text = "Long Press OK!"
            true
        }

        var downX = 0f
        var downY = 0f
        tvDragSwipeBox.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    downX = ev.rawX
                    downY = ev.rawY
                }
                MotionEvent.ACTION_UP -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    if (abs(dx) > 45f || abs(dy) > 45f) {
                        if (abs(dx) > abs(dy)) {
                            dragPage = if (dx > 0f) (dragPage % 3) + 1 else if (dragPage == 1) 3 else dragPage - 1
                            tvDragSwipeBox.text = "Swiped ${if (dx > 0f) "Right" else "Left"} · Page $dragPage/3"
                            tvTryFeedback.text = "Drag / Swipe OK!"
                            tvTryFeedback.setTextColor(Color.parseColor("#C084FC"))
                            markChipDone(chipDrag, "Drag ✓")
                        } else {
                            tvDragSwipeBox.text = "Dragged ${abs(dy).toInt()}px cleanly!"
                            tvTryFeedback.text = "Drag & Drop OK!"
                            tvTryFeedback.setTextColor(Color.parseColor("#C084FC"))
                            markChipDone(chipDrag, "Drag ✓")
                        }
                    }
                }
                MotionEvent.ACTION_CANCEL -> v.parent?.requestDisallowInterceptTouchEvent(false)
            }
            true
        }

        tryScrollBox.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.parent?.requestDisallowInterceptTouchEvent(true)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.parent?.requestDisallowInterceptTouchEvent(false)
            }
            false
        }

        tryScrollBox.setOnScrollChangeListener { _, _, scrollY, _, oldScrollY ->
            if (scrollY > 0 && scrollY != oldScrollY) {
                tvTryFeedback.text = "Scroll active (${scrollY}px)"
                tvTryFeedback.setTextColor(Color.parseColor("#4DA3FF"))
                markChipDone(chipScroll, "Scroll ✓")
            }
        }
    }

    override fun onResume() {
        super.onResume()
        syncServiceButton()
        HeadMouseService.stateListener = { syncServiceButton() }
        HeadMouseService.feedbackListener = { snap ->
            feedbackView.setSnapshot(snap)
            tvLiveAction.text = snap.label
            val badgeCol = when (snap.action) {
                HandAction.INDEX_PINCH,
                HandAction.MIDDLE_PINCH,
                HandAction.RING_PINCH,
                HandAction.PINKY_PINCH -> Color.parseColor("#FF9436")
                HandAction.SCROLL_MODE -> Color.parseColor("#4DA3FF")
                HandAction.WAVE_SWIPE_LEFT,
                HandAction.WAVE_SWIPE_RIGHT -> Color.parseColor("#C084FC")
                HandAction.FIST_CLUTCH, HandAction.NONE -> Color.parseColor("#A1A1AA")
                HandAction.POINTING -> Color.parseColor("#22E58B")
            }
            tvLiveAction.setTextColor(badgeCol)

            highlightTutorialCard(snap.action)

            when (snap.action) {
                HandAction.POINTING -> markChipDone(chipMove, "Move ✓")
                HandAction.INDEX_PINCH -> {
                    if (snap.label.contains("Drag", ignoreCase = true)) {
                        markChipDone(chipDrag, "Drag ✓")
                    } else {
                        markChipDone(chipPinch, "Tap ✓")
                    }
                }
                HandAction.SCROLL_MODE -> markChipDone(chipScroll, "Scroll ✓")
                HandAction.WAVE_SWIPE_LEFT, HandAction.WAVE_SWIPE_RIGHT -> markChipDone(chipSwipe, "Swipe ✓")
                HandAction.FIST_CLUTCH -> markChipDone(chipFist, "Fist ✓")
                else -> {}
            }
        }
    }

    override fun onPause() {
        HeadMouseService.feedbackListener = null
        HeadMouseService.stateListener = null
        super.onPause()
    }

    private fun highlightTutorialCard(action: HandAction) {
        val activeBg = Color.parseColor("#112218")
        val normalBg = Color.BLACK
        val activeTxt = Color.parseColor("#22E58B")
        val normalTxt = Color.parseColor("#D4D4D8")

        val activeCard = when (action) {
            HandAction.POINTING -> cardTutPoint
            HandAction.INDEX_PINCH -> cardTutPinch
            HandAction.SCROLL_MODE -> cardTutScroll
            HandAction.WAVE_SWIPE_LEFT, HandAction.WAVE_SWIPE_RIGHT -> cardTutSwipe
            HandAction.MIDDLE_PINCH,
            HandAction.RING_PINCH,
            HandAction.PINKY_PINCH,
            HandAction.FIST_CLUTCH -> cardTutSystem
            HandAction.NONE -> null
        }

        for (c in listOf(cardTutPoint, cardTutPinch, cardTutScroll, cardTutSwipe, cardTutSystem)) {
            val isOn = c === activeCard
            c.setBackgroundColor(if (isOn) activeBg else normalBg)
            c.setTextColor(if (isOn) activeTxt else normalTxt)
        }
    }

    private fun syncServiceButton() {
        btnService.text = if (HeadMouseService.isRunning) "Recenter" else "Start"
    }

    private fun markChipDone(chip: TextView, label: String) {
        chip.text = label
        chip.setTextColor(Color.parseColor("#22E58B"))
    }
}
