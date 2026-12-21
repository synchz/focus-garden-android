package org.synchz.focusgarden.core.domain

import java.time.LocalDate

/**
 * One plant in the garden. Every plant stands for exactly one completed session, and everything
 * about it is derived from that record, so the garden looks the same after a restart.
 *
 * @property sessionId Id of the completed session this plant stands for. Also its stable key.
 * @property stage Growth stage, from the focused time alone (see [PlantStage]).
 * @property focusedMillis Focused time of the session.
 * @property recordedLocalDate The local date the session was recorded on, or null for a record
 * written before history fields existed.
 * @property variant Appearance variant in `0 until` [GardenRules.VARIANT_COUNT], from the session id.
 * @property offsetPercent Small horizontal nudge inside the plant's slot, from
 * `-`[GardenRules.MAX_OFFSET_PERCENT] to [GardenRules.MAX_OFFSET_PERCENT], from the session id.
 */
data class GardenPlant(
    val sessionId: Long,
    val stage: PlantStage,
    val focusedMillis: Long,
    val recordedLocalDate: LocalDate?,
    val variant: Int,
    val offsetPercent: Int,
) {
    /** Stable key for lists and grids. Depends on the session id only. */
    val key: String get() = "plant-$sessionId"
}

/**
 * What the garden shows.
 *
 * @property plants At most [GardenRules.MAX_VISIBLE_PLANTS] plants, newest recorded first.
 * @property lifetimePlantCount Every valid completed session, shown or not.
 * @property olderHiddenCount Plants that exist but are not in [plants] because they are older.
 * @property unreadableCompletedCount Stored completions this version could not read. They grow no
 * plant; the screen can say that some records could not be read.
 */
data class GardenSnapshot(
    val plants: List<GardenPlant>,
    val lifetimePlantCount: Int,
    val olderHiddenCount: Int,
    val unreadableCompletedCount: Int,
) {
    val isEmpty: Boolean get() = lifetimePlantCount == 0
}

/**
 * Derives the garden from completed sessions. Pure and deterministic: no clock, no random source.
 *
 * - One plant per valid completed session id. A duplicated id grows one plant, and a record with
 *   no positive focused time grows none.
 * - Only completed sessions grow plants. The active (running or paused) session, cancelled
 *   sessions and interrupted sessions have no completion record, so they never appear.
 * - The stage comes from the focused time only.
 * - Variant and offset come from the session id only, through a fixed bit mixer, so the same
 *   record always looks the same.
 * - At most [MAX_VISIBLE_PLANTS] plants are shown: the newest recorded first, with legacy records
 *   (no record time) after dated ones, and the session id breaking ties.
 */
object GardenRules {

    /** The most plants the garden shows at once. */
    const val MAX_VISIBLE_PLANTS = 28

    /** Number of appearance variants per stage. */
    const val VARIANT_COUNT = 4

    /** The largest horizontal nudge, in percent of half the slot width. */
    const val MAX_OFFSET_PERCENT = 12

    /** The garden for a repository snapshot. Its status is not checked here: see the caller. */
    fun derive(state: FocusRepositoryState): GardenSnapshot =
        derive(state.completedSessions, state.unreadableCompletedCount)

    fun derive(sessions: List<CompletedSession>, unreadableCompletedCount: Int = 0): GardenSnapshot {
        val valid = CompletedSessionOrdering.validNewestFirst(sessions)
        val shown = valid.take(MAX_VISIBLE_PLANTS).map(::plantFor)
        return GardenSnapshot(
            plants = shown,
            lifetimePlantCount = valid.size,
            olderHiddenCount = valid.size - shown.size,
            unreadableCompletedCount = unreadableCompletedCount.coerceAtLeast(0),
        )
    }

    /** The plant for one completed session. */
    fun plantFor(session: CompletedSession): GardenPlant {
        val bits = mix(session.id)
        val offsetRange = 2 * MAX_OFFSET_PERCENT + 1
        return GardenPlant(
            sessionId = session.id,
            stage = PlantStage.forFocusedMillis(session.focusedMillis),
            focusedMillis = session.focusedMillis,
            recordedLocalDate = session.recordedLocalDate,
            variant = Math.floorMod(bits, VARIANT_COUNT.toLong()).toInt(),
            offsetPercent = Math.floorMod(bits ushr 32, offsetRange.toLong()).toInt() - MAX_OFFSET_PERCENT,
        )
    }

    /**
     * The SplitMix64 finalizer: spreads neighbouring ids over all 64 bits, so consecutive sessions
     * do not all get the same variant. A fixed function, identical on every run and device.
     */
    internal fun mix(id: Long): Long {
        var z = id + -0x61c8864680b583ebL
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }
}
