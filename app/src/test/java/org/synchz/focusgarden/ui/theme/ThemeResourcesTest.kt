package org.synchz.focusgarden.ui.theme

import androidx.compose.ui.graphics.Color
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/** The window background in XML must equal the Compose background, so there is no flash at launch. */
class ThemeResourcesTest {

    @Test
    fun lightWindowBackgroundMatchesCompose() =
        assertEquals(hex(LightColors.background), windowBackground("src/main/res/values/colors.xml"))

    @Test
    fun darkWindowBackgroundMatchesCompose() =
        assertEquals(hex(DarkColors.background), windowBackground("src/main/res/values-night/colors.xml"))

    private fun windowBackground(path: String): String {
        val text = File(path).readText()
        return Regex("""name="window_background">#([0-9A-Fa-f]{8})<""").find(text)!!.groupValues[1].uppercase()
    }

    private fun hex(color: Color): String {
        fun part(f: Float) = "%02X".format((f * 255f + 0.5f).toInt())
        return part(color.alpha) + part(color.red) + part(color.green) + part(color.blue)
    }
}
