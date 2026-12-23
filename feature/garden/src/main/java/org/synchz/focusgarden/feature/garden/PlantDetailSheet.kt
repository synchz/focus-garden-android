package org.synchz.focusgarden.feature.garden

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch
import org.synchz.focusgarden.core.domain.PlantDetail
import org.synchz.focusgarden.core.domain.PlantSpecies
import org.synchz.focusgarden.core.domain.PlantStage

/** Size of the plant drawing at the top of the detail. */
private val DetailArtSize = 112.dp

/**
 * The detail of one plant: its species and stage, its focus time, the local date it was completed
 * on and its number in the whole garden.
 *
 * Stateless apart from the sheet's own animation state: it shows while the caller passes a
 * [detail] and calls [onDismiss] when the user closes it (Close button, scrim, swipe or Back).
 *
 * Motion: the plant is drawn still. Normally the detail is a Material 3 [ModalBottomSheet] that
 * slides up. With [reduceMotion] it is an accessible [Dialog] with the same content, which appears
 * and goes without any slide, because the sheet has no way to switch its own slide off.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlantDetailSheet(
    detail: PlantDetail,
    dateFormat: DateTimeFormatter,
    reduceMotion: Boolean,
    onDismiss: () -> Unit,
) {
    if (reduceMotion) {
        Dialog(onDismissRequest = onDismiss) {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = GardenSpacing.xs,
            ) {
                PlantDetailContent(
                    detail = detail,
                    dateFormat = dateFormat,
                    onClose = onDismiss,
                    modifier = Modifier.padding(top = GardenSpacing.lg),
                )
            }
        }
        return
    }
    // Fully expanded or hidden: a half open sheet would hide rows at large font scales.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    // A second tap on Close while the sheet slides down must not report a second dismissal.
    var closing by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        PlantDetailContent(
            detail = detail,
            dateFormat = dateFormat,
            onClose = {
                if (!closing) {
                    closing = true
                    // Slide the sheet down, then tell the caller, as a swipe or a scrim tap does.
                    scope.launch { sheetState.hide() }.invokeOnCompletion {
                        closing = false
                        if (!sheetState.isVisible) currentOnDismiss()
                    }
                }
            },
        )
    }
}

/**
 * The stateless content of the plant detail, shared by the sheet and the reduced motion dialog.
 * Public so UI tests can draw it inside a sized host at a large font scale.
 */
@Composable
fun PlantDetailContent(
    detail: PlantDetail,
    dateFormat: DateTimeFormatter,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val stageName = stringResource(detail.stage.nameRes())
    val speciesName = stringResource(detail.species.nameRes())
    val minutes = (detail.focusedMillis / MILLIS_PER_MINUTE).toInt()
    val date = detail.recordedLocalDate?.let(dateFormat::format)
        ?: stringResource(R.string.garden_detail_date_unknown)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(GardenSpacing.sm),
        modifier = modifier
            .fillMaxWidth()
            .testTag(GardenTestTags.DETAIL_SHEET)
            // Scrolls, so every row and the Close button stay reachable at 200% font and in landscape.
            .verticalScroll(rememberScrollState())
            .padding(horizontal = GardenSpacing.lg)
            .padding(bottom = GardenSpacing.lg),
    ) {
        PlantArt(
            plant = detail.plant,
            palette = PlantPalette.fromTheme(),
            modifier = Modifier
                .size(DetailArtSize)
                .clearAndSetSemantics {},
        )
        Text(
            text = stringResource(R.string.garden_detail_title, speciesName, stageName),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .semantics { heading() }
                .testTag(GardenTestTags.DETAIL_TITLE),
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = GardenSpacing.xs))
        DetailRow(R.string.garden_detail_stage_label, stageName, GardenTestTags.DETAIL_STAGE)
        DetailRow(R.string.garden_detail_species_label, speciesName, GardenTestTags.DETAIL_SPECIES)
        DetailRow(
            R.string.garden_detail_duration_label,
            pluralStringResource(R.plurals.garden_focus_minutes, minutes, minutes),
            GardenTestTags.DETAIL_DURATION,
        )
        DetailRow(R.string.garden_detail_date_label, date, GardenTestTags.DETAIL_DATE)
        DetailRow(
            R.string.garden_detail_number_label,
            stringResource(R.string.garden_detail_number, detail.plantNumber, detail.lifetimePlantCount),
            GardenTestTags.DETAIL_NUMBER,
        )
        val closeDescription = stringResource(R.string.garden_detail_close_description)
        FilledTonalButton(
            onClick = onClose,
            modifier = Modifier
                .padding(top = GardenSpacing.sm)
                .heightIn(min = GardenSpacing.minTouchTarget)
                .widthIn(min = GardenSpacing.minTouchTarget)
                .semantics { contentDescription = closeDescription }
                .testTag(GardenTestTags.DETAIL_CLOSE),
        ) {
            Text(stringResource(R.string.garden_detail_close))
        }
    }
}

/** A label and its value, read by TalkBack as one sentence ("Stage: Sprout"). */
@Composable
private fun DetailRow(labelRes: Int, value: String, tag: String) {
    val label = stringResource(labelRes)
    val spoken = stringResource(R.string.garden_detail_row, label, value)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // The tag is set inside clearAndSetSemantics: a testTag modifier after it would be cleared.
            .clearAndSetSemantics {
                contentDescription = spoken
                testTag = tag
            },
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.bodyLarge)
    }
}

internal fun PlantStage.nameRes(): Int = when (this) {
    PlantStage.SEED -> R.string.garden_stage_seed
    PlantStage.SPROUT -> R.string.garden_stage_sprout
    PlantStage.SAPLING -> R.string.garden_stage_sapling
    PlantStage.MATURE_TREE -> R.string.garden_stage_mature_tree
}

internal fun PlantSpecies.nameRes(): Int = when (this) {
    PlantSpecies.FERN -> R.string.garden_species_fern
    PlantSpecies.WILLOW -> R.string.garden_species_willow
    PlantSpecies.POPPY -> R.string.garden_species_poppy
    PlantSpecies.CHERRY -> R.string.garden_species_cherry
}
