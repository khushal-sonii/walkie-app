package com.walkielink.app.ui.chat.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.walkielink.app.data.model.ConnectionState
import com.walkielink.app.ui.theme.AccentAmber
import com.walkielink.app.ui.theme.BgPanel
import com.walkielink.app.ui.theme.BgPanelElevated
import com.walkielink.app.ui.theme.BorderSlate
import com.walkielink.app.ui.theme.SosRed
import com.walkielink.app.ui.theme.StatusOffline
import com.walkielink.app.ui.theme.StatusOnline
import com.walkielink.app.ui.theme.StatusReconnecting
import com.walkielink.app.ui.theme.TextMuted
import com.walkielink.app.ui.theme.TextPrimary

@Composable
fun ConnectionBanner(
    connectionState: ConnectionState,
    deviceId: String,
    isWifiAvailable: Boolean,
    activeSosCount: Int,
    onOpenSosTrigger: () -> Unit,
    onOpenSosHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (statusLabel, statusColor, peerText) = when (connectionState) {
        is ConnectionState.Connected -> {
            val count = connectionState.connectedDevices
            val label = if (count == 1) "1 device" else "$count devices"
            Triple("Online", StatusOnline, label)
        }
        is ConnectionState.Connecting -> Triple("Connecting", StatusReconnecting, "Linking")
        is ConnectionState.Reconnecting -> Triple("Reconnecting", StatusReconnecting, "Retrying")
        is ConnectionState.Error -> Triple("Offline", StatusOffline, "Unreachable")
        ConnectionState.Disconnected -> {
            val wifiHint = if (isWifiAvailable) "Wi-Fi ready" else "No Wi-Fi"
            Triple("Offline", StatusOffline, wifiHint)
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(BgPanel)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Walkie Link",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(BgPanelElevated)
                        .border(1.dp, BorderSlate, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = if (connectionState is ConnectionState.Connected) {
                            "$statusLabel · ${connectionState.connectedDevices}"
                        } else {
                            statusLabel
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = TextPrimary
                    )
                }
            }
            Text(
                text = "Unit $deviceId · $peerText",
                style = MaterialTheme.typography.labelMedium,
                color = TextMuted
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onOpenSosHistory,
                modifier = Modifier.heightIn(min = 48.dp),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 10.dp)
            ) {
                Text(
                    text = if (activeSosCount > 0) "Alerts ($activeSosCount)" else "Alerts",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (activeSosCount > 0) AccentAmber else TextPrimary
                )
            }

            Button(
                onClick = onOpenSosTrigger,
                modifier = Modifier.heightIn(min = 48.dp),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SosRed,
                    contentColor = Color.White
                )
            ) {
                Text(
                    text = "SOS",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}
