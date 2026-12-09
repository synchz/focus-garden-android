package org.synchz.focusgarden.feature.focus

import org.junit.Assert.assertEquals
import org.junit.Test

class SpokenTimeTest {
    private fun idle(minutes: Int, seconds: Int) =
        spokenRemaining((minutes * 60L + seconds) * 1_000L, countingDown = false)

    private fun running(minutes: Int, seconds: Int) =
        spokenRemaining((minutes * 60L + seconds) * 1_000L, countingDown = true)

    @Test
    fun exactTimeSpeaksMinutesAndSeconds() {
        assertEquals(SpokenRemaining.MinutesSeconds(12, 34), idle(12, 34))
    }

    @Test
    fun zeroPartsAreLeftOut() {
        assertEquals(SpokenRemaining.Minutes(25), idle(25, 0))
        assertEquals(SpokenRemaining.Seconds(45), idle(0, 45))
    }

    @Test
    fun countdownSpeaksWholeMinutesRoundedDown() {
        assertEquals(SpokenRemaining.Minutes(12), running(12, 59))
        assertEquals(SpokenRemaining.Minutes(12), running(12, 0))
        assertEquals(SpokenRemaining.Minutes(1), running(1, 0))
    }

    @Test
    fun countdownWordsChangeOnlyOncePerMinute() {
        val seen = (0 until 60 * 5).map { second ->
            spokenRemaining((5 * 60L - second) * 1_000L, countingDown = true)
        }.distinct()
        // 5, 4, 3, 2, 1 minutes, then less than a minute.
        assertEquals(6, seen.size)
    }

    @Test
    fun underAMinuteWhileCountingDownIsLessThanAMinute() {
        assertEquals(SpokenRemaining.LessThanMinute, running(0, 59))
        assertEquals(SpokenRemaining.LessThanMinute, running(0, 1))
    }

    @Test
    fun partialSecondRoundsUp() {
        assertEquals(SpokenRemaining.LessThanMinute, spokenRemaining(1L, countingDown = true))
    }

    @Test
    fun noTimeLeftIsDone() {
        assertEquals(SpokenRemaining.Done, spokenRemaining(0L, countingDown = true))
        assertEquals(SpokenRemaining.Done, spokenRemaining(-5L, countingDown = false))
    }
}
