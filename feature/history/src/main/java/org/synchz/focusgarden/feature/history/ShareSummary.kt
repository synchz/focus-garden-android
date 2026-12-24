package org.synchz.focusgarden.feature.history

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import org.synchz.focusgarden.core.domain.FocusTag
import org.synchz.focusgarden.core.domain.HistoryDateWindow
import org.synchz.focusgarden.core.domain.HistorySummary
import org.synchz.focusgarden.core.domain.HistorySummaryLabels

/**
 * Sharing the History summary. The text is built on the device and handed to the system share
 * sheet with [Intent.ACTION_SEND]: the user picks the target app, and this app needs no permission,
 * no file and no network for it.
 *
 * Public so that the instrumented tests in `:app` (the only feature-facing instrumented tests CI
 * runs) can check the intents; nothing else outside this module uses it.
 */
object ShareSummary {

    const val MIME_TYPE = "text/plain"

    /** The plain `ACTION_SEND` intent that carries [text]. */
    fun sendIntent(text: String, subject: String): Intent = Intent(Intent.ACTION_SEND)
        .setType(MIME_TYPE)
        .putExtra(Intent.EXTRA_TEXT, text)
        .putExtra(Intent.EXTRA_SUBJECT, subject)

    /** The system chooser around [sendIntent], so the user always picks the target. */
    fun chooserIntent(text: String, resources: Resources): Intent = Intent.createChooser(
        sendIntent(text, resources.getString(R.string.history_share_subject)),
        resources.getString(R.string.history_share_chooser_title),
    )

    /**
     * Opens the share sheet for [summary] in the app language. Returns false when no app can take
     * the text, so the screen can say so instead of failing.
     */
    fun share(context: Context, summary: HistorySummary): Boolean {
        val text = summary.toPlainText(ResourceSummaryLabels(context.resources))
        val chooser = chooserIntent(text, context.resources)
        if (context !is android.app.Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(chooser)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}

/** [HistorySummaryLabels] from this module's string resources, so the text follows the app language. */
internal class ResourceSummaryLabels(private val resources: Resources) : HistorySummaryLabels {
    private fun s(id: Int, vararg args: Any): String = resources.getString(id, *args)
    private fun sessionText(count: Int) = resources.getQuantityString(R.plurals.history_session_count, count, count)
    private fun dayText(count: Int) = resources.getQuantityString(R.plurals.history_streak_days, count, count)

    override fun title() = s(R.string.history_summary_title)
    override fun generatedOn(isoDate: String) = s(R.string.history_summary_generated_on, isoDate)
    override fun allTime(sessionCount: Int, duration: String) =
        s(R.string.history_summary_all_time, sessionText(sessionCount), duration)
    override fun currentStreak(days: Int) = s(R.string.history_summary_current_streak, dayText(days))
    override fun bestStreak(days: Int) = s(R.string.history_summary_best_streak, dayText(days))
    override fun lastSevenDaysHeading() = s(R.string.history_summary_last_7_days)
    override fun dayLine(isoDate: String, duration: String, sessionCount: Int) =
        s(R.string.history_summary_day_line, isoDate, duration, sessionText(sessionCount))
    override fun sessionsHeading(window: String, tag: String, sessionCount: Int, duration: String) =
        s(R.string.history_summary_sessions_heading, window, tag, sessionText(sessionCount), duration)
    override fun noSessions() = s(R.string.history_summary_no_sessions)
    override fun sessionLine(date: String, duration: String, tag: String) =
        s(R.string.history_summary_session_line, date, duration, tag)
    override fun more(count: Int) = resources.getQuantityString(R.plurals.history_summary_more, count, count)
    override fun unknownDate() = s(R.string.history_unknown_date)
    override fun allTags() = s(R.string.history_summary_all_tags)
    override fun window(window: HistoryDateWindow) = s(
        when (window) {
            HistoryDateWindow.LAST_7_DAYS -> R.string.history_summary_window_7d
            HistoryDateWindow.LAST_30_DAYS -> R.string.history_summary_window_30d
            HistoryDateWindow.ALL -> R.string.history_summary_window_all
        },
    )
    override fun tag(tag: FocusTag) = s(tag.labelRes())
    override fun duration(millis: Long): String {
        val (hours, minutes) = HistoryDurations.split(millis)
        return if (hours == 0L) {
            s(R.string.history_duration_minutes, minutes.toInt())
        } else {
            s(R.string.history_duration_hours_minutes, hours.toInt(), minutes.toInt())
        }
    }
}

/** The label of [this] tag. Repeated from `:feature:focus`, which this module cannot see. */
internal fun FocusTag.labelRes(): Int = when (this) {
    FocusTag.GENERAL -> R.string.history_tag_general
    FocusTag.DEEP_WORK -> R.string.history_tag_deep_work
    FocusTag.STUDY -> R.string.history_tag_study
    FocusTag.READING -> R.string.history_tag_reading
    FocusTag.CREATIVE -> R.string.history_tag_creative
}
