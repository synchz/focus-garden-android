package org.synchz.focusgarden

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
import org.synchz.focusgarden.feature.focus.FocusRoute
import org.synchz.focusgarden.ui.theme.FocusGardenTheme

@AndroidEntryPoint
@OptIn(ExperimentalComposeUiApi::class)
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            FocusGardenTheme {
                // Test tags become resource ids, so uiautomator can find the controls in the
                // process death smoke script.
                Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
                    FocusRoute()
                }
            }
        }
    }
}
