package org.synchz.focusgarden.core.domain

import kotlin.time.Duration.Companion.minutes
import org.junit.Assert.assertEquals
import org.junit.Test

class FocusPresetTest {

    @Test
    fun presetsAreOneFifteenTwentyFiveAndFiftyMinutesInOrder() {
        assertEquals(listOf(1, 15, 25, 50), FocusPreset.entries.map { it.minutes })
    }

    @Test
    fun durationMatchesMinutes() {
        FocusPreset.entries.forEach { preset ->
            assertEquals(preset.minutes.minutes, preset.duration)
        }
    }
}
