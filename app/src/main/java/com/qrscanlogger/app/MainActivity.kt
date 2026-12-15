package com.qrscanlogger.app

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.text.InputType
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private lateinit var store: ScanStore
    private lateinit var status: TextView
    private lateinit var count: TextView
    private lateinit var log: TextView
    private val executor = Executors.newSingleThreadExecutor()
    private val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 100)
    private val scanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
    )
    private val recent = ArrayDeque<String>()
    // Students (by ID) scanned since the app was opened or last reset; drives the on-screen counter.
    private val sessionIds = HashSet<String>()
    private var lastDuplicateToneAt = 0L
    private var duplicateSound = false

    private val permission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCamera() else status.text = "Camera permission is required"
        }

    private var unsaved = false
    private var quitAfterSave = false

    // Lets the user pick a file name (and location) for the exported CSV, then writes it.
    private val createDoc =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
            if (uri == null) { quitAfterSave = false; return@registerForActivityResult }
            try {
                contentResolver.openOutputStream(uri, "wt")!!.use { out ->
                    writeExport(out)
                }
                unsaved = false
                Toast.makeText(this, "Saved CSV", Toast.LENGTH_SHORT).show()
                if (quitAfterSave) finish()
            } catch (e: Exception) {
                quitAfterSave = false
                Toast.makeText(this, "Save failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }

    private fun writeExport(out: java.io.OutputStream) {
        val p = getSharedPreferences("settings", MODE_PRIVATE)
        store.exportTo(out, p.getString("section", "") ?: "", p.getBoolean("login_id", true),
            p.getBoolean("export_timestamp", false),
            p.getString("assignment", "") ?: "", p.getString("points", "") ?: "")
    }

    // ---- Autosave: a backup copy written when scanning pauses or the app leaves the screen. ----
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val autosaveRunnable = Runnable { autosave() }
    private var autosaveDelayMs = 30_000L
    private var autosavedAt = 0

    /**
     * Writes the export to Downloads/ScanLedger/ScanLedger_autosave_<date>.csv (same file is overwritten
     * during a day). Android 10+ uses MediaStore (no permission); older versions write to the app's
     * external files folder. Does not clear [unsaved]: the user's own Export still counts as the real save.
     */
    private fun autosave() {
        handler.removeCallbacks(autosaveRunnable)
        if (store.scanCount() == 0 || autosavedAt == store.scanCount()) return
        val name = "ScanLedger_autosave_" +
            java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date()) + ".csv"
        try {
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                val rel = android.os.Environment.DIRECTORY_DOWNLOADS + "/ScanLedger/"
                val coll = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI
                val uri = contentResolver.query(
                    coll, arrayOf(android.provider.MediaStore.Downloads._ID),
                    "${android.provider.MediaStore.Downloads.DISPLAY_NAME}=? AND " +
                        "${android.provider.MediaStore.Downloads.RELATIVE_PATH}=?",
                    arrayOf(name, rel), null
                )?.use { c ->
                    if (c.moveToFirst()) android.content.ContentUris.withAppendedId(coll, c.getLong(0)) else null
                } ?: contentResolver.insert(coll, android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name)
                    put(android.provider.MediaStore.Downloads.MIME_TYPE, "text/csv")
                    put(android.provider.MediaStore.Downloads.RELATIVE_PATH, rel)
                })!!
                contentResolver.openOutputStream(uri, "wt")!!.use { writeExport(it) }
            } else {
                val dir = java.io.File(getExternalFilesDir(null), "autosave").apply { mkdirs() }
                java.io.File(dir, name).outputStream().use { writeExport(it) }
            }
            autosavedAt = store.scanCount()
        } catch (e: Exception) {
            Toast.makeText(this, "Autosave failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onStop() {
        super.onStop()
        autosave() // app closed, backgrounded or screen off
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        status = findViewById(R.id.status)
        log = findViewById(R.id.log)
        count = findViewById(R.id.count)
        store = ScanStore(java.io.File(getExternalFilesDir(null), "scans.csv"))
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        updateCount()
        store.windowMs = (prefs.getFloat("window_hours", 4f) * 3_600_000L).toLong()
        duplicateSound = prefs.getBoolean("duplicate_sound", false)
        autosaveDelayMs = prefs.getLong("autosave_seconds", 30L) * 1000
        // Settings: gear button at the top right.
        findViewById<android.view.View>(R.id.course).setOnClickListener { showCourse(prefs) }
        findViewById<android.view.View>(R.id.settings).setOnClickListener { showSettings(prefs) }
        // Hidden: long-press the status line to reach Reset.
        status.setOnLongClickListener { showHiddenOptions(); true }
        findViewById<Button>(R.id.share).setOnClickListener { saveCsv(false) }
        findViewById<Button>(R.id.canvas).setOnClickListener { uploadToCanvas(prefs) }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!unsaved) { finish(); return }
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Save before quitting?")
                    .setMessage("You have scans that haven't been exported to a CSV file.")
                    .setPositiveButton("Save") { _, _ -> saveCsv(true) }
                    .setNegativeButton("Quit without saving") { _, _ -> finish() }
                    .setNeutralButton("Cancel", null)
                    .show()
            }
        })

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) startCamera() else permission.launch(Manifest.permission.CAMERA)
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val preview = Preview.Builder().build()
                .also { it.setSurfaceProvider(findViewById<PreviewView>(R.id.preview).surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(executor) { proxy ->
                val media = proxy.image
                if (media == null) { proxy.close(); return@setAnalyzer }
                val image = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
                scanner.process(image)
                    .addOnSuccessListener { codes ->
                        codes.mapNotNull { it.rawValue }.distinct().forEach(::handleCode)
                    }
                    .addOnCompleteListener { proxy.close() }
            }
            provider.unbindAll()
            provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
        }, ContextCompat.getMainExecutor(this))
    }

    // Called on the main thread (ML Kit success listener).
    private fun handleCode(id: String) {
        if (!store.isValid(id)) {
            status.text = "Invalid QR. Expected: Student,ID,SIS User ID (ID digits only)"
            return
        }
        val line = store.record(id)
        if (line == null) {
            status.text = "Already scanned (within window): $id"
            // Distinct double-tone for duplicates; throttled since the camera re-detects every frame.
            val now = android.os.SystemClock.elapsedRealtime()
            if (duplicateSound && now - lastDuplicateToneAt > 1500) {
                lastDuplicateToneAt = now
                tone.startTone(ToneGenerator.TONE_SUP_ERROR, 300)
            }
            return
        }
        tone.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
        unsaved = true
        handler.removeCallbacks(autosaveRunnable)
        if (autosaveDelayMs > 0) handler.postDelayed(autosaveRunnable, autosaveDelayMs) // autosave after the configured idle time
        status.text = "Saved: $id"
        sessionIds.add(id.split(',')[1].trim())
        updateCount()
        recent.addFirst(line)
        if (recent.size > 50) recent.removeLast()
        log.text = recent.joinToString("\n")
    }

    // ---- Shared dialog building blocks ----
    private fun boxed(e: EditText) {
        e.background = android.graphics.drawable.GradientDrawable().apply {
            setStroke(3, android.graphics.Color.GRAY); cornerRadius = 12f
        }
        e.setPadding(24, 20, 24, 20)
    }

    private fun heading(t: String) = TextView(this).apply {
        text = t; textSize = 13f; isAllCaps = true
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setTextColor(android.graphics.Color.GRAY); setPadding(0, 40, 0, 4)
    }

    private fun title(t: String, help: String) = TextView(this).apply {
        val sp = android.text.SpannableString("$t\n$help")
        sp.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, t.length, 0)
        sp.setSpan(android.text.style.RelativeSizeSpan(0.85f), t.length, sp.length, 0)
        text = sp; textSize = 14f; setPadding(0, 20, 0, 8)
    }

    /**
     * Course settings: everything about the class, shared by the CSV export and the Canvas upload.
     * Part 1 is the course and assignment; part 2 is what only the Canvas upload needs. Saved when closed.
     */
    private fun showCourse(prefs: android.content.SharedPreferences) {
        fun field(hint: String, key: String, type: Int = InputType.TYPE_CLASS_TEXT) = EditText(this).apply {
            this.hint = hint; inputType = type; setText(prefs.getString(key, "")); boxed(this)
        }
        val courseName = field("e.g. C S329E(55179)", "section")
        val assignment = field("e.g. Attendance Jan 11", "assignment")
        val points = field("e.g. 1", "points", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val url = field("e.g. https://school.instructure.com", "canvas_url", InputType.TYPE_TEXT_VARIATION_URI)
        val courseId = field("e.g. 1234567", "canvas_course", InputType.TYPE_CLASS_NUMBER)
        val token = field("Paste your access token", "canvas_token",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 8, 48, 24)
            addView(heading("Part 1: Course (CSV export and Canvas upload)"))
            addView(title("Course name", "Your class, e.g. C S329E(55179). Added as the \"Section\" column in the CSV. Leave blank for no column."))
            addView(courseName)
            addView(title("Assignment name", "The attendance assignment for this class day. Adds a column with this name to the CSV, and is the Canvas assignment that receives the grades."))
            addView(assignment)
            addView(title("Assignment points", "Points given to every scanned student."))
            addView(points)
            addView(heading("Part 2: Canvas upload only"))
            addView(title("Canvas URL", "Your school's Canvas address."))
            addView(url)
            addView(title("Canvas Course ID", "The number in your course URL: .../courses/<this number>."))
            addView(courseId)
            addView(title("Access token", "Canvas: Account > Settings > New Access Token. Stored only on this phone; anyone with it can edit your grades."))
            addView(token)
        }
        AlertDialog.Builder(this)
            .setTitle("Course")
            .setView(android.widget.ScrollView(this).apply { addView(box) })
            .setPositiveButton("Done", null)
            .setOnDismissListener {
                prefs.edit().putString("section", courseName.text.toString().trim())
                    .putString("assignment", assignment.text.toString().trim())
                    .putString("points", points.text.toString().trim())
                    .putString("canvas_url", url.text.toString().trim())
                    .putString("canvas_course", courseId.text.toString().trim())
                    .putString("canvas_token", token.text.toString().trim()).apply()
                autosavedAt = -1 // export contents may have changed: allow a fresh autosave
                Toast.makeText(this, "Course settings saved", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    /** Shows how many different students were scanned since the app started or was last reset (large number next to the status line). */
    private fun updateCount() {
        count.text = sessionIds.size.toString()
    }

    private fun showSettings(prefs: android.content.SharedPreferences) {
        val numeric = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        val loginId = CheckBox(this).apply {
            text = "Add \"SIS Login ID\" column"; isChecked = prefs.getBoolean("login_id", true)
        }
        val stamp = CheckBox(this).apply {
            text = "Add \"Timestamp\" column"; isChecked = prefs.getBoolean("export_timestamp", false)
        }
        val hours = EditText(this).apply {
            inputType = numeric
            setText((store.windowMs / 3_600_000.0).toString().removeSuffix(".0")); boxed(this)
        }
        val dupSound = CheckBox(this).apply {
            text = "Play sound for duplicate scans"; isChecked = duplicateSound
        }
        val autosaveSecs = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText((autosaveDelayMs / 1000).toString()); boxed(this)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 8, 48, 24)
            addView(heading("Extra export columns"))
            addView(title("SIS Login ID", "Adds a column that repeats each student's SIS User ID."))
            addView(loginId)
            addView(title("Timestamp", "Adds a last column with each student's first scan time."))
            addView(stamp)
            addView(heading("Scanning"))
            addView(title("Duplicate time limit (hours)", "A student scanned again within this time is ignored. Decimals allowed, e.g. 0.5."))
            addView(hours)
            addView(title("Duplicate sound", "Plays an error tone when an already-scanned code is scanned again."))
            addView(dupSound)
            addView(heading("Autosave"))
            addView(title("Autosave after no activity (seconds)", "Saves a backup CSV to Downloads/ScanLedger this many seconds after the last scan. 0 = only when the app is closed. The app also autosaves whenever it leaves the screen."))
            addView(autosaveSecs)
        }
        // Saves every setting to SharedPreferences; runs whenever the dialog closes (Done, back, or tap outside).
        fun save() {
            prefs.edit().putBoolean("login_id", loginId.isChecked)
                .putBoolean("export_timestamp", stamp.isChecked).apply()
            duplicateSound = dupSound.isChecked
            val secs = autosaveSecs.text.toString().toLongOrNull()?.coerceAtLeast(0) ?: 30L
            autosaveDelayMs = secs * 1000
            prefs.edit().putLong("autosave_seconds", secs).apply()
            autosavedAt = -1 // export settings may have changed: allow a fresh autosave
            prefs.edit().putBoolean("duplicate_sound", duplicateSound).apply()
            val h = hours.text.toString().toFloatOrNull()
            if (h == null || h <= 0f) {
                Toast.makeText(this, "Enter a number greater than 0", Toast.LENGTH_SHORT).show()
            } else {
                prefs.edit().putFloat("window_hours", h).apply()
                store.windowMs = (h * 3_600_000L).toLong()
                Toast.makeText(this, "Settings saved", Toast.LENGTH_SHORT).show()
            }
        }
        AlertDialog.Builder(this)
            .setTitle("App settings")
            .setView(android.widget.ScrollView(this).apply { addView(box) })
            .setPositiveButton("Done", null)
            .setOnDismissListener { save() }
            .show()
    }

    /** Uses the saved Course settings; asks the user to complete them first if anything is missing. */
    private fun uploadToCanvas(prefs: android.content.SharedPreferences) {
        val students = store.students()
        if (students.isEmpty()) { Toast.makeText(this, "No scans to upload", Toast.LENGTH_SHORT).show(); return }
        val url = prefs.getString("canvas_url", "")!!.trim()
        val course = prefs.getString("canvas_course", "")!!.trim()
        val token = prefs.getString("canvas_token", "")!!.trim()
        val name = prefs.getString("assignment", "")!!.trim()
        val points = prefs.getString("points", "")!!.trim()
        val missing = listOfNotNull(
            "Assignment name".takeIf { name.isEmpty() },
            "Assignment points (a number)".takeIf { points.toDoubleOrNull() == null },
            "Canvas URL".takeIf { url.isEmpty() }, "Canvas Course ID".takeIf { course.isEmpty() },
            "Access token".takeIf { token.isEmpty() }
        )
        if (missing.isNotEmpty()) {
            AlertDialog.Builder(this).setTitle("Course settings needed")
                .setMessage("Please fill in: ${missing.joinToString(", ")}.")
                .setPositiveButton("Open Course settings") { _, _ -> showCourse(prefs) }
                .setNegativeButton("Cancel", null).show()
            return
        }
        confirmCanvasUpload(url, course, token, name, points, students, prefs)
    }

    /** Step 2: show the entered details and upload only after the user confirms they are correct. */
    private fun confirmCanvasUpload(
        url: String, course: String, token: String, name: String, points: String,
        students: List<Pair<String, String>>, prefs: android.content.SharedPreferences
    ) {
        val masked = if (token.length > 6) "..." + token.takeLast(4) else "****"
        AlertDialog.Builder(this).setTitle("Are these correct?")
            .setMessage(
                "Canvas URL: $url\nCanvas Course ID: $course\nAccess token: $masked\n" +
                    "Assignment: $name\nPoints: $points\nStudents to grade: ${students.size}\n\n" +
                    "The assignment is created if it doesn't exist. Existing grades for these students on it are overwritten."
            )
            .setPositiveButton("Upload") { _, _ ->
                val button = findViewById<Button>(R.id.canvas)
                button.isEnabled = false
                status.text = "Uploading to Canvas..."
                Thread {
                    val message = try {
                        val res = CanvasClient(url, course, token).upload(name, points, students) { done, total ->
                            runOnUiThread { status.text = "Uploading to Canvas: $done/$total" }
                        }
                        "${res.graded} of ${students.size} graded on \"$name\"" +
                            (if (res.created) " (assignment created)" else "") +
                            (if (res.failed.isNotEmpty()) "\n\nFailed:\n" + res.failed.joinToString("\n") else "")
                    } catch (e: Exception) {
                        "Upload failed: ${e.message}"
                    }
                    runOnUiThread {
                        button.isEnabled = true
                        status.text = message.lineSequence().first()
                        AlertDialog.Builder(this).setTitle("Canvas upload").setMessage(message)
                            .setPositiveButton("OK", null).show()
                    }
                }.start()
            }
            .setNeutralButton("No, edit") { _, _ -> showCourse(prefs) }
            .setNegativeButton("Cancel", null).show()
    }

    /** Hidden dialog (long-press the status line): holds the destructive Reset so it can't be hit by accident. */
    private fun showHiddenOptions() {
        val reset = Button(this).apply {
            text = "Reset (clear scans & timers)"
            setOnClickListener { confirmReset() }
        }
        val help = TextView(this).apply {
            text = "Deletes all scans and restarts the duplicate timers. Export first if you need the data."
            textSize = 13f; setPadding(0, 0, 0, 16)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
            addView(help); addView(reset)
        }
        AlertDialog.Builder(this).setTitle("Hidden options").setView(box)
            .setNegativeButton("Close", null).show()
    }

    private fun confirmReset() {
        AlertDialog.Builder(this)
            .setTitle("Reset everything?")
            .setMessage("This deletes all scans and restarts the duplicate timers. Export the CSV first if you need it.")
            .setPositiveButton("Reset") { _, _ ->
                store.reset()
                autosavedAt = 0
                recent.clear()
                sessionIds.clear()
                updateCount()
                log.text = ""
                unsaved = false
                status.text = "Reset. Point the camera at a QR code"
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun saveCsv(thenQuit: Boolean) {
        quitAfterSave = thenQuit
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmm", java.util.Locale.US).format(java.util.Date())
        createDoc.launch("scans_$stamp.csv") // system dialog asks for the file name
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(autosaveRunnable)
        tone.release()
        scanner.close()
        executor.shutdown()
    }
}
