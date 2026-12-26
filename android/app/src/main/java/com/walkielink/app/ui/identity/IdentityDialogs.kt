package com.walkielink.app.ui.identity

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.walkielink.app.data.model.AdminDirectoryState
import com.walkielink.app.data.model.GlobalRole
import com.walkielink.app.data.model.VerificationStatus
import com.walkielink.app.data.model.VerifiedUserProfile
import com.walkielink.app.data.model.WalkieChannel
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val STANDARD_DEPARTMENTS = listOf(
    "Production",
    "Maintenance",
    "Safety",
    "Security",
    "Quality",
    "Management"
)

@Composable
fun VerifiedProfileDialog(
    deviceId: String,
    profile: VerifiedUserProfile?,
    setupRequired: Boolean,
    isConnected: Boolean,
    isSubmitting: Boolean,
    identityError: String?,
    onRegisterWorker: (
        fullName: String,
        employeeId: String,
        department: String,
        designation: String,
        password: String
    ) -> Unit,
    onSetupSuperAdmin: (
        setupSecret: String,
        fullName: String,
        employeeId: String,
        department: String,
        designation: String,
        password: String
    ) -> Unit,
    onClearError: () -> Unit,
    onDismiss: () -> Unit
) {
    var fullName by rememberSaveable(profile?.fullName) {
        mutableStateOf(profile?.fullName ?: "")
    }
    var employeeId by rememberSaveable(profile?.employeeId) {
        mutableStateOf(profile?.employeeId ?: "")
    }
    var department by rememberSaveable(profile?.department) {
        mutableStateOf(profile?.department?.ifBlank { "Production" } ?: "Production")
    }
    var designation by rememberSaveable(profile?.designation) {
        mutableStateOf(profile?.designation ?: "")
    }
    var password by rememberSaveable { mutableStateOf("") }
    var showSuperAdminSetup by rememberSaveable { mutableStateOf(false) }
    var setupSecret by rememberSaveable { mutableStateOf("") }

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
                            text = "Verified Member Identity",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        Text(
                            text = "Device ID: $deviceId",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = TextMuted
                        )
                    }
                    TextButton(onClick = onDismiss) {
                        Text("Close", color = TextMuted)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Current status & server-verified role summary card
                val statusColor = when (profile?.verificationStatus) {
                    VerificationStatus.VERIFIED -> StatusOnline
                    VerificationStatus.PENDING_VERIFICATION -> AccentAmber
                    VerificationStatus.REVOKED -> SosRedBright
                    null, VerificationStatus.UNREGISTERED -> TextMuted
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(BgHull)
                        .border(1.dp, statusColor.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = profile?.verificationStatus?.displayLabel ?: "Not Registered",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = statusColor
                        )
                        Text(
                            text = profile?.globalRole?.displayLabel ?: "WORKER",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (profile?.isAnyAdmin == true) AccentAmber else TextMuted
                        )
                    }
                    if (profile != null) {
                        Text(
                            text = "${profile.fullName} · ${profile.employeeId}",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = TextPrimary
                        )
                        Text(
                            text = buildString {
                                append("User ID: ${profile.userId}")
                                if (profile.department.isNotBlank()) append(" · ${profile.department}")
                                if (profile.designation.isNotBlank()) append(" · ${profile.designation}")
                            },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = TextMuted
                        )
                    } else {
                        Text(
                            text = "Register your employee details below. Your account activates immediately without waiting for Admin verification.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                }

                if (!identityError.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = identityError,
                        style = MaterialTheme.typography.bodySmall,
                        color = SosRedBright,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(SosRed.copy(alpha = 0.16f))
                            .padding(10.dp)
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "Employee Profile",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = fullName,
                    onValueChange = {
                        onClearError()
                        if (it.length <= 64) fullName = it
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Full Name") },
                    placeholder = { Text("e.g. Khushal Soni") },
                    colors = identityTextFieldColors()
                )
                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = employeeId,
                    onValueChange = {
                        onClearError()
                        if (it.length <= 32) employeeId = it.uppercase()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Employee ID") },
                    placeholder = { Text("e.g. EMP-1024") },
                    colors = identityTextFieldColors()
                )
                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Primary Department",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextMuted
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    STANDARD_DEPARTMENTS.forEach { dept ->
                        val selected = department.equals(dept, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (selected) AccentAmber else BgHull)
                                .border(1.dp, if (selected) AccentAmber else BorderSlate, RoundedCornerShape(999.dp))
                                .clickable { department = dept }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = dept,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) AccentAmberDark else TextPrimary
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = designation,
                    onValueChange = { if (it.length <= 48) designation = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Designation (optional)") },
                    placeholder = { Text("e.g. Line Operator / Shift Lead") },
                    colors = identityTextFieldColors()
                )
                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = password,
                    onValueChange = { if (it.length <= 64) password = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text(if (profile == null) "Account Password (min 4 chars)" else "New Password (leave blank to keep)") },
                    colors = identityTextFieldColors()
                )

                Spacer(modifier = Modifier.height(12.dp))
                val passwordValid = profile != null || password.length >= 4
                val canSubmitProfile = isConnected && !isSubmitting &&
                    fullName.trim().length >= 2 &&
                    employeeId.trim().length >= 3 &&
                    department.trim().length >= 2 &&
                    passwordValid

                Button(
                    onClick = {
                        onRegisterWorker(fullName.trim(), employeeId.trim(), department.trim(), designation.trim(), password)
                    },
                    enabled = canSubmitProfile,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentAmber,
                        contentColor = AccentAmberDark
                    )
                ) {
                    Text(
                        text = when {
                            isSubmitting -> "Creating Account..."
                            profile == null -> "Create Account & Activate"
                            else -> "Update Employee Profile"
                        },
                        fontWeight = FontWeight.Bold
                    )
                }

                // Trusted first-run Super Admin provisioning (never hardcoded in APK)
                if (setupRequired && profile?.isSuperAdmin != true) {
                    Spacer(modifier = Modifier.height(14.dp))
                    HorizontalDivider(color = BorderSlate)
                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedButton(
                        onClick = { showSuperAdminSetup = !showSuperAdminSetup },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (showSuperAdminSetup) "Hide Initial Super Admin Setup" else "Initial Super Admin Setup (First Run)",
                            color = AccentAmber
                        )
                    }

                    if (showSuperAdminSetup) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Enter the one-time Setup Secret printed in the Walkie Link relay server console. Once redeemed, public Super Admin provisioning is permanently disabled.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = setupSecret,
                            onValueChange = {
                                onClearError()
                                if (it.length <= 32) setupSecret = it.uppercase()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("Server One-Time Setup Secret") },
                            placeholder = { Text("e.g. A7K9-M2P4") },
                            colors = identityTextFieldColors()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = {
                                onSetupSuperAdmin(
                                    setupSecret.trim(),
                                    fullName.trim(),
                                    employeeId.trim(),
                                    department.trim().ifBlank { "Management" },
                                    designation.trim().ifBlank { "Plant Super Admin" },
                                    password
                                )
                            },
                            enabled = canSubmitProfile && setupSecret.trim().length >= 6,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = StatusOnline,
                                contentColor = Color(0xFF041D0D)
                            )
                        ) {
                            Text("Provision Primary Super Admin", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SuperAdminConsoleDialog(
    currentDeviceId: String,
    directory: AdminDirectoryState,
    channels: List<WalkieChannel>,
    isConnected: Boolean,
    onRefreshDirectory: () -> Unit,
    onEnrollEmployee: (
        employeeId: String,
        fullName: String,
        department: String,
        designation: String
    ) -> Unit,
    onVerifyPendingUser: (targetDeviceId: String, approve: Boolean) -> Unit,
    onAssignDeptAdmin: (channelId: String, targetDeviceId: String, assign: Boolean, transfer: Boolean) -> Unit,
    onRevokeUserAccess: (targetDeviceId: String, revoke: Boolean) -> Unit,
    onSetAllCallPermission: (targetDeviceId: String, enabled: Boolean) -> Unit = { _, _ -> },
    onDismiss: () -> Unit
) {
    var selectedSection by rememberSaveable { mutableIntStateOf(0) } // 0=Employees, 1=Dept Admins, 2=Audit
    var empIdInput by rememberSaveable { mutableStateOf("") }
    var empNameInput by rememberSaveable { mutableStateOf("") }
    var empDeptInput by rememberSaveable { mutableStateOf("Production") }
    var empDesigInput by rememberSaveable { mutableStateOf("") }

    val departmentChannels = remember(channels) {
        channels.filter { it.channelId != "general" }
    }
    var selectedChannelId by rememberSaveable(departmentChannels.size) {
        mutableStateOf(departmentChannels.firstOrNull()?.channelId ?: "")
    }

    LaunchedEffect(Unit) {
        onRefreshDirectory()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 18.dp),
            shape = RoundedCornerShape(14.dp),
            color = BgPanel,
            border = BorderStroke(1.dp, BorderSlate)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Super Admin Console",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = AccentAmber
                        )
                        Text(
                            text = "Employee Roster · Department Admins · Security Audit",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                    Row {
                        TextButton(onClick = onRefreshDirectory, enabled = isConnected) {
                            Text("Refresh", color = AccentAmber)
                        }
                        TextButton(onClick = onDismiss) {
                            Text("Close", color = TextMuted)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // 3 Console Section Tabs
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("Employees", "Dept Admins", "Audit Log").forEachIndexed { idx, label ->
                        val active = selectedSection == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) AccentAmber else BgHull)
                                .border(1.dp, if (active) AccentAmber else BorderSlate, RoundedCornerShape(10.dp))
                                .clickable { selectedSection = idx },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (active) AccentAmberDark else TextPrimary
                            )
                        }
                    }
                }

                if (!directory.error.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = directory.error,
                        color = SosRedBright,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                when (selectedSection) {
                    0 -> {
                        // Pending Verification Approvals
                        val pendingUsers = directory.users.filter {
                            it.verificationStatus == VerificationStatus.PENDING_VERIFICATION
                        }
                        if (pendingUsers.isNotEmpty()) {
                            Text(
                                text = "Pending Employee Verifications (${pendingUsers.size})",
                                style = MaterialTheme.typography.labelLarge,
                                color = AccentAmber
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            pendingUsers.forEach { u ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(BgHull)
                                        .border(1.dp, AccentAmber.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                                        .padding(10.dp)
                                ) {
                                    Text(
                                        text = "${u.fullName} (${u.employeeId})",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                        color = TextPrimary
                                    )
                                    Text(
                                        text = "Dept: ${u.department}" +
                                            (if (u.designation.isNotBlank()) " · ${u.designation}" else "") +
                                            "\nDevice: ${u.deviceId} · IP: ${u.lastIp.ifBlank { "LAN" }}",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        color = TextMuted
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = { onVerifyPendingUser(u.deviceId, false) },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("Reject", color = SosRedBright)
                                        }
                                        Button(
                                            onClick = { onVerifyPendingUser(u.deviceId, true) },
                                            modifier = Modifier.weight(1f),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = StatusOnline,
                                                contentColor = Color(0xFF041D0D)
                                            )
                                        ) {
                                            Text("Verify Employee", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            HorizontalDivider(color = BorderSlate)
                            Spacer(modifier = Modifier.height(10.dp))
                        }

                        // Pre-Enroll New Employee ID
                        Text(
                            text = "Enroll Employee ID (Admin Roster)",
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = empIdInput,
                                onValueChange = { if (it.length <= 32) empIdInput = it.uppercase() },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                label = { Text("Employee ID") },
                                placeholder = { Text("EMP-1024") },
                                colors = identityTextFieldColors()
                            )
                            OutlinedTextField(
                                value = empDeptInput,
                                onValueChange = { if (it.length <= 48) empDeptInput = it },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                label = { Text("Department") },
                                colors = identityTextFieldColors()
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = empNameInput,
                                onValueChange = { if (it.length <= 64) empNameInput = it },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                label = { Text("Full Name") },
                                colors = identityTextFieldColors()
                            )
                            OutlinedTextField(
                                value = empDesigInput,
                                onValueChange = { if (it.length <= 48) empDesigInput = it },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                label = { Text("Designation") },
                                colors = identityTextFieldColors()
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = {
                                onEnrollEmployee(
                                    empIdInput.trim(),
                                    empNameInput.trim(),
                                    empDeptInput.trim(),
                                    empDesigInput.trim()
                                )
                                empIdInput = ""
                                empNameInput = ""
                                empDesigInput = ""
                            },
                            enabled = isConnected && empIdInput.trim().length >= 3 && empNameInput.trim().length >= 2,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentAmber,
                                contentColor = AccentAmberDark
                            )
                        ) {
                            Text("Pre-Enroll Employee to Verified Roster", fontWeight = FontWeight.Bold)
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Registered Users (${directory.users.size})",
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        directory.users.forEach { u ->
                            val isRevoked = u.verificationStatus == VerificationStatus.REVOKED
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(BgHull)
                                    .border(1.dp, BorderSlate, RoundedCornerShape(8.dp))
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${u.fullName} · ${u.employeeId}",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (isRevoked) TextMuted else TextPrimary
                                    )
                                    Text(
                                        text = buildString {
                                            append("${u.globalRole.displayLabel} · ${u.verificationStatus.displayLabel} · ${u.department}")
                                            if (u.canAllCall && u.globalRole != GlobalRole.SUPER_ADMIN) {
                                                append(" · EMERGENCY ALL-CALL")
                                            }
                                        },
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        color = when {
                                            isRevoked -> SosRedBright
                                            u.canAllCall -> AccentAmber
                                            else -> TextMuted
                                        }
                                    )
                                }
                                if (u.deviceId != currentDeviceId && u.globalRole != GlobalRole.SUPER_ADMIN) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        if (u.verificationStatus == VerificationStatus.VERIFIED) {
                                            TextButton(
                                                onClick = { onSetAllCallPermission(u.deviceId, !u.canAllCall) }
                                            ) {
                                                Text(
                                                    text = if (u.canAllCall) "No All-Call" else "All-Call",
                                                    color = if (u.canAllCall) TextMuted else AccentAmber,
                                                    fontSize = 11.sp
                                                )
                                            }
                                        }
                                        TextButton(
                                            onClick = { onRevokeUserAccess(u.deviceId, !isRevoked) }
                                        ) {
                                            Text(
                                                text = if (isRevoked) "Restore" else "Revoke",
                                                color = if (isRevoked) StatusOnline else SosRedBright,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        Text(
                            text = "Select Department Channel",
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            departmentChannels.forEach { ch ->
                                val active = ch.channelId == selectedChannelId
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (active) AccentAmber else BgHull)
                                        .border(1.dp, if (active) AccentAmber else BorderSlate, RoundedCornerShape(999.dp))
                                        .clickable { selectedChannelId = ch.channelId }
                                        .padding(horizontal = 12.dp, vertical = 7.dp)
                                ) {
                                    Text(
                                        text = "#${ch.channelName}",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (active) AccentAmberDark else TextPrimary
                                    )
                                }
                            }
                        }

                        val selectedCh = departmentChannels.firstOrNull { it.channelId == selectedChannelId }
                        Spacer(modifier = Modifier.height(10.dp))
                        if (selectedCh == null) {
                            Text("No department channels available.", color = TextMuted)
                        } else {
                            val verifiedUsers = directory.users.filter { it.isVerified }
                            Text(
                                text = "Assign Department Admin for #${selectedCh.channelName}",
                                style = MaterialTheme.typography.labelLarge,
                                color = AccentAmber
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            verifiedUsers.forEach { user ->
                                val isMgr = selectedCh.managerDeviceIds.contains(user.deviceId)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(BgHull)
                                        .border(
                                            1.dp,
                                            if (isMgr) AccentAmber.copy(alpha = 0.6f) else BorderSlate,
                                            RoundedCornerShape(10.dp)
                                        )
                                        .padding(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${user.fullName} · ${user.employeeId}",
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                                color = TextPrimary
                                            )
                                            Text(
                                                text = "${user.department}" +
                                                    (if (user.designation.isNotBlank()) " · ${user.designation}" else "") +
                                                    if (isMgr) " · CURRENT DEPT ADMIN" else "",
                                                fontSize = 11.sp,
                                                color = if (isMgr) AccentAmber else TextMuted
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (isMgr) {
                                            OutlinedButton(
                                                onClick = {
                                                    onAssignDeptAdmin(selectedCh.channelId, user.deviceId, false, false)
                                                },
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text("Revoke Admin", color = SosRedBright)
                                            }
                                        } else {
                                            Button(
                                                onClick = {
                                                    onAssignDeptAdmin(selectedCh.channelId, user.deviceId, true, false)
                                                },
                                                modifier = Modifier.weight(1f),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = AccentAmber,
                                                    contentColor = AccentAmberDark
                                                )
                                            ) {
                                                Text("Assign Admin", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    onAssignDeptAdmin(selectedCh.channelId, user.deviceId, true, true)
                                                },
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text("Transfer Admin", fontSize = 12.sp, color = StatusOnline)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        Text(
                            text = "Security & Admin Audit Log (${directory.auditLogs.size})",
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        if (directory.auditLogs.isEmpty()) {
                            Text("No audit entries recorded yet.", color = TextMuted)
                        } else {
                            val fmt = remember { SimpleDateFormat("HH:mm:ss dd/MM", Locale.getDefault()) }
                            directory.auditLogs.forEach { logItem ->
                                val isDenied = logItem.outcome.equals("DENIED", ignoreCase = true)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 3.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(BgHull)
                                        .border(
                                            1.dp,
                                            if (isDenied) SosRedBright.copy(alpha = 0.5f) else BorderSlate,
                                            RoundedCornerShape(8.dp)
                                        )
                                        .padding(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = logItem.eventType,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isDenied) SosRedBright else AccentAmber
                                        )
                                        Text(
                                            text = fmt.format(Date(logItem.timestamp)),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.sp,
                                            color = TextMuted
                                        )
                                    }
                                    Text(
                                        text = buildString {
                                            append("Outcome: ${logItem.outcome}")
                                            logItem.actorDeviceId?.let { append(" · Actor: $it") }
                                            logItem.targetDeviceId?.let { append(" -> Target: $it") }
                                            logItem.channelId?.let { append(" (#$it)") }
                                        },
                                        fontSize = 11.sp,
                                        color = TextPrimary
                                    )
                                    if (logItem.summary.isNotBlank()) {
                                        Text(
                                            text = logItem.summary,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.sp,
                                            color = TextMuted
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChangePasswordDialog(
    isSubmitting: Boolean,
    identityError: String?,
    onClearError: () -> Unit,
    onChangePassword: (currentPassword: String, newPassword: String) -> Unit,
    onDismiss: () -> Unit
) {
    var currentPassword by rememberSaveable { mutableStateOf("") }
    var newPassword by rememberSaveable { mutableStateOf("") }
    var confirmPassword by rememberSaveable { mutableStateOf("") }
    var localError by rememberSaveable { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 20.dp),
            shape = RoundedCornerShape(16.dp),
            color = BgPanel,
            border = BorderStroke(1.dp, BorderSlate)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Change Password",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    TextButton(onClick = onDismiss) {
                        Text("Cancel", color = TextMuted)
                    }
                }

                val shownError = localError ?: identityError
                if (!shownError.isNullOrBlank()) {
                    Text(
                        text = shownError,
                        color = SosRedBright,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(SosRed.copy(alpha = 0.16f))
                            .padding(10.dp)
                    )
                }

                OutlinedTextField(
                    value = currentPassword,
                    onValueChange = {
                        localError = null
                        onClearError()
                        currentPassword = it
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text("Current Password") },
                    colors = identityTextFieldColors()
                )
                OutlinedTextField(
                    value = newPassword,
                    onValueChange = {
                        localError = null
                        onClearError()
                        if (it.length <= 64) newPassword = it
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text("New Password (min 4 chars)") },
                    colors = identityTextFieldColors()
                )
                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = {
                        localError = null
                        onClearError()
                        if (it.length <= 64) confirmPassword = it
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text("Confirm New Password") },
                    colors = identityTextFieldColors()
                )

                Button(
                    onClick = {
                        if (newPassword.length < 4) {
                            localError = "New password must be at least 4 characters."
                            return@Button
                        }
                        if (newPassword != confirmPassword) {
                            localError = "New passwords do not match."
                            return@Button
                        }
                        onChangePassword(currentPassword, newPassword)
                    },
                    enabled = !isSubmitting && newPassword.isNotBlank() && confirmPassword.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentAmber,
                        contentColor = AccentAmberDark
                    )
                ) {
                    Text(
                        text = if (isSubmitting) "Updating..." else "Update Password",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
fun AccountAuthScreen(
    deviceId: String,
    serverAddress: String,
    setupRequired: Boolean,
    isSubmitting: Boolean,
    identityError: String?,
    allowDismiss: Boolean,
    onLogin: (employeeId: String, password: String) -> Unit,
    onRegister: (
        fullName: String,
        employeeId: String,
        department: String,
        designation: String,
        password: String
    ) -> Unit,
    onSetupSuperAdmin: (
        setupSecret: String,
        fullName: String,
        employeeId: String,
        department: String,
        designation: String,
        password: String
    ) -> Unit,
    onOpenServerSheet: () -> Unit,
    onClearError: () -> Unit,
    onDismiss: () -> Unit = {}
) {
    var modeTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Existing Account Login, 1 = Register New
    var loginEmpId by rememberSaveable { mutableStateOf("") }
    var loginPassword by rememberSaveable { mutableStateOf("") }

    var fullName by rememberSaveable { mutableStateOf("") }
    var regEmpId by rememberSaveable { mutableStateOf("") }
    var department by rememberSaveable { mutableStateOf("Production") }
    var designation by rememberSaveable { mutableStateOf("") }
    var regPassword by rememberSaveable { mutableStateOf("") }
    var showSuperAdminSetup by rememberSaveable { mutableStateOf(false) }
    var setupSecret by rememberSaveable { mutableStateOf("") }

    val hasServer = serverAddress.isNotBlank()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0D11))
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = BgPanel,
            border = BorderStroke(1.dp, BorderSlate)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "WALKIE LINK",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = AccentAmber
                        )
                        Text(
                            text = "Offline Account Access · Device $deviceId",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = TextMuted
                        )
                    }
                    if (allowDismiss) {
                        TextButton(onClick = onDismiss) {
                            Text("Cancel", color = TextMuted)
                        }
                    }
                }

                // Server link bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(BgHull)
                        .border(1.dp, BorderSlate, RoundedCornerShape(10.dp))
                        .clickable(onClick = onOpenServerSheet)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (hasServer) StatusOnline else AccentAmber)
                        )
                        Text(
                            text = if (hasServer) "Relay: $serverAddress" else "Searching local LAN server...",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = TextPrimary
                        )
                    }
                    Text("Change >", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AccentAmber)
                }

                // Login / Register Switch
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("Login", "Register Account").forEachIndexed { idx, label ->
                        val active = modeTab == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) AccentAmber else BgHull)
                                .border(1.dp, if (active) AccentAmber else BorderSlate, RoundedCornerShape(10.dp))
                                .clickable {
                                    onClearError()
                                    modeTab = idx
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (active) AccentAmberDark else TextPrimary
                            )
                        }
                    }
                }

                if (!identityError.isNullOrBlank()) {
                    Text(
                        text = identityError,
                        color = SosRedBright,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(SosRed.copy(alpha = 0.16f))
                            .padding(10.dp)
                    )
                }

                if (modeTab == 0) {
                    Text(
                        text = "Sign in with your Employee ID and password. Your profile, roles, and channels restore automatically without Admin approval.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                    OutlinedTextField(
                        value = loginEmpId,
                        onValueChange = {
                            onClearError()
                            if (it.length <= 32) loginEmpId = it.uppercase()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Employee ID") },
                        placeholder = { Text("e.g. EMP-1024") },
                        colors = identityTextFieldColors()
                    )
                    OutlinedTextField(
                        value = loginPassword,
                        onValueChange = {
                            onClearError()
                            if (it.length <= 64) loginPassword = it
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        label = { Text("Password") },
                        colors = identityTextFieldColors()
                    )
                    Button(
                        onClick = { onLogin(loginEmpId.trim(), loginPassword) },
                        enabled = !isSubmitting && loginEmpId.trim().length >= 3 && loginPassword.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentAmber,
                            contentColor = AccentAmberDark
                        )
                    ) {
                        Text(
                            text = if (isSubmitting) "Signing In..." else "Sign In",
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = fullName,
                        onValueChange = {
                            onClearError()
                            if (it.length <= 64) fullName = it
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Full Name") },
                        colors = identityTextFieldColors()
                    )
                    OutlinedTextField(
                        value = regEmpId,
                        onValueChange = {
                            onClearError()
                            if (it.length <= 32) regEmpId = it.uppercase()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Employee ID") },
                        placeholder = { Text("e.g. EMP-1024") },
                        colors = identityTextFieldColors()
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        STANDARD_DEPARTMENTS.forEach { dept ->
                            val selected = department.equals(dept, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (selected) AccentAmber else BgHull)
                                    .border(1.dp, if (selected) AccentAmber else BorderSlate, RoundedCornerShape(999.dp))
                                    .clickable { department = dept }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = dept,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) AccentAmberDark else TextPrimary
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = designation,
                        onValueChange = { if (it.length <= 48) designation = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Designation (optional)") },
                        colors = identityTextFieldColors()
                    )
                    OutlinedTextField(
                        value = regPassword,
                        onValueChange = {
                            onClearError()
                            if (it.length <= 64) regPassword = it
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        label = { Text("Password (min 4 chars)") },
                        colors = identityTextFieldColors()
                    )
                    Button(
                        onClick = {
                            onRegister(fullName.trim(), regEmpId.trim(), department.trim(), designation.trim(), regPassword)
                        },
                        enabled = !isSubmitting && fullName.trim().length >= 2 && regEmpId.trim().length >= 3 && regPassword.length >= 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentAmber,
                            contentColor = AccentAmberDark
                        )
                    ) {
                        Text(if (isSubmitting) "Registering..." else "Create Account & Sign In", fontWeight = FontWeight.Bold)
                    }

                    if (setupRequired) {
                        OutlinedButton(
                            onClick = { showSuperAdminSetup = !showSuperAdminSetup },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (showSuperAdminSetup) "Hide Super Admin Setup" else "Initial Super Admin Setup",
                                color = AccentAmber
                            )
                        }
                        if (showSuperAdminSetup) {
                            OutlinedTextField(
                                value = setupSecret,
                                onValueChange = {
                                    onClearError()
                                    if (it.length <= 32) setupSecret = it.uppercase()
                                },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("One-Time Setup Secret") },
                                colors = identityTextFieldColors()
                            )
                            Button(
                                onClick = {
                                    onSetupSuperAdmin(
                                        setupSecret.trim(),
                                        fullName.trim(),
                                        regEmpId.trim(),
                                        department.trim().ifBlank { "Management" },
                                        designation.trim().ifBlank { "Super Admin" },
                                        regPassword
                                    )
                                },
                                enabled = !isSubmitting && setupSecret.trim().length >= 6 && fullName.trim().length >= 2 && regEmpId.trim().length >= 3 && regPassword.length >= 4,
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = StatusOnline,
                                    contentColor = Color(0xFF041D0D)
                                )
                            ) {
                                Text("Provision Super Admin", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun identityTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = BgHull,
    unfocusedContainerColor = BgHull,
    focusedBorderColor = AccentAmber,
    unfocusedBorderColor = BorderSlate,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary
)
