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
    private lateinit var log: TextView
    private val executor = Executors.newSingleThreadExecutor()
    private val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 100)
    private val scanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
    )
    private val recent = ArrayDeque<String>()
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
                    val p = getSharedPreferences("settings", MODE_PRIVATE)
                    store.exportTo(out, p.getString("section", "") ?: "", p.getBoolean("login_id", true), p.getBoolean("export_timestamp", false),
                        p.getString("assignment", "") ?: "", p.getString("points", "") ?: "")
                }
                unsaved = false
                Toast.makeText(this, "Saved CSV", Toast.LENGTH_SHORT).show()
                if (quitAfterSave) finish()
            } catch (e: Exception) {
                quitAfterSave = false
                Toast.makeText(this, "Save failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        status = findViewById(R.id.status)
        log = findViewById(R.id.log)
        store = ScanStore(java.io.File(getExternalFilesDir(null), "scans.csv"))
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        store.windowMs = (prefs.getFloat("window_hours", 4f) * 3_600_000L).toLong()
        duplicateSound = prefs.getBoolean("duplicate_sound", false)
        // Settings: gear button at the top right.
        findViewById<android.view.View>(R.id.settings).setOnClickListener { showSettings(prefs) }
        findViewById<Button>(R.id.share).setOnClickListener { saveCsv(false) }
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
        status.text = "Saved: $id"
        recent.addFirst(line)
        if (recent.size > 50) recent.removeLast()
        log.text = recent.joinToString("\n")
    }

    private fun showSettings(prefs: android.content.SharedPreferences) {
        val section = EditText(this).apply {
            hint = "Section (blank = no Section column)"
            setText(prefs.getString("section", ""))
        }
        val loginId = CheckBox(this).apply {
            text = "Add \"SIS Login ID\" column (copy of SIS User ID)"
            isChecked = prefs.getBoolean("login_id", true)
        }
        val assignment = EditText(this).apply {
            hint = "Assignment name, e.g. Attendance Jan 11 (blank = no column)"
            setText(prefs.getString("assignment", ""))
        }
        val points = EditText(this).apply {
            hint = "Points for this assignment, e.g. 1"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(prefs.getString("points", ""))
        }
        val stamp = CheckBox(this).apply {
            text = "Include timestamp column in export"
            isChecked = prefs.getBoolean("export_timestamp", false)
        }
        val hours = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText((store.windowMs / 3_600_000.0).toString().removeSuffix(".0"))
            background = android.graphics.drawable.GradientDrawable().apply {
                setStroke(3, android.graphics.Color.GRAY); cornerRadius = 12f
            }
            setPadding(24, 20, 24, 20)
        }
        val dupSound = CheckBox(this).apply {
            text = "Play sound for duplicate scans"
            isChecked = duplicateSound
        }
        val reset = Button(this).apply {
            text = "Reset (clear scans & timers)"
            setOnClickListener { confirmReset() }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
            addView(section); addView(assignment); addView(points); addView(loginId); addView(stamp)
            addView(TextView(context).apply {
                text = "Time limit (hours) before a duplicate scan is accepted again"
                textSize = 14f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(0, 32, 0, 8)
            })
            addView(hours); addView(dupSound); addView(reset)
        }
        AlertDialog.Builder(this)
            .setTitle("Settings")
            .setView(box)
            .setPositiveButton("Apply") { _, _ ->
                prefs.edit().putString("section", section.text.toString().trim())
                    .putBoolean("login_id", loginId.isChecked)
                    .putBoolean("export_timestamp", stamp.isChecked)
                    .putString("assignment", assignment.text.toString().trim())
                    .putString("points", points.text.toString().trim()).apply()
                duplicateSound = dupSound.isChecked
                prefs.edit().putBoolean("duplicate_sound", duplicateSound).apply()
                val h = hours.text.toString().toFloatOrNull()
                if (h == null || h <= 0f) {
                    Toast.makeText(this, "Enter a number greater than 0", Toast.LENGTH_SHORT).show()
                } else {
                    prefs.edit().putFloat("window_hours", h).apply()
                    store.windowMs = (h * 3_600_000L).toLong()
                    Toast.makeText(this, "Window set to $h h", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmReset() {
        AlertDialog.Builder(this)
            .setTitle("Reset everything?")
            .setMessage("This deletes all scans and restarts the duplicate timers. Export the CSV first if you need it.")
            .setPositiveButton("Reset") { _, _ ->
                store.reset()
                recent.clear()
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
        tone.release()
        scanner.close()
        executor.shutdown()
    }
}
