package com.walkielink.app.ui.chat.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.walkielink.app.data.media.PhotoProcessor
import com.walkielink.app.data.model.ChatMessage
import com.walkielink.app.data.model.ChatThemePreset
import com.walkielink.app.data.model.KnownDevice
import com.walkielink.app.data.model.PhotoTransferState
import com.walkielink.app.data.model.PlaybackState
import com.walkielink.app.data.model.VoiceDownloadState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.walkielink.app.ui.theme.AccentAmber
import com.walkielink.app.ui.theme.AccentAmberDark
import com.walkielink.app.ui.theme.AccentOrange
import com.walkielink.app.ui.theme.BgHull
import com.walkielink.app.ui.theme.BgSurfaceSoft
import com.walkielink.app.ui.theme.BorderGlass
import com.walkielink.app.ui.theme.BorderSlate
import com.walkielink.app.ui.theme.StatusOffline
import com.walkielink.app.ui.theme.StatusOnline
import com.walkielink.app.ui.theme.TextMuted
import com.walkielink.app.ui.theme.TextPrimary
import com.walkielink.app.ui.theme.VoiceTrackBg
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MessageBubble(
    message: ChatMessage,
    playbackState: PlaybackState,
    chatTheme: ChatThemePreset = ChatThemePreset.MIDNIGHT_DARK,
    knownDevices: List<KnownDevice> = emptyList(),
    onToggleVoicePlayback: (ChatMessage) -> Unit,
    onOpenPhoto: (ChatMessage) -> Unit = {},
    onRetryPhoto: (ChatMessage) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val timeFormatted = remember(message.timestamp) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(message.timestamp))
    }

    val bubbleShape = if (message.isFromMe) {
        RoundedCornerShape(topStart = 18.dp, topEnd = 4.dp, bottomStart = 18.dp, bottomEnd = 18.dp)
    } else {
        RoundedCornerShape(topStart = 4.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 18.dp)
    }
    val outgoingBrush = remember(chatTheme) {
        Brush.linearGradient(colors = listOf(chatTheme.outgoingStart, chatTheme.outgoingEnd))
    }
    val incomingBrush = remember(chatTheme) {
        Brush.linearGradient(colors = listOf(chatTheme.incomingBubbleBg, chatTheme.incomingBubbleBg))
    }
    val borderColor = if (message.isFromMe) Color.White.copy(alpha = 0.14f) else chatTheme.borderColor
    val senderLabel = remember(message, knownDevices) {
        if (message.isFromMe) "You" else message.resolveSenderDisplayName(knownDevices)
    }
    val senderColor = if (message.isFromMe) chatTheme.outgoingTextColor.copy(alpha = 0.85f) else chatTheme.accentColor
    val metaColor = if (message.isFromMe) chatTheme.outgoingTextColor.copy(alpha = 0.78f) else chatTheme.textMuted
    val bodyTextColor = if (message.isFromMe) chatTheme.outgoingTextColor else chatTheme.incomingTextColor

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = if (message.isFromMe) Arrangement.End else Arrangement.Start
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 120.dp, max = 304.dp)
                .clip(bubbleShape)
                .background(if (message.isFromMe) outgoingBrush else incomingBrush)
                .border(1.dp, borderColor, bubbleShape)
                .padding(horizontal = 13.dp, vertical = 9.dp)
        ) {
            if (!message.isFromMe) {
                Text(
                    text = senderLabel,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = senderColor,
                    fontSize = 11.sp,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
            }

            when (message.type) {
                "voice" -> {
                    VoiceClipContent(
                        message = message,
                        playbackState = playbackState,
                        isFromMe = message.isFromMe,
                        chatTheme = chatTheme,
                        onTogglePlay = { onToggleVoicePlayback(message) }
                    )
                }
                "photo" -> {
                    PhotoMessageContent(
                        message = message,
                        textColor = bodyTextColor,
                        metaColor = metaColor,
                        onOpenPhoto = { onOpenPhoto(message) },
                        onRetryPhoto = { onRetryPhoto(message) }
                    )
                }
                else -> {
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = bodyTextColor,
                        fontWeight = if (message.isFromMe) FontWeight.Medium else FontWeight.Normal
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = timeFormatted,
                style = MaterialTheme.typography.labelMedium,
                color = metaColor,
                fontSize = 10.sp,
                modifier = Modifier.align(if (message.isFromMe) Alignment.End else Alignment.Start)
            )
        }
    }
}

@Composable
private fun PhotoMessageContent(
    message: ChatMessage,
    textColor: Color,
    metaColor: Color,
    onOpenPhoto: () -> Unit,
    onRetryPhoto: () -> Unit
) {
    val previewPath = message.localThumbnailPath ?: message.localImagePath
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = previewPath) {
        value = withContext(Dispatchers.IO) {
            previewPath?.let { PhotoProcessor.decodeBitmapSafely(it, 720) }
        }
    }

    val isUploading = message.photoTransferState == PhotoTransferState.UPLOADING
    val isDownloading = message.photoTransferState == PhotoTransferState.DOWNLOADING
    val isUploadFailed = message.photoTransferState == PhotoTransferState.UPLOAD_FAILED
    val isDownloadFailed = message.photoTransferState == PhotoTransferState.DOWNLOAD_FAILED
    val canOpenFull = !isUploadFailed && !isDownloadFailed &&
        (message.localImagePath != null || !message.imageUrl.isNullOrBlank())

    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(BgHull)
                .border(1.dp, BorderSlate, RoundedCornerShape(8.dp))
                .clickable(enabled = canOpenFull && bitmap != null, onClick = onOpenPhoto),
            contentAlignment = Alignment.Center
        ) {
            val bmp = bitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = message.text.ifBlank { "Shared photo" },
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else if (isDownloadFailed) {
                Text(
                    text = "Photo download failed",
                    style = MaterialTheme.typography.bodyMedium,
                    color = StatusOffline
                )
            } else {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    color = AccentAmber,
                    strokeWidth = 2.5.dp
                )
            }

            if (isUploading) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.68f))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Column {
                        Text(
                            text = "Uploading · ${message.uploadProgress}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = AccentAmber
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { (message.uploadProgress / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = AccentAmber,
                            trackColor = VoiceTrackBg
                        )
                    }
                }
            } else if (isDownloading && bmp != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.68f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "Downloading photo...",
                        style = MaterialTheme.typography.labelMedium,
                        color = AccentAmber
                    )
                }
            }
        }

        if (isUploadFailed || isDownloadFailed) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isUploadFailed) "Upload failed" else "Download failed",
                    style = MaterialTheme.typography.labelMedium,
                    color = StatusOffline
                )
                OutlinedButton(
                    onClick = onRetryPhoto,
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Retry", color = AccentAmber)
                }
            }
        }

        if (message.text.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = message.text,
                style = MaterialTheme.typography.bodyLarge,
                color = textColor
            )
        }

        Spacer(modifier = Modifier.height(4.dp))
        val metaParts = buildList {
            if (message.imageSizeBytes > 0L) add(formatPhotoSize(message.imageSizeBytes))
            when (message.photoTransferState) {
                PhotoTransferState.UPLOADING -> add("Sending...")
                PhotoTransferState.DOWNLOADING -> add("Fetching...")
                PhotoTransferState.READY -> if (canOpenFull) add("Tap to view")
                else -> {}
            }
        }
        if (metaParts.isNotEmpty()) {
            Text(
                text = metaParts.joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = metaColor
            )
        }
    }
}

private fun formatPhotoSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val kb = bytes / 1024.0
    return if (kb >= 1024.0) {
        String.format(Locale.US, "%.1f MB", kb / 1024.0)
    } else {
        "${kb.toInt().coerceAtLeast(1)} KB"
    }
}

@Composable
private fun VoiceClipContent(
    message: ChatMessage,
    playbackState: PlaybackState,
    isFromMe: Boolean,
    chatTheme: ChatThemePreset,
    onTogglePlay: () -> Unit
) {
    val isActiveTrack = playbackState.playingMessageId == message.id
    val isPlaying = isActiveTrack && playbackState.isPlaying
    val isDownloading = message.downloadState == VoiceDownloadState.DOWNLOADING
    val isFailed = message.downloadState == VoiceDownloadState.FAILED

    val totalMs = if (isActiveTrack && playbackState.durationMs > 0) {
        playbackState.durationMs.toLong()
    } else {
        message.durationMs.coerceAtLeast(1000L)
    }
    val currentPosMs = if (isActiveTrack) playbackState.positionMs.toLong() else 0L
    val progress = if (totalMs > 0L) (currentPosMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f) else 0f

    val statusSubtitle = when {
        isDownloading -> "Fetching..."
        isFailed -> "Failed · Tap retry"
        isActiveTrack -> "${formatDuration(currentPosMs)} / ${formatDuration(message.durationMs)}"
        else -> formatDuration(message.durationMs)
    }

    val buttonBg = when {
        isFailed -> BgHull
        isFromMe -> chatTheme.outgoingTextColor.copy(alpha = 0.22f)
        else -> StatusOnline.copy(alpha = 0.18f)
    }
    val iconColor = when {
        isFailed -> StatusOffline
        isFromMe -> chatTheme.outgoingTextColor
        else -> StatusOnline
    }
    val activeBarColor = if (isFromMe) chatTheme.outgoingTextColor else StatusOnline
    val idleBarColor = if (isFromMe) chatTheme.outgoingTextColor.copy(alpha = 0.35f) else chatTheme.textMuted.copy(alpha = 0.35f)

    // Deterministic pattern derived from message ID (no random flicker, unique per clip)
    val barHeights = remember(message.id) {
        val base = floatArrayOf(0.35f, 0.72f, 0.48f, 0.92f, 0.60f, 0.84f, 0.42f, 0.76f, 0.55f, 0.96f, 0.65f, 0.40f, 0.82f, 0.50f, 0.70f, 0.38f)
        val shift = (message.id.hashCode() and 0x0F)
        FloatArray(base.size) { i -> base[(i + shift) % base.size] }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(buttonBg)
                .clickable(enabled = !isDownloading, onClick = onTogglePlay),
            contentAlignment = Alignment.Center
        ) {
            when {
                isDownloading -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = iconColor,
                        strokeWidth = 2.dp
                    )
                }
                isFailed -> {
                    Text("!", style = MaterialTheme.typography.titleMedium, color = StatusOffline)
                }
                isPlaying -> {
                    PauseGlyph(color = iconColor, modifier = Modifier.size(16.dp))
                }
                else -> {
                    PlayGlyph(color = iconColor, modifier = Modifier.size(16.dp))
                }
            }
        }

        Spacer(modifier = Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp)
            ) {
                val count = barHeights.size
                val slotW = size.width / count
                val barW = (slotW * 0.54f).coerceAtLeast(2.dp.toPx())
                for (i in 0 until count) {
                    val normPos = (i + 0.5f) / count.toFloat()
                    val filled = normPos <= progress
                    val barH = (size.height * barHeights[i]).coerceAtLeast(4.dp.toPx())
                    val top = (size.height - barH) / 2f
                    drawRoundRect(
                        color = if (filled) activeBarColor else idleBarColor,
                        topLeft = Offset(i * slotW + (slotW - barW) / 2f, top),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                    )
                }
            }
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = statusSubtitle,
                style = MaterialTheme.typography.labelMedium,
                color = if (isFailed) StatusOffline else if (isFromMe) Color.White.copy(alpha = 0.85f) else TextMuted,
                fontSize = 10.sp
            )
        }
    }
}

@Composable
private fun PlayGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val path = Path().apply {
            moveTo(size.width * 0.25f, size.height * 0.14f)
            lineTo(size.width * 0.88f, size.height * 0.50f)
            lineTo(size.width * 0.25f, size.height * 0.86f)
            close()
        }
        drawPath(path = path, color = color)
    }
}

@Composable
private fun PauseGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val barWidth = size.width * 0.24f
        val barHeight = size.height * 0.70f
        val top = size.height * 0.15f
        drawRect(
            color = color,
            topLeft = Offset(size.width * 0.22f, top),
            size = Size(barWidth, barHeight)
        )
        drawRect(
            color = color,
            topLeft = Offset(size.width * 0.56f, top),
            size = Size(barWidth, barHeight)
        )
    }
}
