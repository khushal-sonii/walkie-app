package com.walkielink.app.data.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class PreparedPhoto(
    val imageFile: File,
    val thumbnailFile: File,
    val mimeType: String,
    val sizeBytes: Long
)

class PhotoProcessor(private val appContext: Context) {

    private val cameraTempDir: File by lazy {
        File(appContext.cacheDir, "camera_captures").apply { if (!exists()) mkdirs() }
    }

    private val outboxDir: File by lazy {
        File(appContext.cacheDir, "photo_outbox").apply { if (!exists()) mkdirs() }
    }

    fun createCameraCaptureUri(): Pair<Uri, File> {
        val file = File(cameraTempDir, "cam_${System.currentTimeMillis()}_${UUID.randomUUID()}.jpg")
        val uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            file
        )
        return uri to file
    }

    suspend fun preparePhotoForUpload(sourceUri: Uri): Result<PreparedPhoto> = withContext(Dispatchers.IO) {
        try {
            val resolver = appContext.contentResolver
            val declaredMime = resolver.getType(sourceUri)?.lowercase()
            if (declaredMime != null && declaredMime !in ALLOWED_SOURCE_MIMES) {
                return@withContext Result.failure(
                    IllegalArgumentException("Unsupported image format ($declaredMime). Use JPEG, PNG, or WebP.")
                )
            }

            // Copy stream once to temp file so we can safely read bounds, EXIF, and pixels without altering original
            val rawCopy = File(outboxDir, "raw_${UUID.randomUUID()}")
            resolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(rawCopy).use { output ->
                    input.copyTo(output)
                }
            } ?: return@withContext Result.failure(
                IllegalStateException("Unable to read selected image.")
            )

            try {
                if (rawCopy.length() < 32L) {
                    return@withContext Result.failure(IllegalArgumentException("Image file is empty or corrupted."))
                }

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(rawCopy.absolutePath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    return@withContext Result.failure(IllegalArgumentException("Corrupted or unreadable image file."))
                }

                val detectedMime = bounds.outMimeType?.lowercase() ?: declaredMime ?: "image/jpeg"
                if (detectedMime !in ALLOWED_SOURCE_MIMES) {
                    return@withContext Result.failure(
                        IllegalArgumentException("Unsupported image format ($detectedMime). Use JPEG, PNG, or WebP.")
                    )
                }

                // Decode with safe downsampling to avoid OOM while keeping high resolution (max 1920px)
                val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, MAX_FULL_EDGE_PX)
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val sampledBitmap = BitmapFactory.decodeFile(rawCopy.absolutePath, decodeOpts)
                    ?: return@withContext Result.failure(IllegalArgumentException("Failed to decode image."))

                val orientation = try {
                    ExifInterface(rawCopy.absolutePath).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                } catch (_: Exception) {
                    ExifInterface.ORIENTATION_NORMAL
                }

                val oriented = applyExifOrientation(sampledBitmap, orientation)
                if (oriented !== sampledBitmap) {
                    sampledBitmap.recycle()
                }

                val finalFullBitmap = scaleDownIfNeeded(oriented, MAX_FULL_EDGE_PX)
                if (finalFullBitmap !== oriented) {
                    oriented.recycle()
                }

                val (format, outMime, ext) = chooseOutputFormat(detectedMime, finalFullBitmap.hasAlpha())
                val outImageFile = File(outboxDir, "img_${UUID.randomUUID()}.$ext")
                writeCompressedImageUnderLimit(finalFullBitmap, format, outImageFile)

                // Generate crisp 480px thumbnail for chat previews
                val thumbBitmap = scaleDownIfNeeded(finalFullBitmap, MAX_THUMB_EDGE_PX)
                val thumbFile = File(outboxDir, "thumb_${UUID.randomUUID()}.jpg")
                FileOutputStream(thumbFile).use { out ->
                    thumbBitmap.compress(Bitmap.CompressFormat.JPEG, 76, out)
                }
                if (thumbBitmap !== finalFullBitmap) {
                    thumbBitmap.recycle()
                }
                finalFullBitmap.recycle()

                Result.success(
                    PreparedPhoto(
                        imageFile = outImageFile,
                        thumbnailFile = thumbFile,
                        mimeType = outMime,
                        sizeBytes = outImageFile.length()
                    )
                )
            } finally {
                rawCopy.delete()
            }
        } catch (ex: Exception) {
            Result.failure(
                IllegalStateException(ex.localizedMessage ?: "Failed to optimize image.")
            )
        }
    }

    suspend fun savePhotoToGallery(localFile: File, mimeType: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (!localFile.exists() || localFile.length() <= 0L) {
                return@withContext Result.failure(IllegalStateException("Image is not downloaded yet."))
            }

            val ext = when (mimeType.lowercase()) {
                "image/png" -> "png"
                "image/webp" -> "webp"
                else -> "jpg"
            }
            val fileName = "WalkieLink_${System.currentTimeMillis()}.$ext"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, mimeType)
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/WalkieLink")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = appContext.contentResolver
                val itemUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return@withContext Result.failure(IllegalStateException("Could not create MediaStore entry."))

                try {
                    resolver.openOutputStream(itemUri)?.use { out ->
                        localFile.inputStream().use { input -> input.copyTo(out) }
                    } ?: throw IllegalStateException("Could not open gallery output stream.")

                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(itemUri, values, null, null)
                } catch (ex: Exception) {
                    resolver.delete(itemUri, null, null)
                    throw ex
                }

                Result.success("Saved to Pictures/WalkieLink/$fileName")
            } else {
                @Suppress("DEPRECATION")
                val picturesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                val targetDir = File(picturesDir, "WalkieLink").apply { if (!exists()) mkdirs() }
                val destFile = File(targetDir, fileName)
                localFile.copyTo(destFile, overwrite = true)
                MediaScannerConnection.scanFile(
                    appContext,
                    arrayOf(destFile.absolutePath),
                    arrayOf(mimeType),
                    null
                )
                Result.success("Saved to Pictures/WalkieLink/$fileName")
            }
        } catch (ex: Exception) {
            Result.failure(
                IllegalStateException(ex.localizedMessage ?: "Failed to save image to gallery.")
            )
        }
    }

    private fun chooseOutputFormat(
        sourceMime: String,
        hasAlpha: Boolean
    ): Triple<Bitmap.CompressFormat, String, String> {
        return when {
            sourceMime == "image/png" && hasAlpha ->
                Triple(Bitmap.CompressFormat.PNG, "image/png", "png")
            sourceMime == "image/webp" -> {
                @Suppress("DEPRECATION")
                val webpFmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    Bitmap.CompressFormat.WEBP
                }
                Triple(webpFmt, "image/webp", "webp")
            }
            else -> Triple(Bitmap.CompressFormat.JPEG, "image/jpeg", "jpg")
        }
    }

    private fun writeCompressedImageUnderLimit(
        bitmap: Bitmap,
        format: Bitmap.CompressFormat,
        outFile: File
    ) {
        if (format == Bitmap.CompressFormat.PNG) {
            val stream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            val bytes = stream.toByteArray()
            if (bytes.size <= MAX_UPLOAD_BYTES) {
                FileOutputStream(outFile).use { it.write(bytes) }
                return
            }
            // Fallback to JPEG if lossless PNG exceeds 10 MB
            writeCompressedImageUnderLimit(bitmap, Bitmap.CompressFormat.JPEG, outFile)
            return
        }

        var quality = 86
        while (quality >= 45) {
            val stream = ByteArrayOutputStream()
            bitmap.compress(format, quality, stream)
            val bytes = stream.toByteArray()
            if (bytes.size <= MAX_UPLOAD_BYTES || quality == 45) {
                FileOutputStream(outFile).use { it.write(bytes) }
                return
            }
            quality -= 10
        }
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val longest = maxOf(w, h)
        if (longest <= maxEdge) return bitmap

        val ratio = maxEdge.toFloat() / longest.toFloat()
        val targetW = (w * ratio).toInt().coerceAtLeast(1)
        val targetH = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun calculateInSampleSize(width: Int, height: Int, reqMaxEdge: Int): Int {
        var inSampleSize = 1
        while ((width / inSampleSize) > reqMaxEdge * 2 || (height / inSampleSize) > reqMaxEdge * 2) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    companion object {
        private const val MAX_FULL_EDGE_PX = 1920
        private const val MAX_THUMB_EDGE_PX = 480
        private const val MAX_UPLOAD_BYTES = 9_500_000
        private val ALLOWED_SOURCE_MIMES = setOf(
            "image/jpeg",
            "image/jpg",
            "image/png",
            "image/webp"
        )

        fun decodeBitmapSafely(filePath: String, maxEdgePx: Int): Bitmap? {
            return try {
                val file = File(filePath)
                if (!file.exists() || file.length() <= 0L) return null

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(filePath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

                var sample = 1
                while ((bounds.outWidth / sample) > maxEdgePx * 2 ||
                    (bounds.outHeight / sample) > maxEdgePx * 2
                ) {
                    sample *= 2
                }

                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(filePath, opts)
            } catch (_: Exception) {
                null
            }
        }
    }
}
