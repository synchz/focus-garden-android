package org.synchz.focusgarden.feature.history

import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

/**
 * Locale-aware formats of the History screen, built once per locale. Nothing here uses a fixed
 * locale: dates, times, day names and counts follow the locale the screen is shown in (for example
 * Arabic-Indic digits or a 24 hour clock where that locale uses them).
 */
internal class HistoryFormats(val locale: Locale) {
    private val mediumDate: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    private val fullDate: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)
    private val shortTime: DateTimeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
    private val integers: NumberFormat = NumberFormat.getIntegerInstance(locale)

    /** The date of a session row, for example "Dec 21, 2026". */
    fun rowDate(date: LocalDate): String = mediumDate.format(date)

    /** The time of a session row, for example "9:30 AM" or "09:30". */
    fun rowTime(time: LocalTime): String = shortTime.format(time)

    /** The spoken date of a chart bar, for example "Monday, December 21, 2026". */
    fun spokenDate(date: LocalDate): String = fullDate.format(date)

    /** The day name under a chart bar: short ("Mon"), or one letter ("M") when [narrow]. */
    fun dayName(date: LocalDate, narrow: Boolean): String =
        date.dayOfWeek.getDisplayName(if (narrow) TextStyle.NARROW_STANDALONE else TextStyle.SHORT_STANDALONE, locale)

    /** A count shown as a number, with the digits and grouping of the locale. */
    fun count(value: Int): String = integers.format(value)
}
