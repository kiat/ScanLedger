package com.qrscanlogger.app

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

/** Minimal Canvas LMS REST client: finds/creates an assignment and posts a grade per student. */
class CanvasClient(baseUrl: String, private val courseId: String, private val token: String) {
    class CanvasException(msg: String) : IOException(msg)

    data class Result(val assignmentId: Long, val created: Boolean, val graded: Int, val failed: List<String>)

    private val base = baseUrl.trim().trimEnd('/').let { if (it.startsWith("http")) it else "https://$it" }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun call(method: String, path: String, form: String? = null): String {
        val c = URL(base + path).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("Authorization", "Bearer $token")
            if (form != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                c.outputStream.use { it.write(form.toByteArray()) }
            }
            val code = c.responseCode
            val body = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            if (code >= 400) throw CanvasException("HTTP $code ${body.take(160)}")
            return body
        } finally {
            c.disconnect()
        }
    }

    /** Returns the id of the assignment named [name], creating it with [points] if it doesn't exist. */
    private fun findOrCreate(name: String, points: String): Pair<Long, Boolean> {
        val found = JSONArray(call("GET", "/api/v1/courses/$courseId/assignments?search_term=${enc(name)}&per_page=100"))
        for (i in 0 until found.length()) {
            val a = found.getJSONObject(i)
            if (a.getString("name").trim().equals(name.trim(), ignoreCase = true)) return a.getLong("id") to false
        }
        val form = "assignment[name]=${enc(name)}&assignment[points_possible]=${enc(points)}" +
            "&assignment[grading_type]=points&assignment[submission_types][]=none&assignment[published]=true"
        val created = JSONObject(call("POST", "/api/v1/courses/$courseId/assignments", form))
        return created.getLong("id") to true
    }

    /**
     * Grades each student (identified by SIS User ID) with [points] on assignment [name].
     * [onProgress] is called with (done, total). Students Canvas can't find are listed in [Result.failed].
     */
    fun upload(name: String, points: String, students: List<Pair<String, String>>, onProgress: (Int, Int) -> Unit): Result {
        val (aid, created) = findOrCreate(name, points)
        var ok = 0
        val failed = ArrayList<String>()
        students.forEachIndexed { i, (student, sis) ->
            try {
                call(
                    "PUT",
                    "/api/v1/courses/$courseId/assignments/$aid/submissions/${enc("sis_user_id:$sis")}",
                    "submission[posted_grade]=${enc(points)}"
                )
                ok++
            } catch (e: IOException) {
                failed.add("$student ($sis): ${e.message}")
            }
            onProgress(i + 1, students.size)
        }
        return Result(aid, created, ok, failed)
    }
}
