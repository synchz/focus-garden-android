package org.synchz.focusgarden.core.domain

import java.time.LocalDate
import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistorySummaryTest {

    private val minute = 60_000L
    private val today = LocalDate.of(2026, 12, 21)

    private fun completed(id: Long, date: LocalDate?, tag: FocusTag = FocusTag.GENERAL, minutes: Long = 25) =
        CompletedSession(
            id = id,
            preset = FocusPreset.MINUTES_25,
            focusedMillis = minutes * minute,
            recordedAtEpochMillis = date?.let { 1_700_000_000_000L + id * minute },
            recordedLocalDate = date,
            recordedZoneId = date?.let { "UTC" },
            tag = tag,
        )

    private fun summary(
        sessions: List<CompletedSession>,
        filter: HistoryFilter = HistoryFilter(),
        max: Int = HistorySummary.DEFAULT_MAX_SESSIONS,
    ) = HistorySummary.of(HistoryRules.derive(sessions, today), filter, today, max)

    @Test
    fun anEmptyHistorySaysSoWithZeroTotalsAndStreaks() {
        val text = summary(emptyList()).toPlainText()
        assertEquals(
            """
            Focus Garden summary
            Generated on 2026-12-21

            All time: 0 sessions, 0 min of focus
            Current streak: 0 days
            Best streak: 0 days

            Last 7 days:
            2026-12-15: 0 min, 0 sessions
            2026-12-16: 0 min, 0 sessions
            2026-12-17: 0 min, 0 sessions
            2026-12-18: 0 min, 0 sessions
            2026-12-19: 0 min, 0 sessions
            2026-12-20: 0 min, 0 sessions
            2026-12-21: 0 min, 0 sessions

            Sessions (all time, all tags): 0 sessions, 0 min of focus
            No matching sessions.
            """.trimIndent(),
            text,
        )
    }

    @Test
    fun aPopulatedHistoryListsTotalsStreaksAndSessionsNewestFirst() {
        val text = summary(
            listOf(
                completed(1, today.minusDays(1), FocusTag.STUDY, minutes = 50),
                completed(2, today, FocusTag.DEEP_WORK),
                completed(3, null, minutes = 15),
            ),
        ).toPlainText()
        assertTrue(text, text.contains("All time: 3 sessions, 1 h 30 min of focus"))
        assertTrue(text, text.contains("Current streak: 2 days"))
        assertTrue(text, text.contains("Best streak: 2 days"))
        assertTrue(text, text.contains("2026-12-20: 50 min, 1 session"))
        assertTrue(
            text,
            text.endsWith(
                """
                Sessions (all time, all tags): 3 sessions, 1 h 30 min of focus
                - 2026-12-21: 25 min, Deep work
                - 2026-12-20: 50 min, Study
                - Unknown date: 15 min, General
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun theFilterLimitsOnlyTheSessionsSection() {
        val sessions = listOf(
            completed(1, today, FocusTag.READING),
            completed(2, today.minusDays(20), FocusTag.READING),
            completed(3, today, FocusTag.CREATIVE),
        )
        val built = summary(sessions, HistoryFilter(HistoryDateWindow.LAST_7_DAYS, FocusTag.READING))
        assertEquals(1, built.matchingCount)
        assertEquals(25 * minute, built.matchingFocusedMillis)
        assertEquals(3, built.lifetimeCompletedCount)
        val text = built.toPlainText()
        assertTrue(text, text.contains("All time: 3 sessions"))
        assertTrue(text, text.contains("Sessions (last 7 days, Reading): 1 session, 25 min of focus"))
        assertFalse(text, text.contains("Creative"))
    }

    @Test
    fun everyWindowAndTagHasWords() {
        val labels = HistorySummaryLabels.English
        assertEquals(
            listOf("last 7 days", "last 30 days", "all time"),
            HistoryDateWindow.entries.map(labels::window),
        )
        assertEquals(
            listOf("General", "Deep work", "Study", "Reading", "Creative"),
            FocusTag.entries.map(labels::tag),
        )
    }

    @Test
    fun sessionLinesStopAtTheCap() {
        val sessions = (1L..5L).map { completed(it, today) }
        assertFalse(summary(sessions, max = 6).toPlainText().contains("more"))
        assertFalse(summary(sessions, max = 5).toPlainText().contains("more"))
        val capped = summary(sessions, max = 4)
        assertEquals(4, capped.sessions.size)
        assertEquals(1, capped.omittedCount)
        assertTrue(capped.toPlainText().endsWith("...and 1 more"))
        assertEquals(5, summary(sessions, max = 0).omittedCount)
    }

    @Test(expected = IllegalArgumentException::class)
    fun aNegativeCapIsRejected() {
        summary(emptyList(), max = -1)
    }

    @Test
    fun theDefaultCapKeepsALongHistoryShort() {
        val sessions = (1L..500L).map { completed(it, today.minusDays(it % 40)) }
        val built = summary(sessions)
        assertEquals(HistorySummary.DEFAULT_MAX_SESSIONS, built.sessions.size)
        assertEquals(450, built.omittedCount)
    }

    @Test
    fun theTextDoesNotDependOnTheDefaultLocaleOrZone() {
        val sessions = listOf(completed(1, today, FocusTag.STUDY), completed(2, null))
        val reference = summary(sessions).toPlainText()
        val locale = Locale.getDefault()
        val zone = TimeZone.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Kiritimati"))
            assertEquals(reference, summary(sessions).toPlainText())
        } finally {
            Locale.setDefault(locale)
            TimeZone.setDefault(zone)
        }
    }

    @Test
    fun otherLabelsReplaceEveryWord() {
        val upper = object : HistorySummaryLabels by HistorySummaryLabels.English {
            override fun title() = "SUMMARY"
            override fun tag(tag: FocusTag) = tag.name
        }
        val text = summary(listOf(completed(1, today, FocusTag.DEEP_WORK))).toPlainText(upper)
        assertTrue(text, text.startsWith("SUMMARY\n"))
        assertTrue(text, text.contains("- 2026-12-21: 25 min, DEEP_WORK"))
    }
}
