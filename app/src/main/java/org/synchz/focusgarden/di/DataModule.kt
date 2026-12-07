package org.synchz.focusgarden.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import org.synchz.focusgarden.core.data.InMemoryFocusSessionRepository
import org.synchz.focusgarden.core.domain.Clock
import org.synchz.focusgarden.core.domain.FocusSessionRepository
import org.synchz.focusgarden.time.ElapsedRealtimeClock

/**
 * The single place that connects domain contracts to their implementations.
 * Swapping the in-memory repository for a database-backed one changes this file only.
 */
@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    @Provides
    @Singleton
    fun provideClock(): Clock = ElapsedRealtimeClock()

    @Provides
    @Singleton
    fun provideFocusSessionRepository(clock: Clock): FocusSessionRepository =
        InMemoryFocusSessionRepository(clock)
}
