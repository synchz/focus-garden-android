package org.synchz.focusgarden

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.LayoutDirection
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.Timeout
import org.synchz.focusgarden.ui.navigation.AppTestTags
import org.synchz.focusgarden.ui.navigation.FocusGardenNavHost
import org.synchz.focusgarden.ui.navigation.TopLevelNavigationLayout
import org.synchz.focusgarden.ui.navigation.TopLevelNavigationLayout.BAR
import org.synchz.focusgarden.ui.navigation.TopLevelNavigationLayout.RAIL
import org.synchz.focusgarden.ui.theme.FocusGardenTheme

/**
 * The adaptive shell (FG-10) with fake tab contents: the bar below 600 dp, the rail from 600 dp,
 * the selected tab and each tab's saveable state across a chrome switch and recreation, no overlap
 * of content and chrome, and Back. The fakes count how often they enter the composition, to tell a
 * kept screen from a recreated one. Edge to edge, each fake tab pads itself with
 * `safeDrawingPadding` like the real screens, so the tests see which sides the chrome consumed. No Hilt and no repository: the real routes are covered by
 * [BottomNavigationTest] and [SeededNavigationTest].
 */
class AdaptiveNavigationTest {

    private val composeRule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(Timeout.seconds(120)).around(composeRule)

    private val compositions = mutableMapOf<String, Int>()
    private var tickerStarts = 0

    /** The window's safe drawing insets as the shell receives them, before it consumes any. */
    private var windowInsets: DpSides? = null

    @Composable
    private fun Shell(modifier: Modifier = Modifier, layout: TopLevelNavigationLayout? = null) {
        FocusGardenTheme {
            FocusGardenNavHost(
                modifier = modifier,
                layout = layout,
                focus = { FakeTab(FOCUS, onStartFocusing = null) },
                garden = { FakeTab(GARDEN, it) },
                history = { FakeTab(HISTORY, it) },
                sessionTicker = {
                    DisposableEffect(Unit) {
                        tickerStarts++
                        onDispose { }
                    }
                },
            )
        }
    }

    @Composable
    private fun FakeTab(name: String, onStartFocusing: (() -> Unit)?) {
        var count by rememberSaveable { mutableIntStateOf(0) }
        remember { compositions.merge(name, 1, Int::plus) }
        // Like the real screens: fill the area, pad every side the shell has not consumed. Separate
        // layout nodes, so each tag keeps its own semantics node and bounds.
        Box(Modifier.fillMaxSize().testTag(name)) {
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                Column(Modifier.fillMaxSize().testTag("$name.safe")) {
                    Text("$count", Modifier.testTag("$name.count"))
                    Button(onClick = { count++ }, modifier = Modifier.testTag("$name.add")) { Text("Add") }
                    if (onStartFocusing != null) {
                        Button(onClick = onStartFocusing, modifier = Modifier.testTag("$name.start")) {
                            Text("Start focusing")
                        }
                    }
                }
            }
        }
    }

    @Test
    fun compactWidthShowsTheBarAndSwitchesTabs() {
        // Width driven: no forced layout, the shell is 360 dp wide.
        composeRule.setContent { Shell(Modifier.width(360.dp)) }
        assertChrome(BAR)
        assertNavItemsAccessible()
        exerciseTabs()
    }

    @Test
    fun expandedLayoutShowsTheRailAndSwitchesTabs() {
        composeRule.setContent { Shell(layout = RAIL) }
        assertChrome(RAIL)
        assertNavItemsAccessible()
        exerciseTabs()
    }

    @Test
    fun widthDecidesTheChromeEndToEndAndAResizeKeepsTheTab() {
        var size by mutableStateOf(NARROW)
        composeRule.setContent {
            // ForcedSize scales the density so the requested size fits, so the shell measures
            // 840 dp wide even on a phone emulator in portrait.
            Box(Modifier.width(NARROW.width).fillMaxHeight()) {
                DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size)) { Shell() }
            }
        }
        assertChrome(BAR)
        tap(AppTestTags.NAV_HISTORY)
        tap("$HISTORY.add")
        assertCount(HISTORY, 1)

        size = WIDE
        assertChrome(RAIL)
        assertShown(HISTORY)
        assertCount(HISTORY, 1)
        assertEquals("History was recreated by the resize", 1, compositions[HISTORY])
        tap(AppTestTags.NAV_GARDEN)
        assertShown(GARDEN)

        size = NARROW
        assertChrome(BAR)
        assertShown(GARDEN)
        assertEquals("the ticker restarted", 1, tickerStarts)
    }

    @Test
    fun switchingLayoutAtRuntimeKeepsTheTabAndPerTabState() {
        var layout by mutableStateOf(BAR)
        composeRule.setContent { Shell(layout = layout) }
        tap(AppTestTags.NAV_GARDEN)
        repeat(2) { tap("$GARDEN.add") }
        assertCount(GARDEN, 2)

        layout = RAIL
        assertChrome(RAIL)
        assertShown(GARDEN)
        assertCount(GARDEN, 2)
        assertEquals("Garden was recreated by the chrome switch", 1, compositions[GARDEN])
        tap(AppTestTags.NAV_FOCUS)
        tap("$FOCUS.add")
        tap(AppTestTags.NAV_GARDEN)
        // Restored from the state holder after leaving the composition.
        assertCount(GARDEN, 2)
        assertEquals(2, compositions[GARDEN])

        layout = BAR
        assertChrome(BAR)
        assertShown(GARDEN)
        assertCount(GARDEN, 2)
        tap(AppTestTags.NAV_FOCUS)
        assertCount(FOCUS, 1)
        assertEquals("the ticker restarted", 1, tickerStarts)
    }

    @Test
    fun recreationKeepsTabAndPerTabStateWithTheBar() = assertRecreationKeepsState(BAR)

    @Test
    fun recreationKeepsTabAndPerTabStateWithTheRail() = assertRecreationKeepsState(RAIL)

    @Test
    fun backFromGardenOrHistoryReturnsToFocusWithTheRail() {
        composeRule.setContent { Shell(layout = RAIL) }
        listOf(AppTestTags.NAV_GARDEN to GARDEN, AppTestTags.NAV_HISTORY to HISTORY).forEach { (nav, tab) ->
            tap(nav)
            assertShown(tab)
            composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            assertShown(FOCUS)
            assertChrome(RAIL)
        }
    }

    @Test
    fun railInAShortWindowScrollsSoEveryItemStaysReachable() {
        // Shorter than three rail items: the rail scrolls instead of cutting History off.
        composeRule.setContent { Shell(Modifier.height(SHORT_HEIGHT), layout = RAIL) }
        assertChrome(RAIL)
        composeRule.onNodeWithTag(AppTestTags.NAV_HISTORY).performScrollTo().performClick()
        assertShown(HISTORY)
        composeRule.onNodeWithTag(AppTestTags.NAV_FOCUS).performScrollTo().performClick()
        assertShown(FOCUS)
    }

    @Test
    fun edgeToEdgeBarPadsTheBottomOnceAndScreensPadTheRest() {
        setEdgeToEdgeContent(BAR)
        val window = awaitWindowInsets()
        val padding = safePaddingOf(FOCUS)
        // The screen pads the status bar itself; the bar has taken the bottom edge.
        assertNear("screen top padding", window.top, padding.top)
        assertNear("screen bottom padding", 0.dp, padding.bottom)
        val root = composeRule.onRoot().getBoundsInRoot()
        val bar = composeRule.onNodeWithTag(AppTestTags.NAV_BAR).getBoundsInRoot()
        // The bar draws behind the system navigation bar and pads its items above it.
        assertNear("bar bottom", root.bottom, bar.bottom)
        assertTrue("bar ${bar.bottom - bar.top} too short", bar.bottom - bar.top >= window.bottom + 48.dp)
    }

    @Test
    fun edgeToEdgeRailLeavesTopAndBottomToTheScreen() {
        setEdgeToEdgeContent(RAIL)
        val window = awaitWindowInsets()
        val padding = safePaddingOf(FOCUS)
        // Beside the rail nothing covers the top or bottom system bars, so the screen pads them.
        assertNear("screen top padding", window.top, padding.top)
        assertNear("screen bottom padding", window.bottom, padding.bottom)
        // The rail has taken the start edge: the screen adds nothing there.
        assertNear("screen start padding", 0.dp, padding.left)
        val root = composeRule.onRoot().getBoundsInRoot()
        val rail = composeRule.onNodeWithTag(AppTestTags.NAV_RAIL).getBoundsInRoot()
        assertNear("rail start", root.left, rail.left)
        assertNear("rail top", root.top, rail.top)
        assertNear("rail bottom", root.bottom, rail.bottom)
    }

    @Test
    fun railSitsAtTheStartEdgeInRightToLeft() {
        composeRule.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.LayoutDirection(LayoutDirection.Rtl)) {
                Shell(layout = RAIL)
            }
        }
        val content = composeRule.onNodeWithTag(AppTestTags.NAV_CONTENT).getBoundsInRoot()
        val rail = composeRule.onNodeWithTag(AppTestTags.NAV_RAIL).getBoundsInRoot()
        assertTrue("rail ${rail.left} not right of content ${content.right}", rail.left >= content.right)
        tap(AppTestTags.NAV_GARDEN)
        assertShown(GARDEN)
    }

    /** Draws the test activity edge to edge, as MainActivity does, and records the raw insets. */
    private fun setEdgeToEdgeContent(layout: TopLevelNavigationLayout) {
        composeRule.runOnUiThread { composeRule.activity.enableEdgeToEdge() }
        composeRule.setContent {
            val density = LocalDensity.current
            val direction = LocalLayoutDirection.current
            val insets = WindowInsets.safeDrawing
            val sides = with(density) {
                DpSides(
                    left = insets.getLeft(this, direction).toDp(),
                    top = insets.getTop(this).toDp(),
                    right = insets.getRight(this, direction).toDp(),
                    bottom = insets.getBottom(this).toDp(),
                )
            }
            SideEffect { windowInsets = sides }
            Shell(layout = layout)
        }
    }

    /** Waits until the window reports its status bar, which every phone and tablet image shows. */
    private fun awaitWindowInsets(): DpSides {
        composeRule.waitUntil(TIMEOUT_MILLIS) { (windowInsets?.top ?: 0.dp) > 0.dp }
        composeRule.waitForIdle()
        return checkNotNull(windowInsets)
    }

    /** The padding a fake tab's safeDrawingPadding applied, per side. */
    private fun safePaddingOf(tab: String): DpSides {
        val outer = composeRule.onNodeWithTag(tab).getBoundsInRoot()
        val inner = composeRule.onNodeWithTag("$tab.safe").getBoundsInRoot()
        return DpSides(
            left = inner.left - outer.left,
            top = inner.top - outer.top,
            right = outer.right - inner.right,
            bottom = outer.bottom - inner.bottom,
        )
    }

    private fun assertNear(what: String, expected: Dp, actual: Dp) {
        assertTrue("$what: expected $expected, was $actual", (expected - actual).value in -1f..1f)
    }

    private data class DpSides(val left: Dp, val top: Dp, val right: Dp, val bottom: Dp)

    private fun assertRecreationKeepsState(layout: TopLevelNavigationLayout) {
        val tester = StateRestorationTester(composeRule)
        tester.setContent { Shell(layout = layout) }
        tap(AppTestTags.NAV_GARDEN)
        tap("$GARDEN.add")
        tap(AppTestTags.NAV_HISTORY)
        repeat(2) { tap("$HISTORY.add") }

        tester.emulateSavedInstanceStateRestore()

        assertEquals("History was not recreated", 2, compositions[HISTORY])
        assertChrome(layout)
        assertShown(HISTORY)
        assertCount(HISTORY, 2)
        tap(AppTestTags.NAV_GARDEN)
        // Saved while it was not shown.
        assertCount(GARDEN, 1)
        tap(AppTestTags.NAV_FOCUS)
        assertCount(FOCUS, 0)
    }

    /** Every tab, both Start focusing callbacks and a return to Focus, each with its expected state. */
    private fun exerciseTabs() {
        assertShown(FOCUS)
        tap(AppTestTags.NAV_GARDEN)
        assertShown(GARDEN)
        tap("$GARDEN.start")
        assertShown(FOCUS)
        tap(AppTestTags.NAV_HISTORY)
        assertShown(HISTORY)
        tap("$HISTORY.start")
        assertShown(FOCUS)
        tap(AppTestTags.NAV_GARDEN)
        tap(AppTestTags.NAV_FOCUS)
        assertShown(FOCUS)
        assertEquals("the ticker restarted on a tab switch", 1, tickerStarts)
    }

    private fun assertShown(tab: String) {
        TABS.forEach { (name, nav) ->
            if (name == tab) {
                composeRule.onNodeWithTag(name).assertIsDisplayed()
                composeRule.onNodeWithTag(nav).assertIsSelected()
            } else {
                composeRule.onNodeWithTag(name).assertDoesNotExist()
                composeRule.onNodeWithTag(nav).assertIsNotSelected()
            }
        }
    }

    /** The expected chrome is shown, the other is absent, and the content does not overlap it. */
    private fun assertChrome(layout: TopLevelNavigationLayout) {
        val shown = if (layout == BAR) AppTestTags.NAV_BAR else AppTestTags.NAV_RAIL
        val absent = if (layout == BAR) AppTestTags.NAV_RAIL else AppTestTags.NAV_BAR
        composeRule.onNodeWithTag(shown).assertIsDisplayed()
        composeRule.onNodeWithTag(absent).assertDoesNotExist()
        val content = composeRule.onNodeWithTag(AppTestTags.NAV_CONTENT).getBoundsInRoot()
        val chrome = composeRule.onNodeWithTag(shown).getBoundsInRoot()
        assertTrue("empty content area", content.right > content.left && content.bottom > content.top)
        if (layout == BAR) {
            assertTrue("content bottom ${content.bottom} below bar top ${chrome.top}", content.bottom <= chrome.top)
        } else {
            assertTrue("content start ${content.left} before rail end ${chrome.right}", content.left >= chrome.right)
        }
    }

    /** Only without ForcedSize: a scaled density would shrink the measured size. Each item is at least 48 dp both ways. */
    private fun assertNavItemsAccessible() {
        mapOf(
            AppTestTags.NAV_FOCUS to R.string.nav_focus,
            AppTestTags.NAV_GARDEN to R.string.nav_garden,
            AppTestTags.NAV_HISTORY to R.string.nav_history,
        ).forEach { (tag, label) ->
            composeRule.onNodeWithTag(tag)
                .assert(hasText(composeRule.activity.getString(label)))
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
                .assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
        }
    }

    private fun tap(tag: String) {
        composeRule.onNodeWithTag(tag).performClick()
    }

    private fun assertCount(tab: String, expected: Int) {
        composeRule.onNodeWithTag("$tab.count").assertTextEquals("$expected")
    }

    private companion object {
        const val FOCUS = "fake_focus"
        const val GARDEN = "fake_garden"
        const val HISTORY = "fake_history"
        val TABS = listOf(
            FOCUS to AppTestTags.NAV_FOCUS,
            GARDEN to AppTestTags.NAV_GARDEN,
            HISTORY to AppTestTags.NAV_HISTORY,
        )
        val NARROW = DpSize(400.dp, 700.dp)
        val WIDE = DpSize(840.dp, 700.dp)
        val SHORT_HEIGHT = 160.dp
        const val TIMEOUT_MILLIS = 10_000L
    }
}
