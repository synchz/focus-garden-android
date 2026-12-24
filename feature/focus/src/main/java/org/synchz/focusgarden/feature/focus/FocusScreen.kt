package org.synchz.focusgarden.feature.focus

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.FocusTag

private const val MILLIS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60L

/** Width of "00:00" in tabular figures, in em. Used to keep the digits inside the ring. */
private const val TIMER_TEXT_WIDTH_EM = 3.0f
private const val MIN_TIMER_FONT_SCALE = 0.6f

/**
 * The pinned status line and actions never take more than this share of the window height. In
 * portrait the ring scrolls with the content above them, so that content keeps 40%.
 */
private const val ACTIONS_MAX_HEIGHT_FRACTION = 0.6f

/**
 * The same cap in landscape. The ring sits beside the column there and stays visible, so the actions
 * may take more of the short height: at 200% font scale a completed session needs the completion
 * line, Start and Done, and a longer (or translated) completion line can wrap onto a second line.
 */
private const val ACTIONS_MAX_HEIGHT_FRACTION_LANDSCAPE = 0.75f

/**
 * Entry point for the Focus feature. Obtains the ViewModels and collects their state.
 *
 * It also owns the platform side of the notification opt-in: whether the system allows this app's
 * notifications (read again on every resume, since the user can change it in system settings) and
 * the Android 13 permission request. A denied or never answered request stores the choice anyway
 * and never fails: completion then stays in the app until notifications are allowed.
 */
@Composable
fun FocusRoute(
    modifier: Modifier = Modifier,
    viewModel: FocusViewModel = hiltViewModel(),
    preferencesViewModel: FocusPreferencesViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val preferences by preferencesViewModel.uiState.collectAsStateWithLifecycle()
    // Reconcile a session that ran out while the app was in the background.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.onForegrounded() }

    val context = LocalContext.current
    var showPreferences by rememberSaveable { mutableStateOf(false) }
    var notificationsAllowed by remember { mutableStateOf(NotificationAccess.allowed(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        notificationsAllowed = NotificationAccess.allowed(context)
    }
    val permissionRequest = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        // Whatever the answer: store the choice and fall back to in-app feedback if not allowed.
        notificationsAllowed = NotificationAccess.allowed(context)
        preferencesViewModel.onCompletionNotificationChanged(true)
    }

    FocusScreen(
        state = state,
        onPresetSelected = viewModel::onPresetSelected,
        onTagSelected = viewModel::onTagSelected,
        onStartClicked = viewModel::onStartClicked,
        onPauseClicked = viewModel::onPauseClicked,
        onResumeClicked = viewModel::onResumeClicked,
        onCancelClicked = viewModel::onCancelClicked,
        onCancelConfirmed = viewModel::onCancelConfirmed,
        onCancelDismissed = viewModel::onCancelDismissed,
        onDoneClicked = viewModel::onCompletionDismissed,
        onRetryClicked = viewModel::onRetryClicked,
        onInterruptionDismissed = viewModel::onInterruptionDismissed,
        reduceMotion = rememberReduceMotion(),
        modifier = modifier,
        hapticsEnabled = preferences.loaded && preferences.hapticsEnabled,
        onPreferencesClicked = { showPreferences = true },
    )

    if (showPreferences) {
        FocusPreferencesSheet(
            state = preferences,
            notificationsAllowed = notificationsAllowed,
            onHapticsChanged = preferencesViewModel::onHapticsChanged,
            onCompletionNotificationChanged = { enable ->
                val action = NotificationOptIn.actionFor(
                    enable = enable,
                    sdkInt = Build.VERSION.SDK_INT,
                    permissionGranted = NotificationAccess.permissionGranted(context),
                )
                when (action) {
                    OptInAction.SAVE -> preferencesViewModel.onCompletionNotificationChanged(enable)
                    OptInAction.REQUEST_PERMISSION_THEN_SAVE -> NotificationAccess.permissionName()
                        ?.let(permissionRequest::launch)
                        ?: preferencesViewModel.onCompletionNotificationChanged(enable)
                }
            },
            onDismiss = { showPreferences = false },
            onOpenNotificationSettings = { NotificationAccess.openSettings(context) },
        )
    }
}

/**
 * Stateless content of the Focus screen.
 *
 * Pause, resume and cancel report the id of the session this state shows, so a tap that arrives
 * after that session ended cannot change a later one. In a wide, short window (landscape) the ring
 * sits on the left and the presets, tags and controls on the right. In both arrangements the status
 * line and the actions (Start, Pause, Resume, Done, Cancel) are pinned at the bottom, below content
 * that scrolls on its own, so the main action is visible without scrolling even at 200% font scale.
 * The presets, tags and controls wrap, so every control stays reachable at large font scales.
 * While a session is running or paused and the ring's digits are not entirely on screen (the ring
 * scrolled below the pinned area at 200% font scale), the pinned status line shows the remaining
 * time as well, so it is visible without scrolling.
 *
 * The tag chips choose an optional label for the next session (General unless another is picked).
 * While a session is active they show its tag and are disabled, like the presets.
 *
 * The only state kept here belongs to animations: the ring position and the id of the last
 * celebrated completion. With [reduceMotion] nothing animates.
 *
 * @param hapticsEnabled Whether a completion this screen watched is confirmed with a haptic.
 * @param onPreferencesClicked Opens the completion preferences. The top bar button is shown only
 * when this is set.
 * @param onCelebrationStarted Called each time the completion animation starts. For tests.
 * @param onHapticPerformed Called each time the completion haptic is performed. For tests.
 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalLayoutApi::class)
@Composable
fun FocusScreen(
    state: FocusUiState,
    onPresetSelected: (FocusPreset) -> Unit,
    onTagSelected: (FocusTag) -> Unit,
    onStartClicked: () -> Unit,
    onPauseClicked: (Long) -> Unit,
    onResumeClicked: (Long) -> Unit,
    onCancelClicked: (Long) -> Unit,
    onCancelConfirmed: () -> Unit,
    onCancelDismissed: () -> Unit,
    onDoneClicked: () -> Unit,
    onRetryClicked: () -> Unit,
    onInterruptionDismissed: () -> Unit,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
    hapticsEnabled: Boolean = false,
    onPreferencesClicked: (() -> Unit)? = null,
    onCelebrationStarted: () -> Unit = {},
    onHapticPerformed: () -> Unit = {},
) {
    // Round up so the display reads 00:00 only when the session is really over.
    val totalSeconds = (state.remainingMillis + MILLIS_PER_SECOND - 1) / MILLIS_PER_SECOND
    val remainingText = stringResource(
        R.string.focus_remaining_time,
        (totalSeconds / SECONDS_PER_MINUTE).toInt(),
        (totalSeconds % SECONDS_PER_MINUTE).toInt(),
    )
    val ringDescription = ringDescription(state)
    val active = state.status == FocusStatus.RUNNING || state.status == FocusStatus.PAUSED
    val live = liveStatusOf(state)
    val scrollState = rememberScrollState()
    val actionsScrollState = rememberScrollState()

    // Are the ring's digits entirely on screen? At 200% font scale in portrait the ring can sit
    // below the visible part of the scrolling content; the pinned status then shows the time too.
    // The pinned copy appears only while the digits are cut off and goes once they are fully in
    // view, so the two states cannot flip back and forth: showing it only shrinks the viewport of
    // a ring that is already cut off, and hiding it only grows the viewport of one that fits.
    var digitsFullyVisible by remember { mutableStateOf(true) }
    val showPinnedCountdown = active && !digitsFullyVisible

    // Did this composition see a session run? A completion that is already there when the screen
    // first appears (restart, recreation) must not be celebrated again.
    var watchedSessionRun by remember { mutableStateOf(false) }
    SideEffect { if (active) watchedSessionRun = true }
    val growth = rememberCelebrationGrowth(
        completionId = state.completionId,
        watchedSessionRun = watchedSessionRun,
        reduceMotion = reduceMotion,
        onStarted = onCelebrationStarted,
    )
    CompletionHaptic(
        completionId = state.completionId,
        watchedSessionRun = watchedSessionRun,
        hapticsEnabled = hapticsEnabled,
        onPerformed = onHapticPerformed,
    )

    Surface(modifier = modifier.fillMaxSize()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(FocusSpacing.lg),
        ) {
            val landscape = maxWidth > maxHeight
            // The ring never needs more room than the window gives it.
            val ringSize = if (landscape) {
                minOf(FocusSpacing.ringMaxSize, maxHeight, maxWidth / 2)
            } else {
                minOf(FocusSpacing.ringMaxSize, maxWidth)
            }
            val ring: @Composable () -> Unit = {
                TimerRing(
                    progress = state.progress,
                    nextProgress = if (state.status == FocusStatus.RUNNING) {
                        RingMotion.progressAfter(state.remainingMillis, state.totalMillis)
                    } else {
                        state.progress
                    },
                    stepMillis = if (state.status == FocusStatus.RUNNING) RingMotion.STEP_MILLIS else 0L,
                    resetKey = state.sessionId ?: state.status,
                    description = ringDescription,
                    reduceMotion = reduceMotion,
                    modifier = Modifier.testTag(FocusTestTags.RING),
                    size = ringSize,
                    completionFill = growth,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val density = LocalDensity.current
                        val style = MaterialTheme.typography.displayMedium
                        // The digits follow the user's font scale as far as they still fit inside the ring.
                        val fitScale = (ringSize - FocusSpacing.ringStroke * 2 - FocusSpacing.sm).value /
                            TIMER_TEXT_WIDTH_EM / style.fontSize.value
                        CompositionLocalProvider(
                            LocalDensity provides Density(
                                density.density,
                                minOf(density.fontScale, fitScale).coerceAtLeast(MIN_TIMER_FONT_SCALE),
                            ),
                        ) {
                            Text(
                                text = remainingText,
                                style = style.copy(fontFeatureSettings = "tnum"),
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .testTag(FocusTestTags.REMAINING)
                                    .onGloballyPositioned { coordinates ->
                                        // boundsInRoot is clipped by the scroll viewport and the
                                        // window; the size is not.
                                        val shown = coordinates.boundsInRoot()
                                        val full = coordinates.size
                                        digitsFullyVisible = shown.width >= full.width - 1f &&
                                            shown.height >= full.height - 1f
                                    },
                            )
                        }
                    }
                }
            }
            // Everything above the actions. It scrolls on its own and takes what the actions leave.
            val extras: @Composable () -> Unit = {
                CelebrationSprout(state, growth)
                Notices(state, live, onRetryClicked, onInterruptionDismissed)
            }
            // The status line and the actions stay pinned below the scrolling content, so the main
            // action is on screen without scrolling at 200% font scale in portrait and landscape.
            // They scroll on their own only in a window too short for them (at most 60% of it in
            // portrait and 75% in landscape).
            val actionsMaxHeight = maxHeight *
                if (landscape) ACTIONS_MAX_HEIGHT_FRACTION_LANDSCAPE else ACTIONS_MAX_HEIGHT_FRACTION
            val actions: @Composable () -> Unit = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = actionsMaxHeight)
                        .verticalScroll(actionsScrollState)
                        .testTag(FocusTestTags.ACTIONS),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(FocusSpacing.md),
                ) {
                    SessionStatus(
                        state = state,
                        live = live,
                        pinnedCountdown = if (showPinnedCountdown) remainingText else null,
                        countdownDescription = ringDescription,
                    )
                    CompletedMessage(state, live)
                    Controls(
                        state, onStartClicked, onPauseClicked, onResumeClicked,
                        onCancelClicked, onDoneClicked,
                    )
                }
            }
            if (landscape) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(FocusSpacing.lg),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ring()
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(FocusSpacing.md, Alignment.CenterVertically),
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .fillMaxWidth()
                                .verticalScroll(scrollState)
                                .testTag(FocusTestTags.CONTENT),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(FocusSpacing.md),
                        ) {
                            Header(onPreferencesClicked)
                            PresetRow(state, onPresetSelected)
                            TagRow(state, onTagSelected)
                            extras()
                        }
                        actions()
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(FocusSpacing.md),
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .fillMaxWidth()
                            .verticalScroll(scrollState)
                            .testTag(FocusTestTags.CONTENT),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(FocusSpacing.md),
                    ) {
                        Header(onPreferencesClicked)
                        PresetRow(state, onPresetSelected)
                        TagRow(state, onTagSelected)
                        ring()
                        extras()
                    }
                    actions()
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
            title = {
                Text(
                    text = stringResource(R.string.focus_cancel_dialog_title),
                    modifier = Modifier.semantics { heading() },
                )
            },
            text = {
                // Scrolls, so the message and both buttons stay usable at large font scales.
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.focus_cancel_dialog_message))
                }
            },
            confirmButton = {
                DestructiveAction(
                    text = stringResource(R.string.focus_cancel_dialog_confirm),
                    onClick = onCancelConfirmed,
                    modifier = Modifier.testTag(FocusTestTags.CONFIRM),
                )
            },
            dismissButton = {
                QuietAction(
                    text = stringResource(R.string.focus_cancel_dialog_dismiss),
                    onClick = onCancelDismissed,
                    modifier = Modifier.testTag(FocusTestTags.DISMISS),
                )
            },
        )
    }
}

/**
 * Words for the ring. While the timer counts down it changes at most once a minute, so a screen
 * reader is not interrupted every second. At completion it says the session is complete.
 */
@Composable
private fun ringDescription(state: FocusUiState): String =
    when (val spoken = spokenRemaining(state.remainingMillis, state.status == FocusStatus.RUNNING)) {
        SpokenRemaining.Done -> stringResource(R.string.focus_ring_done)
        SpokenRemaining.LessThanMinute -> stringResource(R.string.focus_ring_less_than_minute)
        is SpokenRemaining.Minutes -> stringResource(
            R.string.focus_ring_remaining,
            pluralStringResource(R.plurals.focus_spoken_minutes, spoken.minutes, spoken.minutes),
        )
        is SpokenRemaining.Seconds -> stringResource(
            R.string.focus_ring_remaining,
            pluralStringResource(R.plurals.focus_spoken_seconds, spoken.seconds, spoken.seconds),
        )
        is SpokenRemaining.MinutesSeconds -> stringResource(
            R.string.focus_ring_remaining,
            stringResource(
                R.string.focus_spoken_minutes_seconds,
                pluralStringResource(R.plurals.focus_spoken_minutes, spoken.minutes, spoken.minutes),
                pluralStringResource(R.plurals.focus_spoken_seconds, spoken.seconds, spoken.seconds),
            ),
        )
    }

/** Marks the one status line that screen readers announce when it changes. */
private fun Modifier.announced(active: Boolean): Modifier =
    if (active) semantics { liveRegion = LiveRegionMode.Polite } else this

/**
 * The top bar: the title, centred, and the button that opens the completion preferences at the
 * end. The title keeps its own width, so at large font scales it wraps instead of meeting the button.
 */
@Composable
private fun Header(onPreferencesClicked: (() -> Unit)?) {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            text = stringResource(R.string.focus_title),
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .padding(horizontal = FocusSpacing.minTouchTarget)
                .testTag(FocusTestTags.TITLE)
                .semantics { heading() },
        )
        if (onPreferencesClicked != null) {
            IconButton(
                onClick = onPreferencesClicked,
                // Material 3 1.4 draws IconButton in a 40 dp container and adds the 48 dp
                // interactive margin outside its clickable node, so the clickable (and the
                // tagged semantics node) measured 40 dp. Fixing the size at the 48 dp touch
                // target makes the clickable itself 48 dp; the icon stays 24 dp and centred.
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .size(FocusSpacing.minTouchTarget)
                    .testTag(FocusTestTags.PREFERENCES_BUTTON),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_focus_preferences),
                    contentDescription = stringResource(R.string.focus_preferences_open),
                )
            }
        }
    }
    Text(
        text = stringResource(R.string.focus_choose_length),
        style = MaterialTheme.typography.bodyLarge,
        textAlign = TextAlign.Center,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetRow(state: FocusUiState, onPresetSelected: (FocusPreset) -> Unit) {
    // Wraps onto more lines when the font is large, so no chip is cut off or pushed away.
    FlowRow(
        modifier = Modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(FocusSpacing.sm, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(FocusSpacing.sm),
    ) {
        state.presets.forEach { preset ->
            PresetChip(
                label = stringResource(R.string.focus_preset_minutes, preset.minutes),
                spokenLabel = pluralStringResource(R.plurals.focus_spoken_minutes, preset.minutes, preset.minutes),
                selected = preset == state.selectedPreset,
                enabled = state.canStart,
                onClick = { onPresetSelected(preset) },
                modifier = Modifier.testTag(FocusTestTags.preset(preset)),
            )
        }
    }
}

/**
 * The optional tag for the next session: a labelled single choice group of compact chips that
 * wraps like the presets, so it fits at 200% font scale and in the landscape column.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagRow(state: FocusUiState, onTagSelected: (FocusTag) -> Unit) {
    val groupLabel = stringResource(R.string.focus_tag_label)
    Text(
        text = groupLabel,
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
    )
    FlowRow(
        modifier = Modifier
            .selectableGroup()
            .semantics { contentDescription = groupLabel }
            .testTag(FocusTestTags.TAGS),
        horizontalArrangement = Arrangement.spacedBy(FocusSpacing.sm, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(FocusSpacing.sm),
    ) {
        state.tags.forEach { tag ->
            PresetChip(
                label = stringResource(tag.labelRes()),
                spokenLabel = stringResource(tag.labelRes()),
                selected = tag == state.selectedTag,
                enabled = state.canStart,
                onClick = { onTagSelected(tag) },
                modifier = Modifier.testTag(FocusTestTags.tag(tag)),
            )
        }
    }
}

/** The label of [this] tag. Repeated in `:feature:history`, which cannot see this module. */
internal fun FocusTag.labelRes(): Int = when (this) {
    FocusTag.GENERAL -> R.string.focus_tag_general
    FocusTag.DEEP_WORK -> R.string.focus_tag_deep_work
    FocusTag.STUDY -> R.string.focus_tag_study
    FocusTag.READING -> R.string.focus_tag_reading
    FocusTag.CREATIVE -> R.string.focus_tag_creative
}

/**
 * The pinned status line of a running or paused session. With [pinnedCountdown] (the ring's digits
 * are cut off) it also shows the remaining time in mm:ss, beside the status or under it when the
 * line is too narrow. That copy is not a live region, so a screen reader is not interrupted every
 * second; it is read as [countdownDescription], the ring's words, which change at most once a minute.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SessionStatus(
    state: FocusUiState,
    live: LiveStatus,
    pinnedCountdown: String?,
    countdownDescription: String,
) {
    val text = when (state.status) {
        FocusStatus.RUNNING -> stringResource(R.string.focus_session_running)
        FocusStatus.PAUSED -> stringResource(R.string.focus_status_paused)
        else -> return
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(FocusSpacing.md, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(FocusSpacing.xs),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier
                .announced(live == LiveStatus.SESSION)
                .testTag(FocusTestTags.SESSION_STATUS),
        )
        if (pinnedCountdown != null) {
            Text(
                text = pinnedCountdown,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .semantics { contentDescription = countdownDescription }
                    .testTag(FocusTestTags.PINNED_REMAINING),
            )
        }
    }
}

/** The sprout of a completed session. It sits with the scrolling content, under the ring in portrait. */
@Composable
private fun CelebrationSprout(state: FocusUiState, growth: () -> Float) {
    if (state.status != FocusStatus.COMPLETED) return
    Sprout(
        growth = growth,
        stemColor = MaterialTheme.colorScheme.secondary,
        leafColor = MaterialTheme.colorScheme.primary,
        modifier = Modifier.testTag(FocusTestTags.CELEBRATION),
    )
}

/** The completion line, pinned with the actions like the running and paused status. */
@Composable
private fun CompletedMessage(state: FocusUiState, live: LiveStatus) {
    if (state.status != FocusStatus.COMPLETED) return
    Text(
        text = stringResource(R.string.focus_completed_message),
        style = MaterialTheme.typography.titleMedium,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .announced(live == LiveStatus.COMPLETED)
            .testTag(FocusTestTags.COMPLETED_MESSAGE),
    )
}

/**
 * Everything that is not the timer itself: the loading indicator, the failed-load message with
 * Retry, the message for a failed operation and the notice that a restart ended the session.
 */
@Composable
private fun Notices(
    state: FocusUiState,
    live: LiveStatus,
    onRetryClicked: () -> Unit,
    onInterruptionDismissed: () -> Unit,
) {
    when (state.status) {
        FocusStatus.LOADING -> Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(FocusSpacing.sm),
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
            verticalArrangement = Arrangement.spacedBy(FocusSpacing.sm),
        ) {
            Text(
                text = stringResource(R.string.focus_load_error),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .announced(live == LiveStatus.LOAD_ERROR)
                    .testTag(FocusTestTags.ERROR),
            )
            PrimaryAction(
                text = stringResource(R.string.focus_retry),
                onClick = onRetryClicked,
                modifier = Modifier.testTag(FocusTestTags.RETRY),
            )
        }
        else -> Unit
    }
    state.operationError?.let { operation ->
        if (state.status != FocusStatus.ERROR) {
            Text(
                text = stringResource(operation.messageRes()),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .announced(live == LiveStatus.OPERATION_ERROR)
                    .testTag(FocusTestTags.OPERATION_ERROR),
            )
        }
    }
    if (state.interruptedSessionId != null &&
        state.status != FocusStatus.LOADING &&
        state.status != FocusStatus.ERROR
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(FocusSpacing.xs),
        ) {
            Text(
                text = stringResource(R.string.focus_interrupted_message),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .announced(live == LiveStatus.INTERRUPTED)
                    .testTag(FocusTestTags.INTERRUPTED_NOTICE),
            )
            QuietAction(
                text = stringResource(R.string.focus_interrupted_dismiss),
                onClick = onInterruptionDismissed,
                modifier = Modifier.testTag(FocusTestTags.INTERRUPTED_DISMISS),
            )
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

/** The main action first (filled), then secondary actions (outlined). They wrap when space is short. */
@OptIn(ExperimentalLayoutApi::class)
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
    FlowRow(
        modifier = Modifier.testTag(FocusTestTags.CONTROLS),
        horizontalArrangement = Arrangement.spacedBy(FocusSpacing.md, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(FocusSpacing.sm),
    ) {
        if (state.canStart || state.status == FocusStatus.LOADING) {
            // Shown but disabled while loading, so the screen does not jump when the data arrives.
            PrimaryAction(
                text = stringResource(R.string.focus_start),
                onClick = onStartClicked,
                enabled = state.canStart,
                modifier = Modifier.testTag(FocusTestTags.START),
            )
        }
        if (state.canPause && sessionId != null) {
            PrimaryAction(
                text = stringResource(R.string.focus_pause),
                onClick = { onPauseClicked(sessionId) },
                modifier = Modifier.testTag(FocusTestTags.PAUSE),
            )
        }
        if (state.canResume && sessionId != null) {
            PrimaryAction(
                text = stringResource(R.string.focus_resume),
                onClick = { onResumeClicked(sessionId) },
                modifier = Modifier.testTag(FocusTestTags.RESUME),
            )
        }
        if (state.status == FocusStatus.COMPLETED) {
            SecondaryAction(
                text = stringResource(R.string.focus_done),
                onClick = onDoneClicked,
                modifier = Modifier.testTag(FocusTestTags.DONE),
            )
        }
        if (state.canCancel && sessionId != null) {
            SecondaryAction(
                text = stringResource(R.string.focus_cancel),
                onClick = { onCancelClicked(sessionId) },
                modifier = Modifier.testTag(FocusTestTags.CANCEL),
            )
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
        onTagSelected = {},
        onStartClicked = {},
        onPauseClicked = {},
        onResumeClicked = {},
        onCancelClicked = {},
        onCancelConfirmed = {},
        onCancelDismissed = {},
        onDoneClicked = {},
        onRetryClicked = {},
        onInterruptionDismissed = {},
        reduceMotion = false,
    )
}
