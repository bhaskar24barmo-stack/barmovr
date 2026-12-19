# BARMO VR — Native Android Mixed-Reality Shell

Native Android app (`com.barmo.vr`, Kotlin) for the **Vivo Y28 5G** (arm64-v8a) and Shinecon-style phone VR headsets. Features rear-camera passthrough, side-by-side stereoscopic OpenGL ES rendering with lens barrel-distortion correction, floating virtual windows (Apps launcher, in-app Browser, Keyboard, Workspaces, Settings, optional Screen Mirror), gyro/rotation-vector head tracking, and MediaPipe hand tracking with gaze-dwell and touch fallbacks.

Built with Kotlin, CameraX, OpenGL ES 2.0+, MediaPipe Tasks Vision (`hand_landmarker.task` bundled uncompressed), SensorManager, Room, and Android WebView. Not a website/PWA/wrapper.

## Install the APK

### Option 1: From GitHub Releases (recommended)
1. Download `barmo-vr-debug.apk` from the **Releases** page:
   https://github.com/bhaskar24barmo-stack/barmovr/releases
2. Copy to your phone and tap it to install (allow "Install unknown apps" for your browser/files app), or install via USB:
   ```bash
   adb install -r barmo-vr-debug.apk
   ```

### Option 2: Build locally
Needs JDK 17 and Android SDK (platform 35, build-tools):
```bash
./gradlew testDebugUnitTest assembleDebug
```
Output: `app/build/outputs/apk/debug/app-debug.apk` (the Gradle task `downloadHandModel` automatically fetches `hand_landmarker.task` into `app/src/main/assets/`).

### Signed release APK (optional)
Create `keystore.properties` in the project root (never commit it):
```properties
storeFile=/path/to/barmo.jks
storePassword=...
keyAlias=barmo
keyPassword=...
```
Then run `./gradlew assembleRelease`. On GitHub Actions, pushing a `v*` tag automatically builds the debug APK, attaches it to a GitHub Release, and also builds a signed release APK if `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` secrets are configured.

## Using it with the Shinecon headset
1. **Open the headset's front cover/flap** so the phone's rear camera has a clear view of the room. Both passthrough and hand tracking rely on it.
2. Start in **2D mode** first: grant Camera permission and verify you see the live room and the BARMO dock.
3. Tap **VR/2D** on the dock, place the phone horizontally (landscape) inside the headset, and adjust the lens sliders.
4. Look straight ahead and tap **Recenter** to align windows in front of you.
5. Open **Settings** to tune:
   - **Interface distance** (1–5 m) and **size** (0.6–1.6×)
   - **Eye spacing (IPD)** (50–75 mm)
   - **Lens correction** (barrel distortion factor, 0–0.50)
   - **Camera rotation** manual offset (combined automatically with CameraX transform info)
   - **Performance mode** (Standard vs Low — lower resolution/fps to reduce heat)

## Controls
- **Hand tracking (default)**: hold your hand in front of the rear camera. The cursor sits between thumb and index tip with adaptive smoothing.
  - **Pinch** = click / drag
  - **Pinch title bar** = move window around you in 3D (unless pinned)
  - **Pinch `[ ]` / `[P]`** on title bar = pin/unpin window in place
  - **Pinch bottom-right `◢` grip** = resize window
  - **Two-hand pinch spread** = push/pull window distance
  - **Open palm held ~0.9 s** = show/hide the BARMO dock
- **Gaze fallback**: when no hand is visible, look steadily at a window control for **1.5 s** to click.
- **Phone touch fallback**: tap directly on the screen (VR mode folds touch X into one eye viewport).
- **Virtual keyboard**: tap a text field first, then tap **Keys** on the dock to type.

## Apps & Browser
- **Browser window**: shortcuts for Google, YouTube (`m.youtube.com`), WhatsApp Web (desktop UA), and Instagram, plus a **Mob/Desk** user-agent toggle and **↗** to open externally. In VR mode, browser windows use a hardware-accelerated `VirtualDisplay` + `Presentation` backed by an OpenGL external OES `SurfaceTexture` (falling back to software Bitmap rendering if a ROM rejects `Presentation`).
- **Apps launcher**: lists installed launchable apps via `<queries>` (no `QUERY_ALL_PACKAGES`), with search, favorites (long-press), and recents. Third-party apps launch externally — they are not embedded inside BARMO.
- **Screen mirror (`Screen`)**: uses Android's official `MediaProjection` consent flow with a foreground service notification (`foregroundServiceType="mediaProjection"`). View-only.

## Honest limitations & sign-in notes
- **Verified locally vs pending hardware test**: compiled and unit-tested (`12/12` math tests passing in `BarmoMathTest`), with `hand_landmarker.task` (7.8 MB uncompressed) and `arm64-v8a` native libraries verified inside `app-debug.apk`. Live on-device testing on the **Vivo Y28 5G** (stereo FPS, WebView video playback inside `VirtualDisplay`, camera orientation, hand-tracking latency, and MediaProjection mirroring) has **not yet been run** in this environment because no phone or emulator was connected via `adb`.
- **Google / YouTube sign-in**: Google routinely blocks sign-in inside embedded Android `WebView`s. Signed-out YouTube browsing works; for signed-in access use the **↗** button to open in Chrome (cookies are not shared between Chrome and the in-app WebView).
- **Head tracking**: uses the rotation-vector sensor (3DoF orientation only, no positional 6DoF tracking). Devices without a rotation vector stay head-locked.
- **Single-camera passthrough**: the same rear camera feed is drawn for both eyes (no stereo camera depth).
- **Screen mirror**: view-only (Android does not permit injecting touches into other apps) and keeps the capture orientation it started in.

## Project layout
`app/src/main/java/com/barmo/vr/`:
- `camera` — CameraX rear camera controller
- `tracking` — MediaPipe `HandTracker` (2 hands, latency tracking, thermal multiplier) + `HeadTracker` (rotation vector, recenter, look yaw/pitch)
- `gestures` — `GestureEngine` (adaptive smoothing, pinch hysteresis, open palm, two-hand scale) + `InteractionController` (ray-cast, drag, resize, pin, camera-to-eye crop mapping, gaze dwell)
- `rendering` — `VrRenderer` (stereo OES passthrough, software + hardware-surface windows, FPS counter, FBO barrel distortion), `VrParams`, `GlProgram`
- `windows` — `WindowManagerVR`, `VrWindow`, `VirtualDisplayHost`, `DockContent`
- `launcher` · `browser` · `keyboard` · `workspace` (Room) · `settings` · `screen` (MediaProjection) · `data` (Room) · `core` (thermal-aware capabilities)
