package org.synchz.focusgarden.feature.history

import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The History screen formats every date, time, day name and count with the locale it is shown in,
 * never with a fixed one. Each case formats the same value in two locales and expects the
 * conventions of each.
 */
class HistoryFormatsTest {

    private val monday = LocalDate.of(2026, 12, 21)
    private val us = HistoryFormats(Locale.US)
    private val germany = HistoryFormats(Locale.GERMANY)

    @Test
    fun rowDatesFollowTheLocale() {
        assertEquals("Dec 21, 2026", us.rowDate(monday))
        assertEquals("21.12.2026", germany.rowDate(monday))
    }

    @Test
    fun rowTimesUseTheClockOfTheLocale() {
        val time = LocalTime.of(21, 5)
        // US: a 12 hour clock with a day period. The space before it differs between JDK versions.
        assertTrue(us.rowTime(time), us.rowTime(time).matches(Regex("9:05\\s?PM")))
        assertEquals("21:05", germany.rowTime(time))
    }

    @Test
    fun spokenBarDatesAreFullDatesInTheLocale() {
        assertEquals("Monday, December 21, 2026", us.spokenDate(monday))
        assertEquals("Montag, 21. Dezember 2026", germany.spokenDate(monday))
    }

    @Test
    fun dayNamesAreShortOrOneLetterInTheLocale() {
        assertEquals("Mon", us.dayName(monday, narrow = false))
        assertEquals("M", us.dayName(monday, narrow = true))
        val german = germany.dayName(monday, narrow = false)
        assertTrue(german, german.startsWith("Mo"))
        assertNotEquals(us.dayName(monday, narrow = false), german)
    }

    @Test
    fun countsUseTheDigitsAndGroupingOfTheLocale() {
        assertEquals("3", us.count(3))
        assertEquals("12,345", us.count(12_345))
        assertEquals("12.345", germany.count(12_345))
        val arabic = HistoryFormats(Locale.forLanguageTag("ar-EG-u-nu-arab")).count(3)
        assertEquals("٣", arabic)
    }
}
