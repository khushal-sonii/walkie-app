package com.walkielink.app.ui.chat.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.walkielink.app.data.model.LivePttState
import com.walkielink.app.ui.theme.AccentAmber
import com.walkielink.app.ui.theme.BgHull
import com.walkielink.app.ui.theme.BgPanelElevated
import com.walkielink.app.ui.theme.BorderSlate
import com.walkielink.app.ui.theme.BusyAmberSurface
import com.walkielink.app.ui.theme.ErrorSurface
import com.walkielink.app.ui.theme.ListeningGreenSurface
import com.walkielink.app.ui.theme.RecordingRed
import com.walkielink.app.ui.theme.RecordingRedSurface
import com.walkielink.app.ui.theme.StatusOffline
import com.walkielink.app.ui.theme.StatusOnline
import com.walkielink.app.ui.theme.TextMuted
import com.walkielink.app.ui.theme.TextPrimary

@Composable
fun PttButton(
    livePttState: LivePttState,
    activeChannelName: String = "General",
    isConnected: Boolean,
    isClipBusy: Boolean,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    onStartLivePtt: () -> Unit,
    onReleaseLivePtt: () -> Unit,
    onOfflineTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val isTransmitting = livePttState is LivePttState.Transmitting
    val isListening = livePttState is LivePttState.Listening
    val isRequesting = livePttState is LivePttState.Requesting
    val isBusy = livePttState is LivePttState.Busy
    val isFailed = livePttState is LivePttState.ConnectionFailed
    val isLiveActive = isTransmitting || isListening

    val pulseAlpha = if (isLiveActive || isRequesting) {
        val transition = rememberInfiniteTransition(label = "live_ptt_pulse")
        val animated by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 550),
                repeatMode = RepeatMode.Reverse
            ),
            label = "live_ptt_alpha"
        )
        animated
    } else {
        1f
    }

    val containerBg = when (livePttState) {
        is LivePttState.Transmitting -> RecordingRedSurface
        is LivePttState.Listening -> ListeningGreenSurface
        is LivePttState.Busy,
        LivePttState.Requesting -> BusyAmberSurface
        is LivePttState.ConnectionFailed -> ErrorSurface
        LivePttState.Ready -> BgPanelElevated
        LivePttState.Disconnected -> BgHull
    }

    val borderColor = when (livePttState) {
        is LivePttState.Transmitting -> RecordingRed.copy(alpha = pulseAlpha)
        is LivePttState.Listening -> StatusOnline.copy(alpha = pulseAlpha)
        is LivePttState.ConnectionFailed -> StatusOffline
        is LivePttState.Busy,
        LivePttState.Requesting -> AccentAmber
        LivePttState.Ready -> AccentAmber
        LivePttState.Disconnected -> BorderSlate
    }

    val safeBusySpeaker = if (livePttState is LivePttState.Busy) {
        livePttState.speakerDeviceId.takeUnless { it.isBlank() || it.equals("null", ignoreCase = true) }
            ?: "another unit"
    } else ""

    val safeListenSpeaker = if (livePttState is LivePttState.Listening) {
        livePttState.speakerDeviceId.takeUnless { it.isBlank() || it.equals("null", ignoreCase = true) }
            ?: "peer"
    } else ""

    val headlineText = when (livePttState) {
        LivePttState.Disconnected -> "OFFLINE · #$activeChannelName"
        LivePttState.Ready -> if (!hasMicPermission) "ALLOW MIC · HOLD TO TALK" else "READY · #$activeChannelName"
        LivePttState.Requesting -> "REQUESTING MIC · #$activeChannelName"
        is LivePttState.Transmitting -> {
            val statusPart = if (livePttState.iceState == "connected") "LIVE" else "CONNECTING"
            "TRANSMITTING · #$activeChannelName · $statusPart"
        }
        is LivePttState.Listening -> {
            val statusPart = if (livePttState.iceState == "connected") "LIVE" else "CONNECTING"
            "RECEIVING · $safeListenSpeaker · $statusPart"
        }
        is LivePttState.Busy -> "BUSY · $safeBusySpeaker"
        is LivePttState.ConnectionFailed -> "AUDIO ERROR · #$activeChannelName"
    }

    val sublineText = when (livePttState) {
        LivePttState.Disconnected -> "Connect to relay server for live Walkie PTT"
        LivePttState.Ready -> if (isClipBusy) "Finish voice clip before holding PTT" else "Press and hold to talk live · Release to listen"
        LivePttState.Requesting -> "Acquiring speaker floor..."
        is LivePttState.Transmitting -> {
            val listenersLabel = if (livePttState.activeListeners == 1) "1 listener" else "${livePttState.activeListeners} listeners"
            "${formatDuration(livePttState.elapsedMs)} · $listenersLabel · WebRTC ${livePttState.iceState}"
        }
        is LivePttState.Listening -> "Speaking on #$activeChannelName: $safeListenSpeaker"
        is LivePttState.Busy -> "Channel occupied by $safeBusySpeaker"
        is LivePttState.ConnectionFailed -> livePttState.reason
    }

    val headlineColor = when (livePttState) {
        is LivePttState.Transmitting -> TextPrimary
        is LivePttState.Listening -> StatusOnline
        is LivePttState.ConnectionFailed -> StatusOffline
        is LivePttState.Busy,
        LivePttState.Requesting -> AccentAmber
        LivePttState.Ready -> StatusOnline
        LivePttState.Disconnected -> TextMuted
    }

    val dotColor = when (livePttState) {
        is LivePttState.Transmitting -> RecordingRed.copy(alpha = pulseAlpha)
        is LivePttState.Listening -> StatusOnline.copy(alpha = pulseAlpha)
        is LivePttState.Requesting -> AccentAmber.copy(alpha = pulseAlpha)
        is LivePttState.ConnectionFailed -> StatusOffline
        LivePttState.Ready -> if (isConnected) StatusOnline else null
        else -> null
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(containerBg)
            .border(
                width = if (isLiveActive) 2.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(12.dp)
            )
            .pointerInput(isConnected, isClipBusy, hasMicPermission) {
                detectTapGestures(
                    onPress = {
                        if (!isConnected) {
                            onOfflineTap()
                            return@detectTapGestures
                        }
                        if (!hasMicPermission) {
                            onRequestMicPermission()
                            return@detectTapGestures
                        }
                        if (isClipBusy) {
                            return@detectTapGestures
                        }

                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onStartLivePtt()
                        tryAwaitRelease()
                        onReleaseLivePtt()
                    }
                )
            }
            .padding(horizontal = 16.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Spacer(modifier = Modifier.width(10.dp))
            } else {
                MicGlyph(
                    color = if (isConnected && !isBusy && !isFailed) AccentAmber else TextMuted,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
            }

            Text(
                text = headlineText,
                style = MaterialTheme.typography.labelLarge,
                color = headlineColor
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = sublineText,
            style = MaterialTheme.typography.labelMedium,
            color = TextMuted
        )
    }
}

@Composable
private fun MicGlyph(
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeWidth = w * 0.1f

        val capsuleW = w * 0.38f
        val capsuleH = h * 0.48f
        val capsuleLeft = (w - capsuleW) / 2f
        val capsuleTop = h * 0.08f
        drawRoundRect(
            color = color,
            topLeft = Offset(capsuleLeft, capsuleTop),
            size = Size(capsuleW, capsuleH),
            cornerRadius = CornerRadius(capsuleW / 2f, capsuleW / 2f)
        )

        val arcPadding = w * 0.18f
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(arcPadding, h * 0.25f),
            size = Size(w - arcPadding * 2f, h * 0.48f),
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
        )

        drawLine(
            color = color,
            start = Offset(w / 2f, h * 0.73f),
            end = Offset(w / 2f, h * 0.90f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
        drawLine(
            color = color,
            start = Offset(w * 0.30f, h * 0.90f),
            end = Offset(w * 0.70f, h * 0.90f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
    }
}

fun formatDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "%02d:%02d".format(minutes, seconds)
}
