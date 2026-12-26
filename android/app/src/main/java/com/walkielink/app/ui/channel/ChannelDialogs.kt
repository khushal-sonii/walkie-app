package com.walkielink.app.ui.channel

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.walkielink.app.data.model.ChannelType
import com.walkielink.app.data.model.GlobalRole
import com.walkielink.app.data.model.KnownDevice
import com.walkielink.app.data.model.VerificationStatus
import com.walkielink.app.data.model.WalkieChannel
import com.walkielink.app.ui.theme.AccentAmber
import com.walkielink.app.ui.theme.AccentAmberDark
import com.walkielink.app.ui.theme.AckGreenSurface
import com.walkielink.app.ui.theme.BgHull
import com.walkielink.app.ui.theme.BgPanel
import com.walkielink.app.ui.theme.BgPanelElevated
import com.walkielink.app.ui.theme.BorderSlate
import com.walkielink.app.ui.theme.BusyAmberSurface
import com.walkielink.app.ui.theme.SosRed
import com.walkielink.app.ui.theme.SosRedBright
import com.walkielink.app.ui.theme.SosRedSurface
import com.walkielink.app.ui.theme.StatusOnline
import com.walkielink.app.ui.theme.TextMuted
import com.walkielink.app.ui.theme.TextPrimary

@Composable
fun ActiveChannelBar(
    activeChannel: WalkieChannel?,
    activeChannelId: String,
    unreadByChannel: Map<String, Int>,
    onOpenChannelList: () -> Unit,
    onOpenChannelDetails: () -> Unit,
    modifier: Modifier = Modifier
) {
    val channelName = activeChannel?.channelName ?: activeChannelId.replaceFirstChar { it.uppercase() }
    val onlineCount = activeChannel?.onlineMemberCount ?: 1
    val totalMembers = activeChannel?.memberDeviceIds?.size ?: 1
    val otherUnread = unreadByChannel
        .filterKeys { it != activeChannelId }
        .values
        .sum()
    val typeColor = when (activeChannel?.channelType) {
        ChannelType.EMERGENCY -> SosRedBright
        ChannelType.DEFAULT -> StatusOnline
        else -> AccentAmber
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(BgHull)
            .border(1.dp, BorderSlate)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(BgPanelElevated)
                .border(1.dp, BorderSlate, RoundedCornerShape(8.dp))
                .clickable(onClick = onOpenChannelList)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "# $channelName",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = activeChannel?.channelType?.label ?: "DEPT",
                        style = MaterialTheme.typography.labelMedium,
                        color = typeColor
                    )
                }
                Text(
                    text = buildString {
                        append("$onlineCount/$totalMembers online")
                        val activeSpeaker = activeChannel?.activeSpeakerDeviceId
                            ?.takeUnless { it.isBlank() || it.equals("null", ignoreCase = true) }
                        if (activeSpeaker != null) {
                            append(" · Talking: $activeSpeaker")
                        } else if (otherUnread > 0) {
                            append(" · $otherUnread unread")
                        } else {
                            append(" · Channel ready")
                        }
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (otherUnread > 0) AccentAmber else TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "Channels",
                style = MaterialTheme.typography.labelLarge,
                color = AccentAmber,
                modifier = Modifier.padding(start = 8.dp)
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        OutlinedButton(
            onClick = onOpenChannelDetails,
            modifier = Modifier.heightIn(min = 48.dp),
            shape = RoundedCornerShape(8.dp),
            contentPadding = PaddingValues(horizontal = 12.dp)
        ) {
            Text(
                text = "Members",
                style = MaterialTheme.typography.labelMedium,
                color = TextPrimary
            )
        }
    }
}

@Composable
fun ChannelListDialog(
    channels: List<WalkieChannel>,
    activeChannelId: String,
    unreadByChannel: Map<String, Int>,
    isConnected: Boolean,
    onSelectChannel: (WalkieChannel) -> Unit,
    onRequestJoinChannel: (WalkieChannel) -> Unit,
    onInspectChannel: (WalkieChannel) -> Unit,
    onCreateChannelClick: () -> Unit,
    onRefreshChannels: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp),
            shape = RoundedCornerShape(14.dp),
            color = BgPanel,
            border = BorderStroke(1.dp, BorderSlate)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Channels (${channels.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (isConnected) {
                            TextButton(onClick = onRefreshChannels) {
                                Text("Sync", color = TextMuted)
                            }
                            Button(
                                onClick = onCreateChannelClick,
                                modifier = Modifier.heightIn(min = 44.dp),
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AccentAmber,
                                    contentColor = AccentAmberDark
                                )
                            ) {
                                Text("+ New", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        TextButton(onClick = onDismiss) {
                            Text("Close", color = TextMuted)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Only members receive messages, photos, clips & live PTT audio in restricted department channels.",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextMuted
                )
                Spacer(modifier = Modifier.height(10.dp))

                LazyColumn(
                    modifier = Modifier.heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(items = channels, key = { it.channelId }) { channel ->
                        val isSelected = channel.channelId == activeChannelId
                        val unread = unreadByChannel[channel.channelId] ?: 0
                        ChannelRowCard(
                            channel = channel,
                            isSelected = isSelected,
                            unreadCount = unread,
                            onSelect = { onSelectChannel(channel) },
                            onRequestJoin = { onRequestJoinChannel(channel) },
                            onInspect = { onInspectChannel(channel) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelRowCard(
    channel: WalkieChannel,
    isSelected: Boolean,
    unreadCount: Int,
    onSelect: () -> Unit,
    onRequestJoin: () -> Unit,
    onInspect: () -> Unit
) {
    val bg = when {
        isSelected -> BusyAmberSurface
        channel.channelType == ChannelType.EMERGENCY -> SosRedSurface.copy(alpha = 0.5f)
        else -> BgHull
    }
    val border = when {
        isSelected -> AccentAmber
        channel.channelType == ChannelType.EMERGENCY -> SosRed
        else -> BorderSlate
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .clickable(enabled = channel.isMember) { onSelect() }
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "# ${channel.channelName}",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = channel.channelType.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (channel.channelType == ChannelType.EMERGENCY) SosRedBright else AccentAmber
                    )
                    if (channel.isProtected) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "PROTECTED",
                            style = MaterialTheme.typography.labelMedium,
                            color = StatusOnline
                        )
                    }
                }
                if (channel.description.isNotBlank()) {
                    Text(
                        text = channel.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (unreadCount > 0) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(AccentAmber)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "$unreadCount",
                        style = MaterialTheme.typography.labelMedium,
                        color = AccentAmberDark
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${channel.onlineMemberCount}/${channel.memberDeviceIds.size} online" +
                        if (channel.pendingJoinDeviceIds.isNotEmpty() && channel.isManager) {
                            " · ${channel.pendingJoinDeviceIds.size} pending"
                        } else "",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextMuted
                )
                if (!channel.activeSpeakerDeviceId.isNullOrBlank()) {
                    Text(
                        text = "Live PTT: ${channel.activeSpeakerDeviceId}",
                        style = MaterialTheme.typography.labelMedium,
                        color = StatusOnline
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onInspect,
                    modifier = Modifier.heightIn(min = 44.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    Text("Details", color = TextPrimary, style = MaterialTheme.typography.labelMedium)
                }

                when {
                    isSelected -> {
                        Button(
                            onClick = onSelect,
                            modifier = Modifier.heightIn(min = 44.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentAmber,
                                contentColor = AccentAmberDark
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) {
                            Text("Active", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    channel.isMember -> {
                        Button(
                            onClick = onSelect,
                            modifier = Modifier.heightIn(min = 44.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AckGreenSurface,
                                contentColor = StatusOnline
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) {
                            Text("Switch", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    channel.hasPendingRequest -> {
                        OutlinedButton(
                            onClick = {},
                            enabled = false,
                            modifier = Modifier.heightIn(min = 44.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp)
                        ) {
                            Text("Pending", color = AccentAmber, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    else -> {
                        val actionLabel = if (channel.memberDeviceIds.isEmpty()) "Join" else "Request Join"
                        Button(
                            onClick = onRequestJoin,
                            modifier = Modifier.heightIn(min = 44.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BgPanelElevated,
                                contentColor = AccentAmber
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) {
                            Text(actionLabel, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreateChannelDialog(
    currentDeviceId: String,
    knownDevices: List<KnownDevice>,
    onConfirmCreate: (name: String, description: String, type: ChannelType, members: List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var name by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf(ChannelType.DEPARTMENT) }
    val selectedMembers = remember { mutableStateListOf<String>() }

    val availablePeers = remember(knownDevices, currentDeviceId) {
        knownDevices.filterNot { it.deviceId == currentDeviceId }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = RoundedCornerShape(14.dp),
            color = BgPanel,
            border = BorderStroke(1.dp, AccentAmber)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp)
            ) {
                Text(
                    text = "Create Department / Group Channel",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 40) name = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Channel name (2–40 chars)") },
                    placeholder = { Text("e.g., Boiler Maintenance, Night Shift") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = BgHull,
                        unfocusedContainerColor = BgHull,
                        focusedBorderColor = AccentAmber,
                        unfocusedBorderColor = BorderSlate,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = { if (it.length <= 200) description = it },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3,
                    label = { Text("Description (optional)") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = BgHull,
                        unfocusedContainerColor = BgHull,
                        focusedBorderColor = AccentAmber,
                        unfocusedBorderColor = BorderSlate,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )

                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Channel type",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(ChannelType.DEPARTMENT, ChannelType.CUSTOM).forEach { option ->
                        FilterChip(
                            selected = type == option,
                            onClick = { type = option },
                            label = { Text(option.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = BgHull,
                                labelColor = TextPrimary,
                                selectedContainerColor = BusyAmberSurface,
                                selectedLabelColor = AccentAmber
                            )
                        )
                    }
                }

                if (availablePeers.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Add initial members (you are added as Manager)",
                        style = MaterialTheme.typography.labelLarge,
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        availablePeers.forEach { dev ->
                            val picked = selectedMembers.contains(dev.deviceId)
                            FilterChip(
                                selected = picked,
                                onClick = {
                                    if (picked) selectedMembers.remove(dev.deviceId)
                                    else selectedMembers.add(dev.deviceId)
                                },
                                label = {
                                    Text(
                                        "${dev.deviceId} (${if (dev.online) "online" else "offline"})"
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = BgHull,
                                    labelColor = TextPrimary,
                                    selectedContainerColor = AckGreenSurface,
                                    selectedLabelColor = StatusOnline
                                )
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Cancel", color = TextPrimary)
                    }
                    Button(
                        onClick = {
                            onConfirmCreate(name.trim(), description.trim(), type, selectedMembers.toList())
                        },
                        enabled = name.trim().length >= 2,
                        modifier = Modifier
                            .weight(1.4f)
                            .heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentAmber,
                            contentColor = AccentAmberDark
                        )
                    ) {
                        Text("Create Channel", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
fun ChannelDetailDialog(
    channel: WalkieChannel,
    currentDeviceId: String,
    currentUserRole: GlobalRole = GlobalRole.WORKER,
    knownDevices: List<KnownDevice>,
    isConnected: Boolean,
    onRenameUpdate: (newName: String, newDesc: String) -> Unit,
    onArchiveChannel: () -> Unit,
    onAddMember: (targetDeviceId: String) -> Unit,
    onRemoveMember: (targetDeviceId: String) -> Unit,
    onToggleManagerRole: (targetDeviceId: String, promote: Boolean) -> Unit,
    onApproveJoin: (targetDeviceId: String, approve: Boolean) -> Unit,
    onLeaveChannel: () -> Unit,
    onDismiss: () -> Unit
) {
    val isSuperAdmin = currentUserRole == GlobalRole.SUPER_ADMIN
    var editName by rememberSaveable(channel.channelId, channel.channelName) {
        mutableStateOf(channel.channelName)
    }
    var editDesc by rememberSaveable(channel.channelId, channel.description) {
        mutableStateOf(channel.description)
    }
    var manualDeviceId by rememberSaveable(channel.channelId) { mutableStateOf("") }
    var confirmArchive by rememberSaveable(channel.channelId) { mutableStateOf(false) }

    val onlineLookup = remember(knownDevices, channel.onlineDeviceIds) {
        knownDevices.associate { it.deviceId to it.online }
    }
    val nonMembers = remember(knownDevices, channel.memberDeviceIds) {
        knownDevices.filterNot { channel.memberDeviceIds.contains(it.deviceId) }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp),
            shape = RoundedCornerShape(14.dp),
            color = BgPanel,
            border = BorderStroke(1.dp, BorderSlate)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "# ${channel.channelName}",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        Text(
                            text = "${channel.channelType.label} · Created by ${channel.createdBy}",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextMuted
                        )
                    }
                    TextButton(onClick = onDismiss) {
                        Text("Close", color = TextMuted)
                    }
                }

                if (channel.isProtected) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Protected system channel — cannot be archived or deleted.",
                        style = MaterialTheme.typography.labelMedium,
                        color = StatusOnline
                    )
                }

                if (channel.isManager && channel.pendingJoinDeviceIds.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = BorderSlate)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Pending Join Requests (${channel.pendingJoinDeviceIds.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = AccentAmber
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    val knownByDevice = remember(knownDevices) {
                        knownDevices.associateBy { it.deviceId }
                    }
                    val reqCards = channel.pendingRequests.ifEmpty {
                        channel.pendingJoinDeviceIds.map { reqDevId ->
                            val dev = knownByDevice[reqDevId]
                            com.walkielink.app.data.model.JoinRequestProfile(
                                deviceId = reqDevId,
                                userId = dev?.userId,
                                fullName = dev?.fullName ?: reqDevId,
                                employeeId = dev?.employeeId ?: "UNVERIFIED",
                                department = dev?.department ?: channel.channelName,
                                designation = dev?.designation ?: "",
                                globalRole = dev?.globalRole ?: GlobalRole.WORKER,
                                verificationStatus = dev?.verificationStatus ?: VerificationStatus.UNREGISTERED,
                                ipAddress = dev?.ipAddress ?: "",
                                requestedAt = 0L,
                                status = "Pending Approval"
                            )
                        }
                    }
                    reqCards.forEach { req ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(BgHull)
                                .border(1.dp, AccentAmber.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                                .padding(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Name: ${req.fullName}",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary
                                )
                                Text(
                                    text = req.status,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AccentAmber
                                )
                            }
                            Text(
                                text = buildString {
                                    append("Employee ID: ${req.employeeId}")
                                    if (req.designation.isNotBlank()) append(" · ${req.designation}")
                                    append("\nDepartment: ${req.department}")
                                    append("\nDevice ID: ${req.deviceId}")
                                    if (req.ipAddress.isNotBlank()) append("\nIP Address: ${req.ipAddress}")
                                },
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = TextMuted
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            val canApproveSelfGuard = req.deviceId != currentDeviceId || isSuperAdmin
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { onApproveJoin(req.deviceId, false) },
                                    enabled = isConnected && canApproveSelfGuard,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 40.dp)
                                ) {
                                    Text("Reject", color = TextMuted)
                                }
                                Button(
                                    onClick = { onApproveJoin(req.deviceId, true) },
                                    enabled = isConnected && canApproveSelfGuard && req.verificationStatus == VerificationStatus.VERIFIED,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 40.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = StatusOnline,
                                        contentColor = Color(0xFF041D0D)
                                    )
                                ) {
                                    Text("Approve", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = BorderSlate)
                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Members (${channel.onlineMemberCount}/${channel.memberDeviceIds.size} online)",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(8.dp))

                if (channel.memberDeviceIds.isEmpty()) {
                    Text(
                        text = "No members enrolled yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMuted
                    )
                } else {
                    val memberProfileMap = remember(channel.memberProfiles, knownDevices) {
                        val map = mutableMapOf<String, com.walkielink.app.data.model.ChannelMemberProfile>()
                        knownDevices.forEach { d ->
                            map[d.deviceId] = com.walkielink.app.data.model.ChannelMemberProfile(
                                deviceId = d.deviceId,
                                userId = d.userId,
                                fullName = d.fullName ?: d.deviceId,
                                employeeId = d.employeeId ?: "",
                                department = d.department ?: "",
                                designation = d.designation ?: "",
                                globalRole = d.globalRole,
                                channelRole = if (channel.managerDeviceIds.contains(d.deviceId)) "MANAGER" else "MEMBER",
                                verificationStatus = d.verificationStatus,
                                online = d.online,
                                ipAddress = d.ipAddress
                            )
                        }
                        channel.memberProfiles.forEach { p -> map[p.deviceId] = p }
                        map
                    }
                    channel.memberDeviceIds.forEach { memberId ->
                        val profile = memberProfileMap[memberId]
                        val isOnline = profile?.online == true ||
                            onlineLookup[memberId] == true ||
                            channel.onlineDeviceIds.contains(memberId)
                        val memberIsMgr = channel.managerDeviceIds.contains(memberId) ||
                            profile?.channelRole.equals("MANAGER", ignoreCase = true)
                        val memberIsSuper = profile?.globalRole == GlobalRole.SUPER_ADMIN
                        val displayName = profile?.fullName?.takeIf { it.isNotBlank() } ?: memberId

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(BgHull)
                                .border(1.dp, BorderSlate, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(if (isOnline) StatusOnline else TextMuted)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = if (memberId == currentDeviceId) "$displayName (Me)" else displayName,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = TextPrimary
                                    )
                                    val idAndRole = buildString {
                                        if (!profile?.employeeId.isNullOrBlank()) append("${profile?.employeeId} · ")
                                        if (!profile?.designation.isNullOrBlank()) append("${profile?.designation} · ")
                                        append(if (isOnline) "Online" else "Offline")
                                        append(
                                            when {
                                                memberIsSuper -> " · SUPER ADMIN"
                                                memberIsMgr -> " · DEPT ADMIN"
                                                else -> " · Worker"
                                            }
                                        )
                                    }
                                    Text(
                                        text = idAndRole,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (memberIsMgr || memberIsSuper) AccentAmber else TextMuted
                                    )
                                }
                            }

                            if (channel.isManager && channel.channelId != "general") {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (isSuperAdmin && !memberIsSuper) {
                                        TextButton(
                                            onClick = { onToggleManagerRole(memberId, !memberIsMgr) }
                                        ) {
                                            Text(
                                                text = if (memberIsMgr) "Revoke Admin" else "Make Admin",
                                                color = AccentAmber,
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        }
                                    }
                                    val canRemoveTarget = isSuperAdmin || (!memberIsMgr && !memberIsSuper)
                                    if (canRemoveTarget) {
                                        TextButton(onClick = { onRemoveMember(memberId) }) {
                                            Text(
                                                text = "Remove",
                                                color = SosRedBright,
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (channel.isManager && channel.channelId != "general" && isConnected) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Add member device",
                        style = MaterialTheme.typography.labelLarge,
                        color = TextPrimary
                    )
                    if (nonMembers.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        nonMembers.forEach { dev ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = buildString {
                                        append(dev.displayTitle)
                                        if (!dev.employeeId.isNullOrBlank()) append(" · ${dev.employeeId}")
                                        append(" (${if (dev.online) "online" else "offline"})")
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary
                                )
                                Button(
                                    onClick = { onAddMember(dev.deviceId) },
                                    enabled = dev.verificationStatus == VerificationStatus.VERIFIED,
                                    modifier = Modifier.heightIn(min = 40.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AccentAmber,
                                        contentColor = AccentAmberDark
                                    )
                                ) {
                                    Text(
                                        if (dev.verificationStatus == VerificationStatus.VERIFIED) "+ Add" else "Unverified"
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = manualDeviceId,
                            onValueChange = { if (it.length <= 64) manualDeviceId = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            label = { Text("Device ID") },
                            placeholder = { Text("e.g., rmx3360-a468") },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = BgHull,
                                unfocusedContainerColor = BgHull,
                                focusedBorderColor = AccentAmber,
                                unfocusedBorderColor = BorderSlate,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            )
                        )
                        Button(
                            onClick = {
                                val id = manualDeviceId.trim()
                                if (id.isNotBlank()) {
                                    onAddMember(id)
                                    manualDeviceId = ""
                                }
                            },
                            enabled = manualDeviceId.trim().isNotEmpty(),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Add")
                        }
                    }
                }

                if (channel.isManager && !channel.isProtected && isConnected) {
                    Spacer(modifier = Modifier.height(14.dp))
                    HorizontalDivider(color = BorderSlate)
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Channel Settings",
                        style = MaterialTheme.typography.labelLarge,
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = editName,
                        onValueChange = { if (it.length <= 40) editName = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Rename channel") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = BgHull,
                            unfocusedContainerColor = BgHull,
                            focusedBorderColor = AccentAmber,
                            unfocusedBorderColor = BorderSlate,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = editDesc,
                        onValueChange = { if (it.length <= 200) editDesc = it },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 2,
                        label = { Text("Description") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = BgHull,
                            unfocusedContainerColor = BgHull,
                            focusedBorderColor = AccentAmber,
                            unfocusedBorderColor = BorderSlate,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onRenameUpdate(editName.trim(), editDesc.trim()) },
                            enabled = editName.trim().length >= 2,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentAmber,
                                contentColor = AccentAmberDark
                            )
                        ) {
                            Text("Save Changes")
                        }
                        if (isSuperAdmin) {
                            if (!confirmArchive) {
                                OutlinedButton(
                                    onClick = { confirmArchive = true },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Archive", color = SosRedBright)
                                }
                            } else {
                                Button(
                                    onClick = onArchiveChannel,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = SosRed,
                                        contentColor = Color.White
                                    )
                                ) {
                                    Text("Confirm Archive")
                                }
                            }
                        }
                    }
                }

                if (channel.isMember && channel.channelId != "general" && isConnected) {
                    Spacer(modifier = Modifier.height(14.dp))
                    OutlinedButton(
                        onClick = onLeaveChannel,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Leave Channel", color = SosRedBright)
                    }
                }
            }
        }
    }
}
