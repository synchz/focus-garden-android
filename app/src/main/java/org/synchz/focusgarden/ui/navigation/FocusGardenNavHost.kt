package org.synchz.focusgarden.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import org.synchz.focusgarden.feature.focus.FocusRoute
import org.synchz.focusgarden.feature.focus.FocusSessionTicker
import org.synchz.focusgarden.feature.garden.GardenRoute
import org.synchz.focusgarden.feature.history.HistoryRoute

/**
 * The app shell: Focus, Garden and History behind a Material 3 bottom navigation bar.
 *
 * The destinations are plain composables chosen by a saved enum, not navigation back stack
 * entries. Each route obtains its ViewModel with `hiltViewModel()` from the nearest owner, which is
 * the activity, so switching tabs never creates a second FocusViewModel or a second ticker, and the
 * active session (owned by the singleton repository) is never cancelled, duplicated or reset.
 * Saveable UI state of each tab (scroll position, the celebrated completion id) is kept per tab by a
 * [rememberSaveableStateHolder], and the selected tab survives rotation and process death.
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
    focus: @Composable () -> Unit = { FocusRoute() },
    garden: @Composable (onStartFocusing: () -> Unit) -> Unit = { GardenRoute(onStartFocusing = it) },
    history: @Composable (onStartFocusing: () -> Unit) -> Unit = { HistoryRoute(onStartFocusing = it) },
    sessionTicker: @Composable () -> Unit = { FocusSessionTicker() },
) {
    var selected by rememberSaveable { mutableStateOf(TopLevelDestination.START) }
    val tabStates = rememberSaveableStateHolder()
    val goToFocus = { selected = TopLevelDestination.FOCUS }

    BackHandler(enabled = selected != TopLevelDestination.START) { selected = TopLevelDestination.START }

    Scaffold(
        modifier = modifier,
        // Each screen pads itself for the system bars; the scaffold only adds the bar's height.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            NavigationBar(modifier = Modifier.testTag(AppTestTags.NAV_BAR)) {
                TopLevelDestination.entries.forEach { destination ->
                    NavigationBarItem(
                        selected = destination == selected,
                        onClick = { selected = destination },
                        // The label is the accessible name, so the icon has no description.
                        icon = { Icon(painterResource(destination.iconRes), contentDescription = null) },
                        label = {
                            Text(
                                text = stringResource(destination.labelRes),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        modifier = Modifier.testTag(destination.testTag),
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                // The bar already covers the bottom system bar inset, so a screen must not add it.
                .consumeWindowInsets(innerPadding),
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
    }
}
