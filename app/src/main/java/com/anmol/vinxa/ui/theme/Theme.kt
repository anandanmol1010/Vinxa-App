package com.anmol.vinxa.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * Vinxa design tokens. Warm neutral surfaces, one cobalt accent for primary actions and focus, and a
 * semantic red reserved for the recording state only. See docs/FRONTEND.md §1.
 */
private val Ink = Color(0xFF16181D)
private val InkMuted = Color(0xFF5F646D)
private val Canvas = Color(0xFFFAFAF8)
private val Surface = Color(0xFFFFFFFF)
private val SurfaceSunken = Color(0xFFF2F1EE)
private val Hairline = Color(0xFFE4E2DD)
private val Accent = Color(0xFF2B59C3)
private val AccentSoft = Color(0xFFE8EEFB)

private val InkDark = Color(0xFFECEDEF)
private val InkMutedDark = Color(0xFFA2A7B0)
private val CanvasDark = Color(0xFF121316)
private val SurfaceDark = Color(0xFF1A1C20)
private val SurfaceSunkenDark = Color(0xFF22252A)
private val HairlineDark = Color(0xFF2E3137)
private val AccentDark = Color(0xFF8FB0FF)
private val AccentSoftDark = Color(0xFF233156)

@Immutable
data class VinxaColors(
    val recording: Color,
    val recordingSoft: Color,
    val success: Color,
    val warning: Color,
    val warningSoft: Color,
    val hairline: Color,
    val sunken: Color,
    val muted: Color,
)

private val LightExtra = VinxaColors(
    recording = Color(0xFFC8291E), recordingSoft = Color(0xFFFBEAE8),
    success = Color(0xFF1F7A4C), warning = Color(0xFF8A5A00), warningSoft = Color(0xFFFBF1DE),
    hairline = Hairline, sunken = SurfaceSunken, muted = InkMuted,
)
private val DarkExtra = VinxaColors(
    recording = Color(0xFFFF7A6E), recordingSoft = Color(0xFF3A1F1C),
    success = Color(0xFF6FD3A0), warning = Color(0xFFE7B95C), warningSoft = Color(0xFF3A2E17),
    hairline = HairlineDark, sunken = SurfaceSunkenDark, muted = InkMutedDark,
)

val LocalVinxaColors = staticCompositionLocalOf { LightExtra }

private val LightScheme = lightColorScheme(
    primary = Accent, onPrimary = Color.White, primaryContainer = AccentSoft, onPrimaryContainer = Accent,
    background = Canvas, onBackground = Ink, surface = Surface, onSurface = Ink,
    surfaceVariant = SurfaceSunken, onSurfaceVariant = InkMuted, outline = Hairline, outlineVariant = Hairline,
    surfaceContainerLowest = Surface, surfaceContainerLow = Canvas, surfaceContainer = Surface,
    surfaceContainerHigh = Surface, surfaceContainerHighest = SurfaceSunken,
    error = Color(0xFFB3261E), onError = Color.White,
)
private val DarkScheme = darkColorScheme(
    primary = AccentDark, onPrimary = Color(0xFF0B1A3D), primaryContainer = AccentSoftDark, onPrimaryContainer = AccentDark,
    background = CanvasDark, onBackground = InkDark, surface = SurfaceDark, onSurface = InkDark,
    surfaceVariant = SurfaceSunkenDark, onSurfaceVariant = InkMutedDark, outline = HairlineDark, outlineVariant = HairlineDark,
    surfaceContainerLowest = CanvasDark, surfaceContainerLow = CanvasDark, surfaceContainer = SurfaceDark,
    surfaceContainerHigh = SurfaceDark, surfaceContainerHighest = SurfaceSunkenDark,
    error = Color(0xFFF2B8B5), onError = Color(0xFF601410),
)

private val Sans = FontFamily.Default

val VinxaTypography = Typography(
    headlineSmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = 26.sp, letterSpacing = (-0.1).sp),
    titleMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp),
    labelMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.3.sp),
    labelSmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.6.sp),
)

val VinxaShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

object Spacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 28.dp
    val screen = 20.dp
}

@Composable
fun VinxaTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val extra = if (dark) DarkExtra else LightExtra
    androidx.compose.runtime.CompositionLocalProvider(LocalVinxaColors provides extra) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = VinxaTypography,
            shapes = VinxaShapes,
            content = content,
        )
    }
}

object VinxaTheme {
    val colors: VinxaColors @Composable get() = LocalVinxaColors.current
}
