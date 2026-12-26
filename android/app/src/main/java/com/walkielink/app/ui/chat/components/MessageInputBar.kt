package com.walkielink.app.ui.chat.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.walkielink.app.data.model.ChatThemePreset
import com.walkielink.app.data.model.PttState
import com.walkielink.app.ui.components.MicVectorIcon
import com.walkielink.app.ui.components.PhotoVectorIcon
import com.walkielink.app.ui.components.SendVectorIcon
import com.walkielink.app.ui.theme.AccentAmber
import com.walkielink.app.ui.theme.AccentAmberDark
import com.walkielink.app.ui.theme.BgHull
import com.walkielink.app.ui.theme.BgPanel
import com.walkielink.app.ui.theme.BgPanelElevated
import com.walkielink.app.ui.theme.BorderGlass
import com.walkielink.app.ui.theme.RecordingRed
import com.walkielink.app.ui.theme.RecordingRedSurface
import com.walkielink.app.ui.theme.TextMuted
import com.walkielink.app.ui.theme.TextPrimary
import com.walkielink.app.ui.theme.VoiceTrackBg

@Composable
fun MessageInputBar(
    isConnected: Boolean,
    isSending: Boolean,
    clipState: PttState,
    isLivePttBusy: Boolean,
    hasMicPermission: Boolean,
    audioLevel: Float = 0f,
    placeholderText: String = "Message...",
    chatTheme: ChatThemePreset = ChatThemePreset.MIDNIGHT_DARK,
    onRequestMicPermission: () -> Unit,
    onStartClipRecording: () -> Unit,
    onStopAndSendClip: () -> Unit,
    onCancelClipRecording: () -> Unit,
    onOpenPhotoPicker: () -> Unit,
    onSend: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var draft by rememberSaveable { mutableStateOf("") }
    val haptic = LocalHapticFeedback.current
    val canSend = isConnected && !isSending && draft.trim().isNotEmpty()
    val isClipRecording = clipState is PttState.Recording
    val isClipUploading = clipState is PttState.Uploading
    val canHoldClip = isConnected && !isLivePttBusy && !isClipUploading

    fun submitDraft() {
        val text = draft.trim()
        if (text.isNotEmpty() && isConnected && !isSending) {
            onSend(text)
            draft = ""
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(chatTheme.panelBg)
            .padding(top = 8.dp)
    ) {
        if (clipState is PttState.Recording) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(RecordingRedSurface)
                    .border(1.dp, RecordingRed.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(RecordingRed)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Recording voice clip · ${formatDuration(clipState.elapsedMs)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextPrimary
                    )
                }
                Box(
                    modifier = Modifier
                        .width(44.dp)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(VoiceTrackBg)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(audioLevel.coerceIn(0.08f, 1f))
                            .height(6.dp)
                            .background(RecordingRed)
                    )
                }
            }
        } else if (clipState is PttState.Uploading) {
            Column(modifier = Modifier.padding(bottom = 8.dp)) {
                Text(
                    text = "Uploading voice clip · ${clipState.progressPercent}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = AccentAmber
                )
                Spacer(modifier = Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { (clipState.progressPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = AccentAmber,
                    trackColor = VoiceTrackBg
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val canPickPhoto = isConnected && !isClipRecording && !isClipUploading
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(chatTheme.incomingBubbleBg)
                    .border(1.dp, chatTheme.borderColor, CircleShape)
                    .semantics { contentDescription = "Attach photo" }
                    .clickable(enabled = canPickPhoto, role = Role.Button, onClick = onOpenPhotoPicker),
                contentAlignment = Alignment.Center
            ) {
                PhotoVectorIcon(
                    color = if (canPickPhoto) chatTheme.textPrimary else chatTheme.textMuted,
                    modifier = Modifier.size(18.dp)
                )
            }

            OutlinedTextField(
                value = draft,
                onValueChange = { if (it.length <= 1000) draft = it },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp),
                maxLines = 4,
                placeholder = {
                    Text(
                        text = if (isConnected) placeholderText else "Connect server to send...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = chatTheme.textMuted
                    )
                },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = chatTheme.textPrimary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submitDraft() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = chatTheme.fieldBg,
                    unfocusedContainerColor = chatTheme.fieldBg,
                    focusedBorderColor = chatTheme.accentColor.copy(alpha = 0.7f),
                    unfocusedBorderColor = chatTheme.borderColor,
                    cursorColor = chatTheme.accentColor
                ),
                shape = RoundedCornerShape(22.dp)
            )

            // Hold-to-record voice clip button
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(if (isClipRecording) RecordingRed else chatTheme.incomingBubbleBg)
                    .border(
                        width = 1.dp,
                        color = if (isClipRecording) RecordingRed else chatTheme.borderColor,
                        shape = CircleShape
                    )
                    .semantics { contentDescription = "Hold to record voice clip" }
                    .pointerInput(canHoldClip, hasMicPermission) {
                        detectTapGestures(
                            onPress = {
                                if (!canHoldClip) return@detectTapGestures
                                if (!hasMicPermission) {
                                    onRequestMicPermission()
                                    return@detectTapGestures
                                }
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onStartClipRecording()
                                val released = tryAwaitRelease()
                                if (released) {
                                    onStopAndSendClip()
                                } else {
                                    onCancelClipRecording()
                                }
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                MicVectorIcon(
                    color = when {
                        isClipRecording -> TextPrimary
                        canHoldClip -> chatTheme.textPrimary
                        else -> chatTheme.textMuted
                    },
                    modifier = Modifier.size(18.dp)
                )
            }

            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(if (canSend) chatTheme.accentColor else chatTheme.incomingBubbleBg)
                    .border(1.dp, if (canSend) chatTheme.accentColor else chatTheme.borderColor, CircleShape)
                    .semantics { contentDescription = "Send message" }
                    .clickable(enabled = canSend, role = Role.Button, onClick = { submitDraft() }),
                contentAlignment = Alignment.Center
            ) {
                SendVectorIcon(
                    color = if (canSend) chatTheme.dockSelectedText else chatTheme.textMuted,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}
