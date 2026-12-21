package org.synchz.focusgarden.feature.garden

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.platform.LocalConfiguration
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.synchz.focusgarden.core.domain.CompletedSession
import org.synchz.focusgarden.core.domain.FocusPreset
import org.synchz.focusgarden.core.domain.GardenPlant
import org.synchz.focusgarden.core.domain.GardenRules
import org.synchz.focusgarden.core.domain.PlantStage

private const val MILLIS_PER_MINUTE = 60_000L

/** Largest sway of a plant either side of upright, in degrees. Small on purpose. */
private const val SWAY_DEGREES = 2.5f
private const val SWAY_BASE_MILLIS = 2_800
private const val SWAY_STEP_MILLIS = 300
private const val SWAY_PHASE_MILLIS = 450

/**
 * Entry point for the Garden feature. Obtains the ViewModel and collects its state.
 *
 * @param onStartFocusing Called by the Start focusing button of the empty garden. `:app` decides
 * where it leads, because this feature does not know the Focus feature.
 */
@Composable
fun GardenRoute(
    onStartFocusing: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: GardenViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // Complete a session that ran out while the app was in the background, so its plant shows.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.onForegrounded() }
    GardenScreen(
        state = state,
        onStartFocusing = onStartFocusing,
        onRetry = viewModel::retry,
        reduceMotion = rememberReduceMotion(),
        modifier = modifier,
    )
}

/**
 * Stateless content of the Garden screen: a loading indicator, a failed-load message with Retry,
 * the empty seed bed with a Start focusing button, or the grid of plants with its header.
 *
 * Everything scrolls and text wraps, so the screen holds at large font scales. With [reduceMotion]
 * nothing moves; otherwise plants sway slightly, each at its own fixed pace.
 */
@Composable
fun GardenScreen(
    state: GardenUiState,
    onStartFocusing: () -> Unit,
    onRetry: () -> Unit,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            when (state) {
                GardenUiState.Loading -> CenteredColumn { Loading() }
                is GardenUiState.Failed -> CenteredColumn { Failed(state, onRetry) }
                is GardenUiState.Ready.Empty -> CenteredColumn { Empty(state, onStartFocusing) }
                is GardenUiState.Ready.Populated -> Populated(state, reduceMotion)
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
            .padding(GardenSpacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(GardenSpacing.md, Alignment.CenterVertically),
    ) {
        Title()
        content()
    }
}

@Composable
private fun Title() {
    Text(
        text = stringResource(R.string.garden_title),
        style = MaterialTheme.typography.headlineMedium,
        modifier = Modifier
            .testTag(GardenTestTags.TITLE)
            .semantics { heading() },
    )
}

@Composable
private fun Loading() {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(GardenSpacing.sm),
        modifier = Modifier.testTag(GardenTestTags.LOADING),
    ) {
        CircularProgressIndicator()
        Text(
            text = stringResource(R.string.garden_loading),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Failed(state: GardenUiState.Failed, onRetry: () -> Unit) {
    Text(
        text = stringResource(R.string.garden_load_error),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyLarge,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag(GardenTestTags.ERROR),
    )
    if (state.canRetry) {
        Button(
            onClick = onRetry,
            modifier = Modifier
                .heightIn(min = GardenSpacing.minTouchTarget)
                .testTag(GardenTestTags.RETRY),
        ) {
            Text(stringResource(R.string.garden_retry))
        }
    }
}

@Composable
private fun Empty(state: GardenUiState.Ready.Empty, onStartFocusing: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(GardenSpacing.md),
        modifier = Modifier.testTag(GardenTestTags.EMPTY),
    ) {
        val illustration = stringResource(R.string.garden_empty_illustration)
        SeedBedArt(
            palette = PlantPalette.fromTheme(),
            modifier = Modifier
                .widthIn(max = GardenSpacing.seedBedMaxWidth)
                .fillMaxWidth()
                .height(GardenSpacing.seedBedHeight)
                .semantics { contentDescription = illustration }
                .testTag(GardenTestTags.EMPTY_ILLUSTRATION),
        )
        Text(
            text = stringResource(R.string.garden_empty_title),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.garden_empty_message),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        UnreadableNotice(state.unreadableCompletedCount)
        Button(
            onClick = onStartFocusing,
            modifier = Modifier
                .heightIn(min = GardenSpacing.minTouchTarget)
                .testTag(GardenTestTags.START_FOCUSING),
        ) {
            Text(stringResource(R.string.garden_start_focusing))
        }
    }
}

@Composable
private fun Populated(state: GardenUiState.Ready.Populated, reduceMotion: Boolean) {
    val palette = PlantPalette.fromTheme()
    val locale = LocalConfiguration.current.locales[0]
    val dateFormat = remember(locale) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    }
    LazyVerticalGrid(
        // As many columns as fit, so a large font or a narrow window gives fewer, wider cells.
        columns = GridCells.Adaptive(GardenSpacing.plantCellMinWidth),
        contentPadding = PaddingValues(GardenSpacing.lg),
        horizontalArrangement = Arrangement.spacedBy(GardenSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(GardenSpacing.sm),
        modifier = Modifier
            .fillMaxSize()
            .testTag(GardenTestTags.GRID),
    ) {
        item(key = "title", span = { GridItemSpan(maxLineSpan) }) { Title() }
        item(key = "lifetime", span = { GridItemSpan(maxLineSpan) }) {
            Text(
                text = pluralStringResource(
                    R.plurals.garden_lifetime_count, state.lifetimePlantCount, state.lifetimePlantCount,
                ),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag(GardenTestTags.LIFETIME_COUNT),
            )
        }
        if (state.olderHiddenCount > 0) {
            item(key = "older", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = pluralStringResource(
                        R.plurals.garden_showing_recent,
                        state.plants.size,
                        state.plants.size,
                        state.lifetimePlantCount,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag(GardenTestTags.OLDER_HIDDEN),
                )
            }
        }
        if (state.unreadableCompletedCount > 0) {
            item(key = "unreadable", span = { GridItemSpan(maxLineSpan) }) {
                UnreadableNotice(state.unreadableCompletedCount)
            }
        }
        item(key = "summary", span = { GridItemSpan(maxLineSpan) }) {
            Text(
                text = summaryText(state.shownStageCounts),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .padding(bottom = GardenSpacing.sm)
                    .testTag(GardenTestTags.SUMMARY),
            )
        }
        items(state.plants, key = { it.key }) { plant ->
            PlantCell(plant, palette, dateFormat, reduceMotion)
        }
    }
}

/** A notice that some stored sessions could not be read. Nothing is drawn for them. */
@Composable
private fun UnreadableNotice(count: Int) {
    if (count <= 0) return
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
        modifier = Modifier
            .fillMaxWidth()
            // One node: tests read the text from the tagged card and TalkBack reads the notice as one item.
            .semantics(mergeDescendants = true) {}
            .testTag(GardenTestTags.UNREADABLE_NOTICE),
    ) {
        Text(
            text = pluralStringResource(R.plurals.garden_unreadable_notice, count, count),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(GardenSpacing.md),
        )
    }
}

@Composable
private fun summaryText(counts: Map<PlantStage, Int>): String {
    val parts = counts.map { (stage, count) -> pluralStringResource(stage.countPlural(), count, count) }
    return stringResource(
        R.string.garden_summary,
        parts.joinToString(stringResource(R.string.garden_summary_separator)),
    )
}

@Composable
private fun PlantCell(
    plant: GardenPlant,
    palette: PlantPalette,
    dateFormat: DateTimeFormatter,
    reduceMotion: Boolean,
) {
    val stageName = stringResource(plant.stage.nameRes())
    val minutes = (plant.focusedMillis / MILLIS_PER_MINUTE).toInt()
    val spokenMinutes = pluralStringResource(R.plurals.garden_focus_minutes, minutes, minutes)
    val description = plant.recordedLocalDate?.let {
        stringResource(R.string.garden_plant_description, stageName, spokenMinutes, dateFormat.format(it))
    } ?: stringResource(R.string.garden_plant_description_unknown_date, stageName, spokenMinutes)
    val sway = if (reduceMotion) {
        { 0f }
    } else {
        val transition = rememberInfiniteTransition(label = "sway")
        val angle by transition.animateFloat(
            initialValue = -SWAY_DEGREES,
            targetValue = SWAY_DEGREES,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = SWAY_BASE_MILLIS + plant.variant * SWAY_STEP_MILLIS,
                    easing = FastOutSlowInEasing,
                ),
                repeatMode = RepeatMode.Reverse,
                initialStartOffset = StartOffset(plant.variant * SWAY_PHASE_MILLIS),
            ),
            label = "sway-angle",
        )
        ({ angle })
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        // One spoken sentence per plant instead of a drawing and two fragments.
        modifier = Modifier.clearAndSetSemantics {
            contentDescription = description
            testTag = GardenTestTags.plant(plant.sessionId)
        },
    ) {
        PlantArt(
            plant = plant,
            palette = palette,
            swayDegrees = sway,
            modifier = Modifier.size(GardenSpacing.plantArtSize),
        )
        Text(
            text = stageName,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.garden_plant_minutes, minutes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

private fun PlantStage.nameRes(): Int = when (this) {
    PlantStage.SEED -> R.string.garden_stage_seed
    PlantStage.SPROUT -> R.string.garden_stage_sprout
    PlantStage.SAPLING -> R.string.garden_stage_sapling
    PlantStage.MATURE_TREE -> R.string.garden_stage_mature_tree
}

private fun PlantStage.countPlural(): Int = when (this) {
    PlantStage.SEED -> R.plurals.garden_count_seed
    PlantStage.SPROUT -> R.plurals.garden_count_sprout
    PlantStage.SAPLING -> R.plurals.garden_count_sapling
    PlantStage.MATURE_TREE -> R.plurals.garden_count_mature_tree
}

@Preview(name = "Garden, populated")
@Composable
private fun PopulatedPreview() {
    val sessions = (1L..12L).map { id ->
        val preset = FocusPreset.entries[(id % FocusPreset.entries.size).toInt()]
        CompletedSession(
            id = id,
            preset = preset,
            focusedMillis = preset.duration.inWholeMilliseconds,
            recordedAtEpochMillis = id,
            recordedLocalDate = LocalDate.of(2026, 12, 1),
        )
    }
    val garden = GardenRules.derive(sessions)
    MaterialTheme {
        GardenScreen(
            state = GardenUiState.Ready.Populated(
                plants = garden.plants,
                lifetimePlantCount = garden.lifetimePlantCount,
                olderHiddenCount = garden.olderHiddenCount,
                unreadableCompletedCount = 1,
            ),
            onStartFocusing = {},
            onRetry = {},
            reduceMotion = true,
        )
    }
}

@Preview(name = "Garden, empty")
@Composable
private fun EmptyPreview() {
    MaterialTheme {
        GardenScreen(
            state = GardenUiState.Ready.Empty(),
            onStartFocusing = {},
            onRetry = {},
            reduceMotion = true,
        )
    }
}
