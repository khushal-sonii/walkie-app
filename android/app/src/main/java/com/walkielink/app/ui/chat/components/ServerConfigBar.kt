package com.walkielink.app.ui.chat.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.walkielink.app.data.model.ConnectionState
import com.walkielink.app.data.model.DiscoveredServer
import com.walkielink.app.data.model.DiscoveryStatus
import com.walkielink.app.ui.theme.AccentAmber
import com.walkielink.app.ui.theme.AccentAmberDark
import com.walkielink.app.ui.theme.BgHull
import com.walkielink.app.ui.theme.BgPanel
import com.walkielink.app.ui.theme.BgPanelElevated
import com.walkielink.app.ui.theme.BorderSlate
import com.walkielink.app.ui.theme.StatusOffline
import com.walkielink.app.ui.theme.StatusOnline
import com.walkielink.app.ui.theme.StatusReconnecting
import com.walkielink.app.ui.theme.TextMuted
import com.walkielink.app.ui.theme.TextPrimary

@Composable
fun ServerConfigBar(
    savedAddress: String,
    connectedServerName: String,
    connectionState: ConnectionState,
    discoveryStatus: DiscoveryStatus,
    discoveredServers: List<DiscoveredServer>,
    onRetryDiscovery: () -> Unit,
    onOpenServerSelection: () -> Unit,
    onConnect: (String) -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    var addressInput by rememberSaveable(savedAddress) { mutableStateOf(savedAddress) }
    var showManualEntry by rememberSaveable { mutableStateOf(false) }

    val isConnected = connectionState is ConnectionState.Connected
    val isConnecting = connectionState is ConnectionState.Connecting ||
        connectionState is ConnectionState.Reconnecting
    val isSearching = discoveryStatus == DiscoveryStatus.SEARCHING

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(BgPanel)
            .border(1.dp, BorderSlate)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        if (isConnected && !showManualEntry) {
            val serverLabel = connectedServerName.ifBlank { "Relay" }
            val addressText = savedAddress.ifBlank { connectionState.serverUrl.removePrefix("http://") }
            Row(
                modifier = Modifier.fillMaxWidth(),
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
                            .background(StatusOnline)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = serverLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary
                        )
                        Text(
                            text = "$addressText · Auto LAN",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextMuted
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { showManualEntry = true },
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Text("IP", color = TextPrimary, style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = onDisconnect,
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) {
                        Text("Disconnect", color = AccentAmber, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        } else if (!showManualEntry) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isSearching || isConnecting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = AccentAmber,
                            strokeWidth = 2.dp
                        )
                    } else {
                        val dotColor = when {
                            discoveredServers.size > 1 -> StatusOnline
                            discoveryStatus == DiscoveryStatus.NO_SERVER_FOUND ||
                                connectionState is ConnectionState.Error -> StatusOffline
                            else -> StatusReconnecting
                        }
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    val (headline, detail) = when {
                        isSearching -> "Searching for server..." to "Scanning Wi-Fi via mDNS & UDP broadcast"
                        connectionState is ConnectionState.Connecting ->
                            "Connecting..." to connectionState.serverUrl.removePrefix("http://")
                        connectionState is ConnectionState.Reconnecting ->
                            "Reconnecting (#${connectionState.attempt})..." to connectionState.serverUrl.removePrefix("http://")
                        discoveredServers.size > 1 ->
                            "Found ${discoveredServers.size} servers" to "Tap Select Server to choose relay"
                        connectionState is ConnectionState.Error ->
                            "Connection failed" to "Tap Rescan or enter Manual IP"
                        discoveryStatus == DiscoveryStatus.NO_SERVER_FOUND ->
                            "No server found" to "Ensure laptop server & phone share Wi-Fi"
                        else -> "Server not linked" to "Tap Scan to discover local relay"
                    }

                    Column {
                        Text(
                            text = headline,
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary
                        )
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.labelMedium,
                            color = TextMuted
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (discoveredServers.size > 1 && !isSearching) {
                        Button(
                            onClick = onOpenServerSelection,
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentAmber,
                                contentColor = AccentAmberDark
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) {
                            Text("Select", style = MaterialTheme.typography.labelMedium)
                        }
                    } else if (!isSearching) {
                        Button(
                            onClick = onRetryDiscovery,
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentAmber,
                                contentColor = AccentAmberDark
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) {
                            Text("Scan", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    OutlinedButton(
                        onClick = { showManualEntry = true },
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Text("Manual", color = TextPrimary, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        } else {
            // Manual IP fallback entry
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = addressInput,
                        onValueChange = { addressInput = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        placeholder = {
                            Text(
                                text = "192.168.1.42:3000",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextMuted
                            )
                        },
                        textStyle = MaterialTheme.typography.labelMedium.copy(color = TextPrimary),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                showManualEntry = false
                                onConnect(addressInput)
                            }
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = BgHull,
                            unfocusedContainerColor = BgHull,
                            focusedBorderColor = AccentAmber,
                            unfocusedBorderColor = BorderSlate,
                            cursorColor = AccentAmber
                        ),
                        shape = RoundedCornerShape(8.dp)
                    )

                    Spacer(modifier = Modifier.width(6.dp))

                    Button(
                        onClick = {
                            showManualEntry = false
                            onConnect(addressInput)
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentAmber,
                            contentColor = AccentAmberDark
                        )
                    ) {
                        Text("Connect", style = MaterialTheme.typography.labelMedium)
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    OutlinedButton(
                        onClick = { showManualEntry = false },
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Text("Auto", color = AccentAmber, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
fun ServerSelectionDialog(
    servers: List<DiscoveredServer>,
    isSearching: Boolean,
    onSelectServer: (DiscoveredServer) -> Unit,
    onRescan: () -> Unit,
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
            color = BgPanel,
            border = BorderStroke(1.dp, AccentAmber)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Select Walkie Link Server (${servers.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Row {
                        TextButton(onClick = onRescan, enabled = !isSearching) {
                            Text(if (isSearching) "Scanning..." else "Rescan", color = AccentAmber)
                        }
                        TextButton(onClick = onDismiss) {
                            Text("Close", color = TextMuted)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Multiple local relay servers detected on Wi-Fi. Choose one to connect:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted
                )
                Spacer(modifier = Modifier.height(10.dp))

                LazyColumn(
                    modifier = Modifier.heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(items = servers, key = { it.displayAddress }) { srv ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(BgPanelElevated)
                                .border(1.dp, BorderSlate, RoundedCornerShape(10.dp))
                                .clickable { onSelectServer(srv) }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = srv.serverName,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary
                                )
                                Text(
                                    text = "${srv.displayAddress} · ${srv.discoveryMethod} · v${srv.protocolVersion} · ${srv.latencyMs}ms",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextMuted
                                )
                            }
                            Text(
                                text = "CONNECT",
                                style = MaterialTheme.typography.labelMedium,
                                color = AccentAmber,
                                modifier = Modifier.padding(start = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ServerConnectionDialog(
    savedAddress: String,
    connectedServerName: String,
    connectionState: ConnectionState,
    discoveryStatus: DiscoveryStatus,
    discoveredServers: List<DiscoveredServer>,
    isWifiAvailable: Boolean,
    onRetryDiscovery: () -> Unit,
    onOpenServerSelection: () -> Unit,
    onConnect: (String) -> Unit,
    onDisconnect: () -> Unit,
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
            shape = RoundedCornerShape(20.dp),
            color = BgPanel,
            border = BorderStroke(1.dp, BorderSlate)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Local Relay Connection",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = if (isWifiAvailable) "Local Wi-Fi active" else "Wi-Fi unavailable",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isWifiAvailable) StatusOnline else StatusOffline
                        )
                    }
                    TextButton(onClick = onDismiss) {
                        Text("Done", color = AccentAmber)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                ServerConfigBar(
                    savedAddress = savedAddress,
                    connectedServerName = connectedServerName,
                    connectionState = connectionState,
                    discoveryStatus = discoveryStatus,
                    discoveredServers = discoveredServers,
                    onRetryDiscovery = onRetryDiscovery,
                    onOpenServerSelection = {
                        onDismiss()
                        onOpenServerSelection()
                    },
                    onConnect = {
                        onConnect(it)
                        onDismiss()
                    },
                    onDisconnect = onDisconnect,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp))
                )
            }
        }
    }
}
