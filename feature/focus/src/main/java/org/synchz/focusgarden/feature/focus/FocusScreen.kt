package org.synchz.focusgarden.feature.focus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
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
private val RING_MAX_SIZE = 240.dp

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
        onCancelConfirmed = viewModel::onCancelConfirmed,
        onCancelDismissed = viewModel::onCancelDismissed,
        onDoneClicked = viewModel::onCompletionDismissed,
        onRetryClicked = viewModel::onRetryClicked,
        onInterruptionDismissed = viewModel::onInterruptionDismissed,
        modifier = modifier,
    )
}

/**
 * Stateless content of the Focus screen.
 *
 * Pause, resume and cancel report the id of the session this state shows, so a tap that arrives
 * after that session ended cannot change a later one. In a wide, short window (landscape) the ring
 * sits on the left and the presets and controls on the right. Both arrangements scroll.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun FocusScreen(
    state: FocusUiState,
    onPresetSelected: (FocusPreset) -> Unit,
    onStartClicked: () -> Unit,
    onPauseClicked: (Long) -> Unit,
    onResumeClicked: (Long) -> Unit,
    onCancelClicked: (Long) -> Unit,
    onCancelConfirmed: () -> Unit,
    onCancelDismissed: () -> Unit,
    onDoneClicked: () -> Unit,
    onRetryClicked: () -> Unit,
    onInterruptionDismissed: () -> Unit,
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
    val scrollState = rememberScrollState()

    Surface(modifier = modifier.fillMaxSize()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(24.dp),
        ) {
            val landscape = maxWidth > maxHeight
            // The ring never needs more room than the window gives it.
            val ringSize = if (landscape) {
                minOf(RING_MAX_SIZE, maxHeight, maxWidth / 2)
            } else {
                minOf(RING_MAX_SIZE, maxWidth)
            }
            val ring: @Composable () -> Unit = {
                TimerRing(
                    progress = state.progress,
                    description = ringDescription,
                    modifier = Modifier.testTag(FocusTestTags.RING),
                    size = ringSize,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = remainingText,
                            style = MaterialTheme.typography.displayMedium,
                            modifier = Modifier.testTag(FocusTestTags.REMAINING),
                        )
                        if (state.status == FocusStatus.PAUSED) {
                            Text(
                                text = stringResource(R.string.focus_status_paused),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                    }
                }
            }
            if (landscape) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ring()
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(scrollState),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    ) {
                        Header()
                        PresetRow(state, onPresetSelected)
                        SessionStatus(state)
                        CompletedMessage(state)
                        Notices(state, onRetryClicked, onInterruptionDismissed)
                        Controls(
                            state, onStartClicked, onPauseClicked, onResumeClicked,
                            onCancelClicked, onDoneClicked,
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(scrollState),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Header()
                    PresetRow(state, onPresetSelected)
                    ring()
                    SessionStatus(state)
                    CompletedMessage(state)
                    Notices(state, onRetryClicked, onInterruptionDismissed)
                    Controls(
                        state, onStartClicked, onPauseClicked, onResumeClicked,
                        onCancelClicked, onDoneClicked,
                    )
                }
            }
        }
    }

    if (state.pendingCancelSessionId != null) {
        // The dialog is its own window, so the resource id mapping set on the activity root does
        // not reach it. Set it again on the dialog surface, an ancestor of both buttons.
        AlertDialog(
            modifier = Modifier.semantics { testTagsAsResourceId = true },
            onDismissRequest = onCancelDismissed,
            title = { Text(stringResource(R.string.focus_cancel_dialog_title)) },
            text = { Text(stringResource(R.string.focus_cancel_dialog_message)) },
            confirmButton = {
                TextButton(
                    onClick = onCancelConfirmed,
                    modifier = Modifier.testTag(FocusTestTags.CONFIRM),
                ) { Text(stringResource(R.string.focus_cancel_dialog_confirm)) }
            },
            dismissButton = {
                TextButton(
                    onClick = onCancelDismissed,
                    modifier = Modifier.testTag(FocusTestTags.DISMISS),
                ) { Text(stringResource(R.string.focus_cancel_dialog_dismiss)) }
            },
        )
    }
}

@Composable
private fun Header() {
    Text(
        text = stringResource(R.string.focus_title),
        style = MaterialTheme.typography.headlineMedium,
        modifier = Modifier.testTag(FocusTestTags.TITLE),
    )
    Text(
        text = stringResource(R.string.focus_choose_length),
        style = MaterialTheme.typography.bodyLarge,
    )
}

@Composable
private fun PresetRow(state: FocusUiState, onPresetSelected: (FocusPreset) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        state.presets.forEach { preset ->
            FilterChip(
                selected = preset == state.selectedPreset,
                onClick = { onPresetSelected(preset) },
                enabled = state.canStart,
                modifier = Modifier.testTag(FocusTestTags.preset(preset)),
                label = { Text(stringResource(R.string.focus_preset_minutes, preset.minutes)) },
            )
        }
    }
}

@Composable
private fun SessionStatus(state: FocusUiState) {
    val text = when (state.status) {
        FocusStatus.RUNNING -> stringResource(R.string.focus_session_running)
        FocusStatus.PAUSED -> stringResource(R.string.focus_status_paused)
        else -> return
    }
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.testTag(FocusTestTags.SESSION_STATUS),
    )
}

@Composable
private fun CompletedMessage(state: FocusUiState) {
    if (state.status == FocusStatus.COMPLETED) {
        Text(
            text = stringResource(R.string.focus_completed_message),
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

/**
 * Everything that is not the timer itself: the loading indicator, the failed-load message with
 * Retry, the message for a failed operation and the notice that a restart ended the session.
 */
@Composable
private fun Notices(
    state: FocusUiState,
    onRetryClicked: () -> Unit,
    onInterruptionDismissed: () -> Unit,
) {
    when (state.status) {
        FocusStatus.LOADING -> Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.testTag(FocusTestTags.LOADING),
        ) {
            CircularProgressIndicator()
            Text(
                text = stringResource(R.string.focus_loading),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        FocusStatus.ERROR -> Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.focus_load_error),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.testTag(FocusTestTags.ERROR),
            )
            Button(
                onClick = onRetryClicked,
                modifier = Modifier.testTag(FocusTestTags.RETRY),
            ) { Text(stringResource(R.string.focus_retry)) }
        }
        else -> Unit
    }
    state.operationError?.let { operation ->
        if (state.status != FocusStatus.ERROR) {
            Text(
                text = stringResource(operation.messageRes()),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag(FocusTestTags.OPERATION_ERROR),
            )
        }
    }
    if (state.interruptedSessionId != null &&
        state.status != FocusStatus.LOADING &&
        state.status != FocusStatus.ERROR
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(R.string.focus_interrupted_message),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.testTag(FocusTestTags.INTERRUPTED_NOTICE),
            )
            TextButton(
                onClick = onInterruptionDismissed,
                modifier = Modifier.testTag(FocusTestTags.INTERRUPTED_DISMISS),
            ) { Text(stringResource(R.string.focus_interrupted_dismiss)) }
        }
    }
}

private fun FocusOperation.messageRes(): Int = when (this) {
    FocusOperation.START -> R.string.focus_error_start
    FocusOperation.PAUSE -> R.string.focus_error_pause
    FocusOperation.RESUME -> R.string.focus_error_resume
    FocusOperation.CANCEL -> R.string.focus_error_cancel
    FocusOperation.COMPLETE -> R.string.focus_error_complete
    FocusOperation.DISMISS_NOTICE -> R.string.focus_error_dismiss_notice
}

@Composable
private fun Controls(
    state: FocusUiState,
    onStartClicked: () -> Unit,
    onPauseClicked: (Long) -> Unit,
    onResumeClicked: (Long) -> Unit,
    onCancelClicked: (Long) -> Unit,
    onDoneClicked: () -> Unit,
) {
    val sessionId = state.sessionId
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.canStart || state.status == FocusStatus.LOADING) {
            // Shown but disabled while loading, so the screen does not jump when the data arrives.
            Button(
                onClick = onStartClicked,
                enabled = state.canStart,
                modifier = Modifier.testTag(FocusTestTags.START),
            ) { Text(stringResource(R.string.focus_start)) }
        }
        if (state.status == FocusStatus.COMPLETED) {
            OutlinedButton(
                onClick = onDoneClicked,
                modifier = Modifier.testTag(FocusTestTags.DONE),
            ) { Text(stringResource(R.string.focus_done)) }
        }
        if (state.canPause && sessionId != null) {
            Button(
                onClick = { onPauseClicked(sessionId) },
                modifier = Modifier.testTag(FocusTestTags.PAUSE),
            ) { Text(stringResource(R.string.focus_pause)) }
        }
        if (state.canResume && sessionId != null) {
            Button(
                onClick = { onResumeClicked(sessionId) },
                modifier = Modifier.testTag(FocusTestTags.RESUME),
            ) { Text(stringResource(R.string.focus_resume)) }
        }
        if (state.canCancel && sessionId != null) {
            OutlinedButton(
                onClick = { onCancelClicked(sessionId) },
                modifier = Modifier.testTag(FocusTestTags.CANCEL),
            ) { Text(stringResource(R.string.focus_cancel)) }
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
        PreviewScreen(FocusUiState(
                status = FocusStatus.RUNNING,
                remainingMillis = 15 * 60_000L,
                sessionId = 1L,
            ))
    }
}

@Preview(showBackground = true)
@Composable
private fun FocusScreenPausedPreview() {
    MaterialTheme {
        PreviewScreen(FocusUiState(
                status = FocusStatus.PAUSED,
                remainingMillis = 10 * 60_000L,
                sessionId = 1L,
            ))
    }
}

@Preview(showBackground = true)
@Composable
private fun FocusScreenLoadingPreview() {
    MaterialTheme { PreviewScreen(FocusUiState(status = FocusStatus.LOADING)) }
}

@Preview(showBackground = true)
@Composable
private fun FocusScreenErrorPreview() {
    MaterialTheme { PreviewScreen(FocusUiState(status = FocusStatus.ERROR)) }
}

@Preview(showBackground = true)
@Composable
private fun FocusScreenInterruptedPreview() {
    MaterialTheme { PreviewScreen(FocusUiState(interruptedSessionId = 3L)) }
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
        onCancelConfirmed = {},
        onCancelDismissed = {},
        onDoneClicked = {},
        onRetryClicked = {},
        onInterruptionDismissed = {},
    )
}
