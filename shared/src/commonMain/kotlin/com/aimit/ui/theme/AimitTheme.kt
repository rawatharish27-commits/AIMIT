package com.aimit.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape

object AimitColors {
  val ObsidianVoid = Color(0xFF06090F)
  val TerminalSurface = Color(0xFF0D131D)
  val TerminalSurfaceElevated = Color(0xFF131C2B)
  val TerminalBorder = Color(0xFF1E293B)
  val TerminalBorderBright = Color(0xFF2D3E57)
  val CyanAccent = Color(0xFF00D4FF)
  val EmeraldBull = Color(0xFF00E676)
  val CrimsonBear = Color(0xFFFF4D6D)
  val AmberWait = Color(0xFFFFB300)
  val TextPrimary = Color(0xFFF1F5F9)
  val TextSecondary = Color(0xFF94A3B8)
  val TextMuted = Color(0xFF64748B)
  val GridLine = Color(0xFF162032)
}

val LocalMonoFontFamily = staticCompositionLocalOf<FontFamily> { FontFamily.Monospace }

private val AimitDarkColorScheme =
  darkColorScheme(
    primary = AimitColors.CyanAccent,
    onPrimary = AimitColors.ObsidianVoid,
    primaryContainer = Color(0xFF093447),
    onPrimaryContainer = AimitColors.CyanAccent,
    secondary = AimitColors.EmeraldBull,
    onSecondary = AimitColors.ObsidianVoid,
    secondaryContainer = Color(0xFF0A3322),
    onSecondaryContainer = AimitColors.EmeraldBull,
    tertiary = AimitColors.AmberWait,
    onTertiary = AimitColors.ObsidianVoid,
    background = AimitColors.ObsidianVoid,
    onBackground = AimitColors.TextPrimary,
    surface = AimitColors.TerminalSurface,
    onSurface = AimitColors.TextPrimary,
    surfaceVariant = AimitColors.TerminalSurfaceElevated,
    onSurfaceVariant = AimitColors.TextSecondary,
    outline = AimitColors.TerminalBorder,
    outlineVariant = AimitColors.GridLine,
    error = AimitColors.CrimsonBear,
    onError = Color.White,
  )

private val AimitShapes =
  Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
  )

fun buildAimitTypography(
  displayFontFamily: FontFamily = FontFamily.SansSerif,
  bodyFontFamily: FontFamily = FontFamily.SansSerif,
): Typography =
  Typography(
    headlineMedium =
      TextStyle(
        fontFamily = displayFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = 0.5.sp,
      ),
    titleMedium =
      TextStyle(
        fontFamily = displayFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.15.sp,
      ),
    titleSmall =
      TextStyle(
        fontFamily = displayFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
      ),
    bodyMedium =
      TextStyle(
        fontFamily = bodyFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp,
      ),
    bodySmall =
      TextStyle(
        fontFamily = bodyFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
      ),
    labelMedium =
      TextStyle(
        fontFamily = bodyFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.6.sp,
      ),
    labelSmall =
      TextStyle(
        fontFamily = bodyFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 13.sp,
        letterSpacing = 0.5.sp,
      ),
  )

@Composable
fun AimitTheme(
  displayFontFamily: FontFamily = FontFamily.SansSerif,
  bodyFontFamily: FontFamily = FontFamily.SansSerif,
  monoFontFamily: FontFamily = FontFamily.Monospace,
  content: @Composable () -> Unit,
) {
  CompositionLocalProvider(LocalMonoFontFamily provides monoFontFamily) {
    MaterialTheme(
      colorScheme = AimitDarkColorScheme,
      typography = buildAimitTypography(displayFontFamily, bodyFontFamily),
      shapes = AimitShapes,
      content = content,
    )
  }
}
