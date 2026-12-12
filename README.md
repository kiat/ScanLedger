# ScanLedger

An Android app that scans QR codes with the phone camera, logs each one to a CSV file with a timestamp, and ignores repeat scans within a configurable time window.

## Features

- **Continuous QR scanning** using CameraX and Google ML Kit (QR codes only).
- **Beep** on every newly recorded scan.
- **CSV log** with one row per scan: `timestamp,id`.
- **Duplicate suppression**: an ID already logged within the duplicate window (default **4 hours**) is not added again. The screen shows "Already scanned" and no beep plays. The check is based on the CSV contents, so it survives app restarts.
- **Configurable duplicate window** (hours, decimals allowed), saved across restarts.
- **Export with a file name of your choice**: the Export button opens Android's save dialog to pick the file name and location.
- **Save prompt on quit**: pressing Back with unexported scans asks whether to save first.
- **Hidden reset**: clears all scans and duplicate timers, tucked away so it can't be hit by accident.

Example output:

```
timestamp,id
2026-12-11 17:30:05,ABC123
2026-12-11 17:31:42,"value, with comma"
```

Timestamps use the phone's local time (`yyyy-MM-dd HH:mm:ss`). IDs containing commas, quotes or newlines are quoted per standard CSV rules.

## Using the app

1. Open **ScanLedger** and grant the camera permission.
2. Point the camera at a QR code. A beep and "Saved: <id>" confirm it was logged. The latest 50 scans are listed on screen.
3. Scanning the same code again within the duplicate window shows "Already scanned" and does nothing.
4. Tap **Export CSV (choose file name)**. Enter a file name and location in the system dialog (default `scans_<date>_<time>.csv`).
5. Press **Back** to quit. If there are scans you haven't exported since the last export, you are asked:
   - **Save**: choose a file name, save, then quit.
   - **Quit without saving**: quit immediately.
   - **Cancel**: stay in the app.

   If saving fails or you cancel the name dialog, the app stays open. Swiping the app away from recent apps does not show this prompt.

### Hidden settings and reset

**Long-press the status line** (the bold text under the camera preview) to open the settings dialog:

- **Duplicate window (hours)**: enter a number greater than 0 (e.g. `8`, `0.5`) and tap **Apply**. Default is 4. It applies immediately to all scans, including ones already in the file.
- **Reset (clear scans & timers)**: after a confirmation, deletes all recorded scans (leaving only the CSV header), clears the on-screen list and restarts every duplicate timer. **Export first if you need the data.**

## Where the working CSV is stored

The app keeps its working log in its private external storage:

```
/sdcard/Android/data/com.qrscanlogger.app/files/scans.csv
```

No storage permission is needed. This folder is deleted when the app is uninstalled, so use Export to keep a copy. The exported file is a copy; the working log keeps growing until you use Reset.

## Project layout

| File | Purpose |
|------|---------|
| `app/src/main/java/com/qrscanlogger/app/MainActivity.kt` | Camera preview, QR detection, beep, UI, export, quit prompt, settings/reset dialogs |
| `app/src/main/java/com/qrscanlogger/app/ScanStore.kt` | CSV reading/writing, duplicate window rule, reset |
| `app/src/main/res/layout/activity_main.xml` | Screen layout |
| `app/src/main/AndroidManifest.xml` | Camera permission and activity |

The Kotlin package and application ID remain `com.qrscanlogger.app` (changing the ID would make Android treat it as a different app).

## Requirements

- Android phone running Android 7.0 (API 24) or newer, with a camera.
- To build: JDK 17–21 (**not** 25, the Kotlin plugin used here can't parse it) and the Android SDK with platform 34 and build-tools 34.0.0. Android Studio provides the SDK, or install the command-line tools.

## Build

### Option A: Android Studio

1. Open this folder in Android Studio and let Gradle sync.
2. Make sure Gradle uses JDK 17 or 21 (Settings → Build, Execution, Deployment → Build Tools → Gradle → Gradle JDK).
3. Choose **Build → Build Bundle(s) / APK(s) → Build APK(s)**.

### Option B: Command line

Create `local.properties` in the project root pointing to your SDK (Android Studio does this automatically; the file is git-ignored):

```
sdk.dir=/path/to/Android/sdk
```

Then build:

```sh
JAVA_HOME=/path/to/jdk21 ./gradlew assembleDebug
```

On macOS with Homebrew, for example:

```sh
brew install --cask android-commandlinetools
sdkmanager --licenses
sdkmanager "platforms;android-34" "build-tools;34.0.0" "platform-tools"
echo "sdk.dir=/opt/homebrew/share/android-commandlinetools" > local.properties
JAVA_HOME=/opt/homebrew/opt/openjdk@21 ./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Install and run

Use a physical phone (emulator cameras are poor for QR codes).

1. Enable **Developer options** and **USB debugging**, connect by USB and accept the prompt.
2. Install:
   ```sh
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
   Or press **Run** in Android Studio, or copy the APK to the phone and open it (allow installs from unknown sources).

## Configuration

- Duplicate window: set at runtime via the hidden settings dialog (default is `ScanStore.DEFAULT_WINDOW_MS`, 4 hours).
- Beep sound/duration: the `tone.startTone(...)` call in `MainActivity.handleCode`.

## Tech

Kotlin, CameraX 1.3.4, ML Kit Barcode Scanning 17.3.0, AppCompat 1.7.0, Android Gradle Plugin 8.5.2, Gradle 8.7, compileSdk/targetSdk 34, minSdk 24.

## Release build (Google Play)

1. Create an upload key once (back it up, never commit it):
   ```sh
   keytool -genkeypair -v -keystore upload.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
   ```
2. Build a signed Android App Bundle:
   ```sh
   export KEYSTORE_PATH=$PWD/upload.jks KEYSTORE_PASSWORD=... KEY_ALIAS=upload KEY_PASSWORD=...
   JAVA_HOME=/path/to/jdk21 ./gradlew bundleRelease
   ```
   Output: `app/build/outputs/bundle/release/app-release.aab`. Without `KEYSTORE_PASSWORD` the bundle is built unsigned.
3. Raise `versionCode` in `app/build.gradle.kts` for every upload.
