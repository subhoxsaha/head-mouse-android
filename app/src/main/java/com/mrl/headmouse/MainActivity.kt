package com.mrl.headmouse

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var tvBadge: TextView
    private lateinit var btnToggle: Button
    private lateinit var btnOpenTutorial: Button
    private lateinit var btnCamera: Button
    private lateinit var btnOverlay: Button
    private lateinit var btnAccessibility: Button
    private lateinit var btnNotification: Button
    private lateinit var tvSensitivity: TextView
    private lateinit var seekSensitivity: SeekBar
    private lateinit var swTrackpadMode: SwitchCompat
    private lateinit var swScrollGesture: SwitchCompat
    private lateinit var swSystemActions: SwitchCompat
    private lateinit var swDwellBackup: SwitchCompat
    private lateinit var swBackCamera: SwitchCompat
    private lateinit var swMirrorFront: SwitchCompat
    private lateinit var swMinimizeOnStart: SwitchCompat
    private lateinit var tvVersionInfo: TextView
    private lateinit var tvUpdateStatus: TextView
    private lateinit var btnCheckAppUpdate: Button

    private val requestPermsLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            refreshState()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvBadge = findViewById(R.id.tvServiceBadge)
        btnToggle = findViewById(R.id.btnToggleService)
        btnOpenTutorial = findViewById(R.id.btnOpenTutorial)
        btnCamera = findViewById(R.id.btnPermCamera)
        btnOverlay = findViewById(R.id.btnPermOverlay)
        btnAccessibility = findViewById(R.id.btnPermAccessibility)
        btnNotification = findViewById(R.id.btnPermNotification)
        tvSensitivity = findViewById(R.id.tvSensitivityVal)
        seekSensitivity = findViewById(R.id.seekSensitivity)
        swTrackpadMode = findViewById(R.id.swTrackpadMode)
        swScrollGesture = findViewById(R.id.swScrollGesture)
        swSystemActions = findViewById(R.id.swSystemActions)
        swDwellBackup = findViewById(R.id.swDwellBackup)
        swBackCamera = findViewById(R.id.swBackCamera)
        swMirrorFront = findViewById(R.id.swMirrorFront)
        swMinimizeOnStart = findViewById(R.id.swMinimizeOnStart)
        tvVersionInfo = findViewById(R.id.tvVersionInfo)
        tvUpdateStatus = findViewById(R.id.tvUpdateStatus)
        btnCheckAppUpdate = findViewById(R.id.btnCheckAppUpdate)

        setupSettingsControls()
        setupPermissionButtons()
        setupUpdateControls()
    }

    override fun onResume() {
        super.onResume()
        HeadMouseService.stateListener = { refreshState() }
        refreshState()
    }

    override fun onPause() {
        HeadMouseService.stateListener = null
        super.onPause()
    }

    private fun setupSettingsControls() {
        val sens = HeadMousePrefs.getSensitivity(this)
        seekSensitivity.progress = ((sens - 0.8f) * 10f).toInt().coerceIn(0, 22)
        tvSensitivity.text = String.format("%.1f×", sens)

        seekSensitivity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val valSens = 0.8f + progress * 0.1f
                tvSensitivity.text = String.format("%.1f×", valSens)
                HeadMousePrefs.setSensitivity(this@MainActivity, valSens)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        swTrackpadMode.isChecked = HeadMousePrefs.isTrackpadMode(this)
        swTrackpadMode.setOnCheckedChangeListener { _, checked ->
            HeadMousePrefs.setTrackpadMode(this, checked)
        }

        swScrollGesture.isChecked = HeadMousePrefs.isScrollEnabled(this)
        swScrollGesture.setOnCheckedChangeListener { _, checked ->
            HeadMousePrefs.setScrollEnabled(this, checked)
        }

        swSystemActions.isChecked = HeadMousePrefs.isSystemActionsEnabled(this)
        swSystemActions.setOnCheckedChangeListener { _, checked ->
            HeadMousePrefs.setSystemActionsEnabled(this, checked)
        }

        swDwellBackup.isChecked = HeadMousePrefs.isDwellBackup(this)
        swDwellBackup.setOnCheckedChangeListener { _, checked ->
            HeadMousePrefs.setDwellBackup(this, checked)
        }

        swBackCamera.isChecked = HeadMousePrefs.isUseBackCamera(this)
        swBackCamera.setOnCheckedChangeListener { _, checked ->
            HeadMousePrefs.setUseBackCamera(this, checked)
            if (HeadMouseService.isRunning) {
                startService(
                    Intent(this, HeadMouseService::class.java)
                        .setAction(HeadMouseService.ACTION_REBIND_CAMERA)
                )
            }
        }

        swMirrorFront.isChecked = HeadMousePrefs.isMirrorFront(this)
        swMirrorFront.setOnCheckedChangeListener { _, checked ->
            HeadMousePrefs.setMirrorFront(this, checked)
        }

        swMinimizeOnStart.isChecked = HeadMousePrefs.isMinimizeOnStart(this)
        swMinimizeOnStart.setOnCheckedChangeListener { _, checked ->
            HeadMousePrefs.setMinimizeOnStart(this, checked)
        }

        btnOpenTutorial.setOnClickListener {
            startActivity(Intent(this, TutorialActivity::class.java))
        }

        btnToggle.setOnClickListener {
            if (HeadMouseService.isRunning) {
                startService(Intent(this, HeadMouseService::class.java).setAction(HeadMouseService.ACTION_STOP))
                btnToggle.postDelayed({ refreshState() }, 200)
            } else if (allPermissionsReady()) {
                if (!hasAccessibilityPerm()) {
                    tvUpdateStatus.text = "Enable Gesture Accessibility Service so pinches can click & scroll."
                }
                ContextCompat.startForegroundService(this, Intent(this, HeadMouseService::class.java))
                btnToggle.postDelayed({
                    refreshState()
                    if (HeadMousePrefs.isMinimizeOnStart(this)) {
                        moveTaskToBack(true)
                    }
                }, 220)
            } else {
                requestNextMissingPermission()
            }
        }
    }

    private fun setupPermissionButtons() {
        btnCamera.setOnClickListener {
            requestPermsLauncher.launch(arrayOf(Manifest.permission.CAMERA))
        }
        btnNotification.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                requestPermsLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            }
        }
        btnOverlay.setOnClickListener {
            val uri = Uri.parse("package:$packageName")
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, uri))
        }
        btnAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
    }

    private fun setupUpdateControls() {
        btnCheckAppUpdate.setOnClickListener {
            btnCheckAppUpdate.isEnabled = false
            tvUpdateStatus.text = "Checking for app updates…"
            UpdateManager.checkForAppUpdate(
                onResult = { info ->
                    btnCheckAppUpdate.isEnabled = true
                    if (info.isUpdateAvailable) {
                        tvUpdateStatus.text = "Update ready: v${info.versionName} (${info.versionCode})"
                        AlertDialog.Builder(this)
                            .setTitle("Update Available · v${info.versionName}")
                            .setMessage(info.releaseNotes.ifBlank { "New Hand Mouse release is ready to install." })
                            .setPositiveButton("Download & Install") { _, _ ->
                                startApkDownloadAndInstall(info.apkUrl)
                            }
                            .setNegativeButton("Later", null)
                            .show()
                    } else {
                        tvUpdateStatus.text = "Up to date (v${BuildConfig.VERSION_NAME})"
                    }
                },
                onError = { err ->
                    btnCheckAppUpdate.isEnabled = true
                    tvUpdateStatus.text = "Update check failed: $err"
                },
            )
        }
    }

    private fun startApkDownloadAndInstall(apkUrl: String) {
        if (UpdateManager.needsInstallPermission(this)) {
            tvUpdateStatus.text = "Allow Install Unknown Apps, then tap Check App Update again."
            val uri = Uri.parse("package:$packageName")
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, uri))
            return
        }
        btnCheckAppUpdate.isEnabled = false
        UpdateManager.downloadAndInstallApk(
            context = this,
            apkUrl = apkUrl,
            onProgress = { pct -> tvUpdateStatus.text = "Downloading APK: $pct%" },
            onReadyToInstall = { installIntent ->
                btnCheckAppUpdate.isEnabled = true
                tvUpdateStatus.text = "Launching Android installer…"
                startActivity(installIntent)
            },
            onError = { err ->
                btnCheckAppUpdate.isEnabled = true
                tvUpdateStatus.text = "Download failed: $err"
            },
        )
    }

    private fun hasCameraPerm(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun hasNotifPerm(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun hasOverlayPerm(): Boolean = Settings.canDrawOverlays(this)

    private fun hasAccessibilityPerm(): Boolean = HeadMouseAccessibilityService.instance != null

    private fun allPermissionsReady(): Boolean =
        hasCameraPerm() && hasOverlayPerm() && hasNotifPerm()

    private fun requestNextMissingPermission() {
        when {
            !hasCameraPerm() -> requestPermsLauncher.launch(arrayOf(Manifest.permission.CAMERA))
            !hasNotifPerm() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                requestPermsLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            !hasOverlayPerm() -> {
                val uri = Uri.parse("package:$packageName")
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, uri))
            }
        }
    }

    private fun refreshState() {
        val camOk = hasCameraPerm()
        val ovlOk = hasOverlayPerm()
        val accOk = hasAccessibilityPerm()
        val notOk = hasNotifPerm()

        btnCamera.text = if (camOk) "Camera: Ready" else "Camera: Tap to Allow"
        btnOverlay.text = if (ovlOk) "Floating Button Overlay: Ready" else "Floating Button Overlay: Tap to Allow"
        btnAccessibility.text = if (accOk) "Gesture Accessibility Service: Active" else "Gesture Accessibility Service: Enable in Settings"
        btnNotification.text = if (notOk) "Notification: Ready" else "Notification: Tap to Allow"

        val green = Color.parseColor("#22E58B")
        val white = Color.parseColor("#F4F4F5")
        btnCamera.setTextColor(if (camOk) green else white)
        btnOverlay.setTextColor(if (ovlOk) green else white)
        btnAccessibility.setTextColor(if (accOk) green else Color.parseColor("#FF9436"))
        btnNotification.setTextColor(if (notOk) green else white)

        val running = HeadMouseService.isRunning
        tvBadge.text = if (running) "RUNNING" else "OFF"
        tvBadge.setTextColor(if (running) green else Color.parseColor("#A1A1AA"))
        btnToggle.text = when {
            running -> "Stop Hand Mouse"
            allPermissionsReady() -> "Start Hand Mouse"
            else -> "Grant Permissions to Start"
        }

        tvVersionInfo.text = "App v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · MediaPipe HandLandmarker"
    }
}
