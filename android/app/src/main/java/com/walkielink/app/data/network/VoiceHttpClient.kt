package com.walkielink.app.data.network

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

class VoiceHttpClient {

    suspend fun uploadVoiceClip(
        baseServerUrl: String,
        audioFile: File,
        clientMessageId: String,
        deviceId: String,
        channelId: String = "general",
        durationMs: Long,
        authToken: String = "",
        onProgress: (Int) -> Unit
    ): Result<JSONObject> = withContext(Dispatchers.IO) {
        val boundary = "----WalkieBoundary${UUID.randomUUID().toString().replace("-", "")}"
        val endpoint = "${baseServerUrl.trimEnd('/')}/api/voice/upload"
        var connection: HttpURLConnection? = null

        try {
            if (!audioFile.exists() || audioFile.length() <= 0L) {
                return@withContext Result.failure(IllegalStateException("Recorded audio file is missing or empty."))
            }

            val url = URL(endpoint)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doInput = true
                doOutput = true
                useCaches = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Connection", "Keep-Alive")
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                if (deviceId.isNotBlank()) {
                    setRequestProperty("X-Device-Id", deviceId)
                }
                if (authToken.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer $authToken")
                }
            }

            val fieldsHeader = buildString {
                appendFormField(boundary, "clientMessageId", clientMessageId)
                appendFormField(boundary, "deviceId", deviceId)
                appendFormField(boundary, "senderId", deviceId)
                appendFormField(boundary, "channelId", channelId)
                appendFormField(boundary, "durationMs", durationMs.toString())
                append("--").append(boundary).append("\r\n")
                append("Content-Disposition: form-data; name=\"audio\"; filename=\"voice.m4a\"\r\n")
                append("Content-Type: audio/mp4\r\n\r\n")
            }.toByteArray(Charsets.UTF_8)

            val closingFooter = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)
            val totalBytes = fieldsHeader.size + audioFile.length() + closingFooter.size
            Log.d(
                TAG,
                "POST $endpoint | fields=[clientMessageId,deviceId,senderId,channelId,durationMs,audio] | fileBytes=${audioFile.length()}"
            )
            connection.setFixedLengthStreamingMode(totalBytes)

            DataOutputStream(BufferedOutputStream(connection.outputStream)).use { out ->
                out.write(fieldsHeader)

                var uploadedBytes = fieldsHeader.size.toLong()
                val buffer = ByteArray(8192)
                FileInputStream(audioFile).use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        uploadedBytes += read
                        val percent = ((uploadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 99)
                        onProgress(percent)
                    }
                }

                out.write(closingFooter)
                out.flush()
            }

            onProgress(100)

            val statusCode = connection.responseCode
            val responseStream = if (statusCode in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            val bodyText = responseStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            Log.d(TAG, "Response from POST $endpoint -> HTTP $statusCode | body=$bodyText")
            val json = try {
                if (bodyText.isNotBlank()) JSONObject(bodyText) else JSONObject()
            } catch (_: Exception) {
                JSONObject()
            }

            if (statusCode in 200..299 && json.optBoolean("ok", false)) {
                Result.success(json)
            } else if (statusCode == HttpURLConnection.HTTP_NOT_FOUND) {
                Result.failure(
                    IllegalStateException(
                        "Voice upload endpoint not found (HTTP 404) at $endpoint. Restart the laptop server with Phase 2 code."
                    )
                )
            } else {
                val errorMsg = json.optString("error", "Upload failed (HTTP $statusCode).")
                Result.failure(IllegalStateException(errorMsg))
            }
        } catch (ex: Exception) {
            Log.e(TAG, "POST $endpoint failed: ${ex.message}", ex)
            Result.failure(
                IllegalStateException(
                    ex.localizedMessage ?: "Voice upload interrupted. Check Wi-Fi connection."
                )
            )
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun downloadVoiceClip(
        fullUrl: String,
        destinationFile: File,
        deviceId: String = "",
        authToken: String = ""
    ): Result<File> = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        val tempFile = File(destinationFile.parentFile, "${destinationFile.name}.tmp")

        try {
            destinationFile.parentFile?.let { parent ->
                if (!parent.exists()) parent.mkdirs()
            }

            connection = (URL(fullUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                if (deviceId.isNotBlank()) {
                    setRequestProperty("X-Device-Id", deviceId)
                }
                if (authToken.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer $authToken")
                }
            }

            val statusCode = connection.responseCode
            Log.d(TAG, "GET $fullUrl -> HTTP $statusCode")
            if (statusCode !in 200..299) {
                return@withContext Result.failure(
                    IllegalStateException("Audio download failed (HTTP $statusCode).")
                )
            }

            var bytesWritten = 0L
            BufferedInputStream(connection.inputStream).use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        bytesWritten += read
                    }
                    output.flush()
                }
            }

            if (bytesWritten <= 0L) {
                tempFile.delete()
                return@withContext Result.failure(IllegalStateException("Downloaded audio is empty."))
            }

            if (destinationFile.exists()) {
                destinationFile.delete()
            }
            if (!tempFile.renameTo(destinationFile)) {
                tempFile.copyTo(destinationFile, overwrite = true)
                tempFile.delete()
            }

            Result.success(destinationFile)
        } catch (ex: Exception) {
            tempFile.delete()
            Result.failure(
                IllegalStateException(
                    ex.localizedMessage ?: "Failed to download voice clip."
                )
            )
        } finally {
            connection?.disconnect()
        }
    }

    private fun StringBuilder.appendFormField(boundary: String, name: String, value: String) {
        append("--").append(boundary).append("\r\n")
        append("Content-Disposition: form-data; name=\"").append(name).append("\"\r\n\r\n")
        append(value).append("\r\n")
    }

    companion object {
        private const val TAG = "VoiceHttpClient"
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 30_000
    }
}
