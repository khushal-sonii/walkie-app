package com.walkielink.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val WalkieDarkScheme = darkColorScheme(
    primary = AccentAmber,
    onPrimary = AccentAmberDark,
    background = BgHull,
    onBackground = TextPrimary,
    surface = BgPanel,
    onSurface = TextPrimary,
    surfaceVariant = BgPanelElevated,
    onSurfaceVariant = TextMuted,
    outline = BorderSlate,
    error = StatusOffline,
    onError = TextPrimary
)

@Composable
fun WalkieTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = WalkieDarkScheme,
        typography = WalkieTypography,
        content = content
    )
}
