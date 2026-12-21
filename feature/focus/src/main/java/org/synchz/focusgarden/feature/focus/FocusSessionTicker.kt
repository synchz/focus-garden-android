package org.synchz.focusgarden.feature.focus

import androidx.compose.runtime.Composable
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Keeps the Focus ticker running while another destination is shown. It draws nothing.
 *
 * The ticker of [FocusViewModel] is what completes a session at its deadline while the app is in
 * the foreground, and it runs only while the ViewModel state is collected. Placed next to the
 * destinations (outside the tab switch), this keeps it collected on every tab, so a session that
 * runs out while Garden or History is shown is recorded at once and appears there without a tab
 * switch. It collects only while the lifecycle is started, like [FocusRoute].
 *
 * Pass the same instance [FocusRoute] uses: with `hiltViewModel()` both get the activity scoped one.
 */
@Composable
fun FocusSessionTicker(viewModel: FocusViewModel = hiltViewModel()) {
    viewModel.uiState.collectAsStateWithLifecycle()
}
