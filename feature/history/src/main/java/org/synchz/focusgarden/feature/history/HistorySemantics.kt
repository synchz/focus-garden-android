package org.synchz.focusgarden.feature.history

import androidx.compose.ui.semantics.SemanticsPropertyKey

/**
 * Semantics keys for tests only. Accessibility services do not read them: the spoken text of a bar
 * is its content description.
 */
object HistorySemanticsKeys {
    /** Height of a chart bar as a fraction of the tallest bar, 0 for a day without focus. */
    val BarFraction = SemanticsPropertyKey<Float>("HistoryBarFraction")
}
