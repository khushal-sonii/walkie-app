package com.walkielink.app.ui.settings

import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.walkielink.app.data.model.ChatThemePreset
import com.walkielink.app.data.model.ConnectionState
import com.walkielink.app.data.model.VerificationStatus
import com.walkielink.app.data.model.WalkieChannel
import com.walkielink.app.data.model.resolveRadioPalette
import com.walkielink.app.ui.chat.ChatUiState
import com.walkielink.app.ui.theme.AccentAmber
import com.walkielink.app.ui.theme.AccentAmberDark
import com.walkielink.app.ui.theme.BgHull
import com.walkielink.app.ui.theme.BgPanel
import com.walkielink.app.ui.theme.BorderSlate
import com.walkielink.app.ui.theme.SosRed
import com.walkielink.app.ui.theme.SosRedBright
import com.walkielink.app.ui.theme.StatusOnline
import com.walkielink.app.ui.theme.TextMuted
import com.walkielink.app.ui.theme.TextPrimary

@Composable
fun SettingsScreen(
    state: ChatUiState,
    hasMicPermission: Boolean,
    hasNotificationPermission: Boolean,
    onOpenProfileDialog: () -> Unit,
    onOpenChangePassword: () -> Unit,
    onOpenAccountSwitchLogin: () -> Unit,
    onConfirmLogout: () -> Unit,
    onOpenRadioAppearance: () -> Unit,
    onOpenChatAppearance: () -> Unit,
    onToggleNotifications: (Boolean) -> Unit,
    onToggleSound: (Boolean) -> Unit,
    onToggleVibration: (Boolean) -> Unit,
    onRequestMicPermission: () -> Unit,
    onOpenAppSystemSettings: () -> Unit,
    onOpenAdminConsole: () -> Unit,
    onOpenCreateDepartment: () -> Unit,
    onInspectManagedChannel: (String) -> Unit,
    onOpenServerSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val chatTheme = state.chatThemePreset
    val radioPalette = remember(state.radioBodyPreset, state.radioCustomColorArgb) {
        resolveRadioPalette(state.radioBodyPreset, state.radioCustomColorArgb)
    }
    val profile = state.userProfile
    val isConnected = state.connectionState is ConnectionState.Connected
    var showLogoutConfirmDialog by rememberSaveable { mutableStateOf(false) }

    val appVersionText = remember(context) {
        try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            "v${info.versionName ?: "1.0.0"} ($code)"
        } catch (_: Exception) {
            "v1.0.0"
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "Settings",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            color = chatTheme.textPrimary
                        )
                        Text(
                            text = "PROFILE · ACCOUNT · APPEARANCE · SYSTEM",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            color = chatTheme.textMuted
                        )
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(chatTheme.incomingBubbleBg)
                            .border(1.dp, chatTheme.borderColor, RoundedCornerShape(999.dp))
                            .clickable(onClick = onOpenServerSheet)
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (isConnected) StatusOnline else TextMuted)
                        )
                        Text(
                            text = if (isConnected) "ONLINE LAN" else "OFFLINE",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            color = if (isConnected) StatusOnline else chatTheme.textMuted
                        )
                    }
                }

                // 1. MY PROFILE
                SettingsCard(title = "MY PROFILE", chatTheme = chatTheme) {
                    val statusColor = when (profile?.verificationStatus) {
                        VerificationStatus.VERIFIED -> StatusOnline
                        VerificationStatus.PENDING_VERIFICATION -> AccentAmber
                        VerificationStatus.REVOKED -> SosRedBright
                        else -> chatTheme.textMuted
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = profile?.verificationStatus?.displayLabel ?: "Not Registered",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = statusColor
                        )
                        Text(
                            text = if (profile == null) "Register / Setup >" else "Edit Profile >",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = chatTheme.accentColor,
                            modifier = Modifier.clickable(onClick = onOpenProfileDialog)
                        )
                    }
                    HorizontalDivider(color = chatTheme.borderColor, modifier = Modifier.padding(vertical = 6.dp))
                    ProfileFieldRow("Full Name", profile?.fullName ?: "Not signed in", chatTheme)
                    ProfileFieldRow("Employee ID", profile?.employeeId?.ifBlank { "Unregistered" } ?: "Unregistered", chatTheme)
                    ProfileFieldRow("Department", profile?.department?.ifBlank { "General" } ?: "General Only", chatTheme)
                    ProfileFieldRow("Designation", profile?.designation?.ifBlank { "—" } ?: "—", chatTheme)
                    ProfileFieldRow("Device ID", state.deviceId, chatTheme, monospace = true)
                    ProfileFieldRow(
                        label = "Account Role",
                        value = profile?.accountRoleDisplay ?: "Worker",
                        chatTheme = chatTheme,
                        valueColor = if (profile?.isAnyAdmin == true || profile?.canAllCall == true) {
                            AccentAmber
                        } else {
                            chatTheme.textPrimary
                        }
                    )
                }

                // 2. ACCOUNT
                SettingsCard(title = "ACCOUNT", chatTheme = chatTheme) {
                    OutlinedButton(
                        onClick = onOpenChangePassword,
                        enabled = profile != null && isConnected,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp),
                        border = BorderStroke(1.dp, chatTheme.borderColor)
                    ) {
                        Text("Change Password", color = chatTheme.textPrimary)
                    }

                    OutlinedButton(
                        onClick = onOpenAccountSwitchLogin,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp),
                        border = BorderStroke(1.dp, AccentAmber.copy(alpha = 0.6f))
                    ) {
                        Text("Login with Another Account", color = AccentAmber, fontWeight = FontWeight.SemiBold)
                    }

                    Button(
                        onClick = { showLogoutConfirmDialog = true },
                        enabled = profile != null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 46.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SosRed.copy(alpha = 0.92f),
                            contentColor = Color.White
                        )
                    ) {
                        Text("Logout", fontWeight = FontWeight.Bold)
                    }
                }

                // 3. APPEARANCE
                SettingsCard(title = "APPEARANCE", chatTheme = chatTheme) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(chatTheme.fieldBg)
                            .border(1.dp, chatTheme.borderColor, RoundedCornerShape(12.dp))
                            .clickable(onClick = onOpenRadioAppearance)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(radioPalette.chassisTop)
                                    .border(2.dp, AccentAmber, CircleShape)
                            )
                            Column {
                                Text(
                                    text = "Walkie-Talkie Body Color",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = chatTheme.textPrimary
                                )
                                Text(
                                    text = state.radioBodyPreset.label,
                                    fontSize = 11.sp,
                                    color = chatTheme.textMuted
                                )
                            }
                        }
                        Text("Change >", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = chatTheme.accentColor)
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(chatTheme.fieldBg)
                            .border(1.dp, chatTheme.borderColor, RoundedCornerShape(12.dp))
                            .clickable(onClick = onOpenChatAppearance)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(chatTheme.accentColor)
                                    .border(1.5.dp, chatTheme.borderColor, CircleShape)
                            )
                            Column {
                                Text(
                                    text = "Chat Theme",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = chatTheme.textPrimary
                                )
                                Text(
                                    text = chatTheme.label,
                                    fontSize = 11.sp,
                                    color = chatTheme.textMuted
                                )
                            }
                        }
                        Text("Change >", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = chatTheme.accentColor)
                    }
                }

                // 4. APPLICATION
                SettingsCard(title = "APPLICATION", chatTheme = chatTheme) {
                    SettingsToggleRow(
                        title = "Notifications",
                        subtitle = if (hasNotificationPermission) {
                            "Background message & channel alerts"
                        } else {
                            "OS permission denied — tap System to allow"
                        },
                        checked = state.notificationsEnabled && hasNotificationPermission,
                        chatTheme = chatTheme,
                        onCheckedChange = { want ->
                            if (want && !hasNotificationPermission) {
                                onOpenAppSystemSettings()
                            } else {
                                onToggleNotifications(want)
                            }
                        }
                    )
                    SettingsToggleRow(
                        title = "Alert Sound",
                        subtitle = "Audio chime on incoming alerts & messages",
                        checked = state.soundEnabled,
                        chatTheme = chatTheme,
                        onCheckedChange = onToggleSound
                    )
                    SettingsToggleRow(
                        title = "Vibration",
                        subtitle = "Tactile haptic & emergency vibration",
                        checked = state.vibrationEnabled,
                        chatTheme = chatTheme,
                        onCheckedChange = onToggleVibration
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Microphone Permission",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = chatTheme.textPrimary
                            )
                            Text(
                                text = if (hasMicPermission) "Granted for PTT & Voice" else "Permission required for live voice",
                                fontSize = 11.sp,
                                color = if (hasMicPermission) StatusOnline else AccentAmber
                            )
                        }
                        TextButton(
                            onClick = if (hasMicPermission) onOpenAppSystemSettings else onRequestMicPermission
                        ) {
                            Text(
                                text = if (hasMicPermission) "OS Settings" else "Grant Mic",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = chatTheme.accentColor
                            )
                        }
                    }

                    HorizontalDivider(color = chatTheme.borderColor)
                    ProfileFieldRow("App Version", appVersionText, chatTheme, monospace = true)
                    ProfileFieldRow(
                        label = "Relay Server",
                        value = state.savedServerAddress.ifBlank { "Auto LAN Discovery" },
                        chatTheme = chatTheme,
                        monospace = true
                    )
                }

                // 5. ADMINISTRATION (Strictly visible only to server-verified Admins)
                if (profile != null && (profile.isAnyAdmin || profile.canAllCall)) {
                    SettingsCard(title = "ADMINISTRATION", chatTheme = chatTheme) {
                        ProfileFieldRow(
                            label = "All-Call Privilege",
                            value = if (profile.canTransmitAllCall) "Authorized (All Departments)" else "Department Only",
                            chatTheme = chatTheme,
                            valueColor = if (profile.canTransmitAllCall) StatusOnline else chatTheme.textMuted
                        )

                        if (profile.isSuperAdmin) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onOpenAdminConsole,
                                    enabled = isConnected,
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AccentAmber,
                                        contentColor = AccentAmberDark
                                    )
                                ) {
                                    Text(
                                        "Super Admin Console",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                OutlinedButton(
                                    onClick = onOpenCreateDepartment,
                                    enabled = isConnected,
                                    modifier = Modifier.weight(1f),
                                    border = BorderStroke(1.dp, chatTheme.borderColor)
                                ) {
                                    Text(
                                        "+ Department",
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        color = chatTheme.textPrimary
                                    )
                                }
                            }
                        }

                        val managedChannels: List<WalkieChannel> = remember(state.channels) {
                            state.channels.filter { it.isManager && it.channelId != "general" }
                        }
                        if (managedChannels.isNotEmpty()) {
                            Text(
                                text = "Managed Departments (${managedChannels.size})",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = chatTheme.textMuted,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                            managedChannels.forEach { ch ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(chatTheme.fieldBg)
                                        .border(1.dp, chatTheme.borderColor, RoundedCornerShape(10.dp))
                                        .clickable { onInspectManagedChannel(ch.channelId) }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "#${ch.channelName}",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = chatTheme.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${ch.memberDeviceIds.size} members · ${ch.onlineMemberCount} online",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.sp,
                                            color = chatTheme.textMuted
                                        )
                                    }
                                    if (ch.pendingJoinDeviceIds.isNotEmpty()) {
                                        Text(
                                            text = "${ch.pendingJoinDeviceIds.size} REQ",
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.sp,
                                            color = AccentAmber,
                                            modifier = Modifier.padding(end = 6.dp)
                                        )
                                    }
                                    Text("Manage >", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = chatTheme.accentColor)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLogoutConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirmDialog = false },
            containerColor = BgPanel,
            titleContentColor = TextPrimary,
            textContentColor = TextMuted,
            title = { Text("Logout from Walkie Link?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Your account, verified permissions, and chat history stay saved on the server. " +
                        "Any active PTT will be released and this device will disconnect from authenticated groups until you sign back in."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showLogoutConfirmDialog = false
                        onConfirmLogout()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SosRed, contentColor = Color.White)
                ) {
                    Text("Confirm Logout", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirmDialog = false }) {
                    Text("Cancel", color = TextMuted)
                }
            }
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    chatTheme: ChatThemePreset,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(BgHull.copy(alpha = if (chatTheme.isLight) 0.06f else 0.78f))
            .border(1.dp, chatTheme.borderColor, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = title,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
            color = chatTheme.accentColor
        )
        content()
    }
}

@Composable
private fun ProfileFieldRow(
    label: String,
    value: String,
    chatTheme: ChatThemePreset,
    monospace: Boolean = false,
    valueColor: Color = chatTheme.textPrimary
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            maxLines = 1,
            softWrap = false,
            color = chatTheme.textMuted
        )
        Text(
            text = value,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            fontSize = if (monospace) 10.5.sp else 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(start = 12.dp)
                .widthIn(max = 200.dp)
        )
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    chatTheme: ChatThemePreset,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = chatTheme.textPrimary
            )
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = chatTheme.textMuted
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = AccentAmberDark,
                checkedTrackColor = AccentAmber,
                uncheckedThumbColor = TextMuted,
                uncheckedTrackColor = BorderSlate
            )
        )
    }
}
