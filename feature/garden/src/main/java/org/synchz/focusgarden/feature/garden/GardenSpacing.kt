package org.synchz.focusgarden.feature.garden

import androidx.compose.ui.unit.dp

/**
 * Spacing and size steps for the Garden screen. The steps match `FocusSpacing` in `:feature:focus`.
 * A feature cannot see another feature, so the values are repeated until a shared design system
 * module exists (see docs/architecture/001-architecture-decision.md).
 */
internal object GardenSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 16.dp
    val lg = 24.dp

    /** The smallest size of anything the user can tap. */
    val minTouchTarget = 48.dp

    /** Smallest width of one plant cell. The grid fits as many columns as the width allows. */
    val plantCellMinWidth = 96.dp

    /** Size of one plant drawing. */
    val plantArtSize = 72.dp

    /** Height of the empty seed bed drawing. */
    val seedBedHeight = 120.dp
    val seedBedMaxWidth = 320.dp
}
