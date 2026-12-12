package com.qrscanlogger.app

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Appends scans to a CSV (timestamp,id) and suppresses repeats within [windowMs]. */
class ScanStore(val file: File, @Volatile var windowMs: Long = DEFAULT_WINDOW_MS) {
    companion object { const val DEFAULT_WINDOW_MS = 4L * 60 * 60 * 1000 }

    private val fmt get() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    private val lastSeen = HashMap<String, Long>()

    init {
        if (!file.exists()) file.writeText("timestamp,id\n")
        file.readLines().drop(1).forEach { line ->
            val comma = line.indexOf(',')
            if (comma < 0) return@forEach
            val time = runCatching { fmt.parse(line.substring(0, comma))!!.time }.getOrNull()
                ?: return@forEach
            val id = unquote(line.substring(comma + 1))
            lastSeen[id] = maxOf(lastSeen[id] ?: 0L, time)
        }
    }

    /** Returns the CSV line if recorded, or null if it was a duplicate within the window. */
    @Synchronized
    fun record(id: String, now: Long = System.currentTimeMillis()): String? {
        val prev = lastSeen[id]
        if (prev != null && now - prev < windowMs) return null
        lastSeen[id] = now
        val line = "${fmt.format(Date(now))},${quote(id)}"
        file.appendText(line + "\n")
        return line
    }

    /** Clears the CSV (header only) and all duplicate timers. */
    @Synchronized
    fun reset() {
        lastSeen.clear()
        file.writeText("timestamp,id\n")
    }

    private fun quote(s: String) =
        if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    private fun unquote(s: String) =
        if (s.length >= 2 && s.startsWith('"') && s.endsWith('"')) s.substring(1, s.length - 1).replace("\"\"", "\"") else s
}
