package com.example.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * Shared Day/Night theme state and semantic tokens used by Chartink Atlas (#488230)
 * and Pro Terminal components alongside Grow's MaterialTheme colorScheme.
 */
object ThemeState {
    var isDayMode by mutableStateOf(true)

    fun toggleTheme() {
        isDayMode = !isDayMode
    }
}

val BackgroundDark: Color
    get() = if (ThemeState.isDayMode) Color(0xFFF8FAFC) else Color(0xFF090E1A)

val SurfaceDark: Color
    get() = if (ThemeState.isDayMode) Color(0xFFFFFFFF) else Color(0xFF101726)

val SurfaceVariantDark: Color
    get() = if (ThemeState.isDayMode) Color(0xFFF1F5F9) else Color(0xFF172133)

val SurfaceElevated: Color
    get() = if (ThemeState.isDayMode) Color(0xFFE2E8F0) else Color(0xFF1E293B)

val SurfaceBorder: Color
    get() = if (ThemeState.isDayMode) Color(0xFFCBD5E1) else Color(0xFF26334A)

val TextPrimary: Color
    get() = if (ThemeState.isDayMode) Color(0xFF0F172A) else Color(0xFFF1F5F9)

val TextSecondary: Color
    get() = if (ThemeState.isDayMode) Color(0xFF475569) else Color(0xFF94A3B8)

val TextMuted: Color
    get() = Color(0xFF64748B)

val BullishGreen: Color
    get() = if (ThemeState.isDayMode) Color(0xFF16A34A) else Color(0xFF00E676)

val BullishGreenDim: Color
    get() = if (ThemeState.isDayMode) Color(0x1F16A34A) else Color(0x2400E676)

val BearishRed: Color
    get() = if (ThemeState.isDayMode) Color(0xFFDC2626) else Color(0xFFFF5252)

val BearishRedDim: Color
    get() = if (ThemeState.isDayMode) Color(0x1FDC2626) else Color(0x24FF5252)

val IndicatorOrange: Color
    get() = Color(0xFFF59E0B)

val AccentCyan: Color
    get() = if (ThemeState.isDayMode) Color(0xFF0284C7) else Color(0xFF00F0FF)

val AccentGold: Color
    get() = if (ThemeState.isDayMode) Color(0xFFD97706) else Color(0xFFFBBF24)

val AccentPurple: Color
    get() = if (ThemeState.isDayMode) Color(0xFF7C3AED) else Color(0xFFA78BFA)

val OnPrimaryGreen: Color
    get() = if (ThemeState.isDayMode) Color(0xFFFFFFFF) else Color(0xFF042F1E)
