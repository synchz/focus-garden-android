package org.synchz.focusgarden

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.synchz.focusgarden.feature.focus.FocusOperation
import org.synchz.focusgarden.feature.focus.FocusScreen
import org.synchz.focusgarden.feature.focus.FocusStatus
import org.synchz.focusgarden.feature.focus.FocusUiState
import org.synchz.focusgarden.ui.theme.FocusGardenTheme

/** A window size for the tests. The landscape one is wide and short, so FocusScreen lays out in landscape. */
data class HostSize(val width: Dp, val height: Dp) {
    companion object {
        val Portrait = HostSize(360.dp, 640.dp)
        val Landscape = HostSize(400.dp, 260.dp)

        /**
         * About the content area of the CI phone emulator (1080 x 2400 at 420 dpi) above the bottom
         * navigation bar, in portrait and in landscape.
         */
        val PhonePortrait = HostSize(411.dp, 810.dp)
        val PhoneLandscape = HostSize(914.dp, 307.dp)
    }
}

/** Counts what the screen reports, so tests can assert on it. */
class ScreenEvents {
    var starts = 0
    var pauses = 0
    var resumes = 0
    var cancels = 0
    var confirms = 0
    var dismisses = 0
    var dones = 0
    var celebrationStarts = 0
    val presets = mutableListOf<org.synchz.focusgarden.core.domain.FocusPreset>()
    val tags = mutableListOf<org.synchz.focusgarden.core.domain.FocusTag>()
}

/**
 * Draws [FocusScreen] with the real theme, a chosen font scale and a fixed size.
 *
 * The test activity runs in the emulator's portrait window (411 dp wide on the CI pixel_6), so a
 * plain size modifier would silently shrink a wider host such as [HostSize.PhoneLandscape] to the
 * window width. [DeviceConfigurationOverride.ForcedSize] gives the content exactly the requested
 * size in dp, lowering the density only when the size does not fit the window. Hosts that fit keep
 * the device density, so their dp touch target assertions are unchanged.
 */
@Composable
fun FocusScreenTestHost(
    state: FocusUiState,
    events: ScreenEvents = ScreenEvents(),
    darkTheme: Boolean = false,
    fontScale: Float = 1f,
    size: HostSize = HostSize.Portrait,
    reduceMotion: Boolean = false,
    onHostMeasured: (DpSize) -> Unit = {},
) {
    DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(size.width, size.height))) {
        val base = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale)) {
            FocusGardenTheme(darkTheme = darkTheme) {
                val forced = LocalDensity.current
                Box(
                    Modifier
                        .size(size.width, size.height)
                        .onSizeChanged { onHostMeasured(with(forced) { DpSize(it.width.toDp(), it.height.toDp()) }) },
                ) {
                    FocusScreen(
                        state = state,
                        onPresetSelected = { events.presets += it },
                        onTagSelected = { events.tags += it },
                        onStartClicked = { events.starts++ },
                        onPauseClicked = { events.pauses++ },
                        onResumeClicked = { events.resumes++ },
                        onCancelClicked = { events.cancels++ },
                        onCancelConfirmed = { events.confirms++ },
                        onCancelDismissed = { events.dismisses++ },
                        onDoneClicked = { events.dones++ },
                        onRetryClicked = {},
                        onInterruptionDismissed = {},
                        reduceMotion = reduceMotion,
                        onCelebrationStarted = { events.celebrationStarts++ },
                    )
                }
            }
        }
    }
}

object TestStates {
    private const val MINUTE = 60_000L

    val idle = FocusUiState()
    val loading = FocusUiState(status = FocusStatus.LOADING)

    fun running(remainingMillis: Long = 25 * MINUTE, totalMillis: Long = 25 * MINUTE, id: Long = 1L) =
        FocusUiState(
            status = FocusStatus.RUNNING,
            remainingMillis = remainingMillis,
            totalMillis = totalMillis,
            sessionId = id,
        )

    fun paused(remainingMillis: Long = 12 * MINUTE + 34_000L, id: Long = 1L) =
        running(remainingMillis = remainingMillis, id = id).copy(status = FocusStatus.PAUSED)

    fun completed(completionId: Long) = FocusUiState(
        status = FocusStatus.COMPLETED,
        remainingMillis = 0L,
        totalMillis = 25 * MINUTE,
        completionId = completionId,
    )

    fun confirmingCancel(id: Long = 1L) = running(id = id).copy(pendingCancelSessionId = id)

    fun withOperationError(state: FocusUiState) = state.copy(operationError = FocusOperation.PAUSE)
}
