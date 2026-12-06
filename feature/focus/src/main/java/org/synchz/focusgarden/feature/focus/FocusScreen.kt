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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.synchz.focusgarden.core.domain.FocusPreset

private const val MILLIS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60L
private const val PERCENT = 100

/** Entry point for the Focus feature. Obtains the ViewModel and collects its state. */
@Composable
fun FocusRoute(
    modifier: Modifier = Modifier,
    viewModel: FocusViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // Reconcile a session that ran out while the app was in the background.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.onForegrounded() }
    FocusScreen(
        state = state,
        onPresetSelected = viewModel::onPresetSelected,
        onStartClicked = viewModel::onStartClicked,
        onPauseClicked = viewModel::onPauseClicked,
        onResumeClicked = viewModel::onResumeClicked,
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
    onPauseClicked: () -> Unit,
    onResumeClicked: () -> Unit,
    onCancelClicked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Round up so the display reads 00:00 only when the session is really over.
    val totalSeconds = (state.remainingMillis + MILLIS_PER_SECOND - 1) / MILLIS_PER_SECOND
    val remainingText = stringResource(
        R.string.focus_remaining_time,
        (totalSeconds / SECONDS_PER_MINUTE).toInt(),
        (totalSeconds % SECONDS_PER_MINUTE).toInt(),
    )
    val ringDescription = stringResource(
        R.string.focus_ring_description,
        remainingText,
        (state.progress * PERCENT).toInt(),
    )

    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .safeDrawingPadding()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.focus_title),
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                text = stringResource(R.string.focus_choose_length),
                style = MaterialTheme.typography.bodyLarge,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.presets.forEach { preset ->
                    FilterChip(
                        selected = preset == state.selectedPreset,
                        onClick = { onPresetSelected(preset) },
                        enabled = state.canStart,
                        label = {
                            Text(stringResource(R.string.focus_preset_minutes, preset.minutes))
                        },
                    )
                }
            }
            TimerRing(progress = state.progress, description = ringDescription) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(text = remainingText, style = MaterialTheme.typography.displayMedium)
                    if (state.status == FocusStatus.PAUSED) {
                        Text(
                            text = stringResource(R.string.focus_status_paused),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }
            if (state.status == FocusStatus.COMPLETED) {
                Text(
                    text = stringResource(R.string.focus_completed_message),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (state.canStart) {
                    Button(onClick = onStartClicked) { Text(stringResource(R.string.focus_start)) }
                }
                if (state.canPause) {
                    Button(onClick = onPauseClicked) { Text(stringResource(R.string.focus_pause)) }
                }
                if (state.canResume) {
                    Button(onClick = onResumeClicked) { Text(stringResource(R.string.focus_resume)) }
                }
                if (state.canCancel) {
                    OutlinedButton(onClick = onCancelClicked) {
                        Text(stringResource(R.string.focus_cancel))
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun FocusScreenIdlePreview() {
    MaterialTheme { PreviewScreen(FocusUiState()) }
}

@Preview(showBackground = true)
@Composable
private fun FocusScreenRunningPreview() {
    MaterialTheme {
        PreviewScreen(FocusUiState(status = FocusStatus.RUNNING, remainingMillis = 15 * 60_000L))
    }
}

@Preview(showBackground = true)
@Composable
private fun FocusScreenPausedPreview() {
    MaterialTheme {
        PreviewScreen(FocusUiState(status = FocusStatus.PAUSED, remainingMillis = 10 * 60_000L))
    }
}

@Preview(showBackground = true)
@Composable
private fun FocusScreenCompletedPreview() {
    MaterialTheme { PreviewScreen(FocusUiState(status = FocusStatus.COMPLETED, remainingMillis = 0L)) }
}

@Composable
private fun PreviewScreen(state: FocusUiState) {
    FocusScreen(
        state = state,
        onPresetSelected = {},
        onStartClicked = {},
        onPauseClicked = {},
        onResumeClicked = {},
        onCancelClicked = {},
    )
}
