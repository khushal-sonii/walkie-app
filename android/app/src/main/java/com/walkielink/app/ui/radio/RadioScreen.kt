package com.walkielink.app.ui.radio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.walkielink.app.data.model.ConnectionState
import com.walkielink.app.data.model.DiscoveryStatus
import com.walkielink.app.data.model.LivePttState
import com.walkielink.app.data.model.PttState
import com.walkielink.app.data.model.RadioBodyPreset
import com.walkielink.app.data.model.RadioBroadcastMode
import com.walkielink.app.data.model.RadioChannelTarget
import com.walkielink.app.data.model.ResolvedRadioPalette
import com.walkielink.app.data.model.SosStatus
import com.walkielink.app.data.model.resolveRadioPalette
import com.walkielink.app.ui.chat.ChatUiState
import com.walkielink.app.ui.chat.components.formatDuration
import com.walkielink.app.ui.components.AudioVolumeIcon
import com.walkielink.app.ui.components.MicVectorIcon
import com.walkielink.app.ui.components.PaletteSlidersIcon
import com.walkielink.app.ui.components.PowerVectorIcon
import com.walkielink.app.ui.components.rememberReducedMotionEnabled
import com.walkielink.app.ui.theme.AccentAmber
import com.walkielink.app.ui.theme.AccentAmberBright
import com.walkielink.app.ui.theme.AccentOrange
import com.walkielink.app.ui.theme.AccentOrangeBright
import com.walkielink.app.ui.theme.BgOledDeep
import com.walkielink.app.ui.theme.BgOledTop
import com.walkielink.app.ui.theme.BorderGlass
import com.walkielink.app.ui.theme.SosRed
import com.walkielink.app.ui.theme.SosRedBright
import com.walkielink.app.ui.theme.SosRedDeep
import com.walkielink.app.ui.theme.SosRedLight
import com.walkielink.app.ui.theme.StatusOnline
import com.walkielink.app.ui.theme.TextMuted
import com.walkielink.app.ui.theme.TextPrimary
import com.walkielink.app.ui.theme.TextSubtle

@Composable
fun RadioScreen(
    state: ChatUiState,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    onStartLivePtt: () -> Unit,
    onReleaseLivePtt: () -> Unit,
    onSelectRadioMode: (RadioBroadcastMode) -> Unit = {},
    onCycleChannel: (Int) -> Unit,
    onAdjustVolume: (Int) -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeakerphone: () -> Unit,
    onTogglePower: () -> Unit,
    onOpenSosTrigger: () -> Unit,
    onOpenSosHistory: () -> Unit,
    onOpenServerSheet: () -> Unit,
    onOpenAppearance: () -> Unit,
    onShowError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val batteryPercent = rememberBatteryLevelPercent()
    val palette = remember(state.radioBodyPreset, state.radioCustomColorArgb) {
        resolveRadioPalette(state.radioBodyPreset, state.radioCustomColorArgb)
    }

    val isConnected = state.connectionState is ConnectionState.Connected
    val isClipBusy = state.pttState !is PttState.Idle
    val isTransmitting = state.livePttState is LivePttState.Transmitting && !state.isRadioStandbyOff
    val isListening = state.livePttState is LivePttState.Listening && !state.isRadioStandbyOff
    val isTransmittingAllCall = (state.livePttState as? LivePttState.Transmitting)?.isAllCall == true && !state.isRadioStandbyOff
    val isIncomingAllCall = (state.livePttState as? LivePttState.Listening)?.isAllCall == true && !state.isRadioStandbyOff
    val isTransmittingPrivate = (state.livePttState as? LivePttState.Transmitting)?.isPrivate == true && !state.isRadioStandbyOff
    val isIncomingPrivate = (state.livePttState as? LivePttState.Listening)?.isPrivate == true && !state.isRadioStandbyOff
    val isBusyPrivate = (state.livePttState as? LivePttState.Busy)?.isPrivate == true && !state.isRadioStandbyOff
    val isAllCallSelected = state.radioMode == RadioBroadcastMode.ALL_CALL
    val canTransmitAllCall = state.userProfile?.canTransmitAllCall == true
    val isReceivingAudio = isListening && !state.isOutputMuted
    val hasActiveUnackedSos = state.sosAlerts.any { it.status == SosStatus.ACTIVE }
    val openAlertCount = state.sosAlerts.count { it.status != SosStatus.RESOLVED }

    val rawActiveLevel = if ((isTransmitting || isReceivingAudio) && !reducedMotion) {
        state.audioLevel.coerceIn(0f, 1f)
    } else {
        0f
    }
    val smoothAudioLevel by animateFloatAsState(
        targetValue = rawActiveLevel,
        animationSpec = if (reducedMotion) snap() else tween(durationMillis = 80, easing = FastOutSlowInEasing),
        label = "radio_audio_smooth"
    )

    val onlinePeers = remember(state.knownDevices, state.deviceId, state.userProfile?.userId) {
        state.knownDevices.filter {
            it.online &&
                it.deviceId != state.deviceId &&
                (state.userProfile?.userId == null || it.userId != state.userProfile.userId)
        }
    }
    var inspectedPeerIndex by rememberSaveable { mutableIntStateOf(0) }

    val activeTarget = state.activeRadioTarget
    val individualTarget = (activeTarget as? RadioChannelTarget.Individual)
        ?.takeUnless { isAllCallSelected || isTransmittingAllCall || isIncomingAllCall }
    val isPrivateMode = individualTarget != null || isTransmittingPrivate || isIncomingPrivate || isBusyPrivate

    val activeSpeakerName = remember(state.livePttState) {
        when (val live = state.livePttState) {
            is LivePttState.Listening -> live.speakerDisplayName
                .ifBlank { live.speakerDeviceId }
                .takeUnless { it.isBlank() || it.equals("null", ignoreCase = true) }
            is LivePttState.Busy -> live.speakerDisplayName
                .ifBlank { live.speakerDeviceId }
                .takeUnless { it.isBlank() || it.equals("null", ignoreCase = true) }
            else -> null
        }
    }

    val peerOrSpeakerLabel = remember(
        activeSpeakerName,
        onlinePeers,
        inspectedPeerIndex,
        isAllCallSelected,
        isTransmittingAllCall,
        isIncomingAllCall,
        individualTarget,
        state.livePttState
    ) {
        when {
            activeSpeakerName != null -> activeSpeakerName
            isAllCallSelected || isTransmittingAllCall || isIncomingAllCall -> "${onlinePeers.size} UNITS · ALL DEPTS"
            individualTarget != null -> individualTarget.peer.employeeId
                ?.let { "$it · ONLINE" }
                ?: "ONLINE"
            state.livePttState is LivePttState.Transmitting && state.livePttState.isPrivate ->
                state.livePttState.speakerDisplayName.ifBlank { "PRIVATE" }
            onlinePeers.isNotEmpty() -> {
                val safeIdx = inspectedPeerIndex.mod(onlinePeers.size)
                val peer = onlinePeers[safeIdx]
                val peerName = peer.displayTitle
                if (onlinePeers.size > 1) "$peerName +${onlinePeers.size - 1}" else peerName
            }
            else -> "NO PEER"
        }
    }

    val signalBars = remember(state.isWifiAvailable, state.connectionState, state.livePttState, state.isRadioStandbyOff) {
        when {
            state.isRadioStandbyOff -> 0
            !state.isWifiAvailable -> 0
            !isConnected -> 1
            (state.livePttState as? LivePttState.Transmitting)?.iceState == "connected" -> 4
            (state.livePttState as? LivePttState.Listening)?.iceState == "connected" -> 4
            else -> 3
        }
    }

    val channelDisplay = remember(
        state.activeChannel,
        state.activeChannelId,
        activeTarget,
        individualTarget,
        state.livePttState,
        isAllCallSelected,
        isTransmittingAllCall,
        isIncomingAllCall,
        isIncomingPrivate,
        isTransmittingPrivate
    ) {
        when {
            isIncomingAllCall || isTransmittingAllCall || isAllCallSelected -> "ALL DEPARTMENTS"
            isIncomingPrivate -> {
                val rx = state.livePttState as? LivePttState.Listening
                val caller = rx?.speakerDisplayName?.ifBlank { rx.speakerDeviceId } ?: "PRIVATE CALL"
                val matchingSlot = (activeTarget as? RadioChannelTarget.Individual)
                    ?.takeIf { it.peer.deviceId == rx?.speakerDeviceId }
                    ?.slotLabel
                if (matchingSlot != null) "$matchingSlot – ${caller.uppercase()}" else "1:1 – ${caller.uppercase()}"
            }
            isTransmittingPrivate -> {
                val tx = state.livePttState as? LivePttState.Transmitting
                val targetName = tx?.speakerDisplayName?.ifBlank { individualTarget?.peer?.displayTitle ?: "PRIVATE" } ?: "PRIVATE"
                val slot = individualTarget?.slotLabel ?: "1:1"
                "$slot – ${targetName.uppercase()}"
            }
            individualTarget != null -> "${individualTarget.slotLabel} – ${individualTarget.peer.displayTitle.uppercase()}"
            activeTarget is RadioChannelTarget.Department -> "${activeTarget.slotLabel} – ${activeTarget.channel.channelName.uppercase()}"
            else -> "#${(state.activeChannel?.channelName ?: state.activeChannelId).uppercase()}"
        }
    }

    val serverEndpointDisplay = remember(state.connectionState, state.savedServerAddress, state.discoveryStatus) {
        when (val conn = state.connectionState) {
            is ConnectionState.Connected -> {
                val hostPort = state.savedServerAddress.ifBlank {
                    conn.serverUrl.removePrefix("http://")
                }
                "$hostPort · LAN"
            }
            is ConnectionState.Connecting -> "LINKING ${conn.serverUrl.removePrefix("http://")}"
            is ConnectionState.Reconnecting -> "RETRY #${conn.attempt} · LAN"
            is ConnectionState.Error -> "SERVER UNREACHABLE"
            ConnectionState.Disconnected -> when (state.discoveryStatus) {
                DiscoveryStatus.SEARCHING -> "SCANNING WI-FI..."
                DiscoveryStatus.NO_SERVER_FOUND -> "NO RELAY FOUND"
                else -> state.savedServerAddress.ifBlank { "TAP LAN TO LINK" }
            }
        }
    }

    // Responsive proportion calculation adapting smoothly across compact, standard, and large phones
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        val availW = maxWidth
        val availH = maxHeight

        val needsEmergencyScroll = availH < 455.dp
        val effectiveH = if (needsEmergencyScroll) 520.dp else availH

        val chassisWidth = (availW * 0.94f).coerceIn(272.dp, 404.dp)
        val extraH = (effectiveH - 470.dp).coerceAtLeast(0.dp)

        // Prioritize decorative height & gaps first when compact, while preserving every essential control
        val verticalGap = (4.dp + (extraH * 0.032f)).coerceIn(4.dp, 12.dp)
        val chassisPadV = (10.dp + (extraH * 0.032f)).coerceIn(10.dp, 18.dp)
        val topHardwareH = (48.dp + (extraH * 0.17f)).coerceIn(48.dp, 94.dp)
        val oledH = (100.dp + (extraH * 0.17f)).coerceIn(100.dp, 146.dp)
        val speakerGrilleH = (32.dp + (extraH * 0.08f)).coerceIn(32.dp, 52.dp)
        val pttRingSize = (94.dp + (extraH * 0.21f)).coerceIn(94.dp, 146.dp)
        val pttBtnSize = (pttRingSize - 20.dp).coerceAtLeast(76.dp)
        val tactileKeyH = (40.dp + (extraH * 0.03f)).coerceIn(40.dp, 48.dp)
        val bottomControlSize = (42.dp + (extraH * 0.025f)).coerceIn(42.dp, 48.dp)

        val columnModifier = Modifier
            .width(chassisWidth)
            .let { if (needsEmergencyScroll) it.verticalScroll(rememberScrollState()) else it }
            .padding(vertical = 2.dp)

        Column(
            modifier = columnModifier,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            TopRadioHardware(
                antennaExtended = isConnected && !state.isRadioStandbyOff,
                hasActiveSos = hasActiveUnackedSos,
                reducedMotion = reducedMotion,
                height = topHardwareH,
                onSosClick = onOpenSosTrigger
            )

            // Outer Stage hosting Left/Right Protruding Side Grips + Sculpted Radio Chassis
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 3.dp),
                contentAlignment = Alignment.Center
            ) {
                SideGripRail(
                    isLeft = true,
                    ridgeColor = palette.gripRidge,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .height((oledH + speakerGrilleH + pttRingSize) * 0.72f)
                        .width(7.dp)
                )
                SideGripRail(
                    isLeft = false,
                    ridgeColor = palette.gripRidge,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .height((oledH + speakerGrilleH + pttRingSize) * 0.72f)
                        .width(7.dp)
                )

                // Sculpted Metallic + Polycarbonate Radio Chassis with Custom Preset Support
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                        .shadow(24.dp, RoundedCornerShape(30.dp))
                        .clip(RoundedCornerShape(30.dp))
                        .background(
                            Brush.linearGradient(
                                colors = listOf(palette.chassisTop, palette.chassisMid, palette.chassisBot)
                            )
                        )
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(30.dp))
                ) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(Color.White.copy(alpha = 0.08f), Color.Transparent),
                                center = Offset(size.width * 0.22f, 0f),
                                radius = size.width * 0.65f
                            ),
                            radius = size.width * 0.65f,
                            center = Offset(size.width * 0.22f, 0f)
                        )
                        drawRoundRect(
                            color = Color.Black.copy(alpha = 0.45f),
                            topLeft = Offset(1.dp.toPx(), 1.dp.toPx()),
                            size = Size(size.width - 2.dp.toPx(), size.height - 2.dp.toPx()),
                            cornerRadius = CornerRadius(29.dp.toPx(), 29.dp.toPx()),
                            style = Stroke(width = 1.5.dp.toPx())
                        )

                        val screwRadius = 4.dp.toPx()
                        val inset = 13.dp.toPx()
                        val positions = listOf(
                            Offset(inset, inset),
                            Offset(size.width - inset, inset),
                            Offset(inset, size.height - inset),
                            Offset(size.width - inset, size.height - inset)
                        )
                        positions.forEach { pos ->
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(Color(0xFF71717A), Color(0xFF27272A), Color(0xFF09090B)),
                                    center = Offset(pos.x - 1.dp.toPx(), pos.y - 1.dp.toPx()),
                                    radius = screwRadius * 1.4f
                                ),
                                radius = screwRadius,
                                center = pos
                            )
                            rotate(degrees = -35f, pivot = pos) {
                                drawLine(
                                    color = Color(0xFF09090B),
                                    start = Offset(pos.x - screwRadius * 0.65f, pos.y),
                                    end = Offset(pos.x + screwRadius * 0.65f, pos.y),
                                    strokeWidth = 1.2.dp.toPx()
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = chassisPadV),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        RadioTopLabelBar(
                            palette = palette,
                            deviceId = state.deviceId,
                            isConnected = isConnected,
                            isStandbyOff = state.isRadioStandbyOff,
                            livePttState = state.livePttState,
                            hasActiveSos = hasActiveUnackedSos,
                            openAlertCount = openAlertCount,
                            reducedMotion = reducedMotion,
                            onServerChipClick = onOpenServerSheet,
                            onAlertsClick = onOpenSosHistory,
                            onAppearanceClick = onOpenAppearance
                        )

                        Spacer(modifier = Modifier.height((verticalGap * 0.7f).coerceAtLeast(3.dp)))

                        RadioModeSelectorBar(
                            selectedMode = state.radioMode,
                            canTransmitAllCall = canTransmitAllCall,
                            isIncomingAllCall = isIncomingAllCall,
                            isPrivateSelected = isPrivateMode,
                            isEnabled = !state.isRadioStandbyOff && !isTransmitting,
                            palette = palette,
                            onSelectMode = { mode ->
                                if (mode == RadioBroadcastMode.ALL_CALL && !canTransmitAllCall) {
                                    onShowError("All-Call transmit is restricted to Super Admin or authorized Emergency Admin.")
                                } else {
                                    onSelectRadioMode(mode)
                                }
                            }
                        )

                        Spacer(modifier = Modifier.height((verticalGap * 0.7f).coerceAtLeast(3.dp)))

                        val targetDetailLine = remember(
                            isIncomingPrivate,
                            isTransmittingPrivate,
                            individualTarget,
                            state.livePttState,
                            serverEndpointDisplay
                        ) {
                            when {
                                isIncomingPrivate -> {
                                    val rx = state.livePttState as? LivePttState.Listening
                                    listOfNotNull(
                                        rx?.peerEmployeeId?.takeIf { it.isNotBlank() },
                                        rx?.peerDepartment?.takeIf { it.isNotBlank() },
                                        "PRIVATE CALL"
                                    ).joinToString(" · ")
                                }
                                individualTarget != null -> {
                                    listOfNotNull(
                                        individualTarget.peer.employeeId?.takeIf { it.isNotBlank() },
                                        individualTarget.peer.department?.takeIf { it.isNotBlank() },
                                        if (individualTarget.peer.online) "ONLINE" else "OFFLINE"
                                    ).joinToString(" · ")
                                }
                                else -> serverEndpointDisplay
                            }
                        }

                        OledRadioDisplay(
                            height = oledH,
                            isStandbyOff = state.isRadioStandbyOff,
                            signalBars = signalBars,
                            batteryPercent = batteryPercent,
                            voiceVolumePercent = state.voiceVolumePercent,
                            hasMicPermission = hasMicPermission,
                            connectionState = state.connectionState,
                            discoveryStatus = state.discoveryStatus,
                            livePttState = state.livePttState,
                            hasActiveSos = hasActiveUnackedSos,
                            isAllCallModeSelected = isAllCallSelected,
                            isPrivateMode = isPrivateMode,
                            isOutputMuted = state.isOutputMuted,
                            isSpeakerphone = state.isSpeakerphoneEnabled,
                            channelDisplay = channelDisplay,
                            serverEndpointDisplay = targetDetailLine,
                            peerOrSpeakerLabel = peerOrSpeakerLabel,
                            activeSpeakerName = activeSpeakerName,
                            audioLevel = smoothAudioLevel,
                            reducedMotion = reducedMotion,
                            onPeerTap = {
                                if (individualTarget == null && onlinePeers.size > 1 && activeSpeakerName == null) {
                                    inspectedPeerIndex = (inspectedPeerIndex + 1) % onlinePeers.size
                                } else {
                                    onOpenServerSheet()
                                }
                            }
                        )

                        Spacer(modifier = Modifier.height(verticalGap))

                        // Tactile Hardware Keys: < CH- | VOL- | VOL+ | CH+ >
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val canSwitchChannel = !state.isRadioStandbyOff && !isTransmitting && state.radioChannelTargets.size > 1
                            TactileKeyButton(
                                label = "< CH-",
                                palette = palette,
                                height = tactileKeyH,
                                enabled = !state.isRadioStandbyOff && !isTransmitting,
                                contentDescription = "Previous department or user channel",
                                onClick = {
                                    if (canSwitchChannel) onCycleChannel(-1)
                                    else if (!isTransmitting) onOpenServerSheet()
                                },
                                modifier = Modifier.weight(1f)
                            )
                            TactileKeyButton(
                                label = "VOL-",
                                palette = palette,
                                height = tactileKeyH,
                                enabled = !state.isRadioStandbyOff,
                                contentDescription = "Decrease radio call volume",
                                onClick = { onAdjustVolume(-1) },
                                modifier = Modifier.weight(0.85f)
                            )
                            TactileKeyButton(
                                label = "VOL+",
                                palette = palette,
                                height = tactileKeyH,
                                enabled = !state.isRadioStandbyOff,
                                contentDescription = "Increase radio call volume",
                                onClick = { onAdjustVolume(+1) },
                                modifier = Modifier.weight(0.85f)
                            )
                            TactileKeyButton(
                                label = "CH+ >",
                                palette = palette,
                                height = tactileKeyH,
                                enabled = !state.isRadioStandbyOff && !isTransmitting,
                                contentDescription = "Next joined channel",
                                onClick = {
                                    if (canSwitchChannel) onCycleChannel(+1)
                                    else if (!isTransmitting) onOpenServerSheet()
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Spacer(modifier = Modifier.height(verticalGap))

                        AcousticSpeakerGrille(
                            isReceivingAudio = isReceivingAudio,
                            isIncomingAllCall = isIncomingAllCall,
                            isIncomingPrivate = isIncomingPrivate,
                            speakerName = activeSpeakerName,
                            audioLevel = smoothAudioLevel,
                            isOutputMuted = state.isOutputMuted && isListening,
                            reducedMotion = reducedMotion,
                            grilleHeight = speakerGrilleH,
                            modifier = Modifier.fillMaxWidth(0.86f)
                        )

                        Spacer(modifier = Modifier.height(verticalGap))

                        RadioDomePttControl(
                            ringSize = pttRingSize,
                            buttonSize = pttBtnSize,
                            palette = palette,
                            livePttState = state.livePttState,
                            audioLevel = smoothAudioLevel,
                            isConnected = isConnected,
                            isRadioStandbyOff = state.isRadioStandbyOff,
                            isClipBusy = isClipBusy,
                            hasMicPermission = hasMicPermission,
                            reducedMotion = reducedMotion,
                            onRequestMicPermission = onRequestMicPermission,
                            onStartLivePtt = onStartLivePtt,
                            onReleaseLivePtt = onReleaseLivePtt,
                            onBlockedTap = { msg -> onShowError(msg) }
                        )

                        Spacer(modifier = Modifier.height(verticalGap))

                        // Bottom Control Row: Mute | SPK/EAR | 3-Hole Acoustic MIC Port | Power
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            HardwareRoundKey(
                                size = bottomControlSize,
                                palette = palette,
                                contentDescription = if (state.isOutputMuted) "Unmute incoming radio audio" else "Mute incoming radio audio",
                                onClick = onToggleMute,
                                borderColor = if (state.isOutputMuted) SosRedBright.copy(alpha = 0.75f) else BorderGlass
                            ) {
                                AudioVolumeIcon(
                                    muted = state.isOutputMuted,
                                    color = if (state.isOutputMuted) SosRedBright else palette.labelText,
                                    modifier = Modifier.size(17.dp)
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .heightIn(min = bottomControlSize)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Brush.verticalGradient(listOf(palette.keyTop, palette.keyBot)))
                                    .border(
                                        1.dp,
                                        if (state.isSpeakerphoneEnabled) AccentAmber.copy(alpha = 0.6f) else BorderGlass,
                                        RoundedCornerShape(999.dp)
                                    )
                                    .semantics {
                                        contentDescription = if (state.isSpeakerphoneEnabled) {
                                            "Speakerphone route active, tap for earpiece"
                                        } else {
                                            "Earpiece route active, tap for speakerphone"
                                        }
                                    }
                                    .clickable(role = Role.Button, onClick = onToggleSpeakerphone)
                                    .padding(horizontal = 13.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (state.isSpeakerphoneEnabled) "SPK" else "EAR",
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    color = if (state.isSpeakerphoneEnabled) AccentAmber else palette.labelText
                                )
                            }

                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    MicPortPinhole(lit = false)
                                    MicPortPinhole(lit = isTransmitting, level = smoothAudioLevel)
                                    MicPortPinhole(lit = false)
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = if (isTransmitting) "MIC TX" else "MIC",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 8.sp,
                                    letterSpacing = 1.2.sp,
                                    color = if (isTransmitting) AccentOrangeBright else palette.labelSubtle
                                )
                            }

                            HardwareRoundKey(
                                size = bottomControlSize,
                                palette = palette,
                                contentDescription = if (state.isRadioStandbyOff) "Wake radio console" else "Put radio console in standby",
                                onClick = onTogglePower,
                                borderColor = if (!state.isRadioStandbyOff && isConnected) {
                                    StatusOnline.copy(alpha = 0.55f)
                                } else {
                                    BorderGlass
                                }
                            ) {
                                PowerVectorIcon(
                                    color = if (!state.isRadioStandbyOff && isConnected) StatusOnline else palette.labelSubtle,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SideGripRail(
    isLeft: Boolean,
    ridgeColor: Color,
    modifier: Modifier = Modifier
) {
    val shape = if (isLeft) {
        RoundedCornerShape(topStart = 5.dp, bottomStart = 5.dp)
    } else {
        RoundedCornerShape(topEnd = 5.dp, bottomEnd = 5.dp)
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(Color(0xFF0D0F13))
            .border(1.dp, BorderGlass, shape)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val step = 9.dp.toPx()
            val ridgeH = 5.dp.toPx()
            var y = 3.dp.toPx()
            while (y + ridgeH < size.height) {
                drawRect(
                    color = ridgeColor,
                    topLeft = Offset(0f, y),
                    size = Size(size.width, ridgeH)
                )
                y += step
            }
        }
    }
}

@Composable
private fun TopRadioHardware(
    antennaExtended: Boolean,
    hasActiveSos: Boolean,
    reducedMotion: Boolean,
    height: Dp,
    onSosClick: () -> Unit
) {
    val collarH = (height * 0.25f).coerceIn(14.dp, 22.dp)
    val baseFlangeH = 5.dp
    val maxWhipH = (height - collarH - baseFlangeH).coerceAtLeast(22.dp)
    val targetAntenna = if (antennaExtended) maxWhipH else 6.dp
    val antennaHeight by animateDpAsState(
        targetValue = targetAntenna,
        animationSpec = if (reducedMotion) snap() else tween(500, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)),
        label = "antenna_height"
    )

    val sosGlowAlpha = if (hasActiveSos && !reducedMotion) {
        val inf = rememberInfiniteTransition(label = "sos_shoulder_pulse")
        val a by inf.animateFloat(
            initialValue = 0.48f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(520), RepeatMode.Reverse),
            label = "sos_alpha"
        )
        a
    } else 1f

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .padding(horizontal = 36.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Bottom,
            modifier = Modifier.height(height)
        ) {
            Box(
                modifier = Modifier
                    .width(10.dp)
                    .height(antennaHeight)
                    .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xFF52525B), Color(0xFFE4E4E7), Color(0xFFA1A1AA), Color(0xFF3F3F46))
                        )
                    )
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawRect(color = Color(0xFF27272A), topLeft = Offset.Zero, size = Size(size.width, 3.5.dp.toPx()))
                    if (size.height > 18.dp.toPx()) {
                        drawRect(
                            color = Color(0xFF18181B).copy(alpha = 0.45f),
                            topLeft = Offset(0f, size.height * 0.30f),
                            size = Size(size.width, 2.dp.toPx())
                        )
                        drawRect(
                            color = Color(0xFF18181B).copy(alpha = 0.45f),
                            topLeft = Offset(0f, size.height * 0.64f),
                            size = Size(size.width, 2.dp.toPx())
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .width(32.dp)
                    .height(collarH)
                    .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                    .background(Color(0xFF121418))
                    .border(1.dp, BorderGlass, RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val step = 5.dp.toPx()
                    var y = 2.dp.toPx()
                    while (y < size.height) {
                        drawRect(color = Color(0xFF2C3038), topLeft = Offset(0f, y), size = Size(size.width, 2.5.dp.toPx()))
                        y += step
                    }
                }
            }

            Box(
                modifier = Modifier
                    .width(40.dp)
                    .height(baseFlangeH)
                    .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xFF3F3F46), Color(0xFFA1A1AA), Color(0xFF52525B), Color(0xFF27272A))
                        )
                    )
            )
        }

        // Dedicated Red SOS Shoulder Emergency Button (always emergency red regardless of body theme)
        Box(
            modifier = Modifier
                .heightIn(min = 44.dp)
                .clickable(role = Role.Button, onClick = onSosClick)
                .semantics { contentDescription = "SOS Emergency Alert Trigger" },
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(
                modifier = Modifier
                    .width(66.dp)
                    .height(23.dp)
                    .clip(RoundedCornerShape(topStart = 7.dp, topEnd = 7.dp, bottomStart = 2.dp, bottomEnd = 2.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(SosRedLight.copy(alpha = sosGlowAlpha), SosRed, SosRedDeep)
                        )
                    )
                    .border(
                        width = if (hasActiveSos) 1.5.dp else 1.dp,
                        color = Color.White.copy(alpha = if (hasActiveSos) 0.75f else 0.30f),
                        shape = RoundedCornerShape(topStart = 7.dp, topEnd = 7.dp, bottomStart = 2.dp, bottomEnd = 2.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val step = 5.dp.toPx()
                    var x = 4.dp.toPx()
                    while (x < size.width - 3.dp.toPx()) {
                        drawLine(
                            color = Color.White.copy(alpha = 0.09f),
                            start = Offset(x, 2.dp.toPx()),
                            end = Offset(x, size.height - 2.dp.toPx()),
                            strokeWidth = 1.5.dp.toPx()
                        )
                        x += step
                    }
                }
                Text(
                    text = "SOS",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.8.sp
                )
            }
        }
    }
}

@Composable
private fun RadioTopLabelBar(
    palette: ResolvedRadioPalette,
    deviceId: String,
    isConnected: Boolean,
    isStandbyOff: Boolean,
    livePttState: LivePttState,
    hasActiveSos: Boolean,
    openAlertCount: Int,
    reducedMotion: Boolean,
    onServerChipClick: () -> Unit,
    onAlertsClick: () -> Unit,
    onAppearanceClick: () -> Unit
) {
    val (ledLabel, ledColor) = when {
        hasActiveSos -> "SOS" to SosRedBright
        isStandbyOff -> "OFF" to TextSubtle
        livePttState is LivePttState.Transmitting -> "TX" to AccentOrangeBright
        livePttState is LivePttState.Listening -> "RX" to StatusOnline
        livePttState is LivePttState.Busy -> "BSY" to AccentAmber
        livePttState is LivePttState.Requesting -> "REQ" to AccentAmber
        isConnected -> "RDY" to StatusOnline
        else -> "LNK" to TextSubtle
    }

    val pulseAlpha = if ((hasActiveSos || livePttState is LivePttState.Transmitting) && !reducedMotion) {
        val inf = rememberInfiniteTransition(label = "led_pulse")
        val a by inf.animateFloat(0.45f, 1f, infiniteRepeatable(tween(480), RepeatMode.Reverse), label = "led_a")
        a
    } else 1f

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = "WALKIE",
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp,
                maxLines = 1,
                softWrap = false,
                color = palette.labelText
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.25f))
                    .border(1.dp, BorderGlass, RoundedCornerShape(6.dp))
                    .clickable(onClick = onServerChipClick)
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "LAN",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 8.5.sp,
                    maxLines = 1,
                    softWrap = false,
                    color = AccentAmber
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.25f))
                    .border(
                        1.dp,
                        if (openAlertCount > 0) AccentAmber.copy(alpha = 0.6f) else BorderGlass,
                        RoundedCornerShape(6.dp)
                    )
                    .clickable(onClick = onAlertsClick)
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            ) {
                Text(
                    text = if (openAlertCount > 0) "SOS:$openAlertCount" else "LOG",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 8.5.sp,
                    maxLines = 1,
                    softWrap = false,
                    color = if (openAlertCount > 0) AccentAmber else palette.labelSubtle
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.25f))
                    .border(1.dp, BorderGlass, RoundedCornerShape(6.dp))
                    .semantics { contentDescription = "Customize radio & chat appearance" }
                    .clickable(role = Role.Button, onClick = onAppearanceClick)
                    .padding(horizontal = 5.dp, vertical = 3.dp)
            ) {
                PaletteSlidersIcon(color = palette.labelText, modifier = Modifier.size(11.dp))
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = deviceId.take(6),
                fontFamily = FontFamily.Monospace,
                fontSize = 8.sp,
                maxLines = 1,
                softWrap = false,
                color = palette.labelSubtle
            )
            Text(
                text = ledLabel,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                color = ledColor
            )
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(ledColor.copy(alpha = pulseAlpha))
            )
        }
    }
}

@Composable
private fun RadioModeSelectorBar(
    selectedMode: RadioBroadcastMode,
    canTransmitAllCall: Boolean,
    isIncomingAllCall: Boolean,
    isPrivateSelected: Boolean,
    isEnabled: Boolean,
    palette: ResolvedRadioPalette,
    onSelectMode: (RadioBroadcastMode) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.28f))
            .border(1.dp, BorderGlass, RoundedCornerShape(10.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val deptSelected = selectedMode == RadioBroadcastMode.DEPARTMENT
        val allCallSelected = selectedMode == RadioBroadcastMode.ALL_CALL
        val smartHighlight = if (isPrivateSelected && deptSelected) PrivateCyan else AccentAmber
        Box(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 28.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(if (deptSelected) smartHighlight else Color.Transparent)
                .clickable(enabled = isEnabled) { onSelectMode(RadioBroadcastMode.DEPARTMENT) },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (isPrivateSelected && deptSelected) "PRIVATE · 1:1" else "DEPT RADIO",
                fontFamily = FontFamily.Monospace,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold,
                color = if (deptSelected) Color(0xFF071622) else palette.labelSubtle,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }

        val allCallBg = when {
            allCallSelected -> AccentOrangeBright
            isIncomingAllCall -> AccentAmber.copy(alpha = 0.22f)
            else -> Color.Transparent
        }
        val allCallTextColor = when {
            allCallSelected -> Color(0xFF1A0D02)
            isIncomingAllCall -> AccentAmber
            canTransmitAllCall -> palette.labelText
            else -> palette.labelSubtle.copy(alpha = 0.65f)
        }
        Box(
            modifier = Modifier
                .weight(1.18f)
                .heightIn(min = 28.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(allCallBg)
                .border(
                    width = if (isIncomingAllCall && !allCallSelected) 1.dp else 0.dp,
                    color = if (isIncomingAllCall && !allCallSelected) AccentAmber else Color.Transparent,
                    shape = RoundedCornerShape(7.dp)
                )
                .clickable(enabled = isEnabled) { onSelectMode(RadioBroadcastMode.ALL_CALL) },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (canTransmitAllCall) "ALL-CALL · ALL DEPTS" else "ALL-CALL (LOCKED)",
                fontFamily = FontFamily.Monospace,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold,
                color = allCallTextColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private val PrivateCyan = Color(0xFF38BDF8)

@Composable
private fun OledRadioDisplay(
    height: Dp,
    isStandbyOff: Boolean,
    signalBars: Int,
    batteryPercent: Int?,
    voiceVolumePercent: Int,
    hasMicPermission: Boolean,
    connectionState: ConnectionState,
    discoveryStatus: DiscoveryStatus,
    livePttState: LivePttState,
    hasActiveSos: Boolean,
    isAllCallModeSelected: Boolean,
    isPrivateMode: Boolean,
    isOutputMuted: Boolean,
    isSpeakerphone: Boolean,
    channelDisplay: String,
    serverEndpointDisplay: String,
    peerOrSpeakerLabel: String,
    activeSpeakerName: String?,
    audioLevel: Float,
    reducedMotion: Boolean,
    onPeerTap: () -> Unit
) {
    val contentScaleY by animateFloatAsState(
        targetValue = if (isStandbyOff) 0.03f else 1f,
        animationSpec = if (reducedMotion) snap() else tween(260),
        label = "oled_crt_y"
    )
    val contentAlpha by animateFloatAsState(
        targetValue = if (isStandbyOff) 0f else 1f,
        animationSpec = if (reducedMotion) snap() else tween(240),
        label = "oled_crt_alpha"
    )

    val (statusLabel, statusColor) = when {
        isStandbyOff -> "STANDBY OFF" to TextMuted
        hasActiveSos -> "EMERGENCY" to SosRedBright
        livePttState is LivePttState.Transmitting -> {
            val prefix = when {
                livePttState.isAllCall -> "ALL-CALL TX"
                livePttState.isPrivate -> "PRIVATE"
                else -> "TRANSMITTING"
            }
            val suffix = if (livePttState.iceState == "connected") {
                if (livePttState.isPrivate) "TRANSMITTING" else "LIVE"
            } else {
                if (livePttState.isPrivate) "CONNECTING" else "LINK"
            }
            "$prefix · $suffix ${formatDuration(livePttState.elapsedMs)}" to AccentOrangeBright
        }
        livePttState is LivePttState.Listening -> {
            val verb = when {
                isOutputMuted && livePttState.isAllCall -> "ALL-CALL MUTED"
                livePttState.isAllCall -> "ALL-CALL LIVE"
                isOutputMuted && livePttState.isPrivate -> "PRIVATE · MUTED"
                livePttState.isPrivate -> "PRIVATE · RECEIVING"
                isOutputMuted -> "MUTED RX"
                else -> "RECEIVING AUDIO"
            }
            val color = when {
                isOutputMuted -> SosRedBright
                livePttState.isAllCall -> AccentAmberBright
                livePttState.isPrivate -> PrivateCyan
                else -> StatusOnline
            }
            verb to color
        }
        livePttState is LivePttState.Requesting -> {
            if (isPrivateMode) "PRIVATE · CONNECTING" to AccentAmber
            else "REQUESTING MIC" to AccentAmber
        }
        livePttState is LivePttState.Busy -> {
            val label = when {
                livePttState.isAllCall -> "ALL-CALL ACTIVE"
                livePttState.isPrivate -> "PRIVATE · BUSY"
                else -> "CHANNEL BUSY"
            }
            label to AccentAmber
        }
        livePttState is LivePttState.ConnectionFailed -> "AUDIO ERROR" to SosRedBright
        connectionState is ConnectionState.Connected && isAllCallModeSelected -> "ALL-CALL · STANDBY" to AccentAmber
        connectionState is ConnectionState.Connected && isPrivateMode -> "PRIVATE · READY" to PrivateCyan
        connectionState is ConnectionState.Connected -> "ONLINE · READY" to TextPrimary
        connectionState is ConnectionState.Connecting -> "CONNECTING" to AccentAmber
        connectionState is ConnectionState.Reconnecting -> "RECONNECTING" to AccentAmber
        discoveryStatus == DiscoveryStatus.SEARCHING -> "SEARCHING LAN" to AccentAmber
        else -> (if (isPrivateMode) "PRIVATE · OFFLINE" else "OFFLINE") to TextMuted
    }

    val micTag = when {
        isStandbyOff -> "MIC OFF"
        !hasMicPermission -> "MIC DENY"
        livePttState is LivePttState.Transmitting -> "MIC LIVE"
        else -> "MIC RDY"
    }

    val waveColor = when {
        hasActiveSos -> SosRedBright
        livePttState is LivePttState.Transmitting -> AccentOrangeBright
        livePttState is LivePttState.Listening && !isOutputMuted && livePttState.isPrivate -> PrivateCyan
        livePttState is LivePttState.Listening && !isOutputMuted -> StatusOnline
        else -> TextSubtle
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(14.dp))
            .background(Brush.verticalGradient(listOf(BgOledTop, BgOledDeep)))
            .border(2.dp, Color(0xFF0A0C0F), RoundedCornerShape(14.dp))
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val glare = Path().apply {
                moveTo(0f, 0f)
                lineTo(size.width * 0.34f, 0f)
                lineTo(size.width * 0.14f, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(
                path = glare,
                brush = Brush.linearGradient(
                    colors = listOf(Color.White.copy(alpha = 0.08f), Color.Transparent)
                )
            )
        }

        if (isStandbyOff) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .height(1.5.dp)
                    .background(TextSubtle.copy(alpha = 0.25f))
            )
            Text(
                text = "STANDBY OFF · BACKGROUND ACTIVE",
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = TextSubtle,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .graphicsLayer {
                    scaleY = contentScaleY
                    alpha = contentAlpha
                },
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.height(11.dp)
                ) {
                    for (bar in 1..4) {
                        val active = bar <= signalBars
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height((3 + bar * 2).dp)
                                .clip(RoundedCornerShape(1.dp))
                                .background(if (active) StatusOnline else TextSubtle.copy(alpha = 0.32f))
                        )
                    }
                }

                Text(
                    text = "$micTag · ${if (isSpeakerphone) "SPK" else "EAR"}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 8.5.sp,
                    maxLines = 1,
                    softWrap = false,
                    color = if (livePttState is LivePttState.Transmitting) AccentOrangeBright else TextMuted
                )

                val rightTelemetry = buildString {
                    if (isOutputMuted) append("MUTE") else append("V$voiceVolumePercent%")
                    append(" · ")
                    append(batteryPercent?.let { "$it%" } ?: "--%")
                }
                Text(
                    text = rightTelemetry,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 8.5.sp,
                    maxLines = 1,
                    softWrap = false,
                    color = if (isOutputMuted) SosRedBright else TextMuted
                )
            }

            Text(
                text = statusLabel,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                letterSpacing = 0.6.sp,
                color = statusColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = channelDisplay,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (height < 115.dp) 13.5.sp else 15.sp,
                        color = Color.White,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = serverEndpointDisplay,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 8.5.sp,
                        color = TextMuted,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Column(
                    horizontalAlignment = Alignment.End,
                    modifier = Modifier
                        .padding(start = 8.dp)
                        .clickable(onClick = onPeerTap)
                ) {
                    Text(
                        text = when {
                            activeSpeakerName != null -> "SPEAKING"
                            isPrivateMode -> "INDIVIDUAL"
                            else -> "PEER"
                        },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 8.sp,
                        color = when {
                            activeSpeakerName != null && isPrivateMode -> PrivateCyan
                            activeSpeakerName != null -> StatusOnline
                            isPrivateMode -> PrivateCyan
                            else -> TextSubtle
                        }
                    )
                    Text(
                        text = peerOrSpeakerLabel,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        color = when {
                            activeSpeakerName != null && isPrivateMode -> PrivateCyan
                            activeSpeakerName != null -> StatusOnline
                            isPrivateMode -> PrivateCyan
                            else -> AccentAmber
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            OledAudioWaveform(
                audioLevel = audioLevel,
                activeColor = waveColor,
                isActive = !isStandbyOff && (
                    livePttState is LivePttState.Transmitting ||
                        (livePttState is LivePttState.Listening && !isOutputMuted) ||
                        hasActiveSos
                    ),
                reducedMotion = reducedMotion,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
            )
        }
    }
}

@Composable
private fun OledAudioWaveform(
    audioLevel: Float,
    activeColor: Color,
    isActive: Boolean,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val shapeProfile = remember {
        floatArrayOf(
            0.22f, 0.34f, 0.48f, 0.62f, 0.78f, 0.56f, 0.88f, 0.70f,
            0.96f, 0.82f, 1.00f, 0.90f, 0.90f, 1.00f, 0.82f, 0.96f,
            0.70f, 0.88f, 0.56f, 0.78f, 0.62f, 0.48f, 0.34f, 0.22f
        )
    }

    Canvas(modifier = modifier) {
        val bars = shapeProfile.size
        val slotW = size.width / bars
        val barW = 2.6.dp.toPx().coerceAtMost(slotW * 0.56f)
        val level = if (!isActive || reducedMotion) 0f else audioLevel.coerceIn(0f, 1f)

        for (i in 0 until bars) {
            val weight = shapeProfile[i]
            val activeFrac = if (isActive && level > 0.02f) {
                (0.18f + level * weight * 0.82f).coerceIn(0.18f, 1f)
            } else {
                0.20f
            }
            val barH = size.height * activeFrac
            val x = i * slotW + (slotW - barW) / 2f
            val y = size.height - barH
            drawRoundRect(
                color = if (isActive && level > 0.02f) activeColor else TextSubtle.copy(alpha = 0.45f),
                topLeft = Offset(x, y),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
        }
    }
}

@Composable
private fun AcousticSpeakerGrille(
    isReceivingAudio: Boolean,
    isIncomingAllCall: Boolean,
    isIncomingPrivate: Boolean,
    speakerName: String?,
    audioLevel: Float,
    isOutputMuted: Boolean,
    reducedMotion: Boolean,
    grilleHeight: Dp,
    modifier: Modifier = Modifier
) {
    val activeGlow = if (isReceivingAudio && !reducedMotion) {
        (0.20f + audioLevel * 0.80f).coerceIn(0.20f, 1f)
    } else if (isReceivingAudio) {
        0.45f
    } else {
        0f
    }

    val grilleAccent = when {
        isIncomingAllCall -> AccentAmberBright
        isIncomingPrivate -> PrivateCyan
        else -> StatusOnline
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (speakerName != null) {
            Row(
                modifier = Modifier
                    .padding(bottom = 4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        when {
                            isOutputMuted -> Color(0xFF2D1719)
                            isIncomingAllCall -> AccentAmber.copy(alpha = 0.22f + activeGlow * 0.18f)
                            isIncomingPrivate -> PrivateCyan.copy(alpha = 0.18f + activeGlow * 0.18f)
                            else -> StatusOnline.copy(alpha = 0.14f + activeGlow * 0.16f)
                        }
                    )
                    .border(
                        1.dp,
                        when {
                            isOutputMuted -> SosRedBright.copy(alpha = 0.55f)
                            else -> grilleAccent.copy(alpha = 0.50f + activeGlow * 0.4f)
                        },
                        RoundedCornerShape(999.dp)
                    )
                    .padding(horizontal = 10.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (isOutputMuted) SosRedBright else grilleAccent)
                )
                Text(
                    text = when {
                        isOutputMuted && isIncomingAllCall -> "ALL-CALL MUTED · $speakerName"
                        isOutputMuted && isIncomingPrivate -> "PRIVATE MUTED · $speakerName"
                        isOutputMuted -> "MUTED · $speakerName"
                        isIncomingAllCall -> "ALL-CALL · $speakerName"
                        isIncomingPrivate -> "PRIVATE CALL · $speakerName"
                        else -> "SPEAKING · $speakerName"
                    },
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.sp,
                    color = if (isOutputMuted) SosRedBright else grilleAccent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(grilleHeight)
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF0E1014), Color(0xFF15181E))))
                .border(
                    width = 1.dp,
                    color = if (isReceivingAudio) grilleAccent.copy(alpha = 0.30f + activeGlow * 0.50f) else BorderGlass,
                    shape = RoundedCornerShape(12.dp)
                )
                .padding(horizontal = 13.dp, vertical = 6.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)

                if (isReceivingAudio && activeGlow > 0.05f) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(grilleAccent.copy(alpha = activeGlow * 0.28f), Color.Transparent),
                            center = center,
                            radius = size.width * 0.52f
                        ),
                        radius = size.width * 0.52f,
                        center = center
                    )
                    if (!reducedMotion && audioLevel > 0.03f) {
                        drawCircle(
                            color = grilleAccent.copy(alpha = (audioLevel * 0.65f).coerceIn(0.15f, 0.7f)),
                            radius = (8.dp.toPx() + audioLevel * size.height * 0.55f),
                            center = center,
                            style = Stroke(width = 1.4.dp.toPx())
                        )
                    }
                }

                val cols = 11
                val rows = 4
                val stepX = size.width / (cols - 1).coerceAtLeast(1)
                val stepY = size.height / (rows - 1).coerceAtLeast(1)
                val holeR = (size.height * 0.068f).coerceIn(1.7.dp.toPx(), 2.3.dp.toPx())
                val holeCoreColor = if (isReceivingAudio && audioLevel > 0.05f) Color(0xFF0A1D13) else Color(0xFF040507)
                val rimColor = if (isReceivingAudio) grilleAccent.copy(alpha = 0.22f + audioLevel * 0.45f) else Color.White.copy(alpha = 0.11f)

                for (row in 0 until rows) {
                    for (col in 0 until cols) {
                        val cx = col * stepX
                        val cy = row * stepY
                        drawCircle(color = rimColor, radius = holeR + 0.5.dp.toPx(), center = Offset(cx, cy + 0.6.dp.toPx()))
                        drawCircle(color = holeCoreColor, radius = holeR, center = Offset(cx, cy))
                    }
                }
            }
        }
    }
}

@Composable
private fun RadioDomePttControl(
    ringSize: Dp,
    buttonSize: Dp,
    palette: ResolvedRadioPalette,
    livePttState: LivePttState,
    audioLevel: Float,
    isConnected: Boolean,
    isRadioStandbyOff: Boolean,
    isClipBusy: Boolean,
    hasMicPermission: Boolean,
    reducedMotion: Boolean,
    onRequestMicPermission: () -> Unit,
    onStartLivePtt: () -> Unit,
    onReleaseLivePtt: () -> Unit,
    onBlockedTap: (String) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val isTransmitting = livePttState is LivePttState.Transmitting && !isRadioStandbyOff
    val isListening = livePttState is LivePttState.Listening && !isRadioStandbyOff
    val isBusy = livePttState is LivePttState.Busy

    var isPressedLocally by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isPressedLocally || isTransmitting) 0.93f else 1f,
        animationSpec = if (reducedMotion) snap() else tween(85),
        label = "ptt_press_scale"
    )

    val domeTop = when {
        isRadioStandbyOff || !isConnected -> Color(0xFF2E333C)
        isBusy || isListening -> Color(0xFF472124)
        else -> palette.pttTop
    }
    val domeMid = when {
        isRadioStandbyOff || !isConnected -> Color(0xFF1A1E24)
        isBusy || isListening -> Color(0xFF2B1316)
        else -> palette.pttMid
    }
    val domeBot = when {
        isRadioStandbyOff || !isConnected -> Color(0xFF111419)
        isBusy || isListening -> Color(0xFF180A0C)
        else -> palette.pttBot
    }

    val pttSubLabel = when {
        isRadioStandbyOff -> "OFF"
        !isConnected -> "OFFLINE"
        isTransmitting -> "TX LIVE"
        livePttState is LivePttState.Requesting -> "WAIT"
        isListening -> "RX"
        isBusy -> "BUSY"
        !hasMicPermission -> "MIC?"
        else -> "HOLD PTT"
    }

    val activeBorderColor = when {
        isTransmitting -> AccentAmberBright
        palette.useDarkContrastPtt -> AccentAmber.copy(alpha = 0.72f)
        else -> Color.White.copy(alpha = 0.18f)
    }

    Box(
        modifier = Modifier
            .size(ringSize)
            .clip(CircleShape)
            .background(
                Brush.sweepGradient(
                    listOf(Color(0xFF1B1E24), Color(0xFF0E1014), Color(0xFF262A34), Color(0xFF0E1014), Color(0xFF1B1E24))
                )
            )
            .border(1.dp, BorderGlass, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (isTransmitting && !reducedMotion) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    color = AccentOrangeBright.copy(alpha = (0.28f + audioLevel * 0.65f).coerceIn(0.28f, 0.92f)),
                    radius = (buttonSize.toPx() / 2f) + (2.dp.toPx() + audioLevel * 7.dp.toPx()),
                    style = Stroke(width = 2.5.dp.toPx())
                )
            }
        }

        Box(
            modifier = Modifier
                .size(buttonSize)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .shadow(elevation = if (isTransmitting) 18.dp else 10.dp, shape = CircleShape)
                .clip(CircleShape)
                .background(Brush.radialGradient(colors = listOf(domeTop, domeMid, domeBot)))
                .border(width = if (isTransmitting) 2.5.dp else 2.dp, color = activeBorderColor, shape = CircleShape)
                .semantics { contentDescription = "Hold to transmit live Push-to-Talk audio" }
                .pointerInput(isConnected, isRadioStandbyOff, isClipBusy, hasMicPermission) {
                    detectTapGestures(
                        onPress = {
                            if (isRadioStandbyOff) {
                                onBlockedTap("Radio is in Standby Off. Tap Power to wake radio controls.")
                                return@detectTapGestures
                            }
                            if (!isConnected) {
                                onBlockedTap("Offline. Connect to local relay server before talking.")
                                return@detectTapGestures
                            }
                            if (!hasMicPermission) {
                                onRequestMicPermission()
                                return@detectTapGestures
                            }
                            if (isClipBusy) {
                                onBlockedTap("Voice note recording/upload in progress.")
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
            Canvas(modifier = Modifier.fillMaxSize()) {
                val step = 9.dp.toPx()
                val r = 0.95.dp.toPx()
                var y = step
                while (y < size.height - step * 0.5f) {
                    var x = step
                    while (x < size.width - step * 0.5f) {
                        val dx = x - size.width / 2f
                        val dy = y - size.height / 2f
                        if (dx * dx + dy * dy < (size.width * 0.42f) * (size.width * 0.42f)) {
                            drawCircle(color = Color.White.copy(alpha = 0.14f), radius = r, center = Offset(x, y))
                        }
                        x += step
                    }
                    y += step
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                MicVectorIcon(
                    color = if (isConnected && !isRadioStandbyOff) Color.White else TextMuted,
                    modifier = Modifier.size((buttonSize * 0.25f).coerceIn(20.dp, 28.dp))
                )
                Text(
                    text = pttSubLabel,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (buttonSize < 88.dp) 9.sp else 10.sp,
                    letterSpacing = 1.4.sp,
                    color = if (isConnected && !isRadioStandbyOff) Color.White else TextMuted
                )
            }
        }
    }
}

@Composable
private fun MicPortPinhole(lit: Boolean, level: Float = 0f) {
    Box(
        modifier = Modifier
            .size(9.dp)
            .clip(CircleShape)
            .background(
                if (lit) {
                    val intensity = (0.65f + level * 0.35f).coerceIn(0.65f, 1f)
                    Brush.radialGradient(listOf(Color(0xFFFDBA74), AccentOrange.copy(alpha = intensity), Color(0xFF7C2D12)))
                } else {
                    Brush.radialGradient(listOf(Color(0xFF040507), Color(0xFF22262E)))
                }
            )
            .border(1.dp, BorderGlass, CircleShape)
    )
}

@Composable
private fun TactileKeyButton(
    label: String,
    palette: ResolvedRadioPalette,
    height: Dp,
    enabled: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(11.dp))
            .background(Brush.verticalGradient(listOf(palette.keyTop, palette.keyBot)))
            .border(1.dp, BorderGlass, RoundedCornerShape(11.dp))
            .semantics { this.contentDescription = contentDescription }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            fontSize = if (height < 36.dp) 9.sp else 9.5.sp,
            letterSpacing = 0.2.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
            color = if (enabled) palette.labelText else palette.labelSubtle
        )
    }
}

@Composable
private fun HardwareRoundKey(
    size: Dp,
    palette: ResolvedRadioPalette,
    contentDescription: String,
    borderColor: Color,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(palette.keyTop, palette.keyBot)))
            .border(1.dp, borderColor, CircleShape)
            .semantics { this.contentDescription = contentDescription }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun rememberBatteryLevelPercent(): Int? {
    val context = LocalContext.current
    var level by remember {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val cap = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        mutableStateOf(cap.takeIf { it in 0..100 })
    }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val lvl = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                if (lvl >= 0 && scale > 0) {
                    level = ((lvl * 100f) / scale.toFloat()).toInt().coerceIn(0, 100)
                }
            }
        }
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        context.registerReceiver(receiver, filter)
        onDispose {
            try {
                context.unregisterReceiver(receiver)
            } catch (_: Exception) {
            }
        }
    }

    return level
}
