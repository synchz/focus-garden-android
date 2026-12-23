package org.synchz.focusgarden.feature.garden

import org.synchz.focusgarden.core.domain.GardenMilestone

/** Test tags for the Garden screen, so UI tests can find each element. */
object GardenTestTags {
    const val TITLE = "garden_title"

    /** The progress indicator shown until the first load finishes. */
    const val LOADING = "garden_loading"

    /** The message shown when the first load failed. */
    const val ERROR = "garden_error"

    /** The Retry button next to [ERROR]. */
    const val RETRY = "garden_retry"

    /** The empty seed bed shown before the first completed session. */
    const val EMPTY = "garden_empty"

    /** The seed bed drawing in [EMPTY]. */
    const val EMPTY_ILLUSTRATION = "garden_empty_illustration"

    /** The Start focusing button in [EMPTY]. */
    const val START_FOCUSING = "garden_start_focusing"

    /** The scrolling grid of plants. */
    const val GRID = "garden_grid"

    /** The text with the lifetime plant count. */
    const val LIFETIME_COUNT = "garden_lifetime_count"

    /** The text saying only the most recent plants are shown. */
    const val OLDER_HIDDEN = "garden_older_hidden"

    /** The text summary of the shown plants by stage. */
    const val SUMMARY = "garden_summary"

    /** The notice that some stored sessions could not be read. */
    const val UNREADABLE_NOTICE = "garden_unreadable_notice"

    /** The milestone progress card in the grid. */
    const val MILESTONES = "garden_milestones"

    /** The latest milestone reached, in [MILESTONES]. */
    const val MILESTONE_LATEST = "garden_milestone_latest"

    /** The next milestone and the plants still needed, or "every milestone reached". */
    const val MILESTONE_NEXT = "garden_milestone_next"

    /** The progress bar towards the next milestone. Absent when every milestone is reached. */
    const val MILESTONE_PROGRESS = "garden_milestone_progress"

    /** The first milestone named on the empty garden. */
    const val EMPTY_FIRST_MILESTONE = "garden_empty_first_milestone"

    /** The content of the plant detail sheet (or dialog, with reduced motion). */
    const val DETAIL_SHEET = "garden_detail_sheet"
    const val DETAIL_TITLE = "garden_detail_title"
    const val DETAIL_STAGE = "garden_detail_stage"
    const val DETAIL_SPECIES = "garden_detail_species"
    const val DETAIL_DURATION = "garden_detail_duration"
    const val DETAIL_DATE = "garden_detail_date"

    /** "Plant N of M". */
    const val DETAIL_NUMBER = "garden_detail_number"

    /** The Close button of the plant detail. */
    const val DETAIL_CLOSE = "garden_detail_close"

    private const val PLANT_PREFIX = "garden_plant_"
    private const val MILESTONE_PREFIX = "garden_milestone_row_"

    /** Tag of the plant for session [sessionId]. */
    fun plant(sessionId: Long): String = PLANT_PREFIX + sessionId

    /** Tag of the row for [milestone] in [MILESTONES]. */
    fun milestone(milestone: GardenMilestone): String = MILESTONE_PREFIX + milestone.name.lowercase()
}
