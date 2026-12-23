package com.example.filecommander.ui.about

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

@Immutable
internal data class AboutThemeTokens(
  val isDark: Boolean,
  val baseBackground: Color,
  val auroraPrimary: Color,
  val auroraSecondary: Color,
  val auroraTertiary: Color,
  val glassSurface: Color,
  val glassBorderStart: Color,
  val glassBorderEnd: Color,
  val gridColor: Color,
  val starColor: Color,
  val shimmerColors: List<Color>,
  val glowCyan: Color,
  val glowViolet: Color,
  val successAccent: Color,
  val successContainer: Color,
)

internal fun aboutThemeTokens(background: Color): AboutThemeTokens {
  val isDark = background.luminance() < 0.5f
  return if (isDark) {
    AboutThemeTokens(
      isDark = true,
      baseBackground = Color(0xFF060913),
      auroraPrimary = Color(0xFF00E5FF),
      auroraSecondary = Color(0xFF8B5CF6),
      auroraTertiary = Color(0xFFEC4899),
      glassSurface = Color(0xFF10172A).copy(alpha = 0.68f),
      glassBorderStart = Color(0xFF00E5FF).copy(alpha = 0.55f),
      glassBorderEnd = Color(0xFF8B5CF6).copy(alpha = 0.35f),
      gridColor = Color(0xFF38BDF8).copy(alpha = 0.06f),
      starColor = Color(0xFFE0F2FE),
      shimmerColors =
        listOf(Color(0xFF38BDF8), Color(0xFFC084FC), Color(0xFFF472B6), Color(0xFF38BDF8)),
      glowCyan = Color(0xFF00E5FF),
      glowViolet = Color(0xFFA855F7),
      successAccent = Color(0xFF2DD4BF),
      successContainer = Color(0xFF064E3B).copy(alpha = 0.55f),
    )
  } else {
    AboutThemeTokens(
      isDark = false,
      baseBackground = Color(0xFFF4F6FF),
      auroraPrimary = Color(0xFF38BDF8),
      auroraSecondary = Color(0xFF818CF8),
      auroraTertiary = Color(0xFFE879F9),
      glassSurface = Color(0xFFFFFFFF).copy(alpha = 0.78f),
      glassBorderStart = Color(0xFF4F46E5).copy(alpha = 0.38f),
      glassBorderEnd = Color(0xFF06B6D4).copy(alpha = 0.32f),
      gridColor = Color(0xFF4F46E5).copy(alpha = 0.055f),
      starColor = Color(0xFF4F46E5),
      shimmerColors =
        listOf(Color(0xFF1D4ED8), Color(0xFF7C3AED), Color(0xFF0891B2), Color(0xFF1D4ED8)),
      glowCyan = Color(0xFF0891B2),
      glowViolet = Color(0xFF6D28D9),
      successAccent = Color(0xFF059669),
      successContainer = Color(0xFFD1FAE5).copy(alpha = 0.85f),
    )
  }
}
