# Head Mouse Android (`com.mrl.headmouse`)

Minimal system-wide Android head-mouse & ONNX blink-click controller:

- **Minimal Settings UI (`MainActivity`)**: pure `#000000` screen with permission setup (Camera, Floating Overlay, Tap Accessibility, Notifications), sensitivity slider (`1.2×–4.5×`), click mode (`Blink`, `Dwell 0.8s`, `Both`), static auto-recenter toggle (`2.8s`), tiny ONNX blink toggle (`eye_model.onnx`), and in-app **Updates & Blink Model** section.
- **Small Floating Button (`FloatingBubbleView`)**: `46dp` draggable screen overlay (`Tap` = Recenter, `Double-tap` = Pause/Resume, `Long-press` = Open Settings).
- **Persistent Notification (`HeadMouseService`)**: Foreground service notification with live status + quick `Recenter`, `Pause/Resume`, and `Stop` actions.
- **System-Wide Cursor & Clicks (`HeadMouseAccessibilityService`)**: Tracks front-camera face center + head movement (`ML Kit` + `OneEuroFilter` + pre-blink freeze lock) and runs [eye_model.onnx](app/src/main/assets/eye_model.onnx) (`eye_state` head via ONNX Runtime Android) to dispatch taps via `AccessibilityService.dispatchGesture`.

## Update Management (App & OTA Models)
1. **App APK Updates (`UpdateManager`)**:
   - Checks [update.json](update.json) + latest GitHub Release (`subhoxsaha/head-mouse-android`).
   - Downloads newer APKs to external app downloads and launches the Android `FileProvider` package installer (`REQUEST_INSTALL_PACKAGES`).
   - Bump versions and cut a GitHub Release tag with:
     ```bash
     bash release.sh 2 1.0.1 "Release notes here"
     ```
2. **Over-the-Air Blink Model Updates (`EyeBlinkClassifier`)**:
   - Reads the live ONNX registry (`https://mrl-eye-multitask.vercel.app/models/models.json`), downloads a new `.onnx` file, verifies it opens cleanly with an `eye_state` output in `OrtSession`, saves to `filesDir/models/active_eye_model.onnx`, and hot-reloads `HeadMouseService` without reinstalling the app.
   - Falls back cleanly to bundled `assets/eye_model.onnx` if offline or if no OTA model is installed.

## Build Debug / Release APK
Open this folder in Android Studio, or run from a machine/CI with Android SDK + Gradle 8.10.2:
```bash
gradle assembleDebug
```
[android-apk.yml](.github/workflows/android-apk.yml) automatically builds APKs on push and publishes GitHub Releases on `v*` tags (with optional `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASS`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASS` secrets for release signing).
