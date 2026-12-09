package org.synchz.focusgarden.feature.focus

import androidx.compose.ui.semantics.SemanticsPropertyKey

/**
 * Semantics keys that expose animation state to Compose UI tests. They are not read by
 * accessibility services and carry no user visible meaning.
 */
object FocusSemanticsKeys {
    /** The share of the session shown by the ring right now, from 0 to 1. */
    val RingProgress = SemanticsPropertyKey<Float>("FocusRingProgress")

    /** How far the completion celebration has grown, from 0 (nothing) to 1 (finished). */
    val CelebrationGrowth = SemanticsPropertyKey<Float>("FocusCelebrationGrowth")
}
