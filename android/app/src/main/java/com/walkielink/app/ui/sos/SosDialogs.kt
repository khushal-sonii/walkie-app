package com.walkielink.app.ui.sos

import android.graphics.Bitmap
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.walkielink.app.data.media.PhotoProcessor
import com.walkielink.app.data.model.EmergencyCategory
import com.walkielink.app.data.model.SosAlert
import com.walkielink.app.data.model.SosAttachment
import com.walkielink.app.data.model.SosDeliveryStatus
import com.walkielink.app.data.model.SosLocation
import com.walkielink.app.data.model.SosStatus
import com.walkielink.app.data.model.SosTargetScope
import com.walkielink.app.data.repository.DraftAttachmentUploadState
import com.walkielink.app.data.repository.SosDraftAttachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ActiveEmergencyBanner(
    activeAlert: SosAlert,
    openCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isUnacked = activeAlert.status == SosStatus.ACTIVE
    val transition = rememberInfiniteTransition(label = "sos_banner_pulse")
    val pulseAlpha by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 550),
            repeatMode = RepeatMode.Reverse
        ),
        label = "sos_banner_alpha"
    )

    val bg = if (isUnacked) SosRedSurface else BusyAmberSurface
    val border = if (isUnacked) SosRedBright.copy(alpha = pulseAlpha) else AccentAmber
    val dotColor = if (isUnacked) SosRedBright.copy(alpha = pulseAlpha) else AccentAmber
    val zoneText = activeAlert.zone.ifBlank { activeAlert.location.statusLabel }
    val timeText = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(activeAlert.createdAt))
    val ackSummary = activeAlert.acknowledgements
        .joinToString(", ") { it.deviceName }
        .ifBlank { "" }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(bg)
            .border(1.dp, border)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = "${activeAlert.status.name} · ${activeAlert.category.label}" +
                        if (openCount > 1) " (+${openCount - 1})" else "",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary
                )
                Text(
                    text = if (!isUnacked && ackSummary.isNotBlank()) {
                        "Ack by $ackSummary · Src: ${activeAlert.senderName} ($timeText)"
                    } else {
                        "From ${activeAlert.senderName} at $timeText · $zoneText"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = TextMuted
                )
            }
        }
        Text(
            text = "VIEW",
            style = MaterialTheme.typography.labelMedium,
            color = if (isUnacked) SosRedBright else AccentAmber,
            modifier = Modifier.padding(start = 8.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SosTriggerDialog(
    savedZone: String,
    activeChannelName: String = "General",
    isConnected: Boolean,
    hasLocationPermission: Boolean,
    locationState: SosLocation,
    draftAttachments: List<SosDraftAttachment>,
    onRequestLocationPermission: () -> Unit,
    onRefreshLocation: () -> Unit,
    onAddPhoto: () -> Unit,
    onRemovePhoto: (String) -> Unit,
    onConfirmSendSos: (EmergencyCategory, String, String, SosLocation, SosTargetScope) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedCategory by rememberSaveable { mutableStateOf(EmergencyCategory.ACCIDENT) }
    var selectedScope by rememberSaveable { mutableStateOf(SosTargetScope.ALL) }
    var zoneInput by rememberSaveable(savedZone) { mutableStateOf(savedZone) }
    var descriptionInput by rememberSaveable { mutableStateOf("") }
    var awaitingFinalConfirm by rememberSaveable { mutableStateOf(false) }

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
            border = androidx.compose.foundation.BorderStroke(2.dp, SosRed)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp)
            ) {
                Text(
                    text = "EMERGENCY SOS ALERT",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = SosRedBright
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (isConnected) {
                        "Select emergency type and confirm to broadcast immediately."
                    } else {
                        "Offline: SOS will be queued locally and transmitted automatically on reconnect."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isConnected) TextMuted else AccentAmber
                )

                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "Emergency category",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(8.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    EmergencyCategory.entries.forEach { category ->
                        val selected = selectedCategory == category
                        FilterChip(
                            selected = selected,
                            onClick = {
                                selectedCategory = category
                                awaitingFinalConfirm = false
                            },
                            label = { Text(category.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = BgHull,
                                labelColor = TextPrimary,
                                selectedContainerColor = SosRedSurface,
                                selectedLabelColor = TextPrimary
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = BorderSlate,
                                selectedBorderColor = SosRedBright
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "Alert broadcast scope",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = selectedScope == SosTargetScope.ALL,
                        onClick = { selectedScope = SosTargetScope.ALL },
                        label = { Text("Factory-Wide (All)") },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = BgHull,
                            labelColor = TextPrimary,
                            selectedContainerColor = SosRedSurface,
                            selectedLabelColor = TextPrimary
                        )
                    )
                    if (!activeChannelName.equals("General", ignoreCase = true) &&
                        !activeChannelName.equals("Emergency", ignoreCase = true)
                    ) {
                        FilterChip(
                            selected = selectedScope == SosTargetScope.CHANNEL,
                            onClick = { selectedScope = SosTargetScope.CHANNEL },
                            label = { Text("Dept: #$activeChannelName") },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = BgHull,
                                labelColor = TextPrimary,
                                selectedContainerColor = BusyAmberSurface,
                                selectedLabelColor = AccentAmber
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                OutlinedTextField(
                    value = zoneInput,
                    onValueChange = { if (it.length <= 120) zoneInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Factory zone / location (optional)") },
                    placeholder = { Text("e.g., Tunnel North, Bay 3, Boiler Room") },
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
                    value = descriptionInput,
                    onValueChange = { if (it.length <= 500) descriptionInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 4,
                    label = { Text("Short description (optional)") },
                    placeholder = { Text("Describe hazard or assistance needed...") },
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
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(BgHull)
                        .border(1.dp, BorderSlate, RoundedCornerShape(8.dp))
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "GPS status (never blocks SOS)",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextMuted
                            )
                            Text(
                                text = formatLocationSummary(locationState),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (locationState.isLowAccuracy) AccentAmber else TextPrimary
                            )
                        }
                        TextButton(
                            onClick = {
                                if (!hasLocationPermission) {
                                    onRequestLocationPermission()
                                } else {
                                    onRefreshLocation()
                                }
                            }
                        ) {
                            Text(
                                text = if (hasLocationPermission) "Refresh" else "Enable GPS",
                                color = AccentAmber
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(BgHull)
                        .border(1.dp, BorderSlate, RoundedCornerShape(8.dp))
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Hazard photos (optional, never blocks SOS)",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextMuted
                            )
                            Text(
                                text = "${draftAttachments.size}/5 attached",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary
                            )
                        }
                        if (draftAttachments.size < 5) {
                            TextButton(onClick = onAddPhoto) {
                                Text("+ Attach Photo", color = AccentAmber)
                            }
                        }
                    }

                    if (draftAttachments.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            draftAttachments.forEach { draft ->
                                SosDraftAttachmentCard(
                                    draft = draft,
                                    onRemove = { onRemovePhoto(draft.localId) }
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                if (!awaitingFinalConfirm) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("Cancel", color = TextPrimary)
                        }
                        Button(
                            onClick = { awaitingFinalConfirm = true },
                            modifier = Modifier
                                .weight(1.4f)
                                .heightIn(min = 48.dp),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SosRed,
                                contentColor = Color.White
                            )
                        ) {
                            Text(
                                text = "Send SOS",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(SosRedSurface)
                            .border(1.dp, SosRedBright, RoundedCornerShape(8.dp))
                            .padding(12.dp)
                    ) {
                        Text(
                            text = "Confirm emergency broadcast: ${selectedCategory.label}?",
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { awaitingFinalConfirm = false },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("Back", color = TextPrimary)
                            }
                            Button(
                                onClick = {
                                    onConfirmSendSos(
                                        selectedCategory,
                                        zoneInput,
                                        descriptionInput,
                                        locationState,
                                        selectedScope
                                    )
                                },
                                modifier = Modifier
                                    .weight(1.5f)
                                    .heightIn(min = 48.dp),
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SosRedBright,
                                    contentColor = Color.White
                                )
                            ) {
                                Text(
                                    text = "CONFIRM SOS",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.Bold
                                    )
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
fun SosIncomingAlertDialog(
    alert: SosAlert,
    onAcknowledge: () -> Unit,
    onOpenDetails: () -> Unit,
    onOpenAttachment: (SosAttachment) -> Unit = {},
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = RoundedCornerShape(14.dp),
            color = SosRedSurface,
            border = androidx.compose.foundation.BorderStroke(2.dp, SosRedBright)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = "INCOMING SOS EMERGENCY",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = SosRedBright
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = alert.category.label,
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )

                Spacer(modifier = Modifier.height(12.dp))
                MetadataRow("Sender", alert.senderName)
                MetadataRow(
                    "Scope",
                    if (alert.targetScope == SosTargetScope.CHANNEL) {
                        "Dept · #${alert.channelName.ifBlank { alert.channelId }}"
                    } else {
                        "Factory-Wide (All Units)"
                    }
                )
                MetadataRow("Time", formatTimestamp(alert.createdAt))
                if (alert.zone.isNotBlank()) {
                    MetadataRow("Zone", alert.zone)
                }
                MetadataRow("GPS", formatLocationSummary(alert.location))
                if (alert.description.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = alert.description,
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextPrimary
                    )
                }

                if (alert.attachments.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    SosAttachmentsSection(
                        attachments = alert.attachments,
                        onOpenAttachment = onOpenAttachment
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))
                Button(
                    onClick = onAcknowledge,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StatusOnline,
                        contentColor = Color(0xFF041D0D)
                    )
                ) {
                    Text(
                        text = "ACKNOWLEDGE EMERGENCY",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = onOpenDetails) {
                        Text("View Details", color = AccentAmber)
                    }
                    TextButton(onClick = onDismiss) {
                        Text("Silence / Hide", color = TextMuted)
                    }
                }
            }
        }
    }
}

@Composable
fun SosHistoryDialog(
    alerts: List<SosAlert>,
    resolvedAlerts: List<SosAlert> = emptyList(),
    currentDeviceId: String = "",
    readAckMap: Map<String, Long> = emptyMap(),
    onSelectAlert: (SosAlert) -> Unit,
    onRefreshSync: () -> Unit,
    onDismiss: () -> Unit
) {
    var showResolvedAudit by rememberSaveable { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp),
            shape = RoundedCornerShape(14.dp),
            color = BgPanel,
            border = androidx.compose.foundation.BorderStroke(1.dp, BorderSlate)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (showResolvedAudit) {
                            "Resolved Audit Log (${resolvedAlerts.size})"
                        } else {
                            "Active Emergencies (${alerts.size})"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Row {
                        TextButton(onClick = onRefreshSync) {
                            Text("Sync", color = AccentAmber)
                        }
                        TextButton(onClick = onDismiss) {
                            Text("Close", color = TextMuted)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                val displayedList = if (showResolvedAudit) resolvedAlerts else alerts
                if (displayedList.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (showResolvedAudit) {
                                "No resolved audit records stored."
                            } else {
                                "No active emergencies. Resolved alerts clear automatically."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextMuted
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 400.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(items = displayedList, key = { it.alertId }) { alert ->
                            val ackRead = alert.status == SosStatus.ACKNOWLEDGED &&
                                alert.hasDeviceReadAcknowledgements(
                                    deviceId = currentDeviceId,
                                    localReadAt = readAckMap[alert.alertId] ?: 0L
                                )
                            SosHistoryItem(
                                alert = alert,
                                isAckRead = ackRead,
                                onClick = { onSelectAlert(alert) }
                            )
                        }
                    }
                }

                if (resolvedAlerts.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { showResolvedAudit = !showResolvedAudit },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                    ) {
                        Text(
                            text = if (showResolvedAudit) {
                                "Back to Active Alerts (${alerts.size})"
                            } else {
                                "Resolved Audit Log (${resolvedAlerts.size})"
                            },
                            color = TextMuted,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SosHistoryItem(
    alert: SosAlert,
    isAckRead: Boolean = false,
    onClick: () -> Unit
) {
    val (bg, border, statusColor) = when (alert.status) {
        SosStatus.ACTIVE -> Triple(SosRedSurface, SosRedBright, SosRedBright)
        SosStatus.ACKNOWLEDGED -> Triple(BusyAmberSurface, AccentAmber, AccentAmber)
        SosStatus.RESOLVED -> Triple(AckGreenSurface, StatusOnline, StatusOnline)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = alert.category.label,
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary
            )
            Text(
                text = if (alert.status == SosStatus.ACKNOWLEDGED) {
                    if (isAckRead) "ACKNOWLEDGED · READ" else "ACKNOWLEDGED · UNREAD"
                } else {
                    alert.status.name
                },
                style = MaterialTheme.typography.labelMedium,
                color = statusColor
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "From ${alert.senderName} · ${formatTimestamp(alert.createdAt)}",
            style = MaterialTheme.typography.labelMedium,
            color = TextMuted
        )
        if (alert.zone.isNotBlank()) {
            Text(
                text = "Zone: ${alert.zone}",
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary
            )
        }
        val deliveryLabel = when (alert.deliveryStatus) {
            SosDeliveryStatus.QUEUED_OFFLINE -> "Queued offline (not sent yet)"
            SosDeliveryStatus.SENDING -> "Sending to relay..."
            SosDeliveryStatus.SYNCED_ON_SERVER -> {
                if (alert.acknowledgements.isEmpty()) {
                    "Awaiting acknowledgement"
                } else {
                    "Ack by: ${alert.acknowledgements.joinToString(", ") { it.deviceName }}"
                }
            }
        }
        Text(
            text = deliveryLabel,
            style = MaterialTheme.typography.labelMedium,
            color = if (alert.deliveryStatus == SosDeliveryStatus.QUEUED_OFFLINE) AccentAmber else TextMuted
        )
    }
}

@Composable
fun SosDetailDialog(
    alert: SosAlert,
    currentDeviceId: String,
    isConnected: Boolean,
    onMarkAckRead: () -> Unit = {},
    onAcknowledge: () -> Unit,
    onResolve: (String) -> Unit,
    onOpenAttachment: (SosAttachment) -> Unit = {},
    onDismiss: () -> Unit
) {
    LaunchedEffect(alert.alertId, alert.status, alert.latestAckAt) {
        if (alert.status == SosStatus.ACKNOWLEDGED || alert.acknowledgements.isNotEmpty()) {
            onMarkAckRead()
        }
    }
    var showResolveConfirm by rememberSaveable(alert.alertId) { mutableStateOf(false) }
    var resolutionNote by rememberSaveable(alert.alertId) { mutableStateOf("") }

    val canAcknowledge = alert.status != SosStatus.RESOLVED &&
        !alert.hasAcknowledged(currentDeviceId) &&
        alert.deliveryStatus == SosDeliveryStatus.SYNCED_ON_SERVER
    val isCreator = alert.senderDeviceId == currentDeviceId
    val canResolve = alert.status != SosStatus.RESOLVED &&
        isCreator &&
        alert.deliveryStatus == SosDeliveryStatus.SYNCED_ON_SERVER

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
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                when (alert.status) {
                    SosStatus.ACTIVE -> SosRedBright
                    SosStatus.ACKNOWLEDGED -> AccentAmber
                    SosStatus.RESOLVED -> StatusOnline
                }
            )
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
                    Text(
                        text = alert.category.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = alert.status.name,
                        style = MaterialTheme.typography.labelLarge,
                        color = when (alert.status) {
                            SosStatus.ACTIVE -> SosRedBright
                            SosStatus.ACKNOWLEDGED -> AccentAmber
                            SosStatus.RESOLVED -> StatusOnline
                        }
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                MetadataRow("Alert ID", alert.alertId.take(18))
                MetadataRow(
                    "Scope",
                    if (alert.targetScope == SosTargetScope.CHANNEL) {
                        "Dept · #${alert.channelName.ifBlank { alert.channelId }}"
                    } else {
                        "Factory-Wide (All Units)"
                    }
                )
                MetadataRow("Sender", alert.senderName)
                MetadataRow("Created", formatTimestamp(alert.createdAt))
                MetadataRow("Delivery", alert.deliveryStatus.name)
                if (alert.zone.isNotBlank()) MetadataRow("Zone", alert.zone)
                MetadataRow("Location", formatLocationSummary(alert.location))
                if (alert.description.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = alert.description,
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextPrimary
                    )
                }

                if (alert.attachments.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    SosAttachmentsSection(
                        attachments = alert.attachments,
                        onOpenAttachment = onOpenAttachment
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = BorderSlate)
                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Acknowledgements (${alert.acknowledgements.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                if (alert.acknowledgements.isEmpty()) {
                    Text(
                        text = "No device acknowledgements yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMuted
                    )
                } else {
                    alert.acknowledgements.forEach { ack ->
                        Text(
                            text = "• ${ack.deviceName} at ${formatTimestamp(ack.acknowledgedAt)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = StatusOnline
                        )
                    }
                }

                if (alert.status == SosStatus.RESOLVED) {
                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = BorderSlate)
                    Spacer(modifier = Modifier.height(10.dp))
                    MetadataRow("Resolved by", alert.resolvedByName ?: alert.resolvedByDeviceId ?: "-")
                    alert.resolvedAt?.let { MetadataRow("Resolved at", formatTimestamp(it)) }
                    if (alert.resolutionNote.isNotBlank()) {
                        MetadataRow("Note", alert.resolutionNote)
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                if (canAcknowledge) {
                    Button(
                        onClick = onAcknowledge,
                        enabled = isConnected,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = StatusOnline,
                            contentColor = Color(0xFF041D0D)
                        )
                    ) {
                        Text(
                            text = "ACKNOWLEDGE EMERGENCY",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }

                if (canResolve && !showResolveConfirm) {
                    Button(
                        onClick = { showResolveConfirm = true },
                        enabled = isConnected,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentAmber,
                            contentColor = AccentAmberDark
                        )
                    ) {
                        Text(
                            text = "Resolve Emergency",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                } else if (canResolve && showResolveConfirm) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(BgHull)
                            .border(1.dp, AccentAmber, RoundedCornerShape(8.dp))
                            .padding(12.dp)
                    ) {
                        Text(
                            text = "Confirm emergency resolution?",
                            style = MaterialTheme.typography.labelLarge,
                            color = AccentAmber
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = resolutionNote,
                            onValueChange = { if (it.length <= 300) resolutionNote = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("Resolution note (optional)") },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = BgPanel,
                                unfocusedContainerColor = BgPanel,
                                focusedBorderColor = AccentAmber,
                                unfocusedBorderColor = BorderSlate,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            )
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { showResolveConfirm = false },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                            ) {
                                Text("Cancel", color = TextPrimary)
                            }
                            Button(
                                onClick = { onResolve(resolutionNote) },
                                modifier = Modifier
                                    .weight(1.3f)
                                    .heightIn(min = 48.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = StatusOnline,
                                    contentColor = Color(0xFF041D0D)
                                )
                            ) {
                                Text("CONFIRM RESOLVE")
                            }
                        }
                    }
                } else if (alert.status != SosStatus.RESOLVED && !isCreator) {
                    Text(
                        text = "Only creator unit (${alert.senderDeviceId}) can resolve until supervisor role auth is added.",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextMuted
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text("Close", color = TextPrimary)
                }
            }
        }
    }
}

@Composable
private fun SosDraftAttachmentCard(
    draft: SosDraftAttachment,
    onRemove: () -> Unit
) {
    val thumb by produceState<Bitmap?>(initialValue = null, key1 = draft.localThumbPath) {
        value = withContext(Dispatchers.IO) {
            draft.localThumbPath?.let { PhotoProcessor.decodeBitmapSafely(it, 320) }
        }
    }

    val (statusLabel, statusColor) = when (draft.uploadState) {
        DraftAttachmentUploadState.PREPARING -> "Preparing..." to AccentAmber
        DraftAttachmentUploadState.UPLOADING -> "Uploading..." to AccentAmber
        DraftAttachmentUploadState.UPLOADED -> "Uploaded" to StatusOnline
        DraftAttachmentUploadState.FAILED -> "Upload failed" to SosRedBright
    }

    Column(
        modifier = Modifier
            .width(124.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(BgPanel)
            .border(1.dp, BorderSlate, RoundedCornerShape(8.dp))
            .padding(6.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(74.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(BgHull),
            contentAlignment = Alignment.Center
        ) {
            val bmp = thumb
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "SOS draft attachment",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Text(
                    text = "...",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextMuted
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = statusLabel,
            style = MaterialTheme.typography.labelMedium,
            color = statusColor
        )
        TextButton(
            onClick = onRemove,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 40.dp)
        ) {
            Text("Remove", color = TextMuted)
        }
    }
}

@Composable
private fun SosAttachmentsSection(
    attachments: List<SosAttachment>,
    onOpenAttachment: (SosAttachment) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "Attachments (${attachments.size})",
            style = MaterialTheme.typography.labelLarge,
            color = TextPrimary
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            attachments.forEach { att ->
                val previewPath = att.localPreviewPath ?: att.localImagePath
                val bitmap by produceState<Bitmap?>(initialValue = null, key1 = previewPath) {
                    value = withContext(Dispatchers.IO) {
                        previewPath?.let { PhotoProcessor.decodeBitmapSafely(it, 360) }
                    }
                }

                val isMissing = att.uploadFailed || att.imageUrl.isBlank()
                Column(
                    modifier = Modifier
                        .width(126.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(BgHull)
                        .border(
                            1.dp,
                            if (isMissing) AccentAmber else BorderSlate,
                            RoundedCornerShape(8.dp)
                        )
                        .clickable { onOpenAttachment(att) }
                        .padding(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(82.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(BgPanel),
                        contentAlignment = Alignment.Center
                    ) {
                        val bmp = bitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "SOS photo attachment",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Text(
                                text = if (isMissing) "Not uploaded" else "Loading...",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isMissing) AccentAmber else TextMuted
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = when {
                            isMissing -> att.statusNote.ifBlank { "Upload failed" }
                            att.localImagePath != null -> "Tap to view"
                            else -> "Tap to open"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isMissing) AccentAmber else TextMuted
                    )
                }
            }
        }
    }
}

@Composable
private fun MetadataRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = TextMuted
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = TextPrimary
        )
    }
}

private fun formatLocationSummary(loc: SosLocation): String {
    return if (loc.hasCoordinates) {
        val lat = String.format(Locale.US, "%.5f", loc.latitude)
        val lng = String.format(Locale.US, "%.5f", loc.longitude)
        val acc = loc.accuracyMeters?.let { " ±${it.toInt()}m" } ?: ""
        "$lat, $lng$acc (${loc.statusLabel})"
    } else {
        loc.statusLabel
    }
}

private fun formatTimestamp(ts: Long): String {
    return SimpleDateFormat("dd MMM HH:mm:ss", Locale.getDefault()).format(Date(ts))
}
