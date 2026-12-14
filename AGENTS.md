# AGENTS.md

Guidance for AI coding agents working on ScanLedger. Humans: see [README.md](README.md).

## What this project is

An Android app (Kotlin, single activity) that scans student QR codes, logs attendance, exports a Canvas-style gradebook CSV, and can upload grades to Canvas via its REST API. The QR text format is `Student,ID,SIS User ID`.

## Layout

| Path | Role |
|------|------|
| `app/src/main/java/com/qrscanlogger/app/MainActivity.kt` | UI, camera/ML Kit scanning, export, autosave, Course dialog, App settings dialog, Canvas upload confirmation, quit prompt |
| `app/src/main/java/com/qrscanlogger/app/ScanStore.kt` | QR validation, working-log CSV, duplicate window, export columns, reset |
| `app/src/main/java/com/qrscanlogger/app/CanvasClient.kt` | Canvas REST calls (find/create assignment, post grades) |
| `app/src/main/res/layout/activity_main.xml` | Main screen layout |
| `app/src/main/AndroidManifest.xml` | Permissions (camera, internet), backup disabled |

Package and application ID stay `com.qrscanlogger.app`. Never change it.

## Build and run

```sh
JAVA_HOME=/path/to/jdk21 ./gradlew assembleDebug        # APK: app/build/outputs/apk/debug/app-debug.apk
JAVA_HOME=/path/to/jdk21 ./gradlew clean assembleDebug  # clean build
```

- Use JDK 17 to 21. JDK 25 breaks the Kotlin plugin.
- `local.properties` (git-ignored) must point `sdk.dir` at the Android SDK.
- There are no unit tests yet. Verify changes by compiling, and say so plainly if you could not run the app on a device.

## Rules that must keep holding

1. **QR validation** (`ScanStore.isValid`): exactly two commas, non-blank name and SIS User ID, ID digits only. Rejected scans are never logged and never beep.
2. **Student identity is the `ID`**. Duplicate-window checks, export dedupe and `students()` all key on it. Do not key on name.
3. **Working log vs export**: the working log (`scans.csv`, private storage) is `timestamp,Student,ID,SIS User ID`. The export is built by `ScanStore.exportTo` and always has `Student` as its first column, one row per student (first scan kept). Never ship the raw working log as an export.
4. **Export column order**: Student, ID, SIS User ID, [SIS Login ID], [Section], [assignment name], [Timestamp].
5. **Startup cleanup** drops invalid rows from older versions. Keep it when changing the log format, and migrate older headers rather than discarding data.
6. **Settings** live in `SharedPreferences("settings")` and are split in two dialogs: **Course** (course name = `section` pref, assignment, points, plus Canvas URL/course ID/token as Part 2) used by both export and Canvas upload, and **App settings** (extra columns, duplicate window/sound, autosave). Every setting in a dialog needs a bold title plus a one-line explanation, and is documented in the README.
7. **Autosave** must not clear the `unsaved` flag. Only the user's own Export does.
8. **Canvas**: its settings live in the Course dialog (Part 2), not a separate entry dialog, and the user must confirm a summary before anything is sent. Network calls run off the main thread. Students are addressed as `sis_user_id:<value>`. The access token is stored only in private prefs and must never be logged, put in URLs, or committed. Keep `allowBackup="false"`.

## Working conventions

- Keep changes small and focused. Match the surrounding Kotlin style (no new dependencies without a reason).
- Update [README.md](README.md) in the same change whenever behavior, settings, columns or file locations change.
- Do not commit unless asked. Never commit `local.properties`, keystores or tokens.
- Treat the `.DS_Store` file as noise.
