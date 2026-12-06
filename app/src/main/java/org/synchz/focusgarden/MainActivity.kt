package org.synchz.focusgarden

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dagger.hilt.android.AndroidEntryPoint
import org.synchz.focusgarden.feature.focus.FocusRoute
import org.synchz.focusgarden.ui.theme.FocusGardenTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            FocusGardenTheme {
                FocusRoute()
            }
        }
    }
}
