package org.synchz.focusgarden

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import dagger.hilt.android.AndroidEntryPoint
import org.synchz.focusgarden.ui.navigation.FocusGardenNavHost
import org.synchz.focusgarden.ui.theme.FocusGardenTheme

@AndroidEntryPoint
@OptIn(ExperimentalComposeUiApi::class)
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Edge to edge on every API level from 26, not only where API 35 enforces it. Each screen
        // and the navigation chrome pad themselves for the system bars and the display cutout.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Behind three button navigation the app already draws an opaque theme surface (the
            // navigation bar, or a screen's surface beside the rail), so the system's translucent
            // scrim would only tint it. The button icons still follow the light or dark theme
            // through enableEdgeToEdge. On API 26 to 28 the flag does not exist and
            // enableEdgeToEdge keeps its own translucent scrim colour.
            window.isNavigationBarContrastEnforced = false
        }
        setContent {
            FocusGardenTheme {
                // Test tags become resource ids, so uiautomator can find the controls (and the
                // navigation bar items) in the process death smoke and emulator gate scripts.
                Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
                    FocusGardenNavHost()
                }
            }
        }
    }
}
