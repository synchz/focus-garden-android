package org.synchz.focusgarden.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.synchz.focusgarden.feature.focus.FocusRoute
import org.synchz.focusgarden.feature.focus.FocusSessionTicker
import org.synchz.focusgarden.feature.garden.GardenRoute
import org.synchz.focusgarden.feature.history.HistoryRoute

/**
 * The app shell: Focus, Garden and History behind adaptive Material 3 navigation chrome.
 *
 * The chrome follows the width the shell is given ([TopLevelNavigationLayout.forWidth]): a
 * `NavigationBar` at the bottom below 600 dp (compact), a `NavigationRail` at the start edge from
 * 600 dp on (medium and expanded: tablets, unfolded foldables, phones in landscape, wide
 * multi-window and desktop windows). [layout] forces one of them; tests use it, the app does not.
 *
 * The destinations are plain composables chosen by a saved enum, not navigation back stack
 * entries. Each route obtains its ViewModel with `hiltViewModel()` from the nearest owner, which is
 * the activity, so switching tabs never creates a second FocusViewModel or a second ticker, and the
 * active session (owned by the singleton repository) is never cancelled, duplicated or reset.
 * Saveable UI state of each tab (scroll position, the celebrated completion id) is kept per tab by a
 * [rememberSaveableStateHolder], and the selected tab survives rotation, resizing across the
 * breakpoint and process death. The content keeps its place in the composition when the chrome
 * switches between bar and rail, so a resize does not recreate the shown screen.
 *
 * Insets: the activity draws edge to edge. The bar pads itself for the bottom and side system bars
 * and the display cutout, the rail for the start, top and bottom ones. The content area consumes
 * the side the chrome covers (bottom for the bar, start for the rail), so a screen's own
 * `safeDrawingPadding` does not pad that side twice, and still pads every other side itself.
 *
 * [sessionTicker] stays composed on every tab, so the Focus ticker keeps completing a session at
 * its deadline while Garden or History is shown, and the new plant and history row appear at once.
 *
 * Back on Garden or History returns to Focus; back on Focus leaves the app as before.
 *
 * The content slots exist so instrumented tests can supply routes with their own ViewModels; the
 * app uses the defaults.
 */
@Composable
fun FocusGardenNavHost(
    modifier: Modifier = Modifier,
    layout: TopLevelNavigationLayout? = null,
    focus: @Composable () -> Unit = { FocusRoute() },
    garden: @Composable (onStartFocusing: () -> Unit) -> Unit = { GardenRoute(onStartFocusing = it) },
    history: @Composable (onStartFocusing: () -> Unit) -> Unit = { HistoryRoute(onStartFocusing = it) },
    sessionTicker: @Composable () -> Unit = { FocusSessionTicker() },
) {
    var selected by rememberSaveable { mutableStateOf(TopLevelDestination.START) }
    val tabStates = rememberSaveableStateHolder()
    val goToFocus = { selected = TopLevelDestination.FOCUS }
    val select = { destination: TopLevelDestination -> selected = destination }

    BackHandler(enabled = selected != TopLevelDestination.START) { selected = TopLevelDestination.START }

    // The shell fills the window, so its width is the window width, also in multi-window and
    // freeform windows. Measuring the shell rather than the display keeps tests able to force a size.
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val chrome = layout ?: TopLevelNavigationLayout.forWidth(maxWidth)
        Row(modifier = Modifier.fillMaxSize()) {
            if (chrome == TopLevelNavigationLayout.RAIL) {
                TopLevelRail(selected = selected, onSelect = select)
            }
            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag(AppTestTags.NAV_CONTENT)
                        .consumeWindowInsets(chromeInsets.only(chrome.coveredSide())),
                ) {
                    sessionTicker()
                    tabStates.SaveableStateProvider(selected.name) {
                        when (selected) {
                            TopLevelDestination.FOCUS -> focus()
                            TopLevelDestination.GARDEN -> garden(goToFocus)
                            TopLevelDestination.HISTORY -> history(goToFocus)
                        }
                    }
                }
                if (chrome == TopLevelNavigationLayout.BAR) {
                    TopLevelBar(selected = selected, onSelect = select)
                }
            }
        }
    }
}

/** System bars and the display cutout: what the chrome pads itself for on the edge it sits on. */
private val chromeInsets: WindowInsets
    @Composable get() = WindowInsets.systemBars.union(WindowInsets.displayCutout)

/** The gap between rail items that NavigationRail uses when it arranges them itself. */
private val RailItemSpacing = 4.dp

private fun TopLevelNavigationLayout.coveredSide(): WindowInsetsSides = when (this) {
    TopLevelNavigationLayout.BAR -> WindowInsetsSides.Bottom
    TopLevelNavigationLayout.RAIL -> WindowInsetsSides.Start
}

@Composable
private fun TopLevelBar(selected: TopLevelDestination, onSelect: (TopLevelDestination) -> Unit) {
    NavigationBar(
        modifier = Modifier.testTag(AppTestTags.NAV_BAR),
        windowInsets = chromeInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
    ) {
        TopLevelDestination.entries.forEach { destination ->
            NavigationBarItem(
                selected = destination == selected,
                onClick = { onSelect(destination) },
                // The label is the accessible name, so the icon has no description.
                icon = { Icon(painterResource(destination.iconRes), contentDescription = null) },
                label = { DestinationLabel(destination) },
                modifier = Modifier.testTag(destination.testTag),
            )
        }
    }
}

@Composable
private fun TopLevelRail(selected: TopLevelDestination, onSelect: (TopLevelDestination) -> Unit) {
    NavigationRail(
        modifier = Modifier.testTag(AppTestTags.NAV_RAIL),
        windowInsets = chromeInsets.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical),
    ) {
        // Centred vertically when there is room (reachable from either hand on a tablet in
        // landscape), and scrollable when there is not, so no item is cut off in a short window
        // such as a small freeform window at a large font scale.
        BoxWithConstraints(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = maxHeight)
                    // The rail's own group is on its outer column; keep the items one tab group.
                    .selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(RailItemSpacing, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TopLevelDestination.entries.forEach { destination ->
                    NavigationRailItem(
                        selected = destination == selected,
                        onClick = { onSelect(destination) },
                        icon = { Icon(painterResource(destination.iconRes), contentDescription = null) },
                        label = { DestinationLabel(destination) },
                        modifier = Modifier.testTag(destination.testTag),
                    )
                }
            }
        }
    }
}

@Composable
private fun DestinationLabel(destination: TopLevelDestination) {
    Text(
        text = stringResource(destination.labelRes),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
