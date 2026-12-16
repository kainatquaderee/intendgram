package dev.intendgram.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * The one palette. Intendgram is dark-only on purpose: Instagram's web app paints
 * itself dark, and a light shell around a dark page looks broken. The accent is
 * Instagram's own pink, so the chrome reads as "the same product".
 */
object IGPalette {
    val Canvas = Color(0xFF0A0A0C)
    val Elevated = Color(0xFF141417)
    val Raised = Color(0xFF1C1C21)
    val Outline = Color(0xFF26262C)

    val Accent = Color(0xFFE1306C)
    val AccentSoft = Color(0xFF2A1620)
    val OnAccent = Color(0xFFFFFFFF)

    val Text = Color(0xFFF3F3F6)
    val Muted = Color(0xFF9A9AA5)
    val Dim = Color(0xFF6C6C78)

    val Good = Color(0xFF35D07F)
    val Warn = Color(0xFFF2B23E)

    val Scrim = Color(0xB30A0A0C)
    val ScrimSoft = Color(0x800A0A0C)
}

private val Scheme = darkColorScheme(
    primary = IGPalette.Accent,
    onPrimary = IGPalette.OnAccent,
    primaryContainer = IGPalette.AccentSoft,
    onPrimaryContainer = IGPalette.Text,
    secondary = IGPalette.Accent,
    onSecondary = IGPalette.OnAccent,
    background = IGPalette.Canvas,
    onBackground = IGPalette.Text,
    surface = IGPalette.Elevated,
    onSurface = IGPalette.Text,
    surfaceVariant = IGPalette.Raised,
    onSurfaceVariant = IGPalette.Text,
    surfaceContainer = IGPalette.Elevated,
    surfaceContainerHigh = IGPalette.Raised,
    outline = IGPalette.Outline,
    outlineVariant = IGPalette.Outline,
    error = IGPalette.Accent,
    onError = IGPalette.OnAccent,
)

private val Type = Typography(
    headlineMedium = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontSize = 13.5.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun IntendgramTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, typography = Type, content = content)
}
