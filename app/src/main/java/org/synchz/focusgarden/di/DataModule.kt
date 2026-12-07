package org.synchz.focusgarden.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import org.synchz.focusgarden.core.data.RoomFocusRepository
import org.synchz.focusgarden.core.domain.BootIdentity
import org.synchz.focusgarden.core.domain.Clock
import org.synchz.focusgarden.core.domain.FocusSessionRepository
import org.synchz.focusgarden.core.domain.WallClock
import org.synchz.focusgarden.time.ElapsedRealtimeClock
import org.synchz.focusgarden.time.SettingsBootIdentity
import org.synchz.focusgarden.time.SystemWallClock

/**
 * The single place that connects domain contracts to their implementations.
 * The repository is now database-backed. Feature code still sees only [FocusSessionRepository].
 * `InMemoryFocusSessionRepository` stays in `:core:data` as the fast reference implementation.
 */
@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    @Provides
    @Singleton
    fun provideClock(): Clock = ElapsedRealtimeClock()

    @Provides
    @Singleton
    fun provideWallClock(): WallClock = SystemWallClock()

    @Provides
    @Singleton
    fun provideBootIdentity(@ApplicationContext context: Context): BootIdentity =
        SettingsBootIdentity(context.contentResolver)

    @Provides
    @Singleton
    fun provideFocusSessionRepository(
        @ApplicationContext context: Context,
        clock: Clock,
        wallClock: WallClock,
        bootIdentity: BootIdentity,
    ): FocusSessionRepository = RoomFocusRepository.create(
        context = context,
        clock = clock,
        wallClock = wallClock,
        bootIdentity = bootIdentity,
        ioDispatcher = Dispatchers.IO,
    )
}
