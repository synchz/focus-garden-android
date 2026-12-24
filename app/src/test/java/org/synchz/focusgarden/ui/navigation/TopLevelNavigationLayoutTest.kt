package org.synchz.focusgarden.ui.navigation

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test
import org.synchz.focusgarden.ui.navigation.TopLevelNavigationLayout.BAR
import org.synchz.focusgarden.ui.navigation.TopLevelNavigationLayout.RAIL

/** The bar or rail decision, from the width alone. Widths are typical window widths in dp. */
class TopLevelNavigationLayoutTest {

    @Test
    fun breakpointIsTheMaterialCompactToMediumBoundary() {
        assertEquals(600.dp, TopLevelNavigationLayout.MEDIUM_WIDTH_BREAKPOINT)
    }

    @Test
    fun compactWidthGetsTheBar() {
        listOf(0.dp, 320.dp, 360.dp, 411.dp, 599.dp, 599.9.dp).forEach {
            assertEquals("width $it", BAR, TopLevelNavigationLayout.forWidth(it))
        }
    }

    @Test
    fun theBreakpointItselfGetsTheRail() {
        assertEquals(RAIL, TopLevelNavigationLayout.forWidth(600.dp))
    }

    @Test
    fun mediumWidthGetsTheRail() {
        // Unfolded inner display of a book style foldable, small tablet in portrait.
        listOf(600.1.dp, 673.dp, 768.dp, 839.dp).forEach {
            assertEquals("width $it", RAIL, TopLevelNavigationLayout.forWidth(it))
        }
    }

    @Test
    fun expandedWidthGetsTheRail() {
        // Phone in landscape, tablet in landscape, desktop window.
        listOf(840.dp, 891.dp, 1280.dp, 1920.dp).forEach {
            assertEquals("width $it", RAIL, TopLevelNavigationLayout.forWidth(it))
        }
    }

    @Test
    fun outerDisplayOfAFoldedFoldableGetsTheBar() {
        assertEquals(BAR, TopLevelNavigationLayout.forWidth(374.dp))
    }

    @Test
    fun unspecifiedWidthFallsBackToTheBar() {
        assertEquals(BAR, TopLevelNavigationLayout.forWidth(Dp.Unspecified))
    }

    @Test
    fun unboundedWidthGetsTheRail() {
        assertEquals(RAIL, TopLevelNavigationLayout.forWidth(Dp.Infinity))
    }

    @Test
    fun negativeWidthGetsTheBar() {
        assertEquals(BAR, TopLevelNavigationLayout.forWidth((-1).dp))
    }
}
