package com.walkielink.app.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.walkielink.app.data.model.ChatThemePreset
import com.walkielink.app.data.model.RadioBodyPreset
import com.walkielink.app.data.model.resolveRadioPalette

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppearanceSettingsDialog(
    currentRadioPreset: RadioBodyPreset,
    currentCustomColorArgb: Int,
    currentChatTheme: ChatThemePreset,
    initialSection: Int = 0,
    onApplyAppearance: (RadioBodyPreset, Int, ChatThemePreset) -> Unit,
    onDismiss: () -> Unit
) {
    var section by rememberSaveable { mutableIntStateOf(initialSection.coerceIn(0, 1)) }
    var draftRadioPreset by remember { mutableStateOf(currentRadioPreset) }
    var draftCustomArgb by rememberSaveable { mutableIntStateOf(currentCustomColorArgb) }
    var draftChatTheme by remember { mutableStateOf(currentChatTheme) }

    val initialHsv = remember(draftCustomArgb) {
        FloatArray(3).apply {
            android.graphics.Color.colorToHSV(draftCustomArgb, this)
        }
    }
    var customHue by rememberSaveable(currentCustomColorArgb) { mutableFloatStateOf(initialHsv[0]) }
    var customSat by rememberSaveable(currentCustomColorArgb) { mutableFloatStateOf(initialHsv[1].coerceIn(0.15f, 0.9f)) }
    var customVal by rememberSaveable(currentCustomColorArgb) { mutableFloatStateOf(initialHsv[2].coerceIn(0.16f, 0.65f)) }

    fun updateCustomFromHsv() {
        draftCustomArgb = android.graphics.Color.HSVToColor(floatArrayOf(customHue, customSat, customVal))
    }

    val previewRadioPalette = remember(draftRadioPreset, draftCustomArgb) {
        resolveRadioPalette(draftRadioPreset, draftCustomArgb)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp),
            shape = RoundedCornerShape(20.dp),
            color = BgPanel,
            border = BorderStroke(1.dp, BorderGlass)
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
                    Column {
                        Text(
                            text = "Appearance",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = "Customize Radio shell & Chat independently",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextMuted
                        )
                    }
                    TextButton(onClick = onDismiss) {
                        Text("Cancel", color = TextMuted)
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Independent Section Switcher: Radio Body | Chat Theme
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(BgHull)
                        .border(1.dp, BorderGlass, RoundedCornerShape(12.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("Radio Shell", "Messages & Groups").forEachIndexed { idx, title ->
                        val active = section == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 40.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (active) AccentAmber else Color.Transparent)
                                .clickable { section = idx },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = title,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (active) AccentAmberDark else TextMuted
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                if (section == 0) {
                    // Live Miniature Radio Preview
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(BgHull)
                            .border(1.dp, BorderGlass, RoundedCornerShape(16.dp))
                            .padding(14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            modifier = Modifier
                                .width(170.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            previewRadioPalette.chassisTop,
                                            previewRadioPalette.chassisMid,
                                            previewRadioPalette.chassisBot
                                        )
                                    )
                                )
                                .border(1.dp, BorderGlass, RoundedCornerShape(20.dp))
                                .padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "WALKIE LINK",
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = previewRadioPalette.labelText
                                )
                                Box(
                                    modifier = Modifier
                                        .size(16.dp, 8.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(SosRed)
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(Brush.verticalGradient(listOf(BgOledTop, BgOledDeep)))
                                    .padding(horizontal = 8.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(
                                    text = "STANDBY · #GENERAL",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 9.sp,
                                    color = StatusOnline
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.radialGradient(
                                            listOf(
                                                previewRadioPalette.pttTop,
                                                previewRadioPalette.pttMid,
                                                previewRadioPalette.pttBot
                                            )
                                        )
                                    )
                                    .border(
                                        1.5.dp,
                                        if (previewRadioPalette.useDarkContrastPtt) AccentAmber else Color.White.copy(alpha = 0.2f),
                                        CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "PTT",
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 8.sp,
                                    color = Color.White
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Select Walkie Body Preset",
                        style = MaterialTheme.typography.labelLarge,
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        RadioBodyPreset.entries.forEach { preset ->
                            val selected = draftRadioPreset == preset
                            val chipColor = if (preset == RadioBodyPreset.CUSTOM) Color(draftCustomArgb) else preset.swatchColor
                            Row(
                                modifier = Modifier
                                    .heightIn(min = 44.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) BgPanelElevated else BgHull)
                                    .border(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) AccentAmber else BorderGlass,
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .clickable { draftRadioPreset = preset }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(chipColor)
                                        .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                                )
                                Text(
                                    text = preset.label,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = TextPrimary
                                )
                            }
                        }
                    }

                    if (draftRadioPreset == RadioBodyPreset.CUSTOM) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Custom Shell Hue & Depth",
                            style = MaterialTheme.typography.labelMedium,
                            color = AccentAmber
                        )
                        Slider(
                            value = customHue,
                            onValueChange = {
                                customHue = it
                                updateCustomFromHsv()
                            },
                            valueRange = 0f..360f,
                            colors = SliderDefaults.colors(
                                thumbColor = Color(draftCustomArgb),
                                activeTrackColor = Color(draftCustomArgb)
                            )
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Richness", style = MaterialTheme.typography.labelMedium, color = TextMuted)
                                Slider(
                                    value = customSat,
                                    onValueChange = {
                                        customSat = it
                                        updateCustomFromHsv()
                                    },
                                    valueRange = 0.1f..0.9f
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Brightness", style = MaterialTheme.typography.labelMedium, color = TextMuted)
                                Slider(
                                    value = customVal,
                                    onValueChange = {
                                        customVal = it
                                        updateCustomFromHsv()
                                    },
                                    valueRange = 0.14f..0.62f
                                )
                            }
                        }
                    }
                } else {
                    // Live Chat Theme Preview
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(draftChatTheme.panelBg)
                            .border(1.dp, draftChatTheme.borderColor, RoundedCornerShape(16.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = draftChatTheme.label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = draftChatTheme.textPrimary
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(draftChatTheme.accentColor)
                                    .padding(horizontal = 10.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = "Active Tab",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = draftChatTheme.dockSelectedText
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 14.dp, bottomStart = 14.dp, bottomEnd = 14.dp))
                                .background(draftChatTheme.incomingBubbleBg)
                                .border(1.dp, draftChatTheme.borderColor, RoundedCornerShape(topStart = 4.dp, topEnd = 14.dp, bottomStart = 14.dp, bottomEnd = 14.dp))
                                .padding(horizontal = 11.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = "Line B inspection complete.",
                                fontSize = 12.sp,
                                color = draftChatTheme.incomingTextColor
                            )
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.End)
                                .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 4.dp, bottomStart = 14.dp, bottomEnd = 14.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(draftChatTheme.outgoingStart, draftChatTheme.outgoingEnd)
                                    )
                                )
                                .padding(horizontal = 11.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = "Copy, resuming shift flow.",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = draftChatTheme.outgoingTextColor
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Select Messages & Groups Theme",
                        style = MaterialTheme.typography.labelLarge,
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChatThemePreset.entries.forEach { preset ->
                            val selected = draftChatTheme == preset
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) BgPanelElevated else BgHull)
                                    .border(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) preset.accentColor else BorderGlass,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable { draftChatTheme = preset }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(preset.panelBg)
                                            .border(2.dp, preset.accentColor, CircleShape)
                                    )
                                    Text(
                                        text = preset.label,
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = TextPrimary
                                    )
                                }
                                Text(
                                    text = if (selected) "SELECTED" else if (preset.isLight) "DAYLIGHT" else "DARK",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    color = if (selected) preset.accentColor else TextMuted
                                )
                            }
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
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Cancel", color = TextMuted)
                    }
                    Button(
                        onClick = {
                            onApplyAppearance(draftRadioPreset, draftCustomArgb, draftChatTheme)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentAmber,
                            contentColor = AccentAmberDark
                        )
                    ) {
                        Text("Apply Theme", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
