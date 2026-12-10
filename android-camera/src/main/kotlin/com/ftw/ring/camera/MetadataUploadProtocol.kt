package com.ftw.ring.camera

import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

data class MetadataEnvelope(val eventId: String, val deviceId: String, val createdAt: Long, val kind: String, val durationMs: Long, val expiresAt: Long, val signature: String)

class MetadataEnvelopeFactory(private val identity: DeviceIdentityStore) {
    fun create(event: CameraEvent): MetadataEnvelope {
        val canonical = "event_id=${event.id}\ndevice_id=${identity.deviceId}\ncreated_at=${event.createdAt}\nkind=${event.kind}\nduration_ms=${event.durationMs}\nexpires_at=${event.expiresAt}"
        return MetadataEnvelope(event.id, identity.deviceId, event.createdAt, event.kind, event.durationMs, event.expiresAt, identity.sign(canonical.toByteArray(StandardCharsets.UTF_8)))
    }
    fun toJson(envelope: MetadataEnvelope): String = JSONObject().apply {
        put("event_id", envelope.eventId); put("device_id", envelope.deviceId); put("created_at", envelope.createdAt); put("kind", envelope.kind); put("duration_ms", envelope.durationMs); put("expires_at", envelope.expiresAt); put("signature", envelope.signature); put("signature_algorithm", "SHA256withECDSA")
    }.toString()
}

interface MetadataUploadTransport { suspend fun upload(envelope: MetadataEnvelope): UploadResult }
data class UploadResult(
    val accepted: Boolean,
    val serverEventId: String? = null,
    val error: String? = null,
    val acknowledgedAt: Long? = null,
    val httpCode: Int? = null
)

/** Metadata only: no clip bytes, filesystem paths, or thumbnails are included. */
class HttpsMetadataUploadTransport(private val endpoint: String, private val bearerToken: String, private val encoder: MetadataEnvelopeFactory) : MetadataUploadTransport {
    override suspend fun upload(envelope: MetadataEnvelope): UploadResult {
        val url = URL(endpoint.trimEnd('/') + "/v1/events/metadata")
        require(url.protocol.equals("https", true)) { "Metadata transport requires HTTPS" }
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 15_000; readTimeout = 15_000; instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer $bearerToken"); setRequestProperty("Content-Type", "application/json"); setRequestProperty("X-FTW-Protocol", "metadata-v1")
        }
        connection.outputStream.use { it.write(encoder.toJson(envelope).toByteArray(StandardCharsets.UTF_8)) }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val responseText = stream?.bufferedReader()?.use { it.readText().take(1000) }.orEmpty()
        if (code !in 200..299) {
            val serverError = try { JSONObject(responseText).optString("error") } catch (_: Exception) { "" }
            return UploadResult(false, error = if (serverError.isBlank()) "server_http_$code" else "server_http_${code}_$serverError", httpCode = code)
        }
        return try {
            val response = JSONObject(responseText)
            UploadResult(
                accepted = response.optBoolean("accepted", true),
                serverEventId = response.optString("event_id", envelope.eventId),
                acknowledgedAt = response.optLong("acknowledged_at", 0L).takeIf { it > 0 },
                httpCode = code
            )
        } catch (_: Exception) {
            UploadResult(true, serverEventId = envelope.eventId, httpCode = code)
        }
    }
}
