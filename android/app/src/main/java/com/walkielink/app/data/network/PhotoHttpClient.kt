package com.walkielink.app.data.network

import android.util.Log
import com.walkielink.app.data.media.PreparedPhoto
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

class PhotoHttpClient {

    suspend fun uploadPhoto(
        baseServerUrl: String,
        prepared: PreparedPhoto,
        clientMessageId: String,
        deviceId: String,
        channelId: String = "general",
        caption: String,
        purpose: String,
        authToken: String = "",
        onProgress: (Int) -> Unit
    ): Result<JSONObject> = withContext(Dispatchers.IO) {
        val boundary = "----WalkiePhotoBoundary${UUID.randomUUID().toString().replace("-", "")}"
        val endpoint = "${baseServerUrl.trimEnd('/')}/api/photos/upload"
        var connection: HttpURLConnection? = null

        try {
            if (!prepared.imageFile.exists() || prepared.imageFile.length() <= 0L) {
                return@withContext Result.failure(IllegalStateException("Prepared photo file is missing."))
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

            val ext = when (prepared.mimeType) {
                "image/png" -> "png"
                "image/webp" -> "webp"
                else -> "jpg"
            }

            val fieldsAndPhotoHeader = buildString {
                appendFormField(boundary, "clientMessageId", clientMessageId)
                appendFormField(boundary, "deviceId", deviceId)
                appendFormField(boundary, "senderId", deviceId)
                appendFormField(boundary, "channelId", channelId)
                appendFormField(boundary, "caption", caption)
                appendFormField(boundary, "purpose", purpose)
                append("--").append(boundary).append("\r\n")
                append("Content-Disposition: form-data; name=\"photo\"; filename=\"photo.$ext\"\r\n")
                append("Content-Type: ${prepared.mimeType}\r\n\r\n")
            }.toByteArray(Charsets.UTF_8)

            val hasThumb = prepared.thumbnailFile.exists() && prepared.thumbnailFile.length() > 0L
            val thumbHeader = if (hasThumb) {
                buildString {
                    append("\r\n--").append(boundary).append("\r\n")
                    append("Content-Disposition: form-data; name=\"thumbnail\"; filename=\"thumb.jpg\"\r\n")
                    append("Content-Type: image/jpeg\r\n\r\n")
                }.toByteArray(Charsets.UTF_8)
            } else {
                ByteArray(0)
            }

            val closingFooter = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)
            val totalBytes = fieldsAndPhotoHeader.size +
                prepared.imageFile.length() +
                thumbHeader.size +
                (if (hasThumb) prepared.thumbnailFile.length() else 0L) +
                closingFooter.size

            Log.d(
                TAG,
                "POST $endpoint | purpose=$purpose | photoBytes=${prepared.imageFile.length()} | mime=${prepared.mimeType}"
            )
            connection.setFixedLengthStreamingMode(totalBytes)

            DataOutputStream(BufferedOutputStream(connection.outputStream)).use { out ->
                out.write(fieldsAndPhotoHeader)
                var uploaded = fieldsAndPhotoHeader.size.toLong()
                val buffer = ByteArray(8192)

                FileInputStream(prepared.imageFile).use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        uploaded += read
                        val pct = ((uploaded * 100L) / totalBytes).toInt().coerceIn(0, 99)
                        onProgress(pct)
                    }
                }

                if (hasThumb) {
                    out.write(thumbHeader)
                    FileInputStream(prepared.thumbnailFile).use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                        }
                    }
                }

                out.write(closingFooter)
                out.flush()
            }

            onProgress(100)

            val statusCode = connection.responseCode
            val stream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
            val bodyText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            Log.d(TAG, "Response POST $endpoint -> HTTP $statusCode | body=$bodyText")

            val json = try {
                if (bodyText.isNotBlank()) JSONObject(bodyText) else JSONObject()
            } catch (_: Exception) {
                JSONObject()
            }

            if (statusCode in 200..299 && json.optBoolean("ok", false)) {
                Result.success(json)
            } else {
                val errMsg = json.optString("error", "Photo upload failed (HTTP $statusCode).")
                Result.failure(IllegalStateException(errMsg))
            }
        } catch (ex: Exception) {
            Log.e(TAG, "POST $endpoint failed: ${ex.message}", ex)
            Result.failure(
                IllegalStateException(ex.localizedMessage ?: "Photo upload interrupted.")
            )
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun downloadPhoto(
        fullUrl: String,
        destinationFile: File,
        deviceId: String = "",
        authToken: String = ""
    ): Result<File> = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        val tempFile = File(destinationFile.parentFile, "${destinationFile.name}.tmp")

        try {
            destinationFile.parentFile?.let { if (!it.exists()) it.mkdirs() }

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
                    IllegalStateException("Photo download failed (HTTP $statusCode).")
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
                return@withContext Result.failure(IllegalStateException("Downloaded image is empty."))
            }

            if (destinationFile.exists()) destinationFile.delete()
            if (!tempFile.renameTo(destinationFile)) {
                tempFile.copyTo(destinationFile, overwrite = true)
                tempFile.delete()
            }

            Result.success(destinationFile)
        } catch (ex: Exception) {
            tempFile.delete()
            Result.failure(
                IllegalStateException(ex.localizedMessage ?: "Failed to download photo.")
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
        private const val TAG = "WALKIE_PHOTO"
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 45_000
    }
}
