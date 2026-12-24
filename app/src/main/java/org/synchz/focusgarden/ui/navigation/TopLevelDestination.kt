package org.synchz.focusgarden.ui.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import org.synchz.focusgarden.R

/** The three primary destinations of the navigation bar or rail, in order. Focus is the start. */
enum class TopLevelDestination(
    @StringRes val labelRes: Int,
    @DrawableRes val iconRes: Int,
    val testTag: String,
) {
    FOCUS(R.string.nav_focus, R.drawable.ic_nav_focus, AppTestTags.NAV_FOCUS),
    GARDEN(R.string.nav_garden, R.drawable.ic_nav_garden, AppTestTags.NAV_GARDEN),
    HISTORY(R.string.nav_history, R.drawable.ic_nav_history, AppTestTags.NAV_HISTORY),
    ;

    companion object {
        val START: TopLevelDestination = FOCUS
    }
}

/** Test tags of the app shell. With testTagsAsResourceId they are also uiautomator resource ids. */
object AppTestTags {
    const val NAV_BAR = "nav_bar"
    const val NAV_RAIL = "nav_rail"

    /** The area beside or above the navigation chrome that holds the selected destination. */
    const val NAV_CONTENT = "nav_content"
    const val NAV_FOCUS = "nav_focus"
    const val NAV_GARDEN = "nav_garden"
    const val NAV_HISTORY = "nav_history"
}
