package com.walkielink.app.data.audio

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import java.io.File
import java.util.UUID

sealed interface StopRecordingResult {
    data class Success(val file: File, val durationMs: Long) : StopRecordingResult
    data object TooShort : StopRecordingResult
    data class Failed(val error: String) : StopRecordingResult
}

class VoiceRecorderManager(private val context: Context) {

    private val lock = Any()
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var startElapsedMs: Long = 0L
    private var onMaxDurationCallback: (() -> Unit)? = null

    fun setOnMaxDurationReachedListener(callback: (() -> Unit)?) {
        synchronized(lock) {
            onMaxDurationCallback = callback
        }
    }

    fun startRecording(): Result<Unit> {
        synchronized(lock) {
            releaseInternal(deleteOutput = true)

            val recordingsDir = File(context.cacheDir, "ptt_recordings").apply {
                if (!exists()) mkdirs()
            }
            val targetFile = File(recordingsDir, "rec_${UUID.randomUUID()}.m4a")

            val newRecorder = createMediaRecorder()
            return try {
                newRecorder.apply {
                    setAudioSource(MediaRecorder.AudioSource.MIC)
                    setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    setAudioSamplingRate(44100)
                    setAudioEncodingBitRate(64000)
                    setAudioChannels(1)
                    setMaxDuration(MAX_RECORDING_DURATION_MS)
                    setOutputFile(targetFile.absolutePath)
                    setOnInfoListener { _, what, _ ->
                        if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) {
                            onMaxDurationCallback?.invoke()
                        }
                    }
                    prepare()
                    start()
                }
                recorder = newRecorder
                outputFile = targetFile
                startElapsedMs = SystemClock.elapsedRealtime()
                Result.success(Unit)
            } catch (ex: Exception) {
                try {
                    newRecorder.reset()
                    newRecorder.release()
                } catch (_: Exception) {
                }
                targetFile.delete()
                recorder = null
                outputFile = null
                Result.failure(
                    IllegalStateException(
                        ex.localizedMessage ?: "Unable to start microphone recording."
                    )
                )
            }
        }
    }

    fun stopRecording(): StopRecordingResult {
        synchronized(lock) {
            val activeRecorder = recorder ?: return StopRecordingResult.Failed("Recorder is not active.")
            val file = outputFile
            val elapsedMs = (SystemClock.elapsedRealtime() - startElapsedMs).coerceAtLeast(0L)

            var stopFailed = false
            try {
                activeRecorder.stop()
            } catch (_: RuntimeException) {
                // MediaRecorder.stop() throws RuntimeException if released before audio frames flush
                stopFailed = true
            } catch (_: Exception) {
                stopFailed = true
            } finally {
                try {
                    activeRecorder.reset()
                    activeRecorder.release()
                } catch (_: Exception) {
                }
                recorder = null
                outputFile = null
            }

            if (stopFailed || elapsedMs < MIN_RECORDING_DURATION_MS) {
                file?.delete()
                return StopRecordingResult.TooShort
            }

            if (file == null || !file.exists() || file.length() < MIN_VALID_BYTES) {
                file?.delete()
                return StopRecordingResult.TooShort
            }

            return StopRecordingResult.Success(file = file, durationMs = elapsedMs)
        }
    }

    fun cancelRecording() {
        synchronized(lock) {
            releaseInternal(deleteOutput = true)
        }
    }

    fun getNormalizedAmplitude(): Float {
        synchronized(lock) {
            val activeRecorder = recorder ?: return 0f
            return try {
                (activeRecorder.maxAmplitude.toFloat() / 32767f).coerceIn(0f, 1f)
            } catch (_: Exception) {
                0f
            }
        }
    }

    fun getCurrentElapsedMs(): Long {
        synchronized(lock) {
            if (recorder == null) return 0L
            return (SystemClock.elapsedRealtime() - startElapsedMs).coerceAtLeast(0L)
        }
    }

    private fun createMediaRecorder(): MediaRecorder {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
    }

    private fun releaseInternal(deleteOutput: Boolean) {
        recorder?.let { active ->
            try {
                active.stop()
            } catch (_: Exception) {
            }
            try {
                active.reset()
                active.release()
            } catch (_: Exception) {
            }
        }
        recorder = null
        if (deleteOutput) {
            outputFile?.delete()
        }
        outputFile = null
        startElapsedMs = 0L
    }

    companion object {
        const val MIN_RECORDING_DURATION_MS = 450L
        const val MAX_RECORDING_DURATION_MS = 90_000
        private const val MIN_VALID_BYTES = 512L
    }
}
