package org.synchz.focusgarden.feature.garden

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

    private const val PLANT_PREFIX = "garden_plant_"

    /** Tag of the plant for session [sessionId]. */
    fun plant(sessionId: Long): String = PLANT_PREFIX + sessionId
}
