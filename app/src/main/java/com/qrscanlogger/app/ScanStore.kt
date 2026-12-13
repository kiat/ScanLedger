package com.qrscanlogger.app

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Appends scans to a working CSV (timestamp,Student,ID,SIS User ID) and suppresses repeats within [windowMs].
 * A scanned QR text "Student,ID,SIS User ID" is split on commas; [exportTo] writes the timestamp-free
 * "Student,ID,SIS User ID" CSV.
 */
class ScanStore(val file: File, @Volatile var windowMs: Long = DEFAULT_WINDOW_MS) {
    companion object {
        const val DEFAULT_WINDOW_MS = 4L * 60 * 60 * 1000
        const val EXPORT_HEADER = "Student,ID,SIS User ID"
        private const val HEADER = "timestamp,$EXPORT_HEADER\n"
    }

    private val fmt get() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    private val lastSeen = HashMap<String, Long>()

    init {
        if (!file.exists()) file.writeText(HEADER)
        val lines = file.readLines()
        if (lines.firstOrNull() != HEADER.trim()) {
            // Migrate older layouts ("timestamp,id", "timestamp,Student,ID") to the current one.
            val migrated = StringBuilder(HEADER)
            lines.drop(1).forEach { line ->
                val f = parseFields(line)
                if (f.size >= 2) {
                    val (student, id, sis) = splitScan(f.drop(1).joinToString(","))
                    migrated.append("${f[0]},${quote(student)},${quote(id)},${quote(sis)}\n")
                }
            }
            file.writeText(migrated.toString())
        }
        // Purge invalid rows (blank/non-numeric ID, blank SIS User ID) left by older versions / malformed QR codes.
        val all = file.readLines().drop(1)
        val good = all.filter { line ->
            val f = parseFields(line)
            f.size >= 4 && f[2].isNotBlank() && f[2].all { it in '0'..'9' } && f[3].isNotBlank()
        }
        if (good.size != all.size) file.writeText(HEADER + good.joinToString("") { it + "\n" })
        good.forEach { line ->
            val f = parseFields(line)
            val time = runCatching { fmt.parse(f[0])!!.time }.getOrNull() ?: return@forEach
            lastSeen[f[2]] = maxOf(lastSeen[f[2]] ?: 0L, time)
        }
    }

    /**
     * True only for "Student,ID,SIS User ID": exactly two commas (three non-blank parts),
     * and the ID made up of digits only.
     */
    fun isValid(raw: String): Boolean {
        val parts = raw.split(',').map { it.trim() }
        return parts.size == 3 && parts[0].isNotBlank() && parts[1].isNotBlank() &&
            parts[1].all { it in '0'..'9' } && parts[2].isNotBlank()
    }

    /**
     * Splits scanned "Student,ID,SIS User ID" text. The last two commas delimit ID and SIS User ID,
     * so a student name containing commas stays intact. Missing trailing fields are empty.
     */
    private fun splitScan(raw: String): Triple<String, String, String> {
        val parts = raw.split(',').map { it.trim() }
        return when {
            parts.size >= 3 -> Triple(parts.dropLast(2).joinToString(", "), parts[parts.size - 2], parts.last())
            parts.size == 2 -> Triple(parts[0], parts[1], "")
            else -> Triple(parts[0], "", "")
        }
    }

    /**
     * Writes the export CSV (no timestamp) to [out]: Student,ID,SIS User ID, then optionally
     * "SIS Login ID" (a copy of SIS User ID) and "Section" (the same value on every row).
     * Each student appears once (first scan kept), even if rescanned after the duplicate window. A blank [section] omits the Section column. [timestamp] appends a last "Timestamp" column. If [assignment] is not blank, a column headed by the assignment name is added with [points] on every row. Student is always first.
     */
    @Synchronized
    fun exportTo(out: java.io.OutputStream, section: String = "", loginId: Boolean = false, timestamp: Boolean = false,
        assignment: String = "", points: String = "") {
        val w = out.bufferedWriter(Charsets.UTF_8)
        val header = ArrayList(listOf("Student", "ID", "SIS User ID"))
        if (loginId) header.add("SIS Login ID")
        if (section.isNotBlank()) header.add("Section")
        if (assignment.isNotBlank()) header.add(assignment.trim())
        if (timestamp) header.add("Timestamp")
        w.write(header.joinToString(",") + "\n")
        val seen = HashSet<String>()
        file.readLines().drop(1).forEach { line ->
            val f = parseFields(line)
            if (f.size < 4 || f[2].isBlank() || !f[2].all { it in '0'..'9' } || f[3].isBlank()) return@forEach // invalid row
            if (!seen.add(f[2])) return@forEach // one row per student (identified by ID)
            val row = arrayListOf(f[1], f[2], f[3])
            if (loginId) row.add(f[3])
            if (section.isNotBlank()) row.add(section.trim())
            if (assignment.isNotBlank()) row.add(points.trim())
            if (timestamp) row.add(f[0])
            w.write(row.joinToString(",") { quote(it) } + "\n")
        }
        w.flush()
    }

    /** Returns the CSV line if recorded, or null if invalid or a duplicate (same ID) within the window. */
    @Synchronized
    fun record(raw: String, now: Long = System.currentTimeMillis()): String? {
        if (!isValid(raw)) return null
        val (student, id, sis) = splitScan(raw)
        val prev = lastSeen[id]
        if (prev != null && now - prev < windowMs) return null
        lastSeen[id] = now
        val line = "${fmt.format(Date(now))},${quote(student)},${quote(id)},${quote(sis)}"
        file.appendText(line + "\n")
        return line
    }

    /** Unique students as (name, SIS User ID), first scan kept, valid rows only. */
    @Synchronized
    fun students(): List<Pair<String, String>> {
        val seen = HashSet<String>()
        val out = ArrayList<Pair<String, String>>()
        file.readLines().drop(1).forEach { line ->
            val f = parseFields(line)
            if (f.size < 4 || f[2].isBlank() || !f[2].all { it in '0'..'9' } || f[3].isBlank()) return@forEach
            if (seen.add(f[2])) out.add(f[1] to f[3])
        }
        return out
    }

    /** Number of rows in the working log (used to skip autosaves when nothing changed). */
    @Synchronized
    fun scanCount(): Int = file.readLines().size - 1

    /** Clears the CSV (header only) and all duplicate timers. */
    @Synchronized
    fun reset() {
        lastSeen.clear()
        file.writeText(HEADER)
    }

    /** Parses one CSV line into fields, honouring double-quoted fields. */
    private fun parseFields(line: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var inQ = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                inQ && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> { sb.append('"'); i++ }
                c == '"' -> inQ = !inQ
                c == ',' && !inQ -> { out.add(sb.toString()); sb.setLength(0) }
                else -> sb.append(c)
            }
            i++
        }
        out.add(sb.toString())
        return out
    }

    private fun quote(s: String) =
        if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
}
