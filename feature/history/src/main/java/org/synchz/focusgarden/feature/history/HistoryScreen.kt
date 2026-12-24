package org.synchz.focusgarden.feature.history

import android.widget.Toast
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.max
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.LocalTime
import org.synchz.focusgarden.core.domain.DailyFocusBucket
import org.synchz.focusgarden.core.domain.FocusStreaks
import org.synchz.focusgarden.core.domain.FocusTag
import org.synchz.focusgarden.core.domain.HistoryDateWindow
import org.synchz.focusgarden.core.domain.HistoryFilter
import org.synchz.focusgarden.core.domain.HistoryRules

/** Duration of a bar height change. Nothing moves with reduced motion. */
private const val BAR_ANIMATION_MILLIS = 400

/** From this font scale on, day names under the bars are one letter, so seven still fit. */
private const val NARROW_DAY_NAME_FONT_SCALE = 1.5f

/**
 * Entry point for the History feature. Obtains the ViewModel and collects its state.
 *
 * @param onStartFocusing Called by the Start focusing button of the empty history. `:app` decides
 * where it leads, because this feature does not know the Focus feature.
 */
@Composable
fun HistoryRoute(
    onStartFocusing: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HistoryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // Complete a session that ran out while the app was in the background, so it is listed.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.onForegrounded() }
    // The day may have changed while the app was away: read today's date again.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onCalendarMayHaveChanged() }
    // Midnight, a set clock or a new zone while the screen is shown.
    CalendarChangeEffect(viewModel::onCalendarMayHaveChanged)
    val context = LocalContext.current
    HistoryScreen(
        state = state,
        onStartFocusing = onStartFocusing,
        onRetry = viewModel::retry,
        onWindowSelected = viewModel::onWindowSelected,
        onTagFilterSelected = viewModel::onTagFilterSelected,
        onClearFilters = viewModel::onFiltersCleared,
        onShare = {
            // Built from the committed state at the moment of the tap. Null while not loaded.
            val summary = viewModel.summary()
            if (summary != null && !ShareSummary.share(context, summary)) {
                Toast.makeText(context, R.string.history_share_unavailable, Toast.LENGTH_LONG).show()
            }
        },
        reduceMotion = rememberReduceMotion(),
        modifier = modifier,
    )
}

/**
 * Stateless, read-only content of the History screen: a loading indicator, a failed-load message
 * with Retry, or the loaded history: lifetime totals, the seven day chart and the completed
 * sessions (or, before the first one, zero totals, seven zero bars and a Start focusing button).
 *
 * A loaded history with sessions also shows the daily streaks, the date window and tag filters of
 * the session list, and a Share summary button that hands a plain-text summary to the system share
 * sheet. Totals, streaks and the chart are never filtered.
 *
 * Everything scrolls, text wraps and chips wrap, so the screen holds at large font scales. With
 * [reduceMotion] bar heights change without animation.
 */
@Composable
fun HistoryScreen(
    state: HistoryUiState,
    onStartFocusing: () -> Unit,
    onRetry: () -> Unit,
    onWindowSelected: (HistoryDateWindow) -> Unit,
    onTagFilterSelected: (FocusTag?) -> Unit,
    onClearFilters: () -> Unit,
    onShare: () -> Unit,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            when (state) {
                HistoryUiState.Loading -> CenteredColumn { Loading() }
                is HistoryUiState.Failed -> CenteredColumn { Failed(state, onRetry) }
                is HistoryUiState.Ready -> Loaded(
                    state = state,
                    onStartFocusing = onStartFocusing,
                    actions = FilterActions(onWindowSelected, onTagFilterSelected, onClearFilters),
                    onShare = onShare,
                    reduceMotion = reduceMotion,
                )
            }
        }
    }
}

@Composable
private fun CenteredColumn(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(HistorySpacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(HistorySpacing.md, Alignment.CenterVertically),
    ) {
        Title()
        content()
    }
}

@Composable
private fun Title(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.history_title),
        style = MaterialTheme.typography.headlineMedium,
        modifier = modifier
            .testTag(HistoryTestTags.TITLE)
            .semantics { heading() },
    )
}

@Composable
private fun Loading() {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(HistorySpacing.sm),
        modifier = Modifier.testTag(HistoryTestTags.LOADING),
    ) {
        CircularProgressIndicator()
        Text(
            text = stringResource(R.string.history_loading),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Failed(state: HistoryUiState.Failed, onRetry: () -> Unit) {
    Text(
        text = stringResource(R.string.history_load_error),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyLarge,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag(HistoryTestTags.ERROR),
    )
    if (state.canRetry) {
        Button(
            onClick = onRetry,
            modifier = Modifier
                .heightIn(min = HistorySpacing.minTouchTarget)
                .testTag(HistoryTestTags.RETRY),
        ) {
            Text(stringResource(R.string.history_retry))
        }
    }
}

/** The filter events, grouped so the list builder stays readable. */
private class FilterActions(
    val onWindowSelected: (HistoryDateWindow) -> Unit,
    val onTagFilterSelected: (FocusTag?) -> Unit,
    val onClearFilters: () -> Unit,
)

@Composable
private fun Loaded(
    state: HistoryUiState.Ready,
    onStartFocusing: () -> Unit,
    actions: FilterActions,
    onShare: () -> Unit,
    reduceMotion: Boolean,
) {
    val locale = LocalConfiguration.current.locales[0]
    val formats = remember(locale) { HistoryFormats(locale) }
    val itemModifier = Modifier
        .widthIn(max = HistorySpacing.contentMaxWidth)
        .fillMaxWidth()
    LazyColumn(
        contentPadding = PaddingValues(HistorySpacing.lg),
        verticalArrangement = Arrangement.spacedBy(HistorySpacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxSize()
            .testTag(HistoryTestTags.LIST),
    ) {
        item(key = "title") { Title(itemModifier) }
        if (state.unreadableCompletedCount > 0) {
            item(key = "unreadable") {
                Notice(
                    text = pluralStringResource(
                        R.plurals.history_unreadable_notice,
                        state.unreadableCompletedCount,
                        state.unreadableCompletedCount,
                    ),
                    tag = HistoryTestTags.UNREADABLE_NOTICE,
                    modifier = itemModifier,
                )
            }
        }
        if (state is HistoryUiState.Ready.Populated && state.unknownDateCount > 0) {
            item(key = "unknown-date") {
                Notice(
                    text = pluralStringResource(
                        R.plurals.history_unknown_date_notice,
                        state.unknownDateCount,
                        state.unknownDateCount,
                    ),
                    tag = HistoryTestTags.UNKNOWN_DATE_NOTICE,
                    modifier = itemModifier,
                )
            }
        }
        item(key = "lifetime") { LifetimeTotals(state, formats, itemModifier) }
        if (state is HistoryUiState.Ready.Populated) {
            item(key = "streaks") { Streaks(state.streaks, itemModifier) }
        }
        item(key = "chart") { WeekChart(state.days, state.today, formats, reduceMotion, itemModifier) }
        when (state) {
            is HistoryUiState.Ready.Empty -> item(key = "empty") { Empty(onStartFocusing, itemModifier) }
            is HistoryUiState.Ready.Populated -> {
                item(key = "share") {
                    Box(modifier = itemModifier, contentAlignment = Alignment.CenterStart) {
                        OutlinedButton(
                            onClick = onShare,
                            modifier = Modifier
                                .heightIn(min = HistorySpacing.minTouchTarget)
                                .testTag(HistoryTestTags.SHARE),
                        ) { Text(stringResource(R.string.history_share)) }
                    }
                }
                item(key = "sessions-heading") {
                    Text(
                        text = stringResource(R.string.history_sessions_heading),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = itemModifier
                            .semantics { heading() }
                            .testTag(HistoryTestTags.SESSIONS_HEADING),
                    )
                }
                item(key = "filters") { Filters(state.filter, actions, itemModifier) }
                item(key = "filter-summary") {
                    Text(
                        text = stringResource(
                            R.string.history_filter_summary,
                            pluralStringResource(R.plurals.history_session_count, state.sessions.size, state.sessions.size),
                            durationText(state.matchingFocusedMillis),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = itemModifier
                            .semantics { liveRegion = LiveRegionMode.Polite }
                            .testTag(HistoryTestTags.FILTER_SUMMARY),
                    )
                }
                if (state.nothingMatches) {
                    item(key = "no-match") { NoMatch(actions.onClearFilters, itemModifier) }
                }
                items(state.sessions, key = { it.sessionId }) { row ->
                    SessionRow(row, formats, itemModifier)
                }
            }
        }
    }
}

/** A data quality notice. Nothing is invented for what it describes. */
@Composable
private fun Notice(text: String, tag: String, modifier: Modifier) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
        // One node: tests read the text from the tagged card and TalkBack reads the notice as one item.
        modifier = modifier
            .semantics(mergeDescendants = true) {}
            .testTag(tag),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(HistorySpacing.md),
        )
    }
}

@Composable
private fun LifetimeTotals(state: HistoryUiState.Ready, formats: HistoryFormats, modifier: Modifier) {
    Card(modifier = modifier) {
        Column(
            modifier = Modifier.padding(HistorySpacing.md),
            verticalArrangement = Arrangement.spacedBy(HistorySpacing.sm),
        ) {
            Text(
                text = stringResource(R.string.history_lifetime_heading),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(HistorySpacing.md)) {
                Stat(
                    label = stringResource(R.string.history_lifetime_sessions_label),
                    value = formats.count(state.lifetimeCompletedCount),
                    spokenValue = pluralStringResource(
                        R.plurals.history_session_count,
                        state.lifetimeCompletedCount,
                        state.lifetimeCompletedCount,
                    ),
                    valueTag = HistoryTestTags.LIFETIME_COUNT,
                    modifier = Modifier.weight(1f),
                )
                Stat(
                    label = stringResource(R.string.history_lifetime_focus_label),
                    value = durationText(state.lifetimeFocusedMillis),
                    spokenValue = spokenDuration(state.lifetimeFocusedMillis),
                    valueTag = HistoryTestTags.LIFETIME_DURATION,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, spokenValue: String, valueTag: String, modifier: Modifier) {
    // Not merged, so the value keeps its own test tag (and uiautomator resource id). The label is
    // read first, then the value as words: "Sessions completed", "3 sessions".
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier
                .semantics { contentDescription = spokenValue }
                .testTag(valueTag),
        )
    }
}

@Composable
private fun Streaks(streaks: FocusStreaks, modifier: Modifier) {
    Card(modifier = modifier.testTag(HistoryTestTags.STREAKS)) {
        Column(
            modifier = Modifier.padding(HistorySpacing.md),
            verticalArrangement = Arrangement.spacedBy(HistorySpacing.sm),
        ) {
            Text(
                text = stringResource(R.string.history_streaks_heading),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(HistorySpacing.md)) {
                val current = pluralStringResource(R.plurals.history_streak_days, streaks.currentDays, streaks.currentDays)
                val best = pluralStringResource(R.plurals.history_streak_days, streaks.bestDays, streaks.bestDays)
                Stat(
                    label = stringResource(R.string.history_streak_current_label),
                    value = current,
                    spokenValue = current,
                    valueTag = HistoryTestTags.STREAK_CURRENT,
                    modifier = Modifier.weight(1f),
                )
                Stat(
                    label = stringResource(R.string.history_streak_best_label),
                    value = best,
                    spokenValue = best,
                    valueTag = HistoryTestTags.STREAK_BEST,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = stringResource(
                    when {
                        streaks.activeToday -> R.string.history_streak_done_today
                        streaks.currentDays > 0 -> R.string.history_streak_keep_going
                        else -> R.string.history_streak_none
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The date window and tag of the session list: two labelled single choice groups that wrap. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Filters(filter: HistoryFilter, actions: FilterActions, modifier: Modifier) {
    Column(
        modifier = modifier.testTag(HistoryTestTags.FILTERS),
        verticalArrangement = Arrangement.spacedBy(HistorySpacing.sm),
    ) {
        val windowLabel = stringResource(R.string.history_filter_window_label)
        Text(text = windowLabel, style = MaterialTheme.typography.labelLarge)
        FlowRow(
            modifier = Modifier
                .selectableGroup()
                .semantics { contentDescription = windowLabel },
            horizontalArrangement = Arrangement.spacedBy(HistorySpacing.sm),
            verticalArrangement = Arrangement.spacedBy(HistorySpacing.sm),
        ) {
            HistoryDateWindow.entries.forEach { window ->
                FilterOption(
                    label = stringResource(window.shortLabelRes()),
                    spokenLabel = stringResource(window.spokenLabelRes()),
                    selected = filter.window == window,
                    onClick = { actions.onWindowSelected(window) },
                    modifier = Modifier.testTag(HistoryTestTags.window(window)),
                )
            }
        }
        val tagLabel = stringResource(R.string.history_filter_tag_label)
        Text(text = tagLabel, style = MaterialTheme.typography.labelLarge)
        FlowRow(
            modifier = Modifier
                .selectableGroup()
                .semantics { contentDescription = tagLabel },
            horizontalArrangement = Arrangement.spacedBy(HistorySpacing.sm),
            verticalArrangement = Arrangement.spacedBy(HistorySpacing.sm),
        ) {
            (listOf<FocusTag?>(null) + FocusTag.entries).forEach { tag ->
                val label = stringResource(tag?.labelRes() ?: R.string.history_filter_tag_all)
                FilterOption(
                    label = label,
                    spokenLabel = label,
                    selected = filter.tag == tag,
                    onClick = { actions.onTagFilterSelected(tag) },
                    modifier = Modifier.testTag(HistoryTestTags.tagFilter(tag)),
                )
            }
        }
    }
}

/**
 * One filter choice: a radio button with a state description, at least 48dp. Selection is shown
 * by a check mark, a filled background, a thicker border and a bold label, not by color alone.
 */
@Composable
private fun FilterOption(
    label: String,
    spokenLabel: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = MaterialTheme.shapes.large
    val container = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    val content = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
    val stateText = stringResource(
        if (selected) R.string.history_filter_selected else R.string.history_filter_not_selected,
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .defaultMinSize(minWidth = HistorySpacing.minTouchTarget, minHeight = HistorySpacing.minTouchTarget)
            .clip(shape)
            .background(container, shape)
            .border(
                width = if (selected) HistorySpacing.xs / 2 else HistorySpacing.xs / 4,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                shape = shape,
            )
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics {
                contentDescription = spokenLabel
                stateDescription = stateText
            }
            .padding(horizontal = HistorySpacing.md, vertical = HistorySpacing.sm),
    ) {
        Text(
            text = if (selected) "\u2713 $label" else label,
            color = content,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            // The chip's content description says the same in words, without the check mark.
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

private fun HistoryDateWindow.shortLabelRes(): Int = when (this) {
    HistoryDateWindow.LAST_7_DAYS -> R.string.history_filter_window_7d
    HistoryDateWindow.LAST_30_DAYS -> R.string.history_filter_window_30d
    HistoryDateWindow.ALL -> R.string.history_filter_window_all
}

private fun HistoryDateWindow.spokenLabelRes(): Int = when (this) {
    HistoryDateWindow.LAST_7_DAYS -> R.string.history_filter_window_7d_spoken
    HistoryDateWindow.LAST_30_DAYS -> R.string.history_filter_window_30d_spoken
    HistoryDateWindow.ALL -> R.string.history_filter_window_all_spoken
}

@Composable
private fun NoMatch(onClearFilters: () -> Unit, modifier: Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(HistorySpacing.sm),
        // Merged so the message is one node (read as one unit, and the text of NO_MATCH). The
        // clear button is clickable, so it stays its own node.
        modifier = modifier
            .semantics(mergeDescendants = true) {}
            .testTag(HistoryTestTags.NO_MATCH),
    ) {
        Text(
            text = stringResource(R.string.history_no_match),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        OutlinedButton(
            onClick = onClearFilters,
            modifier = Modifier
                .heightIn(min = HistorySpacing.minTouchTarget)
                .testTag(HistoryTestTags.CLEAR_FILTERS),
        ) { Text(stringResource(R.string.history_clear_filters)) }
    }
}

@Composable
private fun WeekChart(
    days: List<DailyFocusBucket>,
    today: LocalDate,
    formats: HistoryFormats,
    reduceMotion: Boolean,
    modifier: Modifier,
) {
    val fractions = remember(days) { HistoryDurations.barFractions(days.map { it.focusedMillis }) }
    val narrowNames = LocalDensity.current.fontScale >= NARROW_DAY_NAME_FONT_SCALE
    val weekMillis = days.sumOf { it.focusedMillis }
    val weekCount = days.sumOf { it.completedCount }
    Card(modifier = modifier) {
        Column(
            modifier = Modifier.padding(HistorySpacing.md),
            verticalArrangement = Arrangement.spacedBy(HistorySpacing.sm),
        ) {
            Text(
                text = stringResource(R.string.history_chart_heading),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            val weekSessions = pluralStringResource(R.plurals.history_session_count, weekCount, weekCount)
            // Shown with "h" and "min", spoken with whole words.
            val spokenSummary = stringResource(R.string.history_chart_summary, spokenDuration(weekMillis), weekSessions)
            Text(
                text = stringResource(R.string.history_chart_summary, durationText(weekMillis), weekSessions),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .semantics { contentDescription = spokenSummary }
                    .testTag(HistoryTestTags.CHART_SUMMARY),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(HistorySpacing.xs),
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(HistoryTestTags.CHART),
            ) {
                days.forEachIndexed { index, day ->
                    DayBar(
                        day = day,
                        fraction = fractions[index],
                        isToday = day.date == today,
                        dayName = formats.dayName(day.date, narrowNames),
                        spokenDate = formats.spokenDate(day.date),
                        reduceMotion = reduceMotion,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun DayBar(
    day: DailyFocusBucket,
    fraction: Float,
    isToday: Boolean,
    dayName: String,
    spokenDate: String,
    reduceMotion: Boolean,
    modifier: Modifier,
) {
    val spokenFocus = spokenDuration(day.focusedMillis)
    val spokenCount = pluralStringResource(R.plurals.history_session_count, day.completedCount, day.completedCount)
    val description = if (isToday) {
        stringResource(R.string.history_bar_description_today, spokenDate, spokenFocus, spokenCount)
    } else {
        stringResource(R.string.history_bar_description, spokenDate, spokenFocus, spokenCount)
    }
    val target: Dp = if (fraction > 0f) {
        max(HistorySpacing.minBarHeight, HistorySpacing.chartHeight * fraction)
    } else {
        HistorySpacing.zeroBarHeight
    }
    // Read in the layout phase (see animatedHeight), so the 400 ms animation re-lays out the bar
    // each frame without recomposing DayBar.
    val height = animateDpAsState(
        targetValue = target,
        animationSpec = if (reduceMotion) snap() else tween(BAR_ANIMATION_MILLIS),
        label = "bar-height",
    )
    val barColor = when {
        fraction <= 0f -> MaterialTheme.colorScheme.outlineVariant
        isToday -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.secondary
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(HistorySpacing.xs),
        // One spoken sentence per day instead of a shape and a letter.
        modifier = modifier.clearAndSetSemantics {
            contentDescription = description
            testTag = HistoryTestTags.bar(day.date)
            this[HistorySemanticsKeys.BarFraction] = fraction
        },
    ) {
        Box(
            contentAlignment = Alignment.BottomCenter,
            modifier = Modifier
                .fillMaxWidth()
                .height(HistorySpacing.chartHeight),
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = HistorySpacing.barMaxWidth)
                    .fillMaxWidth()
                    .animatedHeight { height.value }
                    .clip(RoundedCornerShape(topStart = HistorySpacing.xs, topEnd = HistorySpacing.xs))
                    .background(barColor)
                    .testTag(HistoryTestTags.barFill(day.date)),
            )
        }
        Text(
            text = dayName,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
            color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Empty(onStartFocusing: () -> Unit, modifier: Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(HistorySpacing.md),
        modifier = modifier.testTag(HistoryTestTags.EMPTY),
    ) {
        Text(
            text = stringResource(R.string.history_empty_title),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.history_empty_message),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        Button(
            onClick = onStartFocusing,
            modifier = Modifier
                .heightIn(min = HistorySpacing.minTouchTarget)
                .testTag(HistoryTestTags.START_FOCUSING),
        ) {
            Text(stringResource(R.string.history_start_focusing))
        }
    }
}

/** One completed session. A plain card: there is nothing to tap, edit or delete. */
@Composable
private fun SessionRow(row: HistorySessionRow, formats: HistoryFormats, modifier: Modifier) {
    Card(
        modifier = modifier
            .semantics(mergeDescendants = true) {}
            .testTag(HistoryTestTags.session(row.sessionId)),
    ) {
        Column(
            modifier = Modifier.padding(HistorySpacing.md),
            verticalArrangement = Arrangement.spacedBy(HistorySpacing.xs),
        ) {
            // The card merges its children, and TalkBack prefers descriptions over text, so the
            // date also carries one: otherwise only the spoken duration below would be read.
            val recorded = recordedText(row.recordedDate, row.recordedTime, formats)
            Text(
                text = recorded,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { contentDescription = recorded },
            )
            val spokenFocus = stringResource(R.string.history_session_duration, spokenDuration(row.focusedMillis))
            Text(
                text = stringResource(R.string.history_session_duration, durationText(row.focusedMillis)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { contentDescription = spokenFocus },
            )
            Text(
                text = stringResource(R.string.history_session_tag, stringResource(row.tag.labelRes())),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun recordedText(date: LocalDate?, time: LocalTime?, formats: HistoryFormats): String = when {
    date == null -> stringResource(R.string.history_unknown_date)
    time == null -> formats.rowDate(date)
    else -> stringResource(R.string.history_session_date_time, formats.rowDate(date), formats.rowTime(time))
}

@Composable
private fun durationText(millis: Long): String {
    val (hours, minutes) = HistoryDurations.split(millis)
    return when {
        hours == 0L -> stringResource(R.string.history_duration_minutes, minutes.toInt())
        else -> stringResource(R.string.history_duration_hours_minutes, hours.toInt(), minutes.toInt())
    }
}

@Composable
private fun spokenDuration(millis: Long): String {
    val (hours, minutes) = HistoryDurations.split(millis)
    val spokenMinutes = pluralStringResource(R.plurals.history_spoken_minutes, minutes.toInt(), minutes.toInt())
    if (hours == 0L) return spokenMinutes
    val spokenHours = pluralStringResource(R.plurals.history_spoken_hours, hours.toInt(), hours.toInt())
    return if (minutes == 0L) {
        spokenHours
    } else {
        stringResource(R.string.history_spoken_hours_minutes, spokenHours, spokenMinutes)
    }
}

@Preview(name = "History, populated")
@Composable
private fun PopulatedPreview() {
    val today = LocalDate.of(2026, 12, 21)
    val days = HistoryRules.windowEndingAt(today).mapIndexed { index, date ->
        DailyFocusBucket(date, completedCount = index % 3, focusedMillis = (index % 3) * 25 * 60_000L)
    }
    MaterialTheme {
        HistoryScreen(
            state = HistoryUiState.Ready.Populated(
                today = today,
                days = days,
                sessions = listOf(
                    HistorySessionRow(2, 25 * 60_000L, today, LocalTime.of(9, 30), FocusTag.STUDY),
                    HistorySessionRow(1, 50 * 60_000L, null, null),
                ),
                lifetimeCompletedCount = 2,
                lifetimeFocusedMillis = 75 * 60_000L,
                unknownDateCount = 1,
                streaks = FocusStreaks(currentDays = 1, bestDays = 4, activeToday = true),
            ),
            onStartFocusing = {},
            onRetry = {},
            onWindowSelected = {},
            onTagFilterSelected = {},
            onClearFilters = {},
            onShare = {},
            reduceMotion = true,
        )
    }
}

@Preview(name = "History, empty")
@Composable
private fun EmptyPreview() {
    val today = LocalDate.of(2026, 12, 21)
    MaterialTheme {
        HistoryScreen(
            state = HistoryUiState.Ready.Empty(
                today = today,
                days = HistoryRules.windowEndingAt(today).map { DailyFocusBucket(it, 0, 0L) },
            ),
            onStartFocusing = {},
            onRetry = {},
            onWindowSelected = {},
            onTagFilterSelected = {},
            onClearFilters = {},
            onShare = {},
            reduceMotion = true,
        )
    }
}

/**
 * A fixed height that is read only when the bar is laid out, so an animated height does not
 * recompose the composable that owns it. Clamped to the incoming constraints.
 */
private fun Modifier.animatedHeight(height: () -> Dp): Modifier = layout { measurable, constraints ->
    val px = height().roundToPx().coerceIn(constraints.minHeight, constraints.maxHeight)
    val placeable = measurable.measure(constraints.copy(minHeight = px, maxHeight = px))
    layout(placeable.width, px) { placeable.place(0, 0) }
}
