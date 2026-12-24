package org.synchz.focusgarden.ui.navigation

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified

/**
 * Which navigation chrome the app shell shows. It depends only on the width the shell is given,
 * never on the device type, so a phone in landscape, an unfolded foldable, a tablet and a resized
 * desktop or multi-window window all get the layout their width calls for.
 */
enum class TopLevelNavigationLayout {
    /** Material 3 `NavigationBar` along the bottom edge. Compact width. */
    BAR,

    /** Material 3 `NavigationRail` along the start edge. Medium and expanded width. */
    RAIL,
    ;

    companion object {
        /**
         * The Material 3 window size class breakpoint between compact and medium width. A window
         * at least this wide is medium (600 to 839 dp) or expanded (840 dp and more) and gets the
         * rail.
         */
        val MEDIUM_WIDTH_BREAKPOINT: Dp = 600.dp

        /**
         * The layout for a shell [width] wide. Below [MEDIUM_WIDTH_BREAKPOINT] the bar, from it on
         * the rail. An unspecified width (no measurement yet) falls back to the bar, the phone
         * layout.
         */
        fun forWidth(width: Dp): TopLevelNavigationLayout =
            if (width.isSpecified && width >= MEDIUM_WIDTH_BREAKPOINT) RAIL else BAR
    }
}
