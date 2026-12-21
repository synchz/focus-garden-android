package org.synchz.focusgarden.feature.history

import androidx.compose.ui.unit.dp

/**
 * Spacing and size steps for the History screen. The steps match `FocusSpacing` in `:feature:focus`
 * and `GardenSpacing` in `:feature:garden`. A feature cannot see another feature, so the values are
 * repeated until a shared design system module exists (see
 * docs/architecture/001-architecture-decision.md).
 */
internal object HistorySpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 16.dp
    val lg = 24.dp

    /** The smallest size of anything the user can tap. */
    val minTouchTarget = 48.dp

    /** Height of the tallest bar in the seven day chart. */
    val chartHeight = 120.dp

    /** Height of the baseline drawn for a day without focus, so every day is visible. */
    val zeroBarHeight = 2.dp

    /** Smallest height of a bar for a day with some focus, so it never looks like zero. */
    val minBarHeight = 4.dp

    /** Largest width of one bar. */
    val barMaxWidth = 32.dp

    /** Content width limit, so lines stay readable on a wide screen. */
    val contentMaxWidth = 600.dp
}
