package com.walkielink.app.ui.messages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.walkielink.app.data.model.ChatMessage
import com.walkielink.app.data.model.ConnectionState
import com.walkielink.app.data.model.LivePttState
import com.walkielink.app.data.model.SosStatus
import com.walkielink.app.ui.chat.ChatUiState
import com.walkielink.app.ui.chat.components.MessageBubble
import com.walkielink.app.ui.chat.components.MessageInputBar
import com.walkielink.app.ui.components.PaletteSlidersIcon
import com.walkielink.app.ui.theme.SosRed
import com.walkielink.app.ui.theme.StatusOffline
import com.walkielink.app.ui.theme.StatusOnline
import com.walkielink.app.ui.theme.StatusReconnecting

@Composable
fun MessagesScreen(
    state: ChatUiState,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    onSendGeneralText: (String) -> Unit,
    onStartClipRecording: () -> Unit,
    onStopAndSendGeneralClip: () -> Unit,
    onCancelClipRecording: () -> Unit,
    onOpenGeneralPhotoPicker: () -> Unit,
    onToggleVoicePlayback: (ChatMessage) -> Unit,
    onOpenPhoto: (ChatMessage) -> Unit,
    onRetryPhoto: (ChatMessage) -> Unit,
    onOpenServerSheet: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenSosTrigger: () -> Unit,
    onOpenSosHistory: () -> Unit,
    onViewportBottomChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val chatTheme = state.chatThemePreset
    val listState = rememberLazyListState()
    val isConnected = state.connectionState is ConnectionState.Connected
    val isLivePttBusy = state.livePttState is LivePttState.Requesting ||
        state.livePttState is LivePttState.Transmitting ||
        state.livePttState is LivePttState.Listening

    val generalChannel = remember(state.channels) {
        state.channels.firstOrNull { it.channelId == "general" }
    }
    val openSosCount = remember(state.sosAlerts) {
        state.sosAlerts.count { it.status != SosStatus.RESOLVED }
    }

    val isAtBottom by remember {
        derivedStateOf {
            val total = state.generalMessages.size
            if (total == 0) {
                true
            } else {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                lastVisible >= total - 1
            }
        }
    }

    LaunchedEffect(isAtBottom, state.generalMessages.size) {
        onViewportBottomChanged(isAtBottom)
    }

    DisposableEffect(Unit) {
        onDispose {
            onViewportBottomChanged(false)
        }
    }

    LaunchedEffect(state.generalMessages.size) {
        if (state.generalMessages.isNotEmpty() && isAtBottom) {
            listState.animateScrollToItem(state.generalMessages.lastIndex)
        }
    }

    val (subtitleText, statusDotColor) = when (val conn = state.connectionState) {
        is ConnectionState.Connected -> {
            val host = state.savedServerAddress.ifBlank { conn.serverUrl.removePrefix("http://") }
            val online = generalChannel?.onlineMemberCount ?: conn.connectedDevices
            "$host · $online online" to StatusOnline
        }
        is ConnectionState.Connecting -> "Connecting to relay..." to StatusReconnecting
        is ConnectionState.Reconnecting -> "Reconnecting (#${conn.attempt})..." to StatusReconnecting
        is ConnectionState.Error -> "Server unreachable" to StatusOffline
        ConnectionState.Disconnected -> "Offline · Tap LAN to link" to StatusOffline
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxSize()
                .clip(RoundedCornerShape(26.dp))
                .background(chatTheme.panelBg)
                .border(1.dp, chatTheme.borderColor, RoundedCornerShape(26.dp))
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(chatTheme.accentColor.copy(alpha = 0.16f))
                            .border(1.dp, chatTheme.accentColor.copy(alpha = 0.42f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "GN",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = chatTheme.accentColor
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "General",
                            style = MaterialTheme.typography.titleMedium,
                            color = chatTheme.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(statusDotColor)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = subtitleText,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = if (isConnected) StatusOnline else chatTheme.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(chatTheme.incomingBubbleBg)
                            .border(1.dp, chatTheme.borderColor, RoundedCornerShape(10.dp))
                            .semantics { contentDescription = "Customize chat theme" }
                            .clickable(role = Role.Button, onClick = onOpenAppearance),
                        contentAlignment = Alignment.Center
                    ) {
                        PaletteSlidersIcon(color = chatTheme.textPrimary, modifier = Modifier.size(16.dp))
                    }

                    Box(
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(chatTheme.incomingBubbleBg)
                            .border(1.dp, chatTheme.borderColor, RoundedCornerShape(10.dp))
                            .clickable(onClick = onOpenServerSheet)
                            .padding(horizontal = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "LAN",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.5.sp,
                            maxLines = 1,
                            softWrap = false,
                            color = chatTheme.textMuted
                        )
                    }

                    if (openSosCount > 0) {
                        Box(
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(chatTheme.incomingBubbleBg)
                                .border(1.dp, chatTheme.accentColor.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                                .clickable(onClick = onOpenSosHistory)
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "SOS ($openSosCount)",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                color = chatTheme.accentColor
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(SosRed)
                                .clickable(onClick = onOpenSosTrigger)
                                .padding(horizontal = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "SOS",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                color = Color.White
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = chatTheme.borderColor)

            if (state.generalMessages.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = if (isConnected) "General Channel Ready" else "Waiting for Relay",
                            style = MaterialTheme.typography.titleMedium,
                            color = chatTheme.textPrimary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (isConnected) {
                                "Send text messages, hold the Mic to record a voice note, or attach plant photos over local Wi-Fi."
                            } else {
                                "Connect to your laptop Walkie Link relay to sync messages."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = chatTheme.textMuted,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(items = state.generalMessages, key = { it.listKey }) { msg ->
                        MessageBubble(
                            message = msg,
                            playbackState = state.playbackState,
                            chatTheme = chatTheme,
                            knownDevices = state.knownDevices,
                            onToggleVoicePlayback = onToggleVoicePlayback,
                            onOpenPhoto = onOpenPhoto,
                            onRetryPhoto = onRetryPhoto
                        )
                    }
                }
            }

            HorizontalDivider(color = chatTheme.borderColor)

            MessageInputBar(
                isConnected = isConnected,
                isSending = state.isSending,
                clipState = state.pttState,
                isLivePttBusy = isLivePttBusy,
                hasMicPermission = hasMicPermission,
                audioLevel = state.audioLevel,
                placeholderText = "Message #General...",
                chatTheme = chatTheme,
                onRequestMicPermission = onRequestMicPermission,
                onStartClipRecording = onStartClipRecording,
                onStopAndSendClip = onStopAndSendGeneralClip,
                onCancelClipRecording = onCancelClipRecording,
                onOpenPhotoPicker = onOpenGeneralPhotoPicker,
                onSend = onSendGeneralText
            )
        }
    }
}
