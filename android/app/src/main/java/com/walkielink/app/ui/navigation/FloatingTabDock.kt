package com.walkielink.app.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.walkielink.app.data.model.ChatThemePreset
import com.walkielink.app.ui.components.ChatIcon
import com.walkielink.app.ui.components.GroupsIcon
import com.walkielink.app.ui.components.RadioIcon
import com.walkielink.app.ui.components.SettingsGearIcon
import com.walkielink.app.ui.components.rememberReducedMotionEnabled
import com.walkielink.app.ui.theme.AccentAmber

enum class WalkieTab(val label: String) {
    RADIO("Radio"),
    MESSAGES("Messages"),
    GROUPS("Groups"),
    SETTINGS("Settings")
}

@Composable
fun FloatingTabDock(
    selectedTab: WalkieTab,
    onSelectTab: (WalkieTab) -> Unit,
    unreadGeneralCount: Int,
    unreadGroupsCount: Int,
    chatTheme: ChatThemePreset = ChatThemePreset.MIDNIGHT_DARK,
    modifier: Modifier = Modifier
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val selectedIdx = selectedTab.ordinal
    val tabCount = WalkieTab.entries.size

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .widthIn(max = 400.dp)
            .height(58.dp)
            .shadow(elevation = 16.dp, shape = RoundedCornerShape(999.dp))
            .clip(RoundedCornerShape(999.dp))
            .background(chatTheme.dockBg.copy(alpha = 0.94f))
            .border(1.dp, chatTheme.borderColor, RoundedCornerShape(999.dp))
            .padding(4.dp)
    ) {
        val innerWidth = maxWidth
        val tabWidth = innerWidth / tabCount.toFloat()
        val isCompactDock = tabWidth < 80.dp
        val labelSize = if (tabWidth < 68.dp) 8.sp else if (isCompactDock) 9.sp else 10.sp
        val iconSize = if (isCompactDock) 14.5.dp else 16.dp
        val indicatorOffset by animateDpAsState(
            targetValue = tabWidth * selectedIdx,
            animationSpec = if (reducedMotion) {
                snap()
            } else {
                tween(durationMillis = 300, easing = FastOutSlowInEasing)
            },
            label = "tab_dock_indicator"
        )

        // Sliding active pill driven by selected chat/navigation theme
        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(tabWidth)
                .fillMaxHeight()
                .clip(RoundedCornerShape(999.dp))
                .background(
                    Brush.linearGradient(
                        colors = listOf(chatTheme.accentColor, chatTheme.accentSecondary)
                    )
                )
        )

        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            WalkieTab.entries.forEach { tab ->
                val isSelected = tab == selectedTab
                val contentColor = if (isSelected) chatTheme.dockSelectedText else chatTheme.textMuted
                val hasUnread = when (tab) {
                    WalkieTab.RADIO -> false
                    WalkieTab.MESSAGES -> unreadGeneralCount > 0
                    WalkieTab.GROUPS -> unreadGroupsCount > 0
                    WalkieTab.SETTINGS -> false
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(999.dp))
                        .semantics {
                            selected = isSelected
                            contentDescription = "${tab.label} tab" + if (hasUnread) ", unread messages" else ""
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Tab,
                            onClick = { onSelectTab(tab) }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier.size(width = 22.dp, height = 20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            when (tab) {
                                WalkieTab.RADIO -> RadioIcon(color = contentColor, modifier = Modifier.size(iconSize))
                                WalkieTab.MESSAGES -> ChatIcon(color = contentColor, modifier = Modifier.size(iconSize))
                                WalkieTab.GROUPS -> GroupsIcon(color = contentColor, modifier = Modifier.size(iconSize))
                                WalkieTab.SETTINGS -> SettingsGearIcon(color = contentColor, modifier = Modifier.size(iconSize))
                            }

                            androidx.compose.animation.AnimatedVisibility(
                                visible = hasUnread,
                                enter = if (reducedMotion) fadeIn(snap()) else (scaleIn(tween(200)) + fadeIn(tween(200))),
                                exit = if (reducedMotion) fadeOut(snap()) else (scaleOut(tween(150)) + fadeOut(tween(150))),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = 1.dp, y = (-1).dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.5.dp)
                                        .clip(CircleShape)
                                        .background(if (isSelected) chatTheme.dockSelectedText else AccentAmber)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(1.dp))
                        Text(
                            text = tab.label,
                            color = contentColor,
                            fontSize = labelSize,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
