package org.synchz.focusgarden.core.domain

import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

class FocusTagTest {

    @Test
    fun theTagsAreTheFiveAgreedOnesWithGeneralAsDefault() {
        assertEquals(
            listOf("GENERAL", "DEEP_WORK", "STUDY", "READING", "CREATIVE"),
            FocusTag.entries.map { it.name },
        )
        assertEquals(FocusTag.GENERAL, FocusTag.DEFAULT)
    }

    @Test
    fun sessionsWithoutATagAreGeneral() {
        assertEquals(FocusTag.GENERAL, FocusRules.start(1, FocusPreset.MINUTES_25, 0L).tag)
        assertEquals(FocusTag.GENERAL, CompletedSession(1, FocusPreset.MINUTES_25, 1L).tag)
        assertEquals(
            FocusTag.GENERAL,
            ActiveSession(1, FocusPreset.MINUTES_25, SessionStatus.RUNNING, 0L, 0L).tag,
        )
    }

    @Test
    fun theTagSurvivesPauseResumeAndCompletion() {
        val started = FocusRules.start(7, FocusPreset.MINUTES_1, 0L, startedAtEpochMillis = 5L, tag = FocusTag.STUDY)
        val paused = FocusRules.pause(started, 10_000L)!!
        val resumed = FocusRules.resume(paused, 20_000L)!!
        assertEquals(FocusTag.STUDY, paused.tag)
        assertEquals(FocusTag.STUDY, resumed.tag)
        val record = FocusRules.complete(resumed, 80_000L, 1_000L, ZoneOffset.UTC)!!
        assertEquals(FocusTag.STUDY, record.tag)
    }

    @Test
    fun aTagDoesNotChangeTiming() {
        val general = FocusRules.start(1, FocusPreset.MINUTES_25, 0L)
        FocusTag.entries.forEach { tag ->
            val tagged = FocusRules.start(1, FocusPreset.MINUTES_25, 0L, tag = tag)
            assertEquals(FocusRules.remainingMillis(general, 60_000L), FocusRules.remainingMillis(tagged, 60_000L))
            assertEquals(
                FocusRules.complete(general, 25 * 60_000L, 0L, ZoneOffset.UTC)!!.focusedMillis,
                FocusRules.complete(tagged, 25 * 60_000L, 0L, ZoneOffset.UTC)!!.focusedMillis,
            )
        }
    }
}
