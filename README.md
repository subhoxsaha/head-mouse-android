# Hand Mouse Android

[![Build & Release Android APK](https://github.com/subhoxsaha/head-mouse-android/actions/workflows/android-apk.yml/badge.svg)](https://github.com/subhoxsaha/head-mouse-android/actions/workflows/android-apk.yml)
[![License: CC0-1.0](https://img.shields.io/badge/License-CC0%201.0-lightgrey.svg)](LICENSE)
![Android API](https://img.shields.io/badge/Android-API%2026%E2%80%9335-22E58B.svg)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF.svg)

A minimal, system-wide Android hands-free cursor and gesture controller powered by **MediaPipe HandLandmarker** (`21` 3D hand landmarks). Built with a pure-black settings-only interface inside the app, a compact draggable floating button across all apps, a persistent control notification, and Accessibility gesture dispatch.

---

## Detailed Hand Actions

All gesture thresholds are normalized by palm/wrist scale so actions work consistently across hand sizes and camera distances:

| Hand Gesture | System Action | Notes |
| :--- | :--- | :--- |
| **☝️ Point (Index Up)** | **Move Cursor** | Smoothly tracks index finger (`lm[8]`) through `OneEuroFilter(0.75, 0.045)` + `4.5 px` deadzone |
| **🤏 Index + Thumb Pinch** | **Tap / Left Click** | `dist(4, 8)` pinch with Schmitt hysteresis (`0.29` enter / `0.41` exit) + pre-pinch rollback lock |
| **✌️ Two Fingers Up + Move** | **Smooth Scroll** | Index + Middle extended (`!ring && !pinky`), vertical motion dispatches swipe scroll strokes |
| **👌 Middle + Thumb Pinch** | **Android Back** | Triggers `GLOBAL_ACTION_BACK` (with `950 ms` cooldown) |
| **🖖 Ring + Thumb Pinch** | **Long Press** | Dispatches `620 ms` touch-and-hold stroke at cursor (context menus / drag handles) |
| **🤙 Pinky + Thumb Pinch** | **Android Home** | Triggers `GLOBAL_ACTION_HOME` (with `950 ms` cooldown) |
| **✊ Closed Fist** | **Clutch / Hold Steady** | Freezes pointer in place while resting or repositioning your hand |

> **Pre-Pinch Anti-Glitch Lock**: As soon as thumb & finger approach (`ratio < 0.43`), the pointer rolls back to the clean cursor position from 4 frames earlier and locks through `230 ms` post-action so pinching never drags the cursor off a small button.

---

## Floating Button & Notification Controls

### Floating Screen Orb (`46dp` Overlay)
| Gesture / Color | Behavior |
| :--- | :--- |
| **Green `#22E58B`** | Active pointing |
| **Amber `#FF9436`** | Pinch click / Back / Long Press / Home |
| **Cyan `#4DA3FF`** | 2-Finger scroll active |
| **Gray `#71717A`** | Fist clutch / Paused / Hand not visible |
| **Single Tap** | Recenter cursor to screen center |
| **Double Tap** | Pause / Resume camera hand tracking |
| **Long Press** | Open Settings (`MainActivity`) |
| **Drag** | Reposition anywhere on screen |

### Persistent Notification Actions
- **Tap Notification** → Open Settings
- **Recenter** / **Pause (Resume)** / **Stop** → Quick one-tap controls from the notification shade

---

## Setup & Permissions

1. Download the latest APK (`HeadMouse-latest.apk`) from [GitHub Releases](https://github.com/subhoxsaha/head-mouse-android/releases).
2. Open **Hand Mouse** and grant the 4 required permissions:
   - **Camera** (`CAMERA`): Front or rear camera hand tracking (`camera.any`).
   - **Floating Button Overlay** (`SYSTEM_ALERT_WINDOW`): Renders the `46dp` floating orb and `34dp` cursor ring over all apps.
   - **Gesture Accessibility Service** (`BIND_ACCESSIBILITY_SERVICE`): Enable **Hand Mouse Gesture Clicker** in *Settings → Accessibility*.
   - **Notification** (`POST_NOTIFICATIONS`, Android 13+): Persistent foreground camera notification controls.
3. Configure **Pointer Sensitivity** (`0.8×–3.0×`), **2-Finger Scroll**, **Pinch System Actions**, **Dwell Backup (`0.9 s`)**, or **Front/Rear Camera**, then tap **Start Hand Mouse**.

---

## Architecture

```text
head-mouse-android/
├── .github/workflows/android-apk.yml        # CI debug/release APK builder & GitHub Release publisher
├── app/
│   ├── build.gradle.kts                     # CameraX 1.4.2, MediaPipe tasks-vision 0.10.21, ABI splits
│   └── src/main/
│       ├── AndroidManifest.xml              # Foreground camera service, Accessibility, FileProvider
│       ├── assets/hand_landmarker.task      # Bundled MediaPipe 21-point 3D HandLandmarker (7.5 MB)
│       ├── java/com/mrl/headmouse/
│       │   ├── MainActivity.kt              # Pure-black settings UI, permissions & in-app updater
│       │   ├── TutorialActivity.kt          # All tutorials, commands guide & live try playground
│       │   ├── HandFeedbackView.kt          # Compact 21-point live hand skeleton feedback view
│       │   ├── HeadMouseService.kt          # CameraX RGBA loop, HandLandmarker VIDEO pipeline & overlays
│       │   ├── HandGestureEngine.kt         # Scale-invariant 7-gesture state machine + hysteresis
│       │   ├── HeadMouseAccessibilityService.kt # Tap, long press, swipe scroll, Back & Home gestures
│       │   ├── OneEuroFilter.kt             # Adaptive jitter suppression filter
│       │   ├── OverlayViews.kt              # FloatingBubbleView & CursorOverlayView
│       │   ├── UpdateManager.kt             # Update checker & FileProvider APK installer
│       │   └── HeadMousePrefs.kt            # Persistent settings
│       └── res/                             # #000000 layout, theme, icons & XML configs
├── gradle.properties                        # Single-source APP_VERSION_CODE & APP_VERSION_NAME
├── release.sh                               # Version bump & release tag helper
├── update.json                              # Remote update manifest checked by UpdateManager
└── LICENSE                                  # CC0 1.0 Universal
```

---

## Release & In-App Update Management

`UpdateManager` checks [`update.json`](update.json) and GitHub Releases (`subhoxsaha/head-mouse-android`), downloads newer APKs into external app downloads with progress feedback, and launches Android's `FileProvider` package installer (`REQUEST_INSTALL_PACKAGES`).

To release a new update:
```bash
bash release.sh 3 2.0.1 "Updated gesture sensitivity"
git add gradle.properties update.json
git commit -m "Release v2.0.1"
git tag v2.0.1 && git push origin main --tags
```

---

## License

Released into the public domain under the [CC0 1.0 Universal](LICENSE) license. Companion research & WebGPU project: [`subhoxsaha/mrl-eye-multitask`](https://github.com/subhoxsaha/mrl-eye-multitask).
