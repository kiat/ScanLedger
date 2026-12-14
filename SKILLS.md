# SKILLS.md

Step-by-step recipes for common tasks in ScanLedger. Agents and humans can follow them. Each ends with the check to run. See [AGENTS.md](AGENTS.md) for the rules these recipes must respect.

## Build the app

1. `cd` to the project root.
2. `JAVA_HOME=/path/to/jdk21 ./gradlew -q clean assembleDebug`
3. Check: it exits 0 and `app/build/outputs/apk/debug/app-debug.apk` has a fresh timestamp.

## Add a new export column

1. In `ScanStore.exportTo`, add a parameter, extend the `header` list, and add the matching value to `row` in the same position.
2. Pass the value from `MainActivity.writeExport` (read it from `SharedPreferences("settings")`).
3. Add a field in the Course dialog (`showCourse`) if it is about the class, otherwise in App settings (see next recipe).
4. Update the column table and examples in the README. Keep `Student` first.
5. Check: build, then confirm header and rows line up for the on/off cases.

## Add a Settings option

1. Class/Canvas-related: `MainActivity.showCourse` (Part 1 shared by export and Canvas, Part 2 Canvas only). Everything else: `MainActivity.showSettings`. In the right one, create the control, and add it with `title("Name", "one-line help")` under the right `heading(...)`.
2. Load it from `prefs` and save it when the dialog closes (`setOnDismissListener` in `showCourse`, `save()` in `showSettings`). Reset `autosavedAt = -1` if it affects the export.
3. Document it in the README Settings list.
4. Check: build. Every control must have a visible title.

## Change the QR format or validation

1. Edit `ScanStore.isValid`, the startup purge in `init` and the `exportTo` / `students()` row filters together, so all three agree.
2. Update the invalid-scan message in `MainActivity.handleCode` and the README "QR content and validation" text.
3. Check: reason through examples (valid, one comma, three commas, letters in the ID, blank parts) and confirm only the valid one is logged.

## Change or debug the Canvas upload

1. Edit `CanvasClient`. Keep calls off the main thread and the token out of logs.
2. Endpoints used: `GET/POST /api/v1/courses/:id/assignments` and `PUT /api/v1/courses/:id/assignments/:aid/submissions/sis_user_id:<sis>` with `submission[posted_grade]`.
3. Failure reading: `HTTP 401` = bad or expired token, `404` = wrong course ID or SIS User ID not in the course, `403` = token lacks permission.
4. Check: build, then test against a **test course** with one or two students before a real class. Do not run live uploads without the user's say-so.

## Release a new APK

1. Raise `versionCode` in `app/build.gradle.kts` (and `versionName` if shown to users).
2. Build debug for testing, or `bundleRelease` for Google Play (see the README "Release build" section; the keystore and passwords come from environment variables and are never committed).
3. Install for testing: `adb install -r app/build/outputs/apk/debug/app-debug.apk`.

## Update the docs

1. Any behavior, setting, column, file location or permission change goes into [README.md](README.md) in the same change.
2. Keep README, AGENTS.md and this file consistent with each other.
