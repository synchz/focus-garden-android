package org.synchz.focusgarden.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** WCAG 2 contrast ratios of the real color schemes. Text pairs need 4.5, graphics need 3. */
class ContrastTest {

    private data class ContrastCase(val name: String, val foreground: (ColorScheme) -> Color, val background: (ColorScheme) -> Color)

    private val textPairs = listOf(
        ContrastCase("onPrimary on primary", { it.onPrimary }, { it.primary }),
        ContrastCase("onPrimaryContainer on primaryContainer", { it.onPrimaryContainer }, { it.primaryContainer }),
        ContrastCase("onSecondary on secondary", { it.onSecondary }, { it.secondary }),
        ContrastCase("onSecondaryContainer on secondaryContainer", { it.onSecondaryContainer }, { it.secondaryContainer }),
        ContrastCase("onTertiary on tertiary", { it.onTertiary }, { it.tertiary }),
        ContrastCase("onTertiaryContainer on tertiaryContainer", { it.onTertiaryContainer }, { it.tertiaryContainer }),
        ContrastCase("onError on error", { it.onError }, { it.error }),
        ContrastCase("onErrorContainer on errorContainer", { it.onErrorContainer }, { it.errorContainer }),
        ContrastCase("onBackground on background", { it.onBackground }, { it.background }),
        ContrastCase("onSurface on surface", { it.onSurface }, { it.surface }),
        ContrastCase("onSurfaceVariant on surfaceVariant", { it.onSurfaceVariant }, { it.surfaceVariant }),
        ContrastCase("onSurfaceVariant on surface", { it.onSurfaceVariant }, { it.surface }),
        ContrastCase("error text on surface", { it.error }, { it.surface }),
        ContrastCase("primary text on surface", { it.primary }, { it.surface }),
        ContrastCase("onSurface on dialog surfaceContainerHigh", { it.onSurface }, { it.surfaceContainerHigh }),
        ContrastCase("onSurfaceVariant on dialog surfaceContainerHigh", { it.onSurfaceVariant }, { it.surfaceContainerHigh }),
        ContrastCase("primary (Keep going text button) on dialog surfaceContainerHigh", { it.primary }, { it.surfaceContainerHigh }),
        ContrastCase("error text on dialog surfaceContainerHigh", { it.error }, { it.surfaceContainerHigh }),
        ContrastCase("onSecondaryContainer on selected chip", { it.onSecondaryContainer }, { it.secondaryContainer }),
        ContrastCase("inverseOnSurface on inverseSurface", { it.inverseOnSurface }, { it.inverseSurface }),
    )

    private val graphicPairs = listOf(
        ContrastCase("outline on surface", { it.outline }, { it.surface }),
        ContrastCase("ring progress (primary) on track (surfaceVariant)", { it.primary }, { it.surfaceVariant }),
        ContrastCase("ring completion (tertiary) on track (surfaceVariant)", { it.tertiary }, { it.surfaceVariant }),
        ContrastCase("Discard session button (error) on dialog surfaceContainerHigh", { it.error }, { it.surfaceContainerHigh }),
        ContrastCase("selected chip border (primary) on surface", { it.primary }, { it.surface }),
    )

    @Test
    fun textPairsReachAA() = check(textPairs, 4.5)

    @Test
    fun graphicPairsReachThree() = check(graphicPairs, 3.0)

    @Test
    fun lightAndDarkBackgroundsDiffer() {
        assertTrue(LightColors.background != DarkColors.background)
        assertTrue(luminance(LightColors.background) > 0.5 && luminance(DarkColors.background) < 0.1)
    }

    @Test
    fun ratioHelperMatchesKnownValues() {
        assertEquals(21.0, ratio(Color.Black, Color.White), 0.01)
        assertEquals(1.0, ratio(Color.White, Color.White), 0.0001)
        // Mid grey 0x777777 on white is the textbook 4.48 to 1.
        assertEquals(4.48, ratio(Color(0xFF777777), Color.White), 0.01)
    }

    private fun check(pairs: List<ContrastCase>, minimum: Double) {
        val failures = mutableListOf<String>()
        for ((scheme, colors) in listOf("light" to LightColors, "dark" to DarkColors)) {
            for (pair in pairs) {
                val value = ratio(pair.foreground(colors), pair.background(colors))
                if (value < minimum) failures += "$scheme ${pair.name}: %.2f".format(value)
            }
        }
        assertTrue("Below $minimum to 1: $failures", failures.isEmpty())
    }

    private fun linear(channel: Float): Double {
        val c = channel.toDouble()
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(color: Color): Double =
        0.2126 * linear(color.red) + 0.7152 * linear(color.green) + 0.0722 * linear(color.blue)

    private fun ratio(a: Color, b: Color): Double {
        val x = luminance(a)
        val y = luminance(b)
        return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
    }
}
