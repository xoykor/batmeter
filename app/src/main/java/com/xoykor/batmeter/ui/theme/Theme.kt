package com.xoykor.batmeter.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgDeep = Color(0xFF070B14)
val CardSurface = Color(0xFF0F172A)
val CardSurfaceAlt = Color(0xFF162038)
val CardBorder = Color(0xFF1E293B)

val EmeraldPrimary = Color(0xFF34D399)
val CyanAccent = Color(0xFF38BDF8)
val AmberWarn = Color(0xFFFBBF24)
val CoralAlert = Color(0xFFF87171)
val TextPrimary = Color(0xFFF8FAFC)
val TextSecondary = Color(0xFF94A3B8)

private val BatMeterColors = darkColorScheme(
    primary = EmeraldPrimary,
    secondary = CyanAccent,
    tertiary = AmberWarn,
    background = BgDeep,
    surface = CardSurface,
    surfaceVariant = CardSurfaceAlt,
    onPrimary = Color(0xFF042F1E),
    onBackground = TextPrimary,
    onSurface = TextPrimary,
    onSurfaceVariant = TextSecondary,
    error = CoralAlert
)

@Composable
fun BatMeterTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = BatMeterColors,
        content = content
    )
}
