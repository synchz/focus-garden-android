package org.synchz.focusgarden.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Family = FontFamily.Default

private fun style(weight: FontWeight, size: Int, line: Int, tracking: Double) = TextStyle(
    fontFamily = Family,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = tracking.sp,
)

/**
 * The type scale. `displayMedium` is the timer display: large and with tabular figures
 * (`tnum`), so the digits keep their width and the time does not shift as it counts down.
 */
internal val FocusGardenTypography = Typography(
    displayLarge = style(FontWeight.Normal, 57, 64, -0.25),
    displayMedium = style(FontWeight.Medium, 45, 52, 0.0).copy(fontFeatureSettings = "tnum"),
    displaySmall = style(FontWeight.Normal, 36, 44, 0.0),
    headlineLarge = style(FontWeight.Normal, 32, 40, 0.0),
    headlineMedium = style(FontWeight.SemiBold, 28, 36, 0.0),
    headlineSmall = style(FontWeight.Normal, 24, 32, 0.0),
    titleLarge = style(FontWeight.Medium, 22, 28, 0.0),
    titleMedium = style(FontWeight.Medium, 16, 24, 0.15),
    titleSmall = style(FontWeight.Medium, 14, 20, 0.1),
    bodyLarge = style(FontWeight.Normal, 16, 24, 0.5),
    bodyMedium = style(FontWeight.Normal, 14, 20, 0.25),
    bodySmall = style(FontWeight.Normal, 12, 16, 0.4),
    labelLarge = style(FontWeight.Medium, 14, 20, 0.1),
    labelMedium = style(FontWeight.Medium, 12, 16, 0.5),
    labelSmall = style(FontWeight.Medium, 11, 16, 0.5),
)
