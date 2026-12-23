package com.example.filecommander.ui.ai.chat

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * Palette stops for the AI Chat screen's calm animated idle gradient.
 */
object AiChatColors {
  val LightStart = Color(0xFFEEF2FF)
  val LightMid = Color(0xFFF5E8FF)
  val LightEnd = Color(0xFFE6FBFF)

  val DarkStart = Color(0xFF0B1020)
  val DarkMid = Color(0xFF17102B)
  val DarkEnd = Color(0xFF06181C)

  fun gradientStops(isDark: Boolean): Triple<Color, Color, Color> =
    if (isDark) Triple(DarkStart, DarkMid, DarkEnd) else Triple(LightStart, LightMid, LightEnd)

  fun isDarkSurface(background: Color): Boolean = background.luminance() < 0.5f
}
