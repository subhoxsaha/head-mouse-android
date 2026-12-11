# Hand Mouse Android

[![Build & Release Android APK](https://github.com/subhoxsaha/head-mouse-android/actions/workflows/android-apk.yml/badge.svg)](https://github.com/subhoxsaha/head-mouse-android/actions/workflows/android-apk.yml)
[![License: CC0-1.0](https://img.shields.io/badge/License-CC0%201.0-lightgrey.svg)](LICENSE)
![Android API](https://img.shields.io/badge/Android-API%2026%E2%80%9335-22E58B.svg)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF.svg)

A minimal, system-wide Android hands-free cursor and gesture controller powered by **MediaPipe HandLandmarker** (`21` 3D hand landmarks). Built with a pure-black settings-only home screen, an interactive in-app **Tutorials & Live Try Pad**, a compact draggable floating button across all apps, and a persistent control notification.

---

## Core Fingertip & Hand Actions (`v2.3.0`)

All gesture thresholds are normalized by palm/wrist scale so actions adapt cleanly across hand sizes and camera distances:

| Action | Hand Gesture | Notes & Visual State |
| :--- | :--- | :--- |
| **Move / Point** | **☝️ Index finger up** | Tracks `lm[8]`/`lm[6]`/`lm[5]` via dual-stage `OneEuroFilter` + adaptive deadzone; supports **Direct Pointing** or **Trackpad Relative Mode** (**Green `#22E58B`**) |
| **Hover (Dwell)** | **⏱️ Hold cursor still `0.9 s`** | Optional dwell-click backup in Settings fills the cursor ring cleanly |
| **Click / Tap** | **🤏 Quick Index + Thumb pinch** (`< 0.35s`) | Uses 4-frame pre-pinch rollback lock so fingers closing never yanks the cursor (**Amber `#FF9436`**) |
| **Double-Click** | **🤏🤏 Two quick Index pinches** (`< 0.45s`) | Dispatches two aligned taps cleanly at the locked coordinate |
| **Long Press** | **🤏⏱️ Hold Index pinch still** (`>= 0.54s`) | Fires a `620 ms` touch-and-hold stroke at the cursor |
| **Drag & Drop** | **🤏➡️ Pinch, Move `> 28 px`, Release** | Smoothly drags from pinch-start to release point (**Purple `#C084FC`**) |
| **Right-Click / Back** | **👌 Middle + Thumb pinch** | Triggers Android `GLOBAL_ACTION_BACK` |
| **Scroll** | **✌️ Two fingers up (`Index + Middle`) + Move** | Vertical motion dispatches smooth swipe scrolls (**Cyan `#4DA3FF`**) |
| **Swipe Left / Right** | **👋 Open 4-finger wave left or right** | Rapid horizontal palm wave flips photos, carousels, and pages |
| **Screenshot** | **🖖 Ring + Thumb pinch** | Triggers `GLOBAL_ACTION_TAKE_SCREENSHOT` (Android 9+) |
| **Home** | **🤙 Pinky + Thumb pinch** | Triggers `GLOBAL_ACTION_HOME` |
| **Clutch / Media Play-Pause** | **✊ Closed Fist** | Short hold freezes cursor (**Gray `#71717A`**); hold `1.05 s` dispatches `KEYCODE_MEDIA_PLAY_PAUSE` |

---

## In-App Tutorials, Floating Button & Notification Controls

- **Tutorials & Live Try Pad (`TutorialActivity`)**: Opened directly from `MainActivity` (**Tutorials & Live Try Pad**), featuring a compact `168dp` live camera feed + multi-colored 21-point hand skeleton (`Thumb: Amber`, `Index: Green`, `Middle: Cyan`, `Ring: Purple`, `Pinky: Rose`) with pinch proximity ring, auto-highlighting gesture tutorial cards, practice checklist (`Move ✓`, `Tap ✓`, `Drag ✓`, `Scroll ✓`, `Swipe ✓`, `Fist ✓`), and interactive **Tap / Double-Tap**, **Long-Press**, **Drag & Swipe**, and **Scroll** test windows.
- **Floating Orb (`46dp` Screen Overlay)**: Single-tap = Recenter · Double-tap = Pause/Resume · Long-press = Open Settings · Drag = Move anywhere.
- **Persistent Notification**: Live detected gesture label plus quick **Recenter**, **Pause/Resume**, and **Stop** actions.

---

## Setup & Permissions

1. Download `HeadMouse-latest.apk` from [GitHub Releases](https://github.com/subhoxsaha/head-mouse-android/releases).
2. Open **Hand Mouse** and grant the 4 permissions:
   - **Camera** (`CAMERA`) — Front or rear camera tracking (`camera.any`).
   - **Floating Button Overlay** (`SYSTEM_ALERT_WINDOW`) — Draws floating orb and pointer across all apps.
   - **Gesture Accessibility Service** (`BIND_ACCESSIBILITY_SERVICE`) — Enable **Hand Mouse Gesture Clicker** in *Settings → Accessibility* (`canPerformGestures`, `canTakeScreenshot`).
   - **Notification** (`POST_NOTIFICATIONS`, Android 13+) — Persistent foreground service controls.
3. Configure sensitivity (`0.8×–3.0×`), scroll/system toggles, or camera facing, then tap **Start Hand Mouse**.

---

## Release & In-App Update Management

`UpdateManager` checks [`update.json`](update.json) and GitHub Releases (`subhoxsaha/head-mouse-android`), downloads newer APKs into external app downloads with live progress, and launches Android's `FileProvider` package installer (`REQUEST_INSTALL_PACKAGES`).

```bash
bash release.sh 5 2.2.1 "Release notes"
git add gradle.properties update.json
git commit -m "Release v2.2.1"
git tag v2.2.1 && git push origin main --tags
```

---

## License

Released into the public domain under the [CC0 1.0 Universal](LICENSE) license. Companion research & WebGPU app: [`subhoxsaha/mrl-eye-multitask`](https://github.com/subhoxsaha/mrl-eye-multitask).
