package com.walkielink.app.ui.groups

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.walkielink.app.data.model.ChannelType
import com.walkielink.app.data.model.ChatMessage
import com.walkielink.app.data.model.ChatThemePreset
import com.walkielink.app.data.model.ConnectionState
import com.walkielink.app.data.model.GlobalRole
import com.walkielink.app.data.model.LivePttState
import com.walkielink.app.data.model.PttState
import com.walkielink.app.data.model.VerificationStatus
import com.walkielink.app.data.model.WalkieChannel
import com.walkielink.app.ui.chat.ChatUiState
import com.walkielink.app.ui.chat.components.MessageBubble
import com.walkielink.app.ui.chat.components.MessageInputBar
import com.walkielink.app.ui.chat.components.formatDuration
import com.walkielink.app.ui.components.BackChevronIcon
import com.walkielink.app.ui.components.GroupsIcon
import com.walkielink.app.ui.components.MicVectorIcon
import com.walkielink.app.ui.components.PaletteSlidersIcon
import com.walkielink.app.ui.components.PlusVectorIcon
import com.walkielink.app.ui.components.SearchVectorIcon
import com.walkielink.app.ui.components.rememberReducedMotionEnabled
import com.walkielink.app.ui.theme.AccentAmber
import com.walkielink.app.ui.theme.AccentAmberBright
import com.walkielink.app.ui.theme.AccentAmberDark
import com.walkielink.app.ui.theme.BorderGlass
import com.walkielink.app.ui.theme.SosRedBright
import com.walkielink.app.ui.theme.SosRedSurface
import com.walkielink.app.ui.theme.StatusOnline
import com.walkielink.app.ui.theme.TextMuted
import com.walkielink.app.ui.theme.TextPrimary
import com.walkielink.app.ui.theme.TextSubtle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class GroupFilter(val label: String) {
    ALL("All"),
    ACTIVE("Active"),
    UNREAD("Unread")
}

@Composable
fun GroupsScreen(
    state: ChatUiState,
    inGroupChat: Boolean,
    onEnterGroupChat: (WalkieChannel) -> Unit,
    onExitGroupChat: () -> Unit,
    onOpenCreateGroup: () -> Unit,
    onOpenChannelDetails: (String) -> Unit,
    onOpenProfileDialog: () -> Unit = {},
    onOpenAdminConsole: () -> Unit = {},
    onOpenAppearance: () -> Unit,
    onRefreshChannels: () -> Unit,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    onStartLivePtt: () -> Unit,
    onReleaseLivePtt: () -> Unit,
    onStartClipRecording: () -> Unit,
    onStopAndSendGroupClip: () -> Unit,
    onCancelClipRecording: () -> Unit,
    onOpenGroupPhotoPicker: () -> Unit,
    onSendGroupMessage: (String) -> Unit,
    onToggleVoicePlayback: (ChatMessage) -> Unit,
    onOpenPhoto: (ChatMessage) -> Unit,
    onRetryPhoto: (ChatMessage) -> Unit,
    onViewportGroupBottomChanged: (String?) -> Unit,
    onShowError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val chatTheme = state.chatThemePreset
    val reducedMotion = rememberReducedMotionEnabled()

    BackHandler(enabled = inGroupChat) {
        onExitGroupChat()
    }

    LaunchedEffect(inGroupChat) {
        if (!inGroupChat) {
            onViewportGroupBottomChanged(null)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxSize()
                .clip(RoundedCornerShape(26.dp))
                .background(chatTheme.panelBg)
                .border(1.dp, chatTheme.borderColor, RoundedCornerShape(26.dp))
        ) {
            AnimatedContent(
                targetState = inGroupChat,
                transitionSpec = {
                    if (reducedMotion) {
                        fadeIn(tween(120)) togetherWith fadeOut(tween(120))
                    } else if (targetState) {
                        (slideInHorizontally(tween(280)) { it / 2 } + fadeIn(tween(220))) togetherWith
                            (slideOutHorizontally(tween(280)) { -it / 3 } + fadeOut(tween(180)))
                    } else {
                        (slideInHorizontally(tween(280)) { -it / 2 } + fadeIn(tween(220))) togetherWith
                            (slideOutHorizontally(tween(280)) { it / 3 } + fadeOut(tween(180)))
                    }
                },
                label = "groups_nav_transition"
            ) { showingChat ->
                if (!showingChat) {
                    GroupsOverviewPane(
                        state = state,
                        chatTheme = chatTheme,
                        onSelectChannel = onEnterGroupChat,
                        onInspectChannel = { onOpenChannelDetails(it.channelId) },
                        onOpenCreateGroup = onOpenCreateGroup,
                        onOpenProfileDialog = onOpenProfileDialog,
                        onOpenAdminConsole = onOpenAdminConsole,
                        onOpenAppearance = onOpenAppearance,
                        onRefreshChannels = onRefreshChannels
                    )
                } else {
                    GroupChatPane(
                        state = state,
                        chatTheme = chatTheme,
                        hasMicPermission = hasMicPermission,
                        reducedMotion = reducedMotion,
                        onBack = onExitGroupChat,
                        onOpenInfo = { onOpenChannelDetails(state.activeChannelId) },
                        onRequestMicPermission = onRequestMicPermission,
                        onStartLivePtt = onStartLivePtt,
                        onReleaseLivePtt = onReleaseLivePtt,
                        onStartClipRecording = onStartClipRecording,
                        onStopAndSendGroupClip = onStopAndSendGroupClip,
                        onCancelClipRecording = onCancelClipRecording,
                        onOpenGroupPhotoPicker = onOpenGroupPhotoPicker,
                        onSendGroupMessage = onSendGroupMessage,
                        onToggleVoicePlayback = onToggleVoicePlayback,
                        onOpenPhoto = onOpenPhoto,
                        onRetryPhoto = onRetryPhoto,
                        onViewportGroupBottomChanged = onViewportGroupBottomChanged,
                        onShowError = onShowError
                    )
                }
            }
        }
    }
}

@Composable
private fun GroupsOverviewPane(
    state: ChatUiState,
    chatTheme: ChatThemePreset,
    onSelectChannel: (WalkieChannel) -> Unit,
    onInspectChannel: (WalkieChannel) -> Unit,
    onOpenCreateGroup: () -> Unit,
    onOpenProfileDialog: () -> Unit,
    onOpenAdminConsole: () -> Unit,
    onOpenAppearance: () -> Unit,
    onRefreshChannels: () -> Unit
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var activeFilter by rememberSaveable { mutableStateOf(GroupFilter.ALL) }
    val isConnected = state.connectionState is ConnectionState.Connected

    val filteredChannels = remember(state.channels, searchQuery, activeFilter, state.unreadCountsByChannel) {
        val q = searchQuery.trim().lowercase()
        state.channels.filter { ch ->
            val matchesQuery = q.isEmpty() ||
                ch.channelName.lowercase().contains(q) ||
                ch.description.lowercase().contains(q)
            if (!matchesQuery) return@filter false

            when (activeFilter) {
                GroupFilter.ALL -> true
                GroupFilter.ACTIVE -> ch.onlineMemberCount > 0 || !ch.activeSpeakerDeviceId.isNullOrBlank()
                GroupFilter.UNREAD -> (state.unreadCountsByChannel[ch.channelId] ?: 0) > 0
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Groups",
                    style = MaterialTheme.typography.titleLarge,
                    fontSize = 19.sp,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    color = chatTheme.textPrimary
                )
                Text(
                    text = if (isConnected) {
                        "OFFLINE LAN · ${state.channels.size} CHANNELS"
                    } else {
                        "CACHED · ${state.channels.size} CHANNELS"
                    },
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    color = chatTheme.textMuted
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val profile = state.userProfile
                val badgeDot = when (profile?.verificationStatus) {
                    VerificationStatus.VERIFIED -> StatusOnline
                    VerificationStatus.PENDING_VERIFICATION -> AccentAmber
                    VerificationStatus.REVOKED -> SosRedBright
                    else -> chatTheme.textMuted
                }
                Row(
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(chatTheme.incomingBubbleBg)
                        .border(1.dp, chatTheme.borderColor, RoundedCornerShape(10.dp))
                        .clickable(onClick = onOpenProfileDialog)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(badgeDot)
                    )
                    Text(
                        text = when {
                            profile?.isSuperAdmin == true -> "SUPER"
                            profile?.isDepartmentAdmin == true -> "ADMIN"
                            profile?.isVerified == true -> "ID"
                            else -> "Verify"
                        },
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        color = chatTheme.textPrimary
                    )
                }

                if (profile?.isSuperAdmin == true) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(AccentAmber.copy(alpha = 0.2f))
                            .border(1.dp, AccentAmber, RoundedCornerShape(10.dp))
                            .clickable(onClick = onOpenAdminConsole)
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Console",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            color = AccentAmber
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(chatTheme.incomingBubbleBg)
                        .border(1.dp, chatTheme.borderColor, RoundedCornerShape(10.dp))
                        .semantics { contentDescription = "Customize chat theme" }
                        .clickable(role = Role.Button, onClick = onOpenAppearance),
                    contentAlignment = Alignment.Center
                ) {
                    PaletteSlidersIcon(color = chatTheme.textPrimary, modifier = Modifier.size(15.dp))
                }

                if (isConnected) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(chatTheme.incomingBubbleBg)
                            .border(1.dp, chatTheme.borderColor, RoundedCornerShape(10.dp))
                            .clickable(onClick = onRefreshChannels)
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Sync",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            color = chatTheme.textMuted
                        )
                    }
                    if (profile?.isSuperAdmin == true) {
                        Row(
                            modifier = Modifier
                                .heightIn(min = 36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(chatTheme.accentColor)
                                .clickable(onClick = onOpenCreateGroup)
                                .padding(horizontal = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            PlusVectorIcon(color = chatTheme.dockSelectedText, modifier = Modifier.size(13.dp))
                            Text(
                                text = "Create",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                color = chatTheme.dockSelectedText
                            )
                        }
                    }
                }
            }
        }

        val currentProfile = state.userProfile
        if (currentProfile == null || !currentProfile.isVerified) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(AccentAmber.copy(alpha = 0.14f))
                    .border(1.dp, AccentAmber.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenProfileDialog)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            state.setupRequired -> "First-Run Admin Setup Available"
                            currentProfile?.verificationStatus == VerificationStatus.PENDING_VERIFICATION ->
                                "Employee ID ${currentProfile.employeeId} Pending Admin Approval"
                            currentProfile?.verificationStatus == VerificationStatus.REVOKED ->
                                "Access Revoked by Administrator"
                            else -> "Verify Your Employee Profile"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = AccentAmber
                    )
                    Text(
                        text = "Tap to register/check Employee ID for department access.",
                        fontSize = 11.sp,
                        color = chatTheme.textMuted
                    )
                }
                Text(
                    text = "Open >",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = AccentAmber
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp),
            leadingIcon = {
                SearchVectorIcon(color = chatTheme.textMuted, modifier = Modifier.size(16.dp))
            },
            placeholder = {
                Text(
                    text = "Search department channels...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = chatTheme.textMuted
                )
            },
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = chatTheme.textPrimary),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = chatTheme.fieldBg,
                unfocusedContainerColor = chatTheme.fieldBg,
                focusedBorderColor = chatTheme.accentColor.copy(alpha = 0.65f),
                unfocusedBorderColor = chatTheme.borderColor,
                cursorColor = chatTheme.accentColor
            ),
            shape = RoundedCornerShape(12.dp)
        )

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GroupFilter.entries.forEach { filter ->
                val selected = activeFilter == filter
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (selected) chatTheme.accentColor else chatTheme.incomingBubbleBg)
                        .border(1.dp, if (selected) chatTheme.accentColor else chatTheme.borderColor, RoundedCornerShape(999.dp))
                        .clickable { activeFilter = filter }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = filter.label,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected) chatTheme.dockSelectedText else chatTheme.textMuted
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (filteredChannels.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No channels match \"$searchQuery\".",
                    style = MaterialTheme.typography.bodyMedium,
                    color = chatTheme.textMuted,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(items = filteredChannels, key = { it.channelId }) { ch ->
                    GroupChannelRowCard(
                        channel = ch,
                        chatTheme = chatTheme,
                        knownDevices = state.knownDevices,
                        isActiveChannel = ch.channelId == state.activeChannelId,
                        lastMessage = state.channelLastMessages[ch.channelId],
                        unreadCount = state.unreadCountsByChannel[ch.channelId] ?: 0,
                        onClick = { onSelectChannel(ch) },
                        onInfoClick = { onInspectChannel(ch) }
                    )
                }
            }
        }
    }
}

@Composable
private fun GroupChannelRowCard(
    channel: WalkieChannel,
    chatTheme: ChatThemePreset,
    knownDevices: List<com.walkielink.app.data.model.KnownDevice>,
    isActiveChannel: Boolean,
    lastMessage: ChatMessage?,
    unreadCount: Int,
    onClick: () -> Unit,
    onInfoClick: () -> Unit
) {
    val isEmergency = channel.channelType == ChannelType.EMERGENCY
    val monogram = remember(channel.channelName, isEmergency) {
        if (isEmergency) "!"
        else channel.channelName.trim().take(2).uppercase().ifBlank { "CH" }
    }

    val activeSpeaker = channel.activeSpeakerDeviceId
        ?.takeUnless { it.isBlank() || it.equals("null", ignoreCase = true) }

    val activeSpeakerDisplay = remember(activeSpeaker, knownDevices) {
        activeSpeaker?.let { devId ->
            knownDevices.firstOrNull { it.deviceId == devId }?.displayTitle ?: devId
        }
    }

    val subtitle = remember(lastMessage, channel.description, activeSpeakerDisplay, knownDevices) {
        when {
            activeSpeakerDisplay != null -> "Speaking now: $activeSpeakerDisplay"
            lastMessage != null -> {
                val who = lastMessage.resolveSenderDisplayName(knownDevices)
                when (lastMessage.type) {
                    "voice" -> "$who: Voice clip (${formatDuration(lastMessage.durationMs)})"
                    "photo" -> "$who: ${lastMessage.text.ifBlank { "Shared a photo" }}"
                    else -> "$who: ${lastMessage.text}"
                }
            }
            channel.description.isNotBlank() -> channel.description
            else -> "${channel.channelType.label} channel"
        }
    }

    val timeLabel = remember(lastMessage?.timestamp) {
        lastMessage?.timestamp?.let {
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(it))
        } ?: ""
    }

    val rowBg = when {
        isEmergency && chatTheme.isLight -> Color(0xFFFEE2E2)
        isEmergency -> SosRedSurface
        else -> chatTheme.incomingBubbleBg
    }
    val rowBorder = when {
        isEmergency -> SosRedBright.copy(alpha = 0.45f)
        isActiveChannel -> chatTheme.accentColor.copy(alpha = 0.65f)
        else -> chatTheme.borderColor
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(rowBg)
            .border(1.dp, rowBorder, RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (isEmergency) SosRedBright.copy(alpha = 0.2f) else chatTheme.fieldBg)
                .border(
                    1.dp,
                    if (isEmergency) SosRedBright.copy(alpha = 0.45f) else chatTheme.borderColor,
                    RoundedCornerShape(14.dp)
                )
                .clickable(onClick = onInfoClick),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = monogram,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                color = if (isEmergency) SosRedBright else chatTheme.textPrimary
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = channel.channelName,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isEmergency && !chatTheme.isLight) Color(0xFFFCA5A5) else if (isEmergency) Color(0xFF991B1B) else chatTheme.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (timeLabel.isNotBlank()) {
                    Text(
                        text = timeLabel,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = chatTheme.textMuted,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = if (activeSpeaker != null) chatTheme.accentColor else chatTheme.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (channel.onlineMemberCount > 0) StatusOnline else chatTheme.textMuted)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "${channel.onlineMemberCount}/${channel.memberDeviceIds.size} online",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = if (channel.onlineMemberCount > 0) StatusOnline else chatTheme.textMuted
                    )
                }

                if (channel.isManager && channel.pendingJoinDeviceIds.isNotEmpty()) {
                    Text(
                        text = "${channel.pendingJoinDeviceIds.size} REQ",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp,
                        color = AccentAmber
                    )
                }

                if (isEmergency) {
                    Text(
                        text = "PRIORITY",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp,
                        color = SosRedBright
                    )
                } else if (!channel.isMember) {
                    Text(
                        text = if (channel.hasPendingRequest) "PENDING" else "TAP TO JOIN",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp,
                        color = chatTheme.accentColor
                    )
                }
            }
        }

        if (unreadCount > 0) {
            Box(
                modifier = Modifier
                    .height(22.dp)
                    .widthIn(min = 22.dp)
                    .clip(CircleShape)
                    .background(AccentAmber)
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = unreadCount.toString(),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = AccentAmberDark
                )
            }
        }
    }
}

@Composable
private fun GroupChatPane(
    state: ChatUiState,
    chatTheme: ChatThemePreset,
    hasMicPermission: Boolean,
    reducedMotion: Boolean,
    onBack: () -> Unit,
    onOpenInfo: () -> Unit,
    onRequestMicPermission: () -> Unit,
    onStartLivePtt: () -> Unit,
    onReleaseLivePtt: () -> Unit,
    onStartClipRecording: () -> Unit,
    onStopAndSendGroupClip: () -> Unit,
    onCancelClipRecording: () -> Unit,
    onOpenGroupPhotoPicker: () -> Unit,
    onSendGroupMessage: (String) -> Unit,
    onToggleVoicePlayback: (ChatMessage) -> Unit,
    onOpenPhoto: (ChatMessage) -> Unit,
    onRetryPhoto: (ChatMessage) -> Unit,
    onViewportGroupBottomChanged: (String?) -> Unit,
    onShowError: (String) -> Unit
) {
    val listState = rememberLazyListState()
    val isConnected = state.connectionState is ConnectionState.Connected
    val isClipBusy = state.pttState !is PttState.Idle
    val isLivePttBusy = state.livePttState is LivePttState.Requesting ||
        state.livePttState is LivePttState.Transmitting ||
        state.livePttState is LivePttState.Listening

    val ch = state.activeChannel
    val channelName = ch?.channelName ?: state.activeChannelId.replaceFirstChar { it.uppercase() }
    val memberCount = ch?.memberDeviceIds?.size ?: 1
    val onlineCount = ch?.onlineMemberCount ?: 1

    val isAtBottom by remember(state.activeChannelId) {
        derivedStateOf {
            val total = state.messages.size
            if (total == 0) {
                true
            } else {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                lastVisible >= total - 1
            }
        }
    }

    LaunchedEffect(isAtBottom, state.activeChannelId, state.messages.size) {
        onViewportGroupBottomChanged(if (isAtBottom) state.activeChannelId else null)
    }

    DisposableEffect(state.activeChannelId) {
        onDispose {
            onViewportGroupBottomChanged(null)
        }
    }

    LaunchedEffect(state.messages.size, state.activeChannelId) {
        if (state.messages.isNotEmpty() && isAtBottom) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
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
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(chatTheme.incomingBubbleBg)
                        .border(1.dp, chatTheme.borderColor, RoundedCornerShape(12.dp))
                        .semantics { contentDescription = "Back to groups list" }
                        .clickable(role = Role.Button, onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    BackChevronIcon(color = chatTheme.textPrimary, modifier = Modifier.size(18.dp))
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = channelName,
                        style = MaterialTheme.typography.titleMedium,
                        color = chatTheme.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$memberCount members · $onlineCount online",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = if (onlineCount > 0) StatusOnline else chatTheme.textMuted,
                        maxLines = 1
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(chatTheme.incomingBubbleBg)
                    .border(1.dp, chatTheme.borderColor, RoundedCornerShape(12.dp))
                    .semantics { contentDescription = "Open channel members and info" }
                    .clickable(role = Role.Button, onClick = onOpenInfo),
                contentAlignment = Alignment.Center
            ) {
                GroupsIcon(color = chatTheme.textPrimary, modifier = Modifier.size(18.dp))
            }
        }

        HorizontalDivider(color = chatTheme.borderColor)

        GroupOccupancyBanner(
            channelName = channelName,
            chatTheme = chatTheme,
            livePttState = state.livePttState,
            knownDevices = state.knownDevices,
            modifier = Modifier.padding(top = 8.dp)
        )

        if (state.messages.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No messages in #$channelName yet.\nHold PTT below to speak live or type a message.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = chatTheme.textMuted,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(items = state.messages, key = { it.listKey }) { msg ->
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
            placeholderText = "Message #$channelName...",
            chatTheme = chatTheme,
            onRequestMicPermission = onRequestMicPermission,
            onStartClipRecording = onStartClipRecording,
            onStopAndSendClip = onStopAndSendGroupClip,
            onCancelClipRecording = onCancelClipRecording,
            onOpenPhotoPicker = onOpenGroupPhotoPicker,
            onSend = onSendGroupMessage
        )

        Spacer(modifier = Modifier.height(6.dp))

        GroupAnimatedPttDock(
            livePttState = state.livePttState,
            chatTheme = chatTheme,
            channelName = channelName,
            audioLevel = state.audioLevel,
            isConnected = isConnected,
            isClipBusy = isClipBusy,
            hasMicPermission = hasMicPermission,
            reducedMotion = reducedMotion,
            onRequestMicPermission = onRequestMicPermission,
            onStartLivePtt = onStartLivePtt,
            onReleaseLivePtt = onReleaseLivePtt,
            onBlockedTap = onShowError
        )
    }
}

@Composable
private fun GroupOccupancyBanner(
    channelName: String,
    chatTheme: ChatThemePreset,
    livePttState: LivePttState,
    knownDevices: List<com.walkielink.app.data.model.KnownDevice> = emptyList(),
    modifier: Modifier = Modifier
) {
    val safeSpeaker = when (livePttState) {
        is LivePttState.Listening -> {
            livePttState.speakerDisplayName
                .ifBlank {
                    knownDevices.firstOrNull { it.deviceId == livePttState.speakerDeviceId }?.displayTitle
                        ?: livePttState.speakerDeviceId
                }
                .takeUnless { it.isBlank() || it == "null" } ?: "peer"
        }
        is LivePttState.Busy -> {
            livePttState.speakerDisplayName
                .ifBlank {
                    knownDevices.firstOrNull { it.deviceId == livePttState.speakerDeviceId }?.displayTitle
                        ?: livePttState.speakerDeviceId
                }
                .takeUnless { it.isBlank() || it == "null" } ?: "another unit"
        }
        else -> ""
    }

    val (badge, detail, color) = when (livePttState) {
        LivePttState.Ready -> Triple("READY", "Channel clear · Hold PTT to speak", StatusOnline)
        LivePttState.Requesting -> Triple("REQUESTING", "Acquiring #$channelName floor...", chatTheme.accentColor)
        is LivePttState.Transmitting -> Triple(
            "TRANSMITTING",
            "Speaking on #$channelName · ${formatDuration(livePttState.elapsedMs)} · ${livePttState.activeListeners} listening",
            chatTheme.accentColor
        )
        is LivePttState.Listening -> Triple(
            "LISTENING",
            "$safeSpeaker is speaking · WebRTC ${livePttState.iceState}",
            StatusOnline
        )
        is LivePttState.Busy -> Triple("BUSY", "$safeSpeaker holds the floor", SosRedBright)
        is LivePttState.ConnectionFailed -> Triple("FAILED", livePttState.reason, SosRedBright)
        LivePttState.Disconnected -> Triple("OFFLINE", "Connect relay to use group PTT", chatTheme.textMuted)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(chatTheme.incomingBubbleBg)
            .border(1.dp, chatTheme.borderColor, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(color)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = badge,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                letterSpacing = 0.8.sp,
                color = color
            )
            Text(
                text = detail,
                fontSize = 11.sp,
                color = chatTheme.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun GroupAnimatedPttDock(
    livePttState: LivePttState,
    chatTheme: ChatThemePreset,
    channelName: String,
    audioLevel: Float,
    isConnected: Boolean,
    isClipBusy: Boolean,
    hasMicPermission: Boolean,
    reducedMotion: Boolean,
    onRequestMicPermission: () -> Unit,
    onStartLivePtt: () -> Unit,
    onReleaseLivePtt: () -> Unit,
    onBlockedTap: (String) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val isTransmitting = livePttState is LivePttState.Transmitting
    val isListening = livePttState is LivePttState.Listening
    val isBusy = livePttState is LivePttState.Busy
    val isConnecting = livePttState is LivePttState.Requesting ||
        (livePttState is LivePttState.Transmitting && livePttState.iceState != "connected" && livePttState.activeListeners > 0) ||
        (livePttState is LivePttState.Listening && livePttState.iceState != "connected")

    var isPressedLocally by remember { mutableStateOf(false) }
    val pressScale by animateFloatAsState(
        targetValue = if (isPressedLocally || isTransmitting) 0.93f else 1f,
        animationSpec = if (reducedMotion) snap() else tween(100),
        label = "grp_ptt_scale"
    )

    val inf = rememberInfiniteTransition(label = "grp_ptt_rings")
    val ripple1 by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1350), RepeatMode.Restart),
        label = "r1"
    )
    val ripple2 by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1350, delayMillis = 450), RepeatMode.Restart),
        label = "r2"
    )
    val spinAngle by inf.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "spin"
    )

    val label = when {
        !isConnected -> "OFF"
        isTransmitting -> "LIVE"
        livePttState is LivePttState.Requesting -> "WAIT"
        isListening -> "RX"
        isBusy -> "BUSY"
        !hasMicPermission -> "MIC?"
        else -> "PTT"
    }

    val btnColors = when {
        isTransmitting -> listOf(chatTheme.accentColor, chatTheme.accentSecondary)
        isBusy -> listOf(Color(0xFF3A1D21), Color(0xFF241316))
        isListening -> listOf(Color(0xFF153825), Color(0xFF0E2318))
        !isConnected -> listOf(Color(0xFF181A1F), Color(0xFF181A1F))
        else -> listOf(Color(0xFF2D3440), Color(0xFF1C2027), Color(0xFF13161B))
    }

    val ringBorder = when {
        isTransmitting -> Color.White.copy(alpha = 0.7f)
        isBusy -> SosRedBright.copy(alpha = 0.6f)
        isListening -> StatusOnline.copy(alpha = 0.7f)
        livePttState is LivePttState.Ready -> StatusOnline.copy(alpha = 0.55f)
        else -> BorderGlass
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        GroupEqBars(
            active = (isTransmitting || isListening) && !reducedMotion,
            isBusy = isBusy,
            audioLevel = audioLevel,
            color = if (isListening) StatusOnline else chatTheme.accentColor
        )

        Spacer(modifier = Modifier.width(14.dp))

        Box(
            modifier = Modifier.size(96.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val baseRadius = 38.dp.toPx()

                if (!reducedMotion && (isTransmitting || isListening)) {
                    val rippleColor = if (isListening) StatusOnline else chatTheme.accentColor
                    listOf(ripple1, ripple2).forEach { t ->
                        drawCircle(
                            color = rippleColor.copy(alpha = (1f - t) * 0.65f),
                            radius = baseRadius + t * 14.dp.toPx(),
                            center = center,
                            style = Stroke(width = 2.dp.toPx())
                        )
                    }
                } else if (!reducedMotion && isConnecting) {
                    rotate(spinAngle, pivot = center) {
                        drawCircle(
                            color = chatTheme.accentColor.copy(alpha = 0.75f),
                            radius = baseRadius + 6.dp.toPx(),
                            center = center,
                            style = Stroke(
                                width = 2.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)
                            )
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .size(78.dp)
                    .graphicsLayer {
                        scaleX = pressScale
                        scaleY = pressScale
                    }
                    .shadow(if (isTransmitting) 16.dp else 8.dp, CircleShape)
                    .clip(CircleShape)
                    .background(Brush.verticalGradient(btnColors))
                    .border(2.dp, ringBorder, CircleShape)
                    .semantics { contentDescription = "Hold to transmit live PTT on $channelName" }
                    .pointerInput(isConnected, isClipBusy, hasMicPermission) {
                        detectTapGestures(
                            onPress = {
                                if (!isConnected) {
                                    onBlockedTap("Offline. Connect relay before using group PTT.")
                                    return@detectTapGestures
                                }
                                if (!hasMicPermission) {
                                    onRequestMicPermission()
                                    return@detectTapGestures
                                }
                                if (isClipBusy) {
                                    onBlockedTap("Finish voice clip before holding PTT.")
                                    return@detectTapGestures
                                }
                                isPressedLocally = true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onStartLivePtt()
                                tryAwaitRelease()
                                isPressedLocally = false
                                onReleaseLivePtt()
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                val fg = when {
                    isTransmitting -> chatTheme.dockSelectedText
                    isBusy -> Color(0xFFFCA5A5)
                    !isConnected -> TextSubtle
                    else -> TextPrimary
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    MicVectorIcon(color = fg, modifier = Modifier.size(21.dp))
                    Text(
                        text = label,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        letterSpacing = 1.6.sp,
                        color = fg
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(14.dp))

        GroupEqBars(
            active = (isTransmitting || isListening) && !reducedMotion,
            isBusy = isBusy,
            audioLevel = audioLevel,
            color = if (isListening) StatusOnline else chatTheme.accentColor
        )
    }
}

@Composable
private fun GroupEqBars(
    active: Boolean,
    isBusy: Boolean,
    audioLevel: Float,
    color: Color
) {
    val weights = remember { floatArrayOf(0.55f, 0.95f, 0.72f, 0.85f) }
    val barColor = when {
        isBusy -> SosRedBright
        active -> color
        else -> TextSubtle.copy(alpha = 0.35f)
    }

    Canvas(
        modifier = Modifier
            .width(26.dp)
            .height(22.dp)
    ) {
        val count = weights.size
        val slotW = size.width / count
        val barW = 3.dp.toPx()
        val level = if (active) audioLevel.coerceIn(0.15f, 1f) else 0.22f
        for (i in 0 until count) {
            val h = size.height * (level * weights[i]).coerceIn(0.22f, 1f)
            drawRoundRect(
                color = barColor,
                topLeft = Offset(i * slotW + (slotW - barW) / 2f, (size.height - h) / 2f),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
        }
    }
}
