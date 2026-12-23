package org.synchz.focusgarden.feature.garden

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import org.synchz.focusgarden.core.domain.GardenMilestone
import org.synchz.focusgarden.core.domain.MilestoneProgress

/**
 * Milestone progress: the latest milestone reached, the next one with how many plants are left, a
 * progress bar towards it and the list of every milestone with whether it is reached.
 *
 * Nothing here animates: the bar is drawn at its value. A reached milestone is marked with a word
 * and a check mark, never by color alone.
 */
@Composable
internal fun MilestoneCard(progress: MilestoneProgress, modifier: Modifier = Modifier) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag(GardenTestTags.MILESTONES),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(GardenSpacing.sm),
            modifier = Modifier.padding(GardenSpacing.md),
        ) {
            Text(
                text = stringResource(R.string.garden_milestones_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = progress.latest?.let { stringResource(R.string.garden_milestone_latest, milestoneName(it)) }
                    ?: stringResource(R.string.garden_milestone_none_yet),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.testTag(GardenTestTags.MILESTONE_LATEST),
            )
            val next = progress.next
            if (next == null) {
                Text(
                    text = stringResource(R.string.garden_milestone_all_reached),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag(GardenTestTags.MILESTONE_NEXT),
                )
            } else {
                val nextName = milestoneName(next)
                Text(
                    text = pluralStringResource(
                        R.plurals.garden_milestone_next, progress.plantsToNext, progress.plantsToNext, nextName,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag(GardenTestTags.MILESTONE_NEXT),
                )
                val barDescription = stringResource(R.string.garden_milestone_progress_description, nextName)
                LinearProgressIndicator(
                    progress = { progress.fractionToNext },
                    modifier = Modifier
                        .fillMaxWidth()
                        // The indicator sets its own progress range; this names what it measures.
                        .semantics { contentDescription = barDescription }
                        .testTag(GardenTestTags.MILESTONE_PROGRESS),
                )
            }
            GardenMilestone.entries.forEach { milestone ->
                MilestoneRow(milestone, reached = progress.isReached(milestone))
            }
        }
    }
}

/** One milestone, read as one sentence: "Budding Patch, 5 plants, Reached". */
@Composable
private fun MilestoneRow(milestone: GardenMilestone, reached: Boolean) {
    val name = milestoneName(milestone)
    val threshold = pluralStringResource(R.plurals.garden_milestone_threshold, milestone.threshold, milestone.threshold)
    val status = stringResource(if (reached) R.string.garden_milestone_reached else R.string.garden_milestone_not_reached)
    val spoken = stringResource(R.string.garden_milestone_item, name, threshold, status)
    Row(
        horizontalArrangement = Arrangement.spacedBy(GardenSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            // The tag is set inside clearAndSetSemantics: a testTag modifier after it would be cleared.
            .clearAndSetSemantics {
                contentDescription = spoken
                testTag = GardenTestTags.milestone(milestone)
            },
    ) {
        Text(
            text = if (reached) CHECK_MARK else OPEN_MARK,
            style = MaterialTheme.typography.titleMedium,
            color = if (reached) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Text(
            text = name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (reached) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = stringResource(R.string.garden_milestone_row_detail, threshold, status),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
        )
    }
}

private const val CHECK_MARK = "✓"
private const val OPEN_MARK = "○"

@Composable
internal fun milestoneName(milestone: GardenMilestone): String = stringResource(
    when (milestone) {
        GardenMilestone.FIRST_SPROUT -> R.string.garden_milestone_first_sprout
        GardenMilestone.BUDDING_PATCH -> R.string.garden_milestone_budding_patch
        GardenMilestone.THRIVING_GROVE -> R.string.garden_milestone_thriving_grove
        GardenMilestone.FULL_BED -> R.string.garden_milestone_full_bed
    },
)
