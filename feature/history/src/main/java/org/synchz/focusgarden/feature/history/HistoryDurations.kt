package org.synchz.focusgarden.feature.history

/** Whole hours and the remaining whole minutes of a duration. Seconds are dropped. */
internal data class HoursMinutes(val hours: Long, val minutes: Long)

internal object HistoryDurations {
    private const val MILLIS_PER_MINUTE = 60_000L
    private const val MINUTES_PER_HOUR = 60L

    fun split(millis: Long): HoursMinutes {
        val totalMinutes = millis.coerceAtLeast(0L) / MILLIS_PER_MINUTE
        return HoursMinutes(totalMinutes / MINUTES_PER_HOUR, totalMinutes % MINUTES_PER_HOUR)
    }

    /**
     * Height of each bar as a fraction of the tallest one, in the same order. All zero when no day
     * has focus, so an empty week shows seven flat bars.
     */
    fun barFractions(focusedMillis: List<Long>): List<Float> {
        val max = focusedMillis.maxOrNull() ?: 0L
        if (max <= 0L) return focusedMillis.map { 0f }
        return focusedMillis.map { (it.coerceAtLeast(0L).toDouble() / max).toFloat() }
    }
}
