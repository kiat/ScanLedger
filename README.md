# ScanLedger

A mobile app, currently implemented for **Android only** (an iOS version for iPhone is planned), that scans QR codes with the phone camera, reads student details from each code, exports a gradebook-style CSV (one row per student), and ignores repeat scans within a configurable time window.

## Features

- **Continuous QR scanning** using CameraX and Google ML Kit (QR codes only).
- **Beep** on every newly recorded scan.
- **Scan counter**: a large number beside the status line shows how many different students have been scanned in the current session. It updates after every scan and returns to 0 when the app is restarted or after a Reset. It is only the on-screen count: the saved scans, the export and the Canvas upload still include everyone in the working log.
- **QR content and validation**: each code holds the text `Student,ID,SIS User ID`, e.g. `Alice Johnson,1234567,aj23876`. A code is accepted only if it has **exactly two commas** (three non-blank values) and the `ID` contains **digits only**. Anything else shows "Invalid QR", plays no beep and logs nothing. Student names therefore cannot contain commas.
- **Name format**: the order of the name does not matter to Canvas, which identifies students by `ID` or `SIS User ID`, not by name. Only commas matter to the app, so use `First Last` or `Last First`, not `Last, First` (recommended: `First Last`, quickest for the instructor to recognise on screen).
- **Making the QR codes**: the student list for a card generator such as [Exam-Seat-Cards-Generator](https://github.com/kiat/Exam-Seat-Cards-Generator) can come from a Canvas gradebook export (`Student`, `ID`, `SIS User ID`). See [docs/report.tex](docs/report.tex), section 2.1.
- **CSV export** with one row per student (a student rescanned after the time limit is still exported only once, with their first scan). Columns are configurable in the Course and App settings: `Student` (always first), `ID`, `SIS User ID`, then optionally `SIS Login ID`, `Section`, an assignment column and `Timestamp`.
- **Duplicate suppression**: an ID already logged within the duplicate window (default **4 hours**) is not added again; students are identified by their `ID`. The screen shows "Already scanned" and no beep plays. The check is based on the log contents, so it survives app restarts.
- **Configurable duplicate window** (hours, decimals allowed), saved across restarts.
- **Export with a file name of your choice**: the Export button opens Android's save dialog to pick the file name and location.
- **Upload to Canvas**: the **Upload to Canvas** button posts the assignment grade for every scanned student straight to your Canvas course through the Canvas REST API (CSV export still works as before). See below.
- **Autosave**: a backup CSV (same columns as the export) is written automatically after the idle time set in the App settings (default 30 seconds) and whenever the app leaves the screen (closed, backgrounded or screen off). It goes to `Downloads/ScanLedger/ScanLedger_autosave_<yyyyMMdd>.csv` on Android 10+ (no permission needed), or `Android/data/com.qrscanlogger.app/files/autosave/` on older versions. One file per day is overwritten, never duplicated. Autosave doesn't replace Export: the quit prompt still appears for scans you haven't exported. Scans themselves are saved to the working log immediately.
- **Save prompt on quit**: pressing Back with unexported scans asks whether to save first.
- **Course settings** (**Course** button): course name, assignment name and points, and the Canvas details, shared by the CSV export and the Canvas upload.
- **App settings** (gear icon, top right): SIS Login ID, timestamp, duplicate time limit, duplicate sound and autosave.
- **Reset** (hidden: long-press the status line): clears all scans and duplicate timers, behind a confirmation so it can't be hit by accident.

### Export columns

Column order, left to right:

| Column | When it appears | Value |
|--------|-----------------|-------|
| `Student` | always (first) | name from the QR code |
| `ID` | always | ID from the QR code |
| `SIS User ID` | always | SIS User ID from the QR code |
| `SIS Login ID` | option on (default) | copy of `SIS User ID` |
| `Section` | a section is entered | the same section on every row |
| *Assignment name* | an assignment name is entered | the points value on every row |
| `Timestamp` | option on (default off) | time of the student's first scan |

Default export (SIS Login ID on, everything else off):

```
Student,ID,SIS User ID,SIS Login ID
Alice Johnson,1234567,aj23876,aj23876
Bob Smith,2345678,bs41230,bs41230
```

With Section `001`, assignment `Attendance Jan 11`, points `1` and timestamp on:

```
Student,ID,SIS User ID,SIS Login ID,Section,Attendance Jan 11,Timestamp
Alice Johnson,1234567,aj23876,aj23876,001,1,2026-12-11 17:30:05
Bob Smith,2345678,bs41230,bs41230,001,1,2026-12-11 17:31:42
```

The internal working log (`scans.csv`) has an extra leading `timestamp` column (phone local time, `yyyy-MM-dd HH:mm:ss`) used for duplicate detection. On startup, any older logged rows with a blank or non-numeric ID or a blank SIS User ID are removed. Fields containing commas, quotes or newlines are quoted per standard CSV rules.

A longer write-up (purpose, anti-fraud design, technical overview, Canvas workflow, limitations, future work) is in [docs/report.tex](docs/report.tex).

## Using the app

1. Open **ScanLedger** and grant the camera permission.
2. Point the camera at a QR code in the camera preview (about the top 40% of the flexible screen area; the scan list below it takes about 60%). A beep and "Saved: <code text>" confirm it was logged; an invalid code shows "Invalid QR" instead. The latest 50 scans are listed on screen.
3. Scanning the same code again within the duplicate window shows "Already scanned" and does nothing.
4. Tap **Export CSV**. Enter a file name and location in the system dialog (default `scans_<date>_<time>.csv`).
5. Press **Back** to quit. If there are scans you haven't exported since the last export, you are asked:
   - **Save**: choose a file name, save, then quit.
   - **Quit without saving**: quit immediately.
   - **Cancel**: stay in the app.

   If saving fails or you cancel the name dialog, the app stays open. Swiping the app away from recent apps does not show this prompt.

### Course settings and App settings

There are two separate dialogs in the header at the top of the main screen. Each one saves automatically when it closes (tap **Done**, press Back, or tap outside) and is restored the next time the app opens. Every setting has a bold title with a one-line explanation.

#### Course (the **Course** button)

Everything about your class, used by **both** the CSV export and the Canvas upload. It has two parts:

**Part 1: Course (CSV export and Canvas upload)**
- **Course name**: e.g. `C S329E(55179)`. Exports gain a `Section` column with this value on every row. Blank = no column.
- **Assignment name**: e.g. `Attendance Jan 11`. Adds a column headed by this name to the CSV, and is the Canvas assignment that receives the grades.
- **Assignment points**: e.g. `1`. The value placed in the assignment column for every student, and the points posted to Canvas.

**Part 2: Canvas upload only**
- **Canvas URL**: your school's Canvas address, e.g. `https://school.instructure.com`.
- **Canvas Course ID**: the number in your course URL (`.../courses/1234567`).
- **Access token**: in Canvas go to Account → Settings → *New Access Token*. Stored only on this phone; anyone with it can edit your grades.

#### App settings (the gear icon)

**Extra export columns**
- **SIS Login ID** (on by default): adds a `SIS Login ID` column that repeats `SIS User ID`.
- **Timestamp** (off by default): adds a last `Timestamp` column with each student's first scan time.

**Scanning**
- **Duplicate time limit (hours)** (boxed field, default 4): a student scanned again within this time is ignored. Decimals allowed (e.g. `0.5`). Applies immediately, including to scans already in the file.
- **Duplicate sound** (off by default): plays an error tone when an already-scanned code is scanned again.

**Autosave**
- **Autosave after no activity (seconds)** (default `30`): saves a backup CSV this many seconds after the last scan. `0` = no idle autosave; the app still autosaves whenever it leaves the screen.

Settings are read at export time, so they affect the next export, including scans already made.

### Hidden options and reset

**Long-press the status line** (the bold text under the camera preview) to open the hidden options dialog. It holds **Reset (clear scans & timers)**: after a further confirmation it deletes all recorded scans (leaving only the CSV header), clears the on-screen list and restarts every duplicate timer. It is hidden so it can't be hit by accident. **Export first if you need the data.**

## Where the working CSV is stored

The app keeps its working log in its private external storage:

```
/sdcard/Android/data/com.qrscanlogger.app/files/scans.csv
```

No storage permission is needed. This folder is deleted when the app is uninstalled, so use Export to keep a copy. The exported file is a copy; the working log keeps growing until you use Reset.

## Upload to Canvas

Besides the CSV export, the app can send attendance straight to the Canvas gradebook.

**How it works**: fill in the **Course** settings once, scan students, then tap **Upload to Canvas**.
1. **Course settings**: Part 1 (assignment name and points) and Part 2 (Canvas URL, Canvas Course ID, access token) in the **Course** dialog. If anything is missing when you tap **Upload to Canvas**, the app lists what is missing and offers to open the Course dialog.
2. **Confirm**: a summary shows the URL, course ID, assignment, points, the last 4 characters of the token and how many students will be graded. Tap **Upload** if correct, **No, edit** to open the Course settings, or **Cancel**.
3. **Upload** runs, with progress on screen, then a result summary.

- The app looks for an assignment with that exact name in the course (case-insensitive). If none exists it creates one (points possible = your points, published, no submission type).
- Each unique scanned student is graded with the points value, identified by their **SIS User ID** (`sis_user_id:<value>`). Existing grades for those students on that assignment are overwritten.
- A summary shows how many were graded and lists any students Canvas could not find or update (e.g. SIS User ID not in the course). Students who weren't scanned are not touched, so absent students get no grade rather than 0.
- Needs an internet connection. A different assignment name each class day creates a separate attendance assignment.

**Security**: the token is stored unencrypted in the app's private storage and anyone holding it can change grades in your Canvas account. App backup is turned off so the token isn't copied to cloud backups. Use a token with a short expiry, and delete it in Canvas if the phone is lost.

## Autosave

The working log above is updated on every scan, so scans survive the app closing. Autosave additionally writes a ready-to-use export CSV you can find in your files app:

- **When**: after the idle time set in the App settings (default 30 seconds) following the last scan, and whenever the app leaves the screen (closed, switched away from, or screen off). It skips saving if nothing changed since the last autosave; changing Settings or using Reset allows a fresh one.
- **Where**: `Downloads/ScanLedger/ScanLedger_autosave_<yyyyMMdd>.csv` on Android 10+ (no permission needed). On Android 7-9 it is `Android/data/com.qrscanlogger.app/files/autosave/ScanLedger_autosave_<yyyyMMdd>.csv`.
- **What**: the same columns and one-row-per-student rule as a normal export, using your current Course and App settings.
- **One file per day**: it is overwritten, not duplicated. Reset does not delete autosave files.
- **Not an export**: autosave does not clear the "unexported scans" state, so the quit prompt still appears. Use **Export** to save under a file name of your choice.

## Project layout

| File | Purpose |
|------|---------|
| `app/src/main/java/com/qrscanlogger/app/MainActivity.kt` | Camera preview, QR detection, beep, UI, export, quit prompt, autosave, Course and App settings dialogs, hidden reset |
| `app/src/main/java/com/qrscanlogger/app/ScanStore.kt` | QR validation, CSV reading/writing, duplicate window rule, export columns, reset |
| `app/src/main/java/com/qrscanlogger/app/CanvasClient.kt` | Canvas REST API calls (find/create assignment, post grades) |
| `app/src/main/res/layout/activity_main.xml` | Screen layout (header with Course button and settings gear, camera preview, scan list, export and Canvas buttons) |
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

- Export columns and duplicate window: set at runtime via the Course and App settings dialogs (default is `ScanStore.DEFAULT_WINDOW_MS`, 4 hours).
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
