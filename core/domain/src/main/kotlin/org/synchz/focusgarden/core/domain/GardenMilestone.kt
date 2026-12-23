package org.synchz.focusgarden.core.domain

/**
 * A garden milestone, reached when the lifetime plant count is at least [threshold].
 *
 * Milestones depend on the lifetime count only (every valid completed session, shown or not), so
 * a garden that shows its 28 most recent plants still counts every plant it ever grew. Reaching a
 * milestone stores nothing: it is derived again from the completed sessions each time.
 */
enum class GardenMilestone(val threshold: Int) {
    FIRST_SPROUT(1),
    BUDDING_PATCH(5),
    THRIVING_GROVE(10),

    /** As many plants as the garden shows at once ([GardenRules.MAX_VISIBLE_PLANTS]). */
    FULL_BED(GardenRules.MAX_VISIBLE_PLANTS),
}

/**
 * Where the garden stands on its milestones.
 *
 * @property lifetimePlantCount The count the progress was derived from, never negative.
 * @property reached Milestones reached, in threshold order.
 * @property latest The highest milestone reached, or null before the first plant.
 * @property next The next milestone to reach, or null when every milestone is reached.
 * @property plantsToNext Plants still needed for [next], or 0 when [next] is null.
 * @property fractionToNext Progress from [latest] (or zero plants) to [next], in `0f..1f`. It is
 * 1 when every milestone is reached.
 */
data class MilestoneProgress(
    val lifetimePlantCount: Int,
    val reached: List<GardenMilestone>,
    val latest: GardenMilestone?,
    val next: GardenMilestone?,
    val plantsToNext: Int,
    val fractionToNext: Float,
) {
    val isComplete: Boolean get() = next == null

    fun isReached(milestone: GardenMilestone): Boolean = lifetimePlantCount >= milestone.threshold
}

/** Pure milestone rules. No clock, no storage. */
object GardenMilestones {

    /** The milestone progress for [lifetimePlantCount] plants. A negative count counts as zero. */
    fun progress(lifetimePlantCount: Int): MilestoneProgress {
        val count = lifetimePlantCount.coerceAtLeast(0)
        val reached = GardenMilestone.entries.filter { count >= it.threshold }
        val latest = reached.lastOrNull()
        val next = GardenMilestone.entries.firstOrNull { count < it.threshold }
        val fraction = if (next == null) {
            1f
        } else {
            val from = latest?.threshold ?: 0
            ((count - from).toFloat() / (next.threshold - from)).coerceIn(0f, 1f)
        }
        return MilestoneProgress(
            lifetimePlantCount = count,
            reached = reached,
            latest = latest,
            next = next,
            plantsToNext = next?.let { it.threshold - count } ?: 0,
            fractionToNext = fraction,
        )
    }
}
