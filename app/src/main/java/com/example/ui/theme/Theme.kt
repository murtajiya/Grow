package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class MarketColors(
    val strongGain: Color,
    val strongGainContainer: Color,
    val gain: Color,
    val gainContainer: Color,
    val loss: Color,
    val lossContainer: Color,
    val strongLoss: Color,
    val strongLossContainer: Color,
    val signalAmber: Color,
    val signalAmberContainer: Color,
    val vwapCyan: Color,
    val emaPurple: Color,
    val cardBorder: Color,
    val subtleText: Color
)

private val DarkMarketColors = MarketColors(
    strongGain = StrongGainDark,
    strongGainContainer = StrongGainContainerDark,
    gain = EmeraldPrimaryDark,
    gainContainer = EmeraldContainerDark,
    loss = CoralLossDark,
    lossContainer = CoralContainerDark,
    strongLoss = StrongLossDark,
    strongLossContainer = StrongLossContainerDark,
    signalAmber = AmberSignalDark,
    signalAmberContainer = AmberContainerDark,
    vwapCyan = CyanAccentDark,
    emaPurple = VioletAccentDark,
    cardBorder = DarkOutline,
    subtleText = DarkTextSecondary
)

private val LightMarketColors = MarketColors(
    strongGain = StrongGainLight,
    strongGainContainer = StrongGainContainerLight,
    gain = EmeraldPrimaryLight,
    gainContainer = EmeraldContainerLight,
    loss = CoralLossLight,
    lossContainer = CoralContainerLight,
    strongLoss = StrongLossLight,
    strongLossContainer = StrongLossContainerLight,
    signalAmber = AmberSignalLight,
    signalAmberContainer = AmberContainerLight,
    vwapCyan = CyanAccentLight,
    emaPurple = VioletAccentLight,
    cardBorder = LightOutline,
    subtleText = LightTextSecondary
)

val LocalMarketColors = staticCompositionLocalOf { DarkMarketColors }

private val DarkColorScheme = darkColorScheme(
    primary = EmeraldPrimaryDark,
    onPrimary = Color(0xFF00241A),
    primaryContainer = EmeraldContainerDark,
    onPrimaryContainer = Color(0xFF6EF7CD),
    secondary = CyanAccentDark,
    onSecondary = Color(0xFF001E2E),
    secondaryContainer = Color(0xFF0D2E42),
    onSecondaryContainer = Color(0xFFBAE6FD),
    tertiary = AmberSignalDark,
    background = DarkBackground,
    onBackground = DarkTextPrimary,
    surface = DarkSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkTextSecondary,
    surfaceContainerLow = DarkSurface,
    surfaceContainer = DarkSurfaceVariant,
    surfaceContainerHigh = DarkSurfaceElevated,
    outline = DarkOutline,
    error = CoralLossDark,
    errorContainer = CoralContainerDark,
    onErrorContainer = Color(0xFFFFDAD4)
)

private val LightColorScheme = lightColorScheme(
    primary = EmeraldPrimaryLight,
    onPrimary = Color.White,
    primaryContainer = EmeraldContainerLight,
    onPrimaryContainer = Color(0xFF003828),
    secondary = CyanAccentLight,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0F2FE),
    onSecondaryContainer = Color(0xFF075985),
    tertiary = AmberSignalLight,
    background = LightBackground,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightTextSecondary,
    surfaceContainerLow = LightSurface,
    surfaceContainer = LightSurfaceVariant,
    surfaceContainerHigh = LightSurfaceElevated,
    outline = LightOutline,
    error = CoralLossLight,
    errorContainer = CoralContainerLight,
    onErrorContainer = Color(0xFF7F1D1D)
)

val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp)
)

@Composable
fun IntradayPulseTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val marketColors = if (darkTheme) DarkMarketColors else LightMarketColors

    CompositionLocalProvider(LocalMarketColors provides marketColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = AppShapes,
            content = content
        )
    }
}
