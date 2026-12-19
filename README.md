# BARMO VR — native Android (Kotlin) mixed-reality shell

Native Android app for the Vivo Y28 5G + Shinecon-style phone headset. Camera passthrough, floating
windows (apps launcher, browser, keyboard, workspaces, settings), hand-tracking cursor with pinch click,
and an OpenGL ES stereo mode that draws a left-eye and right-eye image for the headset lenses.

This is a real native project (Kotlin, CameraX, MediaPipe, OpenGL ES, Room, WebView). Not a website/PWA.

## Get the APK (pick one)

### A. Android Studio (about 10 minutes)
1. Install Android Studio (Ladybug 2024.2 or newer).
2. File > Open > this folder. Let Gradle sync (it downloads everything, including the MediaPipe hand model).
3. Build > Build APK(s). Output: `app/build/outputs/apk/debug/app-debug.apk`.
4. Install: copy to the phone and tap it, or `adb install -r app-debug.apk`.

### B. GitHub (no install needed)
1. Create a new GitHub repository and upload everything in this folder (keep `.github/`).
2. Open the repo > Actions > "Build APK" > Run workflow.
3. When it finishes, download `barmo-vr-debug-apk` from the run page. It contains `app-debug.apk`.

### Command line
`./gradlew assembleDebug` (needs JDK 17 and the Android SDK; `gradlew` is included).

### Release APK
Create `keystore.properties` in the project root:

    storeFile=/path/to/barmo.jks
    storePassword=...
    keyAlias=barmo
    keyPassword=...

Then `./gradlew assembleRelease` -> `app/build/outputs/apk/release/app-release.apk`.
Without that file the release APK is unsigned and cannot be installed.

## Using it with the headset
1. Open the headset's front cover/flap so the phone's rear camera can see out. Passthrough and hand
   tracking use that camera.
2. Start in 2D mode on the phone first: allow camera, confirm you see the camera and the BARMO dock.
3. Tap "VR/2D" on the dock, put the phone in the headset (landscape), and wear it. Each eye now shows its
   own image.
4. Adjust in Settings: Eye spacing (IPD), Lens correction (straightens edge stretching from plastic
   lenses), Interface distance/size, Camera rotation (cycle if the camera image is sideways/upside down).
5. Look straight ahead and press Recenter.

Controls
- Hand: put your hand in front of the camera. The cursor sits between thumb and index finger.
  Pinch = click/drag. Pinch a window's title bar to move it around you. Hold an open palm ~1s to show or
  hide the dock.
- No hand / no model: look at a button for 1.5 s (gaze click), or use phone touch.
- Keyboard: tap a text field, then type on the BARMO keyboard window.

YouTube / WhatsApp / Instagram
- Browser window: YouTube, WhatsApp Web, Instagram and Google shortcuts run inside BARMO, so you can
  place them around you and they render in both eyes.
- Apps window: launches the real YouTube/WhatsApp/Instagram/Chrome apps. They are separate Android apps
  and are NOT embedded in BARMO. Use "Screen" on the dock (Android's screen-capture consent) to mirror the
  phone screen into a view-only window.

## Honest limitations
- Never compiled or run by the author (no Android SDK in the authoring environment). It was syntax-checked
  only. Expect a few small compile fixes on first build; paste the errors and they are quick to fix.
- Hand tracking needs `hand_landmarker.task`. Gradle downloads it; if offline, copy it to
  `app/src/main/assets/`. Without it the app works with touch and gaze.
- Hand cursor position maps camera-image position to the eye view without per-device calibration.
- Browser windows are drawn into textures at about 15 fps (8 fps in Low mode). Some pages/videos may
  render blank or choppy there (DRM video especially). Use the ↗ button to open in the real browser.
- Screen mirror is view-only (Android does not allow injecting touches into other apps) and keeps the
  orientation it started in.
- Head tracking uses the phone's rotation-vector sensor (no positional tracking). Without it the view is
  head-locked.
- Stereo uses one camera for both eyes (no depth).
- Release build is not minified by default (set isMinifyEnabled in app/build.gradle.kts if wanted).

## Project layout
`app/src/main/java/com/barmo/vr/`: `camera` CameraX · `tracking` MediaPipe hands + head sensors ·
`gestures` pinch/palm + ray-cast pointer · `rendering` OpenGL ES stereo + lens correction ·
`windows` window manager/dock · `launcher` · `browser` · `keyboard` · `workspace` (Room) ·
`settings` · `screen` (MediaProjection) · `data` (Room) · `core`.
