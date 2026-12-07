package org.synchz.focusgarden.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val LightColors = lightColorScheme(
    primary = GardenGreen40,
    onPrimary = OnGarden40,
    primaryContainer = GardenGreenContainer40,
)

private val DarkColors = darkColorScheme(
    primary = GardenGreen80,
    onPrimary = OnGarden80,
    primaryContainer = GardenGreenContainer80,
)

/** Material 3 theme for the app. Follows the system light or dark setting. */
@Composable
fun FocusGardenTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
