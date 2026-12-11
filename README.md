# Head Mouse Android

[![Build & Release Android APK](https://github.com/subhoxsaha/head-mouse-android/actions/workflows/android-apk.yml/badge.svg)](https://github.com/subhoxsaha/head-mouse-android/actions/workflows/android-apk.yml)
[![License: CC0-1.0](https://img.shields.io/badge/License-CC0%201.0-lightgrey.svg)](LICENSE)
![Android API](https://img.shields.io/badge/Android-API%2026%E2%80%9335-22E58B.svg)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF.svg)

A minimal, system-wide Android hands-free cursor and click controller powered by **front-camera face/head tracking** and the **MRL Eye Multi-Task (`eye_model.onnx`)** blink classifier. Designed with zero camera clutter inside the app: a settings-only pure-black interface, a compact draggable floating button over all apps, a persistent notification with quick controls, and built-in app + OTA model update support.

---

## Key Features

- **System-Wide Cursor & Tap Dispatch**: Uses `AccessibilityService.dispatchGesture` to move a lightweight ring cursor across any Android app and click targets on blink or dwell.
- **Face-Center & Head-Pose Pointer**: Tracks nose-tip / nasal-bridge displacement and scale-invariant yaw/pitch ratios via bundled offline ML Kit Face Detection (`16.1.7`), smoothed with `OneEuroFilter(0.65, 0.035)` and a `4.0 px` deadzone.
- **Tiny ONNX Blink Detector (`eye_model.onnx`)**: Crops `96×96` RGB grayscale `[2, 3, 96, 96]` eye ROIs and evaluates the `eye_state` classification head on-device using ONNX Runtime Android (`1.22.0`), with automatic ML Kit open-probability fallback if disabled.
- **Pre/Post-Blink Anti-Glitch Lock**: Records clean pre-blink cursor positions (`4`-frame ring buffer), freezes on early eyelid closure (`closedConf >= 0.28`), applies Schmitt hysteresis (`0.62` enter / `0.34` exit), and holds steady for `240–280 ms` after reopening so eyelid motion never yanks the cursor off a button.
- **Static Auto-Recenter (`2.8 s`)**: Smoothly glides the neutral center (`0.085` lerp) to your resting posture when the head remains still for `2.8 seconds` (pausing cleanly during blinks).
- **Minimal Settings UI (`MainActivity`)**: Pure `#000000` dark layout exposing only permission switches, sensitivity slider (`1.2×–4.5×`), click trigger (`Blink`, `Dwell 0.8s`, `Both`), toggles, and update controls.
- **Built-In App & OTA ONNX Updates**: Checks GitHub Releases / `update.json` for APK updates and downloads/validates newer `.onnx` blink checkpoints over-the-air without reinstalling the APK.

---

## Controls Quick Reference

### Floating Screen Button (`46dp` Overlay)
| Gesture | Action |
| :--- | :--- |
| **Single Tap** | Recenter cursor to current head posture |
| **Double Tap** | Pause / Resume cursor tracking & camera analysis |
| **Long Press** | Open Head Mouse Settings (`MainActivity`) |
| **Drag** | Move floating button anywhere along screen edges |

### Persistent Notification Actions
| Action | Behavior |
| :--- | :--- |
| **Tap Notification** | Opens Settings (`MainActivity`) |
| **Recenter** | Resets neutral head anchor to screen center |
| **Pause / Resume** | Toggles camera analysis & floating cursor |
| **Stop** | Stops foreground camera service and removes overlays |

---

## Setup & Required Permissions

1. Install the latest APK from [GitHub Releases](https://github.com/subhoxsaha/head-mouse-android/releases) (or build from source).
2. Open **Head Mouse** and grant the 4 permissions shown in the **Permissions** card:
   - **Camera** (`CAMERA`): Front-camera face & eye tracking.
   - **Floating Button Overlay** (`SYSTEM_ALERT_WINDOW`): Draws the `46dp` bubble and `34dp` cursor ring over other apps.
   - **Tap Accessibility Service** (`BIND_ACCESSIBILITY_SERVICE`): Enables **Head Mouse Clicker** in *Settings → Accessibility* to dispatch system-wide taps.
   - **Notification** (`POST_NOTIFICATIONS`, Android 13+): Shows the foreground service controls.
3. Tap **Start Floating Mouse**. With *Minimize app on Start* enabled, the app steps back immediately leaving only the small floating button, cursor ring, and notification controls.

---

## Project Structure

```text
head-mouse-android/
├── .github/workflows/
│   └── android-apk.yml                # CI debug/release APK build & GitHub Release publisher
├── app/
│   ├── build.gradle.kts               # SDK 26–35, version properties, BuildConfig URLs, optional signing
│   └── src/main/
│       ├── AndroidManifest.xml        # Foreground camera service, Accessibility, FileProvider
│       ├── assets/
│       │   ├── eye_model.onnx         # Bundled MobileNetV3-Small multi-task ONNX (3.6 MB)
│       │   └── label_maps.json        # Output index mapping (eye_state closed=0, open=1)
│       ├── java/com/mrl/headmouse/
│       │   ├── MainActivity.kt        # Minimal Settings-only UI & permission setup
│       │   ├── HeadMouseService.kt    # Foreground camera loop, overlays, tracking, notification
│       │   ├── HeadMouseAccessibilityService.kt # Gesture tap dispatcher
│       │   ├── EyeBlinkClassifier.kt  # ONNX Runtime Android inference (OTA or bundled)
│       │   ├── OneEuroFilter.kt       # Adaptive low-jitter cursor filter
│       │   ├── OverlayViews.kt        # FloatingBubbleView & CursorOverlayView
│       │   ├── UpdateManager.kt       # APK release checker/installer & OTA ONNX model updater
│       │   └── HeadMousePrefs.kt      # SharedPreferences persistence & OTA model path
│       └── res/                       # AMOLED #000000 layout, theme, FileProvider & service XML
├── gradle/wrapper/
│   └── gradle-wrapper.properties      # Gradle 8.10.2
├── gradle.properties                  # Single-source APP_VERSION_CODE & APP_VERSION_NAME
├── release.sh                         # Version bump & release helper script
├── update.json                        # Remote app update manifest
└── LICENSE                            # CC0 1.0 Universal
```

---

## Update & Release Management

### 1. App APK Releases
`UpdateManager` checks [`update.json`](update.json) and the GitHub Releases API (`subhoxsaha/head-mouse-android`), downloads newer APKs to external app downloads, and launches Android's `FileProvider` package installer (`REQUEST_INSTALL_PACKAGES`).

To publish a new version cleanly:
```bash
bash release.sh 2 1.0.1 "Improved blink lock and sensitivity range"
git add gradle.properties update.json
git commit -m "Release v1.0.1"
git tag v1.0.1 && git push origin main --tags
```
Pushing any `v*` tag triggers [`.github/workflows/android-apk.yml`](.github/workflows/android-apk.yml), which builds `HeadMouse-latest.apk` and `HeadMouse-debug.apk` and attaches them alongside `update.json` to a GitHub Release.

*(Optional)* Configure these repository secrets to sign release APKs automatically in CI:
- `ANDROID_KEYSTORE_BASE64` — base64-encoded `.jks` keystore
- `ANDROID_KEYSTORE_PASS` — keystore password
- `ANDROID_KEY_ALIAS` — key alias
- `ANDROID_KEY_PASS` — key password

### 2. Over-The-Air (OTA) ONNX Model Updates
Inside Settings → **Updates & Blink Model**, **Update ONNX Model** fetches the model catalog from `https://mrl-eye-multitask.vercel.app/models/models.json` (served by the companion [mrl-eye-multitask](https://github.com/subhoxsaha/mrl-eye-multitask) project). Before activating any downloaded model, `UpdateManager` verifies `OrtSession` initialization and `eye_state` output presence, promotes it atomically to `filesDir/models/active_eye_model.onnx`, and hot-reloads `HeadMouseService` via `ACTION_RELOAD_MODEL`.

---

## Building from Source

Open the repository root directly in **Android Studio** (AGP `8.7.3`, Kotlin `2.0.21`, JDK `17`, Android SDK `35`), or build via CLI with Gradle `8.10.2`:

```bash
gradle assembleDebug
```

Output APK: `app/build/outputs/apk/debug/app-debug.apk`.

---

## Companion Project & License

- **Training, Benchmarks & WebGPU App**: [`subhoxsaha/mrl-eye-multitask`](https://github.com/subhoxsaha/mrl-eye-multitask)
- **License**: Released into the public domain under the [CC0 1.0 Universal](LICENSE) license.
