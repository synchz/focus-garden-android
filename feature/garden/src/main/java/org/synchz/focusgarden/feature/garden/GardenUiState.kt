package org.synchz.focusgarden.feature.garden

import org.synchz.focusgarden.core.domain.FocusRepositoryState
import org.synchz.focusgarden.core.domain.GardenPlant
import org.synchz.focusgarden.core.domain.GardenRules
import org.synchz.focusgarden.core.domain.PlantStage
import org.synchz.focusgarden.core.domain.RepositoryStatus

/**
 * Everything the Garden screen needs to draw itself. Loading and Failed are never shown as an
 * empty garden: an empty garden is a [Ready.Empty] state, known only after the stored data loaded.
 */
sealed interface GardenUiState {

    /** The repository has not read its stored data yet. */
    data object Loading : GardenUiState

    /** The stored data could not be read. Nothing is known about the garden. */
    data class Failed(val canRetry: Boolean) : GardenUiState

    /** The stored data is loaded. */
    sealed interface Ready : GardenUiState {
        /** Stored completions this version could not read. They grow no plant. */
        val unreadableCompletedCount: Int

        /** No completed session yet. */
        data class Empty(override val unreadableCompletedCount: Int = 0) : Ready

        /**
         * At least one completed session.
         *
         * @property plants At most [GardenRules.MAX_VISIBLE_PLANTS], newest first.
         * @property lifetimePlantCount Every plant ever grown, shown or not.
         * @property olderHiddenCount Older plants that are not in [plants].
         */
        data class Populated(
            val plants: List<GardenPlant>,
            val lifetimePlantCount: Int,
            val olderHiddenCount: Int,
            override val unreadableCompletedCount: Int = 0,
        ) : Ready {
            /** How many shown plants are at each stage, in stage order, without zero entries. */
            val shownStageCounts: Map<PlantStage, Int>
                get() = PlantStage.entries
                    .associateWith { stage -> plants.count { it.stage == stage } }
                    .filterValues { it > 0 }
        }
    }

    companion object {
        /** The state for one repository snapshot. Pure, so it is tested without a ViewModel. */
        fun from(state: FocusRepositoryState): GardenUiState = when (val status = state.status) {
            RepositoryStatus.Loading -> Loading
            is RepositoryStatus.Failed -> Failed(canRetry = status.error.retryable)
            RepositoryStatus.Ready -> {
                val garden = GardenRules.derive(state)
                if (garden.isEmpty) {
                    Ready.Empty(garden.unreadableCompletedCount)
                } else {
                    Ready.Populated(
                        plants = garden.plants,
                        lifetimePlantCount = garden.lifetimePlantCount,
                        olderHiddenCount = garden.olderHiddenCount,
                        unreadableCompletedCount = garden.unreadableCompletedCount,
                    )
                }
            }
        }
    }
}
