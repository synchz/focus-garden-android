package org.synchz.focusgarden.feature.focus

/** Pure helpers for the ring animation. */
internal object RingMotion {
    /** How often the ViewModel publishes a new remaining time. Keep equal to its tick interval (`FocusViewModel.DEFAULT_TICK_INTERVAL_MILLIS`, checked by a unit test). */
    const val STEP_MILLIS = 1_000L

    /** Share of the session that is done, from 0 to 1. */
    fun progressAt(remainingMillis: Long, totalMillis: Long): Float =
        if (totalMillis <= 0L) 0f
        else (1f - remainingMillis.toFloat() / totalMillis.toFloat()).coerceIn(0f, 1f)

    /** The progress expected one [stepMillis] later. Never lower than the progress now. */
    fun progressAfter(remainingMillis: Long, totalMillis: Long, stepMillis: Long = STEP_MILLIS): Float =
        progressAt((remainingMillis - stepMillis).coerceAtLeast(0L), totalMillis)
            .coerceAtLeast(progressAt(remainingMillis, totalMillis))

    /** Where an animation restarts: the ring never moves backwards inside one session. */
    fun settle(displayed: Float, target: Float): Float = maxOf(displayed, target).coerceIn(0f, 1f)
}
