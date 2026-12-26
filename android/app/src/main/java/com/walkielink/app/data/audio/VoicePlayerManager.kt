package com.walkielink.app.data.audio

import android.media.AudioAttributes
import android.media.MediaPlayer
import com.walkielink.app.data.model.PlaybackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

class VoicePlayerManager(private val scope: CoroutineScope) {

    private val lock = Any()
    private var mediaPlayer: MediaPlayer? = null
    private var progressJob: Job? = null

    private val _playbackState = MutableStateFlow(PlaybackState())
    val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    fun togglePlayback(
        messageId: String,
        localFilePath: String,
        fallbackDurationMs: Long,
        onError: (String) -> Unit
    ) {
        val current = _playbackState.value
        if (current.playingMessageId == messageId) {
            synchronized(lock) {
                val player = mediaPlayer
                if (player != null) {
                    if (current.isPlaying) {
                        try {
                            player.pause()
                        } catch (_: Exception) {
                        }
                        stopProgressLoop()
                        _playbackState.value = _playbackState.value.copy(
                            isPlaying = false,
                            positionMs = safeCurrentPosition(player)
                        )
                    } else {
                        try {
                            player.start()
                            _playbackState.value = _playbackState.value.copy(isPlaying = true)
                            startProgressLoop()
                        } catch (ex: Exception) {
                            releaseInternal()
                            onError(ex.localizedMessage ?: "Unable to resume audio.")
                        }
                    }
                    return
                }
            }
        }

        val file = File(localFilePath)
        if (!file.exists() || file.length() <= 0L) {
            onError("Voice file is not available locally.")
            return
        }

        synchronized(lock) {
            releaseInternal()

            val player = MediaPlayer()
            try {
                player.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                player.setDataSource(file.absolutePath)
                player.prepare()

                val duration = player.duration.takeIf { it > 0 }
                    ?: fallbackDurationMs.toInt().coerceAtLeast(1)

                player.setOnCompletionListener {
                    synchronized(lock) {
                        releaseInternal()
                    }
                }

                player.setOnErrorListener { _, _, _ ->
                    synchronized(lock) {
                        releaseInternal()
                    }
                    onError("Failed to play voice recording.")
                    true
                }

                player.start()
                mediaPlayer = player
                _playbackState.value = PlaybackState(
                    playingMessageId = messageId,
                    isPlaying = true,
                    positionMs = 0,
                    durationMs = duration
                )
                startProgressLoop()
            } catch (ex: Exception) {
                try {
                    player.release()
                } catch (_: Exception) {
                }
                mediaPlayer = null
                _playbackState.value = PlaybackState()
                onError(ex.localizedMessage ?: "Unable to play voice clip.")
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            releaseInternal()
        }
    }

    private fun startProgressLoop() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                val player = synchronized(lock) { mediaPlayer } ?: break
                val state = _playbackState.value
                if (!state.isPlaying) break
                _playbackState.value = state.copy(
                    positionMs = safeCurrentPosition(player)
                )
                delay(100)
            }
        }
    }

    private fun stopProgressLoop() {
        progressJob?.cancel()
        progressJob = null
    }

    private fun safeCurrentPosition(player: MediaPlayer): Int {
        return try {
            player.currentPosition.coerceAtLeast(0)
        } catch (_: Exception) {
            0
        }
    }

    private fun releaseInternal() {
        stopProgressLoop()
        mediaPlayer?.let { player ->
            try {
                if (player.isPlaying) {
                    player.stop()
                }
            } catch (_: Exception) {
            }
            try {
                player.reset()
                player.release()
            } catch (_: Exception) {
            }
        }
        mediaPlayer = null
        _playbackState.value = PlaybackState()
    }
}
