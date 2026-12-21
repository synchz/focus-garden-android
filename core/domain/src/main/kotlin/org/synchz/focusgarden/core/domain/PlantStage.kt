package org.synchz.focusgarden.core.domain

import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * How far a garden plant has grown. A plant's stage depends only on the focused time of the
 * completed session it stands for, never on when it was recorded or on how many plants exist.
 *
 * Each stage starts at [minimumMinutes] of focused time and lasts until the next stage starts:
 * under 15 minutes is a [SEED], under 25 a [SPROUT], under 50 a [SAPLING], and 50 or more a
 * [MATURE_TREE]. The presets (1, 15, 25 and 50 minutes) therefore map one to one onto the stages.
 */
enum class PlantStage(val minimumMinutes: Int) {
    SEED(1),
    SPROUT(15),
    SAPLING(25),
    MATURE_TREE(50);

    /** The focused time at which this stage starts. */
    val minimumDuration: Duration get() = minimumMinutes.minutes

    companion object {
        /**
         * The stage for a session that focused for [focusedMillis]. Deterministic and total: a value
         * below [SEED]'s minimum is still a seed. Callers decide separately whether a session is
         * valid for the garden at all (see [GardenRules]).
         */
        fun forFocusedMillis(focusedMillis: Long): PlantStage = when {
            focusedMillis >= MATURE_TREE.minimumDuration.inWholeMilliseconds -> MATURE_TREE
            focusedMillis >= SAPLING.minimumDuration.inWholeMilliseconds -> SAPLING
            focusedMillis >= SPROUT.minimumDuration.inWholeMilliseconds -> SPROUT
            else -> SEED
        }
    }
}
