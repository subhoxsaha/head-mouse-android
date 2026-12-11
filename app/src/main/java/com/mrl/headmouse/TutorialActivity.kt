package com.mrl.headmouse

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class TutorialActivity : AppCompatActivity() {

    private lateinit var btnBack: Button
    private lateinit var btnService: Button
    private lateinit var tvLiveAction: TextView
    private lateinit var feedbackView: HandFeedbackView
    private lateinit var tvTryFeedback: TextView
    private lateinit var btnTryTap: Button
    private lateinit var btnTryLong: Button
    private lateinit var tryScrollBox: ScrollView

    private lateinit var chipMove: TextView
    private lateinit var chipPinch: TextView
    private lateinit var chipScroll: TextView
    private lateinit var chipLong: TextView
    private lateinit var chipFist: TextView

    private var tapCount = 0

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
        tryScrollBox = findViewById(R.id.tryScrollBox)

        chipMove = findViewById(R.id.chipMove)
        chipPinch = findViewById(R.id.chipPinch)
        chipScroll = findViewById(R.id.chipScroll)
        chipLong = findViewById(R.id.chipLong)
        chipFist = findViewById(R.id.chipFist)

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
            tapCount += 1
            btnTryTap.text = "Try Tap ($tapCount)"
            tvTryFeedback.text = "Tap detected! (#$tapCount)"
            tvTryFeedback.setTextColor(Color.parseColor("#22E58B"))
            markChipDone(chipPinch, "Tap ✓")
        }

        btnTryLong.setOnLongClickListener {
            tvTryFeedback.text = "Long Press detected!"
            tvTryFeedback.setTextColor(Color.parseColor("#FF9436"))
            btnTryLong.text = "Long Press OK!"
            markChipDone(chipLong, "Long ✓")
            true
        }

        tryScrollBox.setOnScrollChangeListener { _, _, scrollY, _, oldScrollY ->
            if (scrollY != oldScrollY) {
                tvTryFeedback.text = "Scroll active (${scrollY}px)"
                tvTryFeedback.setTextColor(Color.parseColor("#4DA3FF"))
                markChipDone(chipScroll, "Scroll ✓")
            }
        }
    }

    override fun onResume() {
        super.onResume()
        syncServiceButton()
        HeadMouseService.feedbackListener = { snap ->
            feedbackView.setSnapshot(snap)
            tvLiveAction.text = snap.label
            val badgeCol = when (snap.action) {
                HandAction.INDEX_PINCH,
                HandAction.MIDDLE_PINCH,
                HandAction.RING_PINCH,
                HandAction.PINKY_PINCH -> Color.parseColor("#FF9436")
                HandAction.SCROLL_MODE -> Color.parseColor("#4DA3FF")
                HandAction.FIST_CLUTCH, HandAction.NONE -> Color.parseColor("#A1A1AA")
                HandAction.POINTING -> Color.parseColor("#22E58B")
            }
            tvLiveAction.setTextColor(badgeCol)

            when (snap.action) {
                HandAction.POINTING -> markChipDone(chipMove, "Move ✓")
                HandAction.INDEX_PINCH -> markChipDone(chipPinch, "Tap ✓")
                HandAction.SCROLL_MODE -> markChipDone(chipScroll, "Scroll ✓")
                HandAction.RING_PINCH -> markChipDone(chipLong, "Long ✓")
                HandAction.FIST_CLUTCH -> markChipDone(chipFist, "Fist ✓")
                else -> {}
            }
        }
    }

    override fun onPause() {
        HeadMouseService.feedbackListener = null
        super.onPause()
    }

    private fun syncServiceButton() {
        btnService.text = if (HeadMouseService.isRunning) "Recenter" else "Start"
    }

    private fun markChipDone(chip: TextView, label: String) {
        chip.text = label
        chip.setTextColor(Color.parseColor("#22E58B"))
    }
}
