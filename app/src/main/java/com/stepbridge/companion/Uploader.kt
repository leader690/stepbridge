package com.stepbridge.companion

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

object Uploader {
    private val Q = Char(34).toString()

    private fun kv(key: String, value: String) = "$Q$key$Q:$value"
    private fun str(v: String) = "$Q$v$Q"

    /** Compact JSON array matching the backend's DailyActivity model. */
    fun toJson(rows: List<DailyActivity>): String =
        rows.joinToString(",", "[", "]") { row ->
            "{" + kv("date", str(row.date)) + "," +
                kv("steps", row.steps.toString()) + "," +
                kv("walking_distance_m", String.format(Locale.US, "%.1f", row.distanceMeters)) + "," +
                kv("source", str("Health Connect")) + "}"
        }

    /** Returns a human-readable status. Only https:// URLs are accepted. */
    suspend fun upload(baseUrl: String, token: String, rows: List<DailyActivity>): String {
        require(baseUrl.startsWith("https://")) { "Server URL must start with https://" }
        return withContext(Dispatchers.IO) {
            val conn = URL(baseUrl.trimEnd('/') + "/v1/activity/daily/batch")
                .openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Authorization", "Bearer $token")
                conn.outputStream.use { it.write(toJson(rows).toByteArray(Charsets.UTF_8)) }
                when (val code = conn.responseCode) {
                    in 200..299 -> "Synced ${rows.size} days to server."
                    401 -> "Server rejected the token (HTTP 401)."
                    429 -> "Too many failed attempts (HTTP 429). Try later."
                    else -> "Server error (HTTP $code)."
                }
            } finally {
                conn.disconnect()
            }
        }
    }
}
