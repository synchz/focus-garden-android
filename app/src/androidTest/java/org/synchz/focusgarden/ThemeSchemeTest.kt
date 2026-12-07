package org.synchz.focusgarden

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.synchz.focusgarden.ui.theme.FocusGardenTheme

/** Both color schemes are applied: the drawn background equals the scheme color and the two differ. */
class ThemeSchemeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun lightAndDarkSchemesAreBothDrawn() {
        val dark = mutableStateOf(false)
        var expected = 0
        composeRule.setContent {
            FocusGardenTheme(darkTheme = dark.value) {
                expected = MaterialTheme.colorScheme.background.toArgb()
                Box(Modifier.size(64.dp).background(MaterialTheme.colorScheme.background).testTag(HOST))
            }
        }
        composeRule.waitForIdle()
        val lightExpected = expected
        val lightPixel = centerPixel()

        dark.value = true
        composeRule.waitForIdle()
        val darkExpected = expected
        val darkPixel = centerPixel()

        assertEquals(lightExpected, lightPixel)
        assertEquals(darkExpected, darkPixel)
        assertNotEquals(lightPixel, darkPixel)
    }

    private fun centerPixel(): Int {
        val bitmap = composeRule.onNodeWithTag(HOST).captureToImage().asAndroidBitmap()
        return bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
    }

    private companion object {
        const val HOST = "theme_host"
    }
}
