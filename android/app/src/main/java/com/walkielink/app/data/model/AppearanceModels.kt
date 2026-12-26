package com.walkielink.app.data.model

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb

enum class RadioBodyPreset(
    val id: String,
    val label: String,
    val swatchColor: Color,
    val chassisTop: Color,
    val chassisMid: Color,
    val chassisBot: Color,
    val keyTop: Color,
    val keyBot: Color,
    val pttOverrideTop: Color? = null,
    val pttOverrideMid: Color? = null,
    val pttOverrideBot: Color? = null
) {
    INDUSTRIAL_BLACK(
        id = "industrial_black",
        label = "Industrial Black",
        swatchColor = Color(0xFF1C2027),
        chassisTop = Color(0xFF2D323B),
        chassisMid = Color(0xFF1C2027),
        chassisBot = Color(0xFF12151A),
        keyTop = Color(0xFF343943),
        keyBot = Color(0xFF191C22)
    ),
    TACTICAL_GREEN(
        id = "tactical_green",
        label = "Tactical Green",
        swatchColor = Color(0xFF2F3E2B),
        chassisTop = Color(0xFF3E4E39),
        chassisMid = Color(0xFF263123),
        chassisBot = Color(0xFF151C13),
        keyTop = Color(0xFF42523C),
        keyBot = Color(0xFF20281D)
    ),
    GRAPHITE_GREY(
        id = "graphite_grey",
        label = "Graphite Grey",
        swatchColor = Color(0xFF474E5B),
        chassisTop = Color(0xFF565E6D),
        chassisMid = Color(0xFF383E49),
        chassisBot = Color(0xFF22262E),
        keyTop = Color(0xFF4A515E),
        keyBot = Color(0xFF272B33)
    ),
    NAVY_BLUE(
        id = "navy_blue",
        label = "Navy Blue",
        swatchColor = Color(0xFF1E324F),
        chassisTop = Color(0xFF2B4162),
        chassisMid = Color(0xFF1B2B42),
        chassisBot = Color(0xFF101928),
        keyTop = Color(0xFF2F4668),
        keyBot = Color(0xFF19263A)
    ),
    SAFETY_ORANGE(
        id = "safety_orange",
        label = "Safety Orange",
        swatchColor = Color(0xFFC2410C),
        chassisTop = Color(0xFFD45218),
        chassisMid = Color(0xFF9A3412),
        chassisBot = Color(0xFF642009),
        keyTop = Color(0xFF2F343D),
        keyBot = Color(0xFF181B20),
        pttOverrideTop = Color(0xFF333944),
        pttOverrideMid = Color(0xFF1F242C),
        pttOverrideBot = Color(0xFF12151A)
    ),
    CUSTOM(
        id = "custom",
        label = "Custom Color",
        swatchColor = Color(0xFF4B3B5E),
        chassisTop = Color(0xFF4B3B5E),
        chassisMid = Color(0xFF2D2339),
        chassisBot = Color(0xFF17121E),
        keyTop = Color(0xFF3D314C),
        keyBot = Color(0xFF1E1826)
    );

    companion object {
        fun fromId(id: String?): RadioBodyPreset {
            return entries.firstOrNull { it.id == id } ?: INDUSTRIAL_BLACK
        }
    }
}

data class ResolvedRadioPalette(
    val chassisTop: Color,
    val chassisMid: Color,
    val chassisBot: Color,
    val keyTop: Color,
    val keyBot: Color,
    val labelText: Color,
    val labelSubtle: Color,
    val gripRidge: Color,
    val useDarkContrastPtt: Boolean,
    val pttTop: Color,
    val pttMid: Color,
    val pttBot: Color
)

fun resolveRadioPalette(preset: RadioBodyPreset, customColorArgb: Int): ResolvedRadioPalette {
    val baseMid = if (preset == RadioBodyPreset.CUSTOM) Color(customColorArgb) else preset.chassisMid
    val top = if (preset == RadioBodyPreset.CUSTOM) lerp(baseMid, Color.White, 0.16f) else preset.chassisTop
    val mid = baseMid
    val bot = if (preset == RadioBodyPreset.CUSTOM) lerp(baseMid, Color.Black, 0.48f) else preset.chassisBot
    val keyT = if (preset == RadioBodyPreset.CUSTOM) lerp(baseMid, Color.White, 0.08f) else preset.keyTop
    val keyB = if (preset == RadioBodyPreset.CUSTOM) lerp(baseMid, Color.Black, 0.42f) else preset.keyBot

    val isBrightShell = mid.luminance() > 0.45f
    val labelPrimary = if (isBrightShell) Color(0xFF090A0C) else Color(0xFFF4F4F5)
    val labelSub = if (isBrightShell) Color(0xFF27272A) else Color(0xFFA1A1AA)

    // Switch PTT to dark titanium if shell itself is orange/warm-bright so PTT always stands out
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(mid.toArgb(), hsv)
    val isOrangeShell = preset == RadioBodyPreset.SAFETY_ORANGE || (hsv[0] in 8f..45f && hsv[1] > 0.45f)

    val pttTop = when {
        preset.pttOverrideTop != null -> preset.pttOverrideTop
        isOrangeShell -> Color(0xFF333944)
        else -> Color(0xFFFF853D)
    }
    val pttMid = when {
        preset.pttOverrideMid != null -> preset.pttOverrideMid
        isOrangeShell -> Color(0xFF1F242C)
        else -> Color(0xFFEA580C)
    }
    val pttBot = when {
        preset.pttOverrideBot != null -> preset.pttOverrideBot
        isOrangeShell -> Color(0xFF12151A)
        else -> Color(0xFF9A2F06)
    }

    return ResolvedRadioPalette(
        chassisTop = top,
        chassisMid = mid,
        chassisBot = bot,
        keyTop = keyT,
        keyBot = keyB,
        labelText = labelPrimary,
        labelSubtle = labelSub,
        gripRidge = lerp(mid, Color.White, 0.14f),
        useDarkContrastPtt = isOrangeShell,
        pttTop = pttTop,
        pttMid = pttMid,
        pttBot = pttBot
    )
}

enum class ChatThemePreset(
    val id: String,
    val label: String,
    val isLight: Boolean,
    val panelBg: Color,
    val fieldBg: Color,
    val incomingBubbleBg: Color,
    val outgoingStart: Color,
    val outgoingEnd: Color,
    val outgoingTextColor: Color,
    val incomingTextColor: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val borderColor: Color,
    val accentColor: Color,
    val accentSecondary: Color,
    val dockBg: Color,
    val dockSelectedText: Color
) {
    MIDNIGHT_DARK(
        id = "midnight_dark",
        label = "Midnight Dark",
        isLight = false,
        panelBg = Color(0xFF16181D),
        fieldBg = Color(0xFF101216),
        incomingBubbleBg = Color(0xFF1F2329),
        outgoingStart = Color(0xFFEA580C),
        outgoingEnd = Color(0xFFD97706),
        outgoingTextColor = Color.White,
        incomingTextColor = Color(0xFFF4F4F5),
        textPrimary = Color(0xFFF4F4F5),
        textMuted = Color(0xFFA1A1AA),
        borderColor = Color(0x1EFFFFFF),
        accentColor = Color(0xFFF59E0B),
        accentSecondary = Color(0xFFEA580C),
        dockBg = Color(0xFF16181D),
        dockSelectedText = Color(0xFF09090B)
    ),
    INDUSTRIAL_AMBER(
        id = "industrial_amber",
        label = "Industrial Amber",
        isLight = false,
        panelBg = Color(0xFF191611),
        fieldBg = Color(0xFF120F0B),
        incomingBubbleBg = Color(0xFF241F17),
        outgoingStart = Color(0xFFF59E0B),
        outgoingEnd = Color(0xFFD97706),
        outgoingTextColor = Color(0xFF09090B),
        incomingTextColor = Color(0xFFFAF5EC),
        textPrimary = Color(0xFFFAF5EC),
        textMuted = Color(0xFFB8A992),
        borderColor = Color(0x28F59E0B),
        accentColor = Color(0xFFFBBF24),
        accentSecondary = Color(0xFFD97706),
        dockBg = Color(0xFF191611),
        dockSelectedText = Color(0xFF09090B)
    ),
    DEEP_BLUE(
        id = "deep_blue",
        label = "Deep Blue",
        isLight = false,
        panelBg = Color(0xFF0F1724),
        fieldBg = Color(0xFF09101B),
        incomingBubbleBg = Color(0xFF182436),
        outgoingStart = Color(0xFF0284C7),
        outgoingEnd = Color(0xFF2563EB),
        outgoingTextColor = Color.White,
        incomingTextColor = Color(0xFFF1F5F9),
        textPrimary = Color(0xFFF1F5F9),
        textMuted = Color(0xFF94A3B8),
        borderColor = Color(0x2438BDF8),
        accentColor = Color(0xFF38BDF8),
        accentSecondary = Color(0xFF0284C7),
        dockBg = Color(0xFF0F1724),
        dockSelectedText = Color(0xFF07111E)
    ),
    FOREST_GREEN(
        id = "forest_green",
        label = "Forest Green",
        isLight = false,
        panelBg = Color(0xFF101A14),
        fieldBg = Color(0xFF0A120E),
        incomingBubbleBg = Color(0xFF19281F),
        outgoingStart = Color(0xFF059669),
        outgoingEnd = Color(0xFF10B981),
        outgoingTextColor = Color(0xFF031911),
        incomingTextColor = Color(0xFFECFDF5),
        textPrimary = Color(0xFFECFDF5),
        textMuted = Color(0xFF98B7A6),
        borderColor = Color(0x2434D399),
        accentColor = Color(0xFF34D399),
        accentSecondary = Color(0xFF059669),
        dockBg = Color(0xFF101A14),
        dockSelectedText = Color(0xFF031911)
    ),
    LIGHT_PROFESSIONAL(
        id = "light_professional",
        label = "Light Professional",
        isLight = true,
        panelBg = Color(0xFFF3F5F8),
        fieldBg = Color(0xFFFFFFFF),
        incomingBubbleBg = Color(0xFFFFFFFF),
        outgoingStart = Color(0xFF1E293B),
        outgoingEnd = Color(0xFF334155),
        outgoingTextColor = Color.White,
        incomingTextColor = Color(0xFF0F172A),
        textPrimary = Color(0xFF0F172A),
        textMuted = Color(0xFF475569),
        borderColor = Color(0xFFCBD5E1),
        accentColor = Color(0xFFF59E0B),
        accentSecondary = Color(0xFFEA580C),
        dockBg = Color(0xFFFFFFFF),
        dockSelectedText = Color(0xFF09090B)
    );

    companion object {
        fun fromId(id: String?): ChatThemePreset {
            return entries.firstOrNull { it.id == id } ?: MIDNIGHT_DARK
        }
    }
}
