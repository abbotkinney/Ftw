package com.ftw.ring.camera

import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

 data class MediaUploadResult(val accepted: Boolean, val error: String? = null, val retainUntil: Long? = null)

class HttpsMediaUploadTransport(private val endpoint: String, private val bearerToken: String, private val deviceId: String) {
    fun upload(event: CameraEvent, kind: String, file: File, serverRetentionDays: Int): MediaUploadResult {
        require(kind == "video" || kind == "thumbnail")
        if (!file.isFile || file.length() <= 0) return MediaUploadResult(false, "local_${kind}_missing")
        val url = URL(endpoint.trimEnd('/') + "/v1/devices/$deviceId/events/${event.id}/media/$kind")
        require(url.protocol.equals("https", true)) { "Media transport requires HTTPS" }
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"; doOutput = true; setFixedLengthStreamingMode(file.length()); connectTimeout = 20_000; readTimeout = 120_000; instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer $bearerToken"); setRequestProperty("X-FTW-Media-Protocol", "media-v1"); setRequestProperty("X-FTW-Server-Retention-Days", serverRetentionDays.coerceIn(1, 30).toString()); setRequestProperty("Content-Type", "application/octet-stream")
        }
        file.inputStream().buffered().use { input -> connection.outputStream.buffered().use { output -> input.copyTo(output) } }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val response = stream?.bufferedReader()?.use { it.readText().take(1000) }.orEmpty()
        if (code !in 200..299) {
            val serverError = try { JSONObject(response).optString("error") } catch (_: Exception) { "" }
            return MediaUploadResult(false, if (serverError.isBlank()) "media_http_$code" else "media_http_${code}_$serverError")
        }
        return try { MediaUploadResult(JSONObject(response).optBoolean("accepted", true), retainUntil = JSONObject(response).optLong("retain_until", 0L).takeIf { it > 0 }) } catch (_: Exception) { MediaUploadResult(true) }
    }
}
