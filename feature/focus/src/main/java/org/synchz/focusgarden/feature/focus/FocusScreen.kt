package org.synchz.focusgarden.feature.focus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusSession

/** Test tags for the Focus screen, shared with instrumented tests. */
object FocusTestTags {
    const val TITLE = "focus_title"
    const val START = "focus_start"
    const val CANCEL = "focus_cancel"
    const val SESSION_STATUS = "focus_session_status"

    fun preset(preset: FocusPreset): String = "focus_preset_${preset.name}"
}

/** Entry point for the Focus feature. Obtains the ViewModel and collects its state. */
@Composable
fun FocusRoute(
    modifier: Modifier = Modifier,
    viewModel: FocusViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    FocusScreen(
        state = state,
        onPresetSelected = viewModel::onPresetSelected,
        onStartClicked = viewModel::onStartClicked,
        onCancelClicked = viewModel::onCancelClicked,
        modifier = modifier,
    )
}

/** Stateless content of the Focus screen. */
@Composable
fun FocusScreen(
    state: FocusUiState,
    onPresetSelected: (FocusPreset) -> Unit,
    onStartClicked: () -> Unit,
    onCancelClicked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .safeDrawingPadding()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.focus_title),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.testTag(FocusTestTags.TITLE),
            )
            Text(
                text = stringResource(R.string.focus_choose_length),
                style = MaterialTheme.typography.bodyLarge,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.presets.forEach { preset ->
                    FilterChip(
                        modifier = Modifier.testTag(FocusTestTags.preset(preset)),
                        selected = preset == state.selectedPreset,
                        onClick = { onPresetSelected(preset) },
                        enabled = state.canStart,
                        label = {
                            Text(stringResource(R.string.focus_preset_minutes, preset.minutes))
                        },
                    )
                }
            }
            val active = state.activeSession
            if (active == null) {
                Button(
                    onClick = onStartClicked,
                    modifier = Modifier.testTag(FocusTestTags.START),
                ) {
                    Text(stringResource(R.string.focus_start))
                }
            } else {
                Text(
                    text = stringResource(R.string.focus_session_started, active.preset.minutes),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.testTag(FocusTestTags.SESSION_STATUS),
                )
                Text(
                    text = stringResource(R.string.focus_timer_note),
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(
                    onClick = onCancelClicked,
                    modifier = Modifier.testTag(FocusTestTags.CANCEL),
                ) {
                    Text(stringResource(R.string.focus_cancel))
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun FocusScreenIdlePreview() {
    MaterialTheme {
        FocusScreen(
            state = FocusUiState(),
            onPresetSelected = {},
            onStartClicked = {},
            onCancelClicked = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun FocusScreenActivePreview() {
    MaterialTheme {
        FocusScreen(
            state = FocusUiState(
                activeSession = FocusSession(
                    id = 1,
                    preset = FocusPreset.MINUTES_25,
                    startedAtElapsedMillis = 0,
                ),
            ),
            onPresetSelected = {},
            onStartClicked = {},
            onCancelClicked = {},
        )
    }
}
