package org.synchz.focusgarden.feature.focus

private const val MILLIS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60

/** The remaining time as parts that are turned into words with string resources. */
internal sealed interface SpokenRemaining {
    data object Done : SpokenRemaining
    data object LessThanMinute : SpokenRemaining
    data class Minutes(val minutes: Int) : SpokenRemaining
    data class Seconds(val seconds: Int) : SpokenRemaining
    data class MinutesSeconds(val minutes: Int, val seconds: Int) : SpokenRemaining
}

/**
 * Splits the remaining time into spoken parts.
 *
 * While the timer counts down ([countingDown]) only whole minutes are spoken, rounded down, so the
 * words change at most once a minute and a screen reader is not interrupted every second. Below
 * one minute the words say "less than a minute". When the time is not changing (idle, paused) the
 * exact minutes and seconds are spoken, and a zero part is left out.
 */
internal fun spokenRemaining(remainingMillis: Long, countingDown: Boolean): SpokenRemaining {
    val totalSeconds = ((remainingMillis + MILLIS_PER_SECOND - 1) / MILLIS_PER_SECOND).coerceAtLeast(0L).toInt()
    val minutes = totalSeconds / SECONDS_PER_MINUTE
    val seconds = totalSeconds % SECONDS_PER_MINUTE
    return when {
        totalSeconds == 0 -> SpokenRemaining.Done
        countingDown && minutes == 0 -> SpokenRemaining.LessThanMinute
        countingDown -> SpokenRemaining.Minutes(minutes)
        seconds == 0 -> SpokenRemaining.Minutes(minutes)
        minutes == 0 -> SpokenRemaining.Seconds(seconds)
        else -> SpokenRemaining.MinutesSeconds(minutes, seconds)
    }
}
